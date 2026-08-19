package com.bunty.clipsync.notificationsync

import android.app.Notification
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.bunty.clipsync.DeviceManager
import com.bunty.clipsync.LocalSyncManager
import org.json.JSONObject
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap

object NotificationSyncManager {

    private const val TAG = "NotifSync"

    private var serviceRef: WeakReference<NotificationListenerService>? = null

    // Content-hash cache for update detection — bounded to 512 entries
    private val contentHashes = object : LinkedHashMap<String, String>(512, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) =
            size > 512
    }

    // Suppression set for programmatic removals (dismiss-from-Mac loop prevention)
    private val suppressedRemovals = ConcurrentHashMap.newKeySet<String>()

    fun onListenerConnected(service: NotificationListenerService) {
        serviceRef = WeakReference(service)
        sendSnapshot(service)
    }

    private fun sendSnapshot(service: NotificationListenerService) {
        val context = service.applicationContext
        if (!DeviceManager.isNotificationSyncEnabled(context)) return

        val active = try { service.activeNotifications } catch (_: Exception) { return } ?: return
        for (sbn in active) {
            if (!NotificationFilter.shouldSync(context, sbn)) continue
            val synced = buildSyncedNotification(context, sbn) ?: continue
            contentHashes[synced.notificationKey] = synced.contentHash()
            val event = NotificationSyncEvent(event = "snapshot", notification = synced)
            sendEvent(context, event)
        }
    }

    fun onListenerDisconnected() {
        serviceRef = null
    }

    fun onNotificationPosted(context: Context, sbn: StatusBarNotification) {
        if (!NotificationFilter.shouldSync(context, sbn)) return

        val synced = buildSyncedNotification(context, sbn) ?: return
        val hash = synced.contentHash()
        val prevHash = contentHashes.put(synced.notificationKey, hash)

        val event = if (prevHash == null) {
            NotificationSyncEvent.posted(synced)
        } else if (prevHash != hash) {
            NotificationSyncEvent.updated(synced)
        } else {
            return
        }

        sendEvent(context, event)
    }

    fun onNotificationRemoved(context: Context, sbn: StatusBarNotification) {
        val key = sbn.key
        contentHashes.remove(key)

        if (suppressedRemovals.remove(key)) return

        if (!DeviceManager.isNotificationSyncEnabled(context)) return
        if (!DeviceManager.isDismissalSyncEnabled(context)) return

        val event = NotificationSyncEvent.removed(key)
        sendEvent(context, event)
    }

    fun suppressRemoval(notificationKey: String) {
        suppressedRemovals.add(notificationKey)
    }

    fun handleCommandFromMac(encryptedPayload: String) {
        val service = serviceRef?.get() ?: return
        val context = service.applicationContext
        val key = DeviceManager.getEncryptionKey(context) ?: return

        val plaintext = try {
            decryptCommand(encryptedPayload, key)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to decrypt notification command", e)
            return
        }

        val json = try {
            JSONObject(plaintext)
        } catch (_: Exception) {
            return
        }

        val commandType = json.optString("command") ?: return
        val commandId = json.optString("commandId") ?: return
        val sentAt = json.optLong("sentAt", 0)

        // TTL: reject commands older than 5 minutes
        if (System.currentTimeMillis() - sentAt > 5 * 60 * 1000) {
            Log.w(TAG, "Stale command rejected: $commandId")
            return
        }

        if (!recentCommands.add(commandId)) return

        when (commandType) {
            "dismiss" -> handleDismiss(service, json)
            "action" -> handleAction(service, json)
            "reply" -> handleReply(service, json)
        }
    }

    // --- Recent command cache for replay protection (bounded to 1024) ---

    private val recentCommands = object : LinkedHashSet<String>() {
        override fun add(element: String): Boolean {
            if (contains(element)) return false
            if (size >= 1024) iterator().let { it.next(); it.remove() }
            return super.add(element)
        }
    }

    // --- Command handlers ---

    private fun handleDismiss(service: NotificationListenerService, json: JSONObject) {
        val notificationKey = json.optString("notificationKey") ?: return
        if (!DeviceManager.isDismissalSyncEnabled(service.applicationContext)) return
        suppressRemoval(notificationKey)
        try {
            service.cancelNotification(notificationKey)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to cancel notification: $notificationKey", e)
            suppressedRemovals.remove(notificationKey)
        }
    }

    private fun handleAction(service: NotificationListenerService, json: JSONObject) {
        if (!DeviceManager.isActionSyncEnabled(service.applicationContext)) return
        val notificationKey = json.optString("notificationKey") ?: return
        val actionToken = json.optString("actionToken") ?: return

        val activeNotifications = service.activeNotifications ?: return
        val sbn = activeNotifications.find { it.key == notificationKey } ?: return
        val actions = sbn.notification?.actions ?: return

        for ((index, action) in actions.withIndex()) {
            val token = generateActionToken(
                notificationKey, index, action.title?.toString() ?: "",
                getSemanticAction(action)
            )
            if (token == actionToken) {
                try {
                    action.actionIntent?.send()
                } catch (e: Exception) {
                    Log.w(TAG, "Action PendingIntent.send() failed", e)
                }
                return
            }
        }
    }

    private fun handleReply(service: NotificationListenerService, json: JSONObject) {
        if (!DeviceManager.isReplySyncEnabled(service.applicationContext)) return
        val notificationKey = json.optString("notificationKey") ?: return
        val actionToken = json.optString("actionToken") ?: return
        val replyText = json.optString("replyText") ?: return

        val activeNotifications = service.activeNotifications ?: return
        val sbn = activeNotifications.find { it.key == notificationKey } ?: return
        val actions = sbn.notification?.actions ?: return

        for ((index, action) in actions.withIndex()) {
            val token = generateActionToken(
                notificationKey, index, action.title?.toString() ?: "",
                getSemanticAction(action)
            )
            if (token != actionToken) continue

            val remoteInputs = action.remoteInputs ?: continue
            if (remoteInputs.isEmpty()) continue

            val intent = android.content.Intent()
            val bundle = android.os.Bundle()
            for (ri in remoteInputs) {
                bundle.putCharSequence(ri.resultKey, replyText)
            }
            android.app.RemoteInput.addResultsToIntent(remoteInputs, intent, bundle)
            try {
                action.actionIntent?.send(service, 0, intent)
            } catch (e: Exception) {
                Log.w(TAG, "Reply PendingIntent.send() failed", e)
            }
            return
        }
    }

    // --- Helpers ---

    private fun buildSyncedNotification(
        context: Context,
        sbn: StatusBarNotification
    ): SyncedNotification? {
        val n = sbn.notification ?: return null
        val extras = n.extras ?: return null

        val actions = (n.actions ?: emptyArray()).mapIndexed { index, action ->
            val remoteInputs = action.remoteInputs ?: emptyArray()
            SyncedNotificationAction(
                token = generateActionToken(
                    sbn.key, index,
                    action.title?.toString() ?: "",
                    getSemanticAction(action)
                ),
                sourceIndex = index,
                title = action.title?.toString() ?: "",
                semanticAction = getSemanticAction(action),
                showsUserInterface = false,
                authenticationRequired = action.isAuthenticationRequired,
                allowsReply = remoteInputs.isNotEmpty(),
                remoteInputKeys = remoteInputs.map { it.resultKey }
            )
        }

        return SyncedNotification(
            notificationKey = sbn.key,
            packageName = sbn.packageName,
            appName = NotificationFilter.getAppName(context, sbn.packageName),
            postTime = sbn.postTime,
            updateTime = System.currentTimeMillis(),
            title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
            text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
            subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString(),
            category = n.category,
            groupKey = sbn.groupKey,
            isGroupSummary = n.flags and Notification.FLAG_GROUP_SUMMARY != 0,
            isClearable = sbn.isClearable,
            isOngoing = sbn.isOngoing,
            visibility = n.visibility,
            actions = actions
        )
    }

    private fun getSemanticAction(action: Notification.Action): Int? {
        return try {
            action.semanticAction.takeIf { it != Notification.Action.SEMANTIC_ACTION_NONE }
        } catch (_: Exception) {
            null
        }
    }

    private fun sendEvent(context: Context, event: NotificationSyncEvent) {
        val json = event.toJson().toString()
        val bytes = json.toByteArray(Charsets.UTF_8)
        LocalSyncManager.sendNotificationEvent(context, bytes)
    }

    private fun decryptCommand(base64Ciphertext: String, hexKey: String): String {
        val ciphertext = android.util.Base64.decode(base64Ciphertext, android.util.Base64.NO_WRAP)
        val keyBytes = hexKey.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val iv = ciphertext.copyOfRange(0, 12)
        val encrypted = ciphertext.copyOfRange(12, ciphertext.size)

        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        val spec = javax.crypto.spec.GCMParameterSpec(128, iv)
        val secretKey = javax.crypto.spec.SecretKeySpec(keyBytes, "AES")
        cipher.init(javax.crypto.Cipher.DECRYPT_MODE, secretKey, spec)
        return String(cipher.doFinal(encrypted), Charsets.UTF_8)
    }
}
