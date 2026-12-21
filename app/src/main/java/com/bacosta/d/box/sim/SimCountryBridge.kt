package com.bacosta.d.box.sim

import android.Manifest
import android.app.Activity
import android.os.Build
import android.os.IBinder
import org.json.JSONObject
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Runs the CarrierConfig instrumentation from box's root app_process bridge.
 *
 * The instrumentation runs as the app UID. The root bridge watches its status stream and
 * delegates shell phone-state permissions to that UID through IActivityManager, so the app
 * keeps its package identity while writing the transient CarrierConfig override.
 */
object SimCountryBridge {
    private const val APP_ID = "com.bacosta.d.box"
    private const val INSTRUMENTATION = "$APP_ID/$APP_ID.sim.CarrierConfigInstrumentation"
    private const val AM_PATH = "/system/bin/am"
    private const val STATUS_PREFIX = "INSTRUMENTATION_STATUS: sro_permission_request="
    private const val RESULT_PREFIX = "INSTRUMENTATION_RESULT: "
    private const val CODE_PREFIX = "INSTRUMENTATION_CODE: "
    private const val TIMEOUT_SECONDS = 25L
    private const val MAX_OUTPUT_CHARS = 16_384

    fun run(req: JSONObject): JSONObject {
        return try {
            val action = req.optString("action")
            if (action != "apply" && action != "restore") {
                throw IllegalArgumentException("Unknown action: $action")
            }
            val subId = req.optInt("sub_id", -1)
            if (subId < 0) {
                throw IllegalArgumentException("Invalid subId: $subId")
            }
            ensureLegacyDelegationAvailable()

            val token = UUID.randomUUID().toString()
            val arguments = linkedMapOf(
                "sro_permission_token" to token,
                "action" to action,
                "sub_id" to subId.toString(),
                "country_iso" to req.optString("country_iso"),
                "expected_operator_numeric" to req.optString("expected_operator_numeric"),
            )
            val message = runInstrumentation(arguments, token)
            JSONObject().put("ok", true).put("message", message)
        } catch (error: Throwable) {
            JSONObject()
                .put("ok", false)
                .put("error", error.message ?: error.toString())
        }
    }

    private fun runInstrumentation(arguments: Map<String, String>, token: String): String {
        var process: Process? = null
        try {
            val running = ProcessBuilder(buildCommand(arguments))
                .redirectErrorStream(true)
                .start()
            process = running

            val output = StringBuilder()
            val handshakeFailure = AtomicReference<Throwable>()
            val accepted = AtomicBoolean(false)
            val reader = Thread({
                running.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        synchronized(output) {
                            if (output.length < MAX_OUTPUT_CHARS) output.appendLine(line)
                        }
                        if (line.startsWith(STATUS_PREFIX) && accepted.compareAndSet(false, true)) {
                            try {
                                val body = line.substring(STATUS_PREFIX.length)
                                val separator = body.lastIndexOf(':')
                                if (separator <= 0) throw SecurityException("Invalid permission request")
                                val receivedToken = body.substring(0, separator)
                                if (receivedToken != token) {
                                    throw SecurityException("Permission handshake token mismatch")
                                }
                                val uid = body.substring(separator + 1).toInt()
                                delegatePermissions(uid)
                            } catch (error: Throwable) {
                                handshakeFailure.set(error)
                            }
                        }
                    }
                }
            }, "box-sim-country-output").apply {
                isDaemon = true
                start()
            }

            val finished = running.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            if (!finished) {
                running.destroyForcibly()
                reader.join(1_000)
                handshakeFailure.get()?.let {
                    throw IllegalStateException("delegate permissions: ${it.message}", it)
                }
                throw IllegalStateException(
                    "CarrierConfig instrumentation timed out after $TIMEOUT_SECONDS seconds",
                )
            }
            reader.join(1_000)
            handshakeFailure.get()?.let {
                throw IllegalStateException("delegate permissions: ${it.message}", it)
            }
            val text = synchronized(output) { output.toString() }
            return parseInstrumentationOutput(text, running.exitValue())
        } finally {
            process?.destroy()
        }
    }

    private fun buildCommand(arguments: Map<String, String>): List<String> {
        val command = mutableListOf(
            AM_PATH,
            "instrument",
            "-w",
            "-r",
            "--no-restart",
            "--no-hidden-api-checks",
            "--user",
            "current",
        )
        arguments.forEach { (key, value) ->
            command += listOf("-e", key, value)
        }
        command += INSTRUMENTATION
        return command
    }

    private fun ensureLegacyDelegationAvailable() {
        if (Build.VERSION.SDK_INT >= 35) return
        val existing = readDelegatedPermissions()
        if (existing == null || existing.isNotEmpty()) {
            throw IllegalStateException(
                "Another shell permission delegation is active; instrumentation was not started because this Android version may revoke it",
            )
        }
    }

    private fun readDelegatedPermissions(): List<String>? {
        val activity = service("activity", "android.app.IActivityManager")
        val getter = Class.forName("android.app.IActivityManager")
            .getMethod("getDelegatedShellPermissions")
        @Suppress("UNCHECKED_CAST")
        return invoke(getter, activity) as? List<String>
    }

    private fun delegatePermissions(uid: Int) {
        val appId = uid % 100000
        if (uid < 0 || appId < 10000 || appId > 19999) {
            throw SecurityException("Invalid instrumentation application UID: $uid")
        }
        val packageManager = service("package", "android.content.pm.IPackageManager")
        val packages = Class.forName("android.content.pm.IPackageManager")
            .getMethod("getPackagesForUid", Int::class.javaPrimitiveType)
            .let { invoke(it, packageManager, uid) } as? Array<*>
        if (packages?.filterIsInstance<String>()?.contains(APP_ID) != true) {
            throw SecurityException("Permission request UID does not belong to this app")
        }

        val activity = service("activity", "android.app.IActivityManager")
        val delegate = Class.forName("android.app.IActivityManager").getMethod(
            "startDelegateShellPermissionIdentity",
            Int::class.javaPrimitiveType,
            arrayOf<String>()::class.java,
        )
        invoke(
            delegate,
            activity,
            uid,
            arrayOf(Manifest.permission.MODIFY_PHONE_STATE, Manifest.permission.READ_PHONE_STATE),
        )
    }

    private fun service(name: String, interfaceName: String): Any {
        val binder = Class.forName("android.os.ServiceManager")
            .getMethod("getService", String::class.java)
            .invoke(null, name) as? IBinder
            ?: throw IllegalStateException("$name service is unavailable")
        return Class.forName("$interfaceName\$Stub")
            .getMethod("asInterface", IBinder::class.java)
            .invoke(null, binder)
            ?: throw IllegalStateException("$name service is unavailable")
    }

    private fun invoke(method: Method, target: Any, vararg arguments: Any?): Any? {
        try {
            return method.invoke(target, *arguments)
        } catch (error: InvocationTargetException) {
            val cause = error.cause ?: throw RuntimeException(error)
            if (cause is Exception) throw cause
            if (cause is Error) throw cause
            throw RuntimeException(cause)
        }
    }

    private fun parseInstrumentationOutput(output: String, exitCode: Int): String {
        val encodedError = resultValue(output, CarrierConfigInstrumentation.RESULT_ERROR_BASE64)
        if (encodedError != null) {
            throw IllegalStateException(decode(encodedError))
        }
        val encodedMessage = resultValue(output, CarrierConfigInstrumentation.RESULT_MESSAGE_BASE64)
        val resultCode = instrumentationCode(output)
        if (exitCode != 0 || resultCode != Activity.RESULT_OK || encodedMessage == null) {
            throw IllegalStateException(
                "CarrierConfig instrumentation failed: exit=$exitCode, code=$resultCode, output=${compact(output)}",
            )
        }
        return decode(encodedMessage)
    }

    private fun resultValue(output: String, key: String): String? {
        val prefix = RESULT_PREFIX + key + "="
        return output.lineSequence()
            .firstOrNull { it.startsWith(prefix) }
            ?.substring(prefix.length)
            ?.trim()
    }

    private fun instrumentationCode(output: String): Int? {
        return output.lineSequence()
            .firstOrNull { it.startsWith(CODE_PREFIX) }
            ?.substring(CODE_PREFIX.length)
            ?.trim()
            ?.toIntOrNull()
    }

    private fun decode(encoded: String): String {
        return try {
            String(Base64.getDecoder().decode(encoded), StandardCharsets.UTF_8)
        } catch (error: IllegalArgumentException) {
            throw IllegalStateException("CarrierConfig instrumentation returned invalid data", error)
        }
    }

    private fun compact(output: String): String {
        val normalized = output.replace(Regex("\\s+"), " ").trim()
        return if (normalized.length <= 500) normalized else normalized.take(500)
    }
}
