package com.bacosta.d.box.password

import android.content.Context
import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * 密码库的密钥与加密。
 *
 * MyPassword 原版把条目明文存进 SQLite，解锁图案也只存坐标。这里保留
 * 「画图案解锁」的交互，但解锁图案不再单独存哈希：它经 PBKDF2 派生出
 * 256 位密钥，数据库里的每个字段都用这把密钥做 AES-GCM 加密，图案对不对
 * 由「能否解开验证串」来判断。图案本身只存在于内存和用户的手指里，
 * 忘记图案就无法解密，只能清空重来。
 */
object PasswordCrypto {
    private const val PREFS = "box_password_auth"
    private const val KEY_SALT = "salt"
    private const val KEY_VERIFIER = "verifier"
    private const val ITERATIONS = 120_000
    private const val VERIFY_TOKEN = "box.password.v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val VERSION_PREFIX = "v1:"
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128

    private val random = SecureRandom()

    /** 把 3x3 图案的格子序列编码成密钥派生用的字符串。 */
    fun patternCode(cells: List<Int>): String = cells.joinToString("-")

    fun isConfigured(context: Context): Boolean {
        val sp = prefs(context)
        return sp.contains(KEY_SALT) && sp.contains(KEY_VERIFIER)
    }

    fun deriveKey(pattern: String, salt: ByteArray): SecretKey {
        val spec = PBEKeySpec(pattern.toCharArray(), salt, ITERATIONS, 256)
        try {
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(spec)
                .encoded
            return SecretKeySpec(bytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    /** 首次设置图案：保存盐和验证串，返回派生出的密钥。 */
    fun createAuth(context: Context, cells: List<Int>): SecretKey {
        val salt = ByteArray(16).also(random::nextBytes)
        val key = deriveKey(patternCode(cells), salt)
        val verifier = encrypt(key, VERIFY_TOKEN)
        prefs(context).edit()
            .putString(KEY_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString(KEY_VERIFIER, verifier)
            .apply()
        return key
    }

    /** 验证图案并返回密钥；图案错误或无配置时返回 null。 */
    fun unlock(context: Context, cells: List<Int>): SecretKey? {
        val sp = prefs(context)
        val salt64 = sp.getString(KEY_SALT, null) ?: return null
        val verifier = sp.getString(KEY_VERIFIER, null) ?: return null
        val salt = runCatching { Base64.decode(salt64, Base64.NO_WRAP) }.getOrNull() ?: return null
        val key = deriveKey(patternCode(cells), salt)
        val token = runCatching { decrypt(key, verifier) }.getOrNull() ?: return null
        return if (MessageDigest.isEqual(token.toByteArray(), VERIFY_TOKEN.toByteArray())) key else null
    }

    fun resetAuth(context: Context) {
        prefs(context).edit().clear().apply()
    }

    fun encrypt(key: SecretKey, plain: String): String {
        if (plain.isEmpty()) return ""
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        val body = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val packed = ByteArray(iv.size + body.size)
        System.arraycopy(iv, 0, packed, 0, iv.size)
        System.arraycopy(body, 0, packed, iv.size, body.size)
        return VERSION_PREFIX + Base64.encodeToString(packed, Base64.NO_WRAP)
    }

    fun decrypt(key: SecretKey, stored: String): String {
        if (stored.isEmpty()) return ""
        require(stored.startsWith(VERSION_PREFIX)) { "不支持的加密数据格式" }
        val packed = Base64.decode(stored.removePrefix(VERSION_PREFIX), Base64.NO_WRAP)
        require(packed.size > IV_BYTES) { "加密数据不完整" }
        val iv = packed.copyOfRange(0, IV_BYTES)
        val body = packed.copyOfRange(IV_BYTES, packed.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        return cipher.doFinal(body).toString(Charsets.UTF_8)
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
