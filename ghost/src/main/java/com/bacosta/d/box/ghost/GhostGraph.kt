package com.bacosta.d.box.ghost

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.telephony.TelephonyManager
import com.bacosta.d.box.ghost.data.AppliedSnapshot
import com.bacosta.d.box.ghost.data.BuiltInPresetDetector
import com.bacosta.d.box.ghost.data.GhostStateRepository
import com.bacosta.d.box.ghost.data.PresetRepository
import com.bacosta.d.box.ghost.data.SharedPreferencesStore
import com.bacosta.d.box.ghost.domain.GhostModeController
import com.bacosta.d.box.ghost.shell.RootShellExecutor

/**
 * 幽灵模式引擎的进程内单例：状态、预设与命令执行器全部共用一份，
 * 这样从工具页进出时开关状态与 busy 锁保持一致。
 *
 * 从 Foxlape/GhostMode 移植核心层；box 由 KernelSU 提供 root，
 * 因此只保留 root shell，不再依赖 Shizuku、快捷磁贴、小组件与广播自动化。
 */
class GhostGraph(context: Context) {

    val state = GhostStateRepository(
        SharedPreferencesStore(context.applicationContext.getSharedPreferences(GhostStateRepository.PREFS_NAME, Context.MODE_PRIVATE))
    )

    val presets = PresetRepository(
        SharedPreferencesStore(context.applicationContext.getSharedPreferences(PresetRepository.PREFS_NAME, Context.MODE_PRIVATE))
    )

    val shell = RootShellExecutor()

    val controller = GhostModeController(
        shell = shell,
        presets = presets,
        state = state,
        bootCount = { readBootCount(context) },
        activeSlots = { readActiveSlots(context) },
    )

    init {
        state.selectDetectedPresetOnFreshInstall(isFreshInstall(context), BuiltInPresetDetector::detectCurrentDevice)
        controller.checkRebootWhileUnbound()
    }

    companion object {
        @Volatile
        private var instance: GhostGraph? = null

        fun of(context: Context): GhostGraph =
            instance ?: synchronized(this) {
                instance ?: GhostGraph(context.applicationContext).also { instance = it }
            }
    }
}

private fun readBootCount(context: Context): Int = try {
    Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, AppliedSnapshot.BOOT_COUNT_UNKNOWN)
} catch (_: Exception) {
    AppliedSnapshot.BOOT_COUNT_UNKNOWN
}

/** SIM 已就绪的槽位；getSimState 不需要权限。 */
private fun readActiveSlots(context: Context): Set<Int>? {
    val telephony = context.getSystemService(TelephonyManager::class.java) ?: return null
    val count = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        telephony.activeModemCount
    } else {
        @Suppress("DEPRECATION")
        telephony.phoneCount
    }
    return try {
        (0 until count).filter { telephony.getSimState(it) == TelephonyManager.SIM_STATE_READY }.toSet()
    } catch (_: RuntimeException) {
        null
    }
}

private fun isFreshInstall(context: Context): Boolean = try {
    val pm = context.packageManager
    val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
    } else {
        @Suppress("DEPRECATION")
        pm.getPackageInfo(context.packageName, 0)
    }
    info.firstInstallTime == info.lastUpdateTime
} catch (_: PackageManager.NameNotFoundException) {
    false
}
