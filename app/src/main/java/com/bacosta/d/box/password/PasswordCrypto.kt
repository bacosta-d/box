package com.bacosta.d.box.password

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 密码库的密钥与加密。
 *
 * 密钥由 Android Keystore 生成并在系统里保管、不可导出；访问密码库前先走
 * 系统锁屏验证（指纹 / 面容 / PIN / 图案 / 密码），验证通过后才把内存中的
 * 密钥交给页面解密。数据库里的每个字段用这把密钥做 AES-256-GCM 加密。
 */
object PasswordCrypto {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "box_password_master"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val VERSION_PREFIX = "v1:"
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128

    private const val LEGACY_PREFS = "box_password_auth"
    private const val DATABASE_NAME = "box_passwords.db"

    private val random = SecureRandom()

    /**
     * 取出（或首次创建）Android Keystore 里的主密钥。
     *
     * 早期版本用图案派生密钥，旧库无法用新密钥解开，检测到旧版配置时
     * 清掉旧配置和旧数据库，避免打开时解密失败。
     */
    fun ensureKey(context: Context): SecretKey {
        migrateLegacyPatternVault(context)
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    fun deleteKey() {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (keyStore.containsAlias(KEY_ALIAS)) keyStore.deleteEntry(KEY_ALIAS)
    }

    private fun migrateLegacyPatternVault(context: Context) {
        val legacy = context.applicationContext
            .getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE)
        if (legacy.all.isNotEmpty()) {
            legacy.edit().clear().apply()
            context.applicationContext.deleteDatabase(DATABASE_NAME)
        }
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
}
