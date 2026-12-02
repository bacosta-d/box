package com.bacosta.d.box.lan.settings

import android.content.Context
import android.os.Build
import com.bacosta.d.box.lan.FileTransferApplication
import com.bacosta.d.box.lan.model.DeviceType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/**
 * 应用设置（SharedPreferences 持久化 + StateFlow 热更新）。
 */
class SettingsStore private constructor(context: Context) {

    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    // ---- 设备身份 ----
    val deviceId: String = prefs.getString(KEY_DEVICE_ID, null)?.takeIf { it.isNotBlank() }
        ?: UUID.randomUUID().toString().replace("-", "").take(16).also {
            prefs.edit().putString(KEY_DEVICE_ID, it).apply()
        }

    private val _deviceName = MutableStateFlow(
        prefs.getString(KEY_DEVICE_NAME, null)?.takeIf { it.isNotBlank() } ?: defaultName()
    )
    val deviceNameFlow: StateFlow<String> = _deviceName.asStateFlow()
    val deviceName: String get() = _deviceName.value

    /** 见过的设备类型（id -> DeviceType.name），用来给离线会话画正确的设备图标 */
    private val _deviceTypes = MutableStateFlow(loadDeviceTypes())
    val deviceTypesFlow: StateFlow<Map<String, String>> = _deviceTypes.asStateFlow()

    private val _knownDevices = MutableStateFlow(
        prefs.getStringSet(KEY_KNOWN_DEVICES, emptySet())?.toSet() ?: emptySet()
    )
    val knownDevicesFlow: StateFlow<Set<String>> = _knownDevices.asStateFlow()

    fun updateDeviceName(name: String) {
        val v = name.trim()
        if (v.isBlank()) return
        prefs.edit().putString(KEY_DEVICE_NAME, v).apply()
        _deviceName.value = v
    }

    fun rememberDeviceType(deviceId: String, type: String) {
        if (_deviceTypes.value[deviceId] == type) return
        val next = _deviceTypes.value + (deviceId to type)
        prefs.edit()
            .putStringSet(KEY_DEVICE_TYPES, next.map { "${it.key}=${it.value}" }.toSet())
            .apply()
        _deviceTypes.value = next
    }

    fun deviceTypeOf(deviceId: String): DeviceType? {
        val raw = _deviceTypes.value[deviceId] ?: return null
        return runCatching { DeviceType.valueOf(raw) }.getOrNull()
    }

    private fun loadDeviceTypes(): Map<String, String> =
        prefs.getStringSet(KEY_DEVICE_TYPES, emptySet()).orEmpty()
            .mapNotNull { entry ->
                val i = entry.lastIndexOf('=')
                if (i <= 0) null else entry.substring(0, i) to entry.substring(i + 1)
            }
            .toMap()

    fun markKnown(deviceId: String) {
        val next = _knownDevices.value + deviceId
        prefs.edit().putStringSet(KEY_KNOWN_DEVICES, next).apply()
        _knownDevices.value = next
    }

    fun unmarkKnown(deviceId: String) {
        val next = _knownDevices.value - deviceId
        prefs.edit().putStringSet(KEY_KNOWN_DEVICES, next).apply()
        _knownDevices.value = next
    }

    fun isKnownDevice(deviceId: String): Boolean = _knownDevices.value.contains(deviceId)

    private fun defaultName(): String {
        val m = Build.MANUFACTURER?.trim().orEmpty()
        val model = Build.MODEL?.trim().orEmpty()
        return listOf(m, model).filter { it.isNotBlank() }.joinToString(" ").ifBlank { "Android Device" }
    }

    companion object {
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_DEVICE_NAME = "device_name"
        private const val KEY_KNOWN_DEVICES = "known_devices"
        private const val KEY_DEVICE_TYPES = "device_types"

        @Volatile private var INSTANCE: SettingsStore? = null

        fun init(context: Context) {
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: SettingsStore(context.applicationContext).also { INSTANCE = it }
            }
        }

        fun get(): SettingsStore {
            val inst = INSTANCE
            if (inst != null) return inst
            // 容错：应用未初始化时用 application context 惰性创建
            return synchronized(this) {
                INSTANCE ?: SettingsStore(FileTransferApplication.instance.applicationContext).also { INSTANCE = it }
            }
        }
    }
}
