package com.bunty.clipsync.notificationsync

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.UUID

/**
 * Android notification captured and normalized for sync to Mac.
 * Never contains PendingIntent — Android owns action execution.
 */
data class SyncedNotification(
    val protocolVersion: Int = 1,
    val eventId: String = UUID.randomUUID().toString(),
    val notificationKey: String,
    val packageName: String,
    val appName: String?,
    val postTime: Long,
    val updateTime: Long,
    val title: String?,
    val text: String?,
    val bigText: String?,
    val subText: String?,
    val category: String?,
    val groupKey: String?,
    val isGroupSummary: Boolean,
    val isClearable: Boolean,
    val isOngoing: Boolean,
    val visibility: Int,
    val actions: List<SyncedNotificationAction>
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("protocolVersion", protocolVersion)
        put("notificationKey", notificationKey)
        put("packageName", packageName)
        put("appName", appName ?: JSONObject.NULL)
        put("postTime", postTime)
        put("updateTime", updateTime)
        put("title", title ?: JSONObject.NULL)
        put("text", text ?: JSONObject.NULL)
        put("bigText", bigText ?: JSONObject.NULL)
        put("subText", subText ?: JSONObject.NULL)
        put("category", category ?: JSONObject.NULL)
        put("groupKey", groupKey ?: JSONObject.NULL)
        put("isGroupSummary", isGroupSummary)
        put("isClearable", isClearable)
        put("isOngoing", isOngoing)
        put("visibility", visibility)
        put("actions", JSONArray().apply {
            actions.forEach { put(it.toJson()) }
        })
    }

    /**
     * Content hash for dedup/update detection.
     * Changes when title/text/actions change; stable otherwise.
     */
    fun contentHash(): String {
        val sb = StringBuilder()
        sb.append(title ?: "").append('|')
        sb.append(text ?: "").append('|')
        sb.append(bigText ?: "").append('|')
        sb.append(subText ?: "").append('|')
        actions.forEach { a ->
            sb.append(a.title).append(':').append(a.sourceIndex).append(':')
            sb.append(a.allowsReply).append(',')
        }
        return sha256(sb.toString())
    }

    companion object {
        fun fromJson(json: JSONObject): SyncedNotification {
            val actionsArray = json.optJSONArray("actions") ?: JSONArray()
            val actions = (0 until actionsArray.length()).map {
                SyncedNotificationAction.fromJson(actionsArray.getJSONObject(it))
            }
            return SyncedNotification(
                protocolVersion = json.optInt("protocolVersion", 1),
                notificationKey = json.getString("notificationKey"),
                packageName = json.getString("packageName"),
                appName = json.optStringOrNull("appName"),
                postTime = json.getLong("postTime"),
                updateTime = json.getLong("updateTime"),
                title = json.optStringOrNull("title"),
                text = json.optStringOrNull("text"),
                bigText = json.optStringOrNull("bigText"),
                subText = json.optStringOrNull("subText"),
                category = json.optStringOrNull("category"),
                groupKey = json.optStringOrNull("groupKey"),
                isGroupSummary = json.optBoolean("isGroupSummary", false),
                isClearable = json.optBoolean("isClearable", true),
                isOngoing = json.optBoolean("isOngoing", false),
                visibility = json.optInt("visibility", 0),
                actions = actions
            )
        }
    }
}

data class SyncedNotificationAction(
    val token: String,
    val sourceIndex: Int,
    val title: String,
    val semanticAction: Int?,
    val showsUserInterface: Boolean,
    val authenticationRequired: Boolean?,
    val allowsReply: Boolean,
    val remoteInputKeys: List<String>
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("token", token)
        put("sourceIndex", sourceIndex)
        put("title", title)
        put("semanticAction", semanticAction ?: JSONObject.NULL)
        put("showsUserInterface", showsUserInterface)
        put("authenticationRequired", authenticationRequired ?: JSONObject.NULL)
        put("allowsReply", allowsReply)
        put("remoteInputKeys", JSONArray().apply {
            remoteInputKeys.forEach { put(it) }
        })
    }

    companion object {
        fun fromJson(json: JSONObject): SyncedNotificationAction {
            val keys = json.optJSONArray("remoteInputKeys") ?: JSONArray()
            return SyncedNotificationAction(
                token = json.getString("token"),
                sourceIndex = json.getInt("sourceIndex"),
                title = json.getString("title"),
                semanticAction = if (json.isNull("semanticAction")) null else json.getInt("semanticAction"),
                showsUserInterface = json.optBoolean("showsUserInterface", false),
                authenticationRequired = if (json.isNull("authenticationRequired")) null else json.getBoolean("authenticationRequired"),
                allowsReply = json.optBoolean("allowsReply", false),
                remoteInputKeys = (0 until keys.length()).map { keys.getString(it) }
            )
        }
    }
}

/**
 * Wire event envelope — wraps a notification or removal for transport.
 */
data class NotificationSyncEvent(
    val protocol: String = "notification-sync",
    val version: Int = 1,
    val event: String,
    val eventId: String = UUID.randomUUID().toString(),
    val sentAt: Long = System.currentTimeMillis(),
    val notification: SyncedNotification? = null,
    val notificationKey: String? = null,
    val reason: Int? = null
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("protocol", protocol)
        put("version", version)
        put("event", event)
        put("eventId", eventId)
        put("sentAt", sentAt)
        if (notification != null) put("notification", notification.toJson())
        if (notificationKey != null) put("notificationKey", notificationKey)
        if (reason != null) put("reason", reason)
    }

    companion object {
        fun posted(notification: SyncedNotification) = NotificationSyncEvent(
            event = "posted", notification = notification
        )

        fun updated(notification: SyncedNotification) = NotificationSyncEvent(
            event = "updated", notification = notification
        )

        fun removed(notificationKey: String, reason: Int? = null) = NotificationSyncEvent(
            event = "removed", notificationKey = notificationKey, reason = reason
        )

        fun snapshot(notifications: List<SyncedNotification>) = notifications.map {
            NotificationSyncEvent(event = "snapshot", notification = it)
        }

        fun fromJson(json: JSONObject): NotificationSyncEvent {
            return NotificationSyncEvent(
                protocol = json.optString("protocol", "notification-sync"),
                version = json.optInt("version", 1),
                event = json.getString("event"),
                eventId = json.getString("eventId"),
                sentAt = json.getLong("sentAt"),
                notification = json.optJSONObject("notification")?.let { SyncedNotification.fromJson(it) },
                notificationKey = json.optStringOrNull("notificationKey"),
                reason = if (json.has("reason") && !json.isNull("reason")) json.getInt("reason") else null
            )
        }
    }
}

// -- Action token generation --

fun generateActionToken(notificationKey: String, sourceIndex: Int, actionTitle: String, semanticAction: Int?): String {
    val input = "$notificationKey|$sourceIndex|$actionTitle|$semanticAction"
    return sha256(input)
}

private fun sha256(input: String): String {
    val digest = MessageDigest.getInstance("SHA-256")
    return digest.digest(input.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
}

// -- JSON helper --

private fun JSONObject.optStringOrNull(key: String): String? {
    return if (has(key) && !isNull(key)) getString(key) else null
}
