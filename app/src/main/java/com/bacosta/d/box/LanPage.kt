package com.bacosta.d.box

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.bacosta.d.box.lan.network.DiscoveryService
import com.bacosta.d.box.lan.service.TransferForegroundService
import com.bacosta.d.box.lan.transfer.TransferEngine
import com.bacosta.d.box.lan.ui.LanRoot

/**
 * 局域网会话页面。
 *
 * 外框是 box 的页面框架（PrismScaffold、返回箭头、全局主题与调色板），
 * 内容是 Mosend 的功能与排布（会话 / 传输分段、会话卡片、聊天与文件直传），
 * 后端是 Mosend 的协议层（UDP 发现 + TCP 直传）。
 *
 * 这一页要申请局域网相关权限：Android 17 起没有 ACCESS_LOCAL_NETWORK 就访问不到
 * 同一 Wi-Fi 下的其它设备；发现与接收还需要 NEARBY_WIFI_DEVICES 与定位权限。
 */
@Composable
fun LanPage(onBack: () -> Unit) {
    val context = LocalContext.current

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { }

    LaunchedEffect(Unit) {
        val wanted = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(Manifest.permission.NEARBY_WIFI_DEVICES)
            }
            if (Build.VERSION.SDK_INT >= 37) {
                add(Manifest.permission.ACCESS_LOCAL_NETWORK)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(Manifest.permission.ACCESS_FINE_LOCATION)
                add(Manifest.permission.ACCESS_COARSE_LOCATION)
            }
        }.filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        if (wanted.isNotEmpty()) {
            permissionLauncher.launch(wanted.toTypedArray())
        }
        // 接收的文件要写进 box 的统一目录 /sdcard/Download/box，需要「所有文件访问权限」
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()) {
            runCatching {
                context.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:${context.packageName}"),
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
    }

    // 前台服务：退到后台 / 锁屏时仍能持续发现设备并接收文件
    LaunchedEffect(Unit) {
        runCatching {
            val intent = Intent(context, TransferForegroundService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }

    // 离开这一页即断开：停前台服务、停 UDP 发现、关接收端口，不在后台留常驻
    DisposableEffect(Unit) {
        onDispose {
            runCatching {
                context.stopService(Intent(context, TransferForegroundService::class.java))
            }
            runCatching { TransferEngine.get().stop() }
            runCatching { DiscoveryService.get(context).stop() }
        }
    }

    // Mosend 的会话/传输/聊天内容，放进 box 的页面框架里
    LanRoot(onExit = onBack)
}
