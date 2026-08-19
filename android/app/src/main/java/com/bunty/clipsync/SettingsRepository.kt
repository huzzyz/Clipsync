package com.bunty.clipsync

import android.content.Context
import com.bunty.clipsync.DeviceManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class SettingsRepository(private val context: Context) {

    private val _syncToMac = MutableStateFlow(DeviceManager.isSyncToMacEnabled(context))
    val syncToMac: StateFlow<Boolean> = _syncToMac.asStateFlow()

    private val _syncFromMac = MutableStateFlow(DeviceManager.isSyncFromMacEnabled(context))
    val syncFromMac: StateFlow<Boolean> = _syncFromMac.asStateFlow()

    private val _autoSyncOTPs = MutableStateFlow(DeviceManager.isAutoSyncOTPsEnabled(context))
    val autoSyncOTPs: StateFlow<Boolean> = _autoSyncOTPs.asStateFlow()

    private val _notificationSync = MutableStateFlow(DeviceManager.isNotificationSyncEnabled(context))
    val notificationSync: StateFlow<Boolean> = _notificationSync.asStateFlow()

    private val _dismissalSync = MutableStateFlow(DeviceManager.isDismissalSyncEnabled(context))
    val dismissalSync: StateFlow<Boolean> = _dismissalSync.asStateFlow()

    private val _actionSync = MutableStateFlow(DeviceManager.isActionSyncEnabled(context))
    val actionSync: StateFlow<Boolean> = _actionSync.asStateFlow()

    private val _replySync = MutableStateFlow(DeviceManager.isReplySyncEnabled(context))
    val replySync: StateFlow<Boolean> = _replySync.asStateFlow()

    fun getPairedMacDeviceName(): String {
        return DeviceManager.getPairedMacDeviceName(context)
    }

    fun setSyncToMac(enabled: Boolean) {
        DeviceManager.setSyncToMacEnabled(context, enabled)
        _syncToMac.value = enabled
    }

    fun setSyncFromMac(enabled: Boolean) {
        DeviceManager.setSyncFromMacEnabled(context, enabled)
        _syncFromMac.value = enabled
    }

    fun setAutoSyncOTPs(enabled: Boolean) {
        DeviceManager.setAutoSyncOTPsEnabled(context, enabled)
        _autoSyncOTPs.value = enabled
    }

    fun setNotificationSync(enabled: Boolean) {
        DeviceManager.setNotificationSyncEnabled(context, enabled)
        _notificationSync.value = enabled
    }

    fun setDismissalSync(enabled: Boolean) {
        DeviceManager.setDismissalSyncEnabled(context, enabled)
        _dismissalSync.value = enabled
    }

    fun setActionSync(enabled: Boolean) {
        DeviceManager.setActionSyncEnabled(context, enabled)
        _actionSync.value = enabled
    }

    fun setReplySync(enabled: Boolean) {
        DeviceManager.setReplySyncEnabled(context, enabled)
        _replySync.value = enabled
    }
}
