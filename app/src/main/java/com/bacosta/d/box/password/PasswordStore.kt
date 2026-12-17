package com.bacosta.d.box.password

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONObject
import java.io.Closeable
import java.security.SecureRandom
import java.util.Collections
import javax.crypto.SecretKey

/**
 * 一条密码记录。字段形状与 GTDaven/MyPassword 的 Password 模型一致
 * （标题 / 用户名 / 密码 / 备注 / 创建时间 / 置顶），导出时也沿用它的
 * `.mp` 单行 JSON 字段名，方便两边互相导入。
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

    /**
     * 按 MyPassword 的 `.mp` 格式导出：每行一条 JSON，字段为
     * id / createDate / title / userName / password / note / isTop。
     * 注意这份文件是明文，界面层会在导出前再提醒一次。
     */
    fun export(key: SecretKey): PasswordExport {
        val entries = list(key)
        val text = entries.joinToString("\n") { entry ->
            JSONObject().apply {
                put("id", entry.id)
                put("createDate", entry.createDate)
                put("title", entry.title)
                put("userName", entry.userName)
                put("password", entry.password)
                put("note", entry.note)
                put("isTop", entry.isTop)
            }.toString()
        }
        return PasswordExport(entries.size, text)
    }

    /**
     * 导入 `.mp` 文件内容（每行一条 JSON）。标题、用户名、密码都相同的记录
     * 视为重复并跳过，避免同一份备份导入两次；无法解析的行计入 invalid。
     */
    fun importText(key: SecretKey, text: String): PasswordImportResult {
        val existing = list(key)
            .map { Triple(it.title.trim(), it.userName.trim(), it.password) }
            .toMutableSet()
        var imported = 0
        var duplicates = 0
        var invalid = 0
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            for (raw in text.lines()) {
                val line = raw.trim()
                if (line.isEmpty()) continue
                val json = runCatching { JSONObject(line) }.getOrNull()
                if (json == null) {
                    invalid++
                    continue
                }
                val title = stringOf(json, "title").ifBlank { "未命名" }
                val userName = stringOf(json, "userName")
                val password = stringOf(json, "password")
                val note = stringOf(json, "note")
                val identity = Triple(title.trim(), userName.trim(), password)
                if (!existing.add(identity)) {
                    duplicates++
                    continue
                }
                val createDate = json.optLong("createDate", 0L).takeIf { it > 0L }
                    ?: System.currentTimeMillis()
                val entry = PasswordEntry(
                    createDate = createDate,
                    title = title,
                    userName = userName,
                    password = password,
                    note = note,
                    isTop = json.optBoolean("isTop", false),
                )
                db.insertOrThrow("password", null, valuesOf(key, entry))
                imported++
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return PasswordImportResult(imported, duplicates, invalid)
    }

    /** 清空全部记录并删除数据库文件，用于忘记图案后的重置。 */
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

    private fun stringOf(json: JSONObject, name: String): String =
        if (!json.has(name) || json.isNull(name)) "" else json.optString(name, "")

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
