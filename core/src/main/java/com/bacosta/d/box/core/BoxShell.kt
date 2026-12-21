package com.bacosta.d.box.core

import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 全 App 唯一的 root 命令执行入口。
 *
 * 之前 `SystemApi.Root`、`FlashPage` 各写一份 `ProcessBuilder("su", "-c", …)`，
 * su 路径探测、超时口径、单引号转义三处都不一样。现在统一走这里：
 *
 * - [exec] 收完整输出并按时限杀进程（默认 30s）；
 * - [start] 交给需要自己写 stdin / 轮询进度的调用方（刷分区、dd 流式）；
 * - [quote] 单引号包裹，替代 `Format.shellQuote` 和 `CrashLogs.shQuote` 那几份拷贝。
 */
object BoxShell {

    data class Result(
        /** 进程的合并输出（stdout + stderr），未 trim。 */
        val output: String,
        val exitCode: Int,
        val timedOut: Boolean = false,
        /** 启动失败 / 超时之类的人类可读原因。 */
        val error: String? = null,
    ) {
        val ok: Boolean get() = !timedOut && error == null && exitCode == 0
    }

    /** 实际存在的 su：优先走绝对路径，找不到就退回 PATH 里的 `su`。 */
    val su: String by lazy {
        listOf("/system/bin/su", "/system/xbin/su").firstOrNull { File(it).exists() } ?: "su"
    }

    /** 启动一个 root 命令并立刻返回进程，调用方负责读流、写 stdin 和销毁。 */
    fun start(cmd: String): Process? = runCatching {
        ProcessBuilder(su, "-c", cmd).redirectErrorStream(true).start()
    }.getOrNull()

    /** 启动一个非 root 命令。 */
    fun startDirect(vararg argv: String): Process? = runCatching {
        ProcessBuilder(*argv).redirectErrorStream(true).start()
    }.getOrNull()

    /**
     * 执行命令并收集输出。
     *
     * 输出在独立线程里读：直接 `readText()` 再 `waitFor` 会被子进程（比如 dd
     * 一直握着 stdout）卡到超时形同虚设。超时后销毁进程，已读到的部分照样返回。
     */
    fun exec(cmd: String, timeoutMs: Long = 30_000): Result {
        val process = start(cmd) ?: return Result("", -1, error = "无法启动 $su")
        val builder = StringBuilder()
        val reader = Thread {
            runCatching {
                process.inputStream.bufferedReader().use { it.forEachLine { line -> builder.appendLine(line) } }
            }
        }.apply { isDaemon = true; start() }

        val finished = runCatching { process.waitFor(timeoutMs, TimeUnit.MILLISECONDS) }.getOrDefault(false)
        if (!finished) {
            runCatching { process.destroyForcibly() }
            reader.join(1_000)
            return Result(
                output = builder.toString(),
                exitCode = -1,
                timedOut = true,
                error = "命令超时（root 授权弹窗还没点？）",
            )
        }
        reader.join(1_000)
        val code = runCatching { process.exitValue() }.getOrDefault(-1)
        return Result(builder.toString(), code)
    }

    data class RootCheck(val isRoot: Boolean, val error: String? = null)

    /** 一次 root 探测：`id -u` 输出 0 表示拿到了 root。 */
    fun checkRoot(timeoutMs: Long = 60_000): RootCheck {
        val result = exec("id -u", timeoutMs)
        val output = result.output.lineSequence().map { it.trim() }.lastOrNull { it.isNotEmpty() }
        return RootCheck(
            isRoot = output == "0",
            error = result.error ?: if (output == null) "root 没有返回结果" else null,
        )
    }

    fun isRoot(timeoutMs: Long = 60_000): Boolean = checkRoot(timeoutMs).isRoot

    /** shell 单引号包裹，避免空格和引号被拆开。 */
    fun quote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
}
