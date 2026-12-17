package com.bacosta.d.box.password

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.Closeable
import java.security.SecureRandom
import java.util.Collections
import javax.crypto.SecretKey

/**
 * 一条密码记录：标题 / 用户名 / 密码 / 备注 / 创建时间 / 置顶
 * （字段模型参考 GTDaven/MyPassword 的 Password）。
 */
data class PasswordEntry(
    val id: Long = 0,
    val createDate: Long = System.currentTimeMillis(),
    val title: String = "",
    val userName: String = "",
    val password: String = "",
    val note: String = "",
    val isTop: Boolean = false,
)

data class PasswordImportResult(
    val imported: Int,
    val duplicates: Int,
    val invalid: Int,
)

data class PasswordExport(val count: Int, val text: String)

/**
 * 密码库的 SQLite 存储。和原版不同，标题、用户名、密码、备注四个字段
 * 落盘前都用 [PasswordCrypto] 用当前密钥加密，数据库里看不到明文。
 */
class PasswordStore(context: Context) : Closeable {
    private val appContext = context.applicationContext
    private val helper = Db(appContext)

    private class Db(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "create table password(" +
                    "id integer primary key autoincrement, " +
                    "create_date integer, " +
                    "title text, " +
                    "user_name text, " +
                    "password text, " +
                    "is_top integer default 0, " +
                    "note text)",
            )
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }

    fun list(key: SecretKey): List<PasswordEntry> {
        val result = ArrayList<PasswordEntry>()
        helper.readableDatabase.query("password", null, null, null, null, null, null).use { cursor ->
            while (cursor.moveToNext()) result.add(readEntry(cursor, key))
        }
        return result
    }

    fun insert(key: SecretKey, entry: PasswordEntry): Long =
        helper.writableDatabase.insertOrThrow("password", null, valuesOf(key, entry))

    fun update(key: SecretKey, entry: PasswordEntry) {
        helper.writableDatabase.update(
            "password",
            valuesOf(key, entry),
            "id = ?",
            arrayOf(entry.id.toString()),
        )
    }

    fun setTop(key: SecretKey, id: Long, top: Boolean) {
        val values = ContentValues().apply { put("is_top", if (top) 1 else 0) }
        helper.writableDatabase.update("password", values, "id = ?", arrayOf(id.toString()))
    }

    fun delete(id: Long) {
        helper.writableDatabase.delete("password", "id = ?", arrayOf(id.toString()))
    }

    /** 导出为 CSV（标题 / 用户名 / 密码 / 备注 / 置顶 / 创建时间）。 */
    fun exportCsv(key: SecretKey): PasswordExport {
        val entries = list(key)
        return PasswordExport(entries.size, PasswordCsv.encode(entries))
    }

    /**
     * 导入 CSV。标题、用户名、密码都相同的记录视为重复并跳过，避免同一份
     * 备份导入两次；无法识别的行计入 invalid。
     */
    fun importCsv(key: SecretKey, text: String): PasswordImportResult {
        val parsed = PasswordCsv.parse(text)
        val existing = list(key)
            .map { Triple(it.title.trim(), it.userName.trim(), it.password) }
            .toMutableSet()
        var imported = 0
        var duplicates = 0
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            for (entry in parsed.entries) {
                val identity = Triple(entry.title.trim(), entry.userName.trim(), entry.password)
                if (!existing.add(identity)) {
                    duplicates++
                    continue
                }
                db.insertOrThrow("password", null, valuesOf(key, entry))
                imported++
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return PasswordImportResult(imported, duplicates, parsed.invalid)
    }

    /** 清空全部记录并删除数据库文件，用于重置密码库。 */
    fun wipe() {
        helper.close()
        appContext.deleteDatabase(DB_NAME)
    }

    override fun close() {
        helper.close()
    }

    private fun valuesOf(key: SecretKey, entry: PasswordEntry): ContentValues =
        ContentValues().apply {
            put("create_date", entry.createDate)
            put("title", PasswordCrypto.encrypt(key, entry.title))
            put("user_name", PasswordCrypto.encrypt(key, entry.userName))
            put("password", PasswordCrypto.encrypt(key, entry.password))
            put("note", PasswordCrypto.encrypt(key, entry.note))
            put("is_top", if (entry.isTop) 1 else 0)
        }

    private fun readEntry(cursor: Cursor, key: SecretKey): PasswordEntry =
        PasswordEntry(
            id = cursor.getLong(cursor.getColumnIndexOrThrow("id")),
            createDate = cursor.getLong(cursor.getColumnIndexOrThrow("create_date")),
            title = PasswordCrypto.decrypt(key, cursor.getString(cursor.getColumnIndexOrThrow("title")).orEmpty()),
            userName = PasswordCrypto.decrypt(key, cursor.getString(cursor.getColumnIndexOrThrow("user_name")).orEmpty()),
            password = PasswordCrypto.decrypt(key, cursor.getString(cursor.getColumnIndexOrThrow("password")).orEmpty()),
            note = PasswordCrypto.decrypt(key, cursor.getString(cursor.getColumnIndexOrThrow("note")).orEmpty()),
            isTop = cursor.getInt(cursor.getColumnIndexOrThrow("is_top")) == 1,
        )

    companion object {
        private const val DB_NAME = "box_passwords.db"
    }
}

/** 密码生成器：大小写字母、数字、符号各至少一位，再打乱顺序。 */
object PasswordGenerator {
    private const val UPPER = "ABCDEFGHJKLMNPQRSTUVWXYZ"
    private const val LOWER = "abcdefghijkmnopqrstuvwxyz"
    private const val DIGITS = "23456789"
    private const val SYMBOLS = "!@#$%^&*-_=+"
    private val random = SecureRandom()

    fun generate(length: Int = 20): String {
        val size = length.coerceAtLeast(4)
        val pools = listOf(UPPER, LOWER, DIGITS, SYMBOLS)
        val chars = ArrayList<Char>(size)
        pools.forEach { pool -> chars.add(pool[random.nextInt(pool.length)]) }
        val all = pools.joinToString("")
        while (chars.size < size) chars.add(all[random.nextInt(all.length)])
        Collections.shuffle(chars, random)
        return chars.joinToString("")
    }
}
