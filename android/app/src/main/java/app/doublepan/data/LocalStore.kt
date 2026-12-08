package app.doublepan.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class LocalStore(context: Context) {
    private val db = Helper(context.applicationContext).writableDatabase

    fun visibleTodos(userId: String): List<Todo> = queryTodos(
        "$TODO_COLUMNS FROM todos WHERE user_id = ? AND deleted = 0 ORDER BY updated_at DESC",
        arrayOf(userId),
    )

    fun dirtyTodos(userId: String): List<Todo> = queryTodos(
        "$TODO_COLUMNS FROM todos WHERE user_id = ? AND dirty = 1",
        arrayOf(userId),
    )

    fun findTodo(id: String): Todo? = queryTodos(
        "$TODO_COLUMNS FROM todos WHERE id = ?",
        arrayOf(id),
    ).firstOrNull()

    fun allTodos(userId: String): List<Todo> = queryTodos(
        "$TODO_COLUMNS FROM todos WHERE user_id = ?",
        arrayOf(userId),
    )

    fun upsertTodo(userId: String, todo: Todo) {
        val values = ContentValues().apply {
            put("id", todo.id)
            put("user_id", userId)
            put("title", todo.title)
            put("note", todo.note)
            put("due_at", todo.dueAt)
            put("remind_at", todo.remindAt)
            put("completed_at", todo.completedAt)
            put("updated_at", todo.updatedAt)
            put("deleted", if (todo.deleted) 1 else 0)
            put("dirty", if (todo.dirty) 1 else 0)
            put("remote", if (todo.remote) 1 else 0)
            put("notified_remind_at", todo.notifiedRemindAt)
        }
        db.insertWithOnConflict("todos", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun markNotified(id: String, remindAt: String) {
        val values = ContentValues().apply {
            put("notified_remind_at", remindAt)
        }
        db.update("todos", values, "id = ?", arrayOf(id))
    }

    fun markTodo(id: String, dirty: Boolean, remote: Boolean) {
        val values = ContentValues().apply {
            put("dirty", if (dirty) 1 else 0)
            put("remote", if (remote) 1 else 0)
        }
        db.update("todos", values, "id = ?", arrayOf(id))
    }

    fun visibleMoments(userId: String): List<Moment> = queryMoments(
        "$MOMENT_COLUMNS FROM moments WHERE user_id = ? AND deleted = 0 ORDER BY taken_at DESC",
        arrayOf(userId),
    ).map { moment -> moment.copy(assets = assetsOf(moment.id)) }

    fun dirtyMoments(userId: String): List<Moment> = queryMoments(
        "$MOMENT_COLUMNS FROM moments WHERE user_id = ? AND dirty = 1",
        arrayOf(userId),
    ).map { moment -> moment.copy(assets = assetsOf(moment.id)) }

    fun findMoment(id: String): Moment? = queryMoments(
        "$MOMENT_COLUMNS FROM moments WHERE id = ?",
        arrayOf(id),
    ).firstOrNull()?.let { moment -> moment.copy(assets = assetsOf(moment.id)) }

    fun upsertMoment(userId: String, moment: Moment) {
        db.beginTransaction()
        try {
            val values = ContentValues().apply {
                put("id", moment.id)
                put("user_id", userId)
                put("device_id", moment.deviceId)
                put("body", moment.body)
                put("taken_at", moment.takenAt)
                put("updated_at", moment.updatedAt)
                put("deleted", if (moment.deleted) 1 else 0)
                put("dirty", if (moment.dirty) 1 else 0)
                put("remote", if (moment.remote) 1 else 0)
            }
            db.insertWithOnConflict("moments", null, values, SQLiteDatabase.CONFLICT_REPLACE)
            db.delete("assets", "moment_id = ?", arrayOf(moment.id))
            for (asset in moment.assets) {
                val assetValues = ContentValues().apply {
                    put("id", asset.id)
                    put("moment_id", moment.id)
                    put("client_asset_id", asset.clientAssetId)
                    put("mime", asset.mime)
                    put("byte_size", asset.byteSize)
                    put("local_uri", asset.localUri)
                    put("transfer_id", asset.transferId)
                }
                db.insertWithOnConflict("assets", null, assetValues, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun markMoment(id: String, dirty: Boolean, remote: Boolean) {
        val values = ContentValues().apply {
            put("dirty", if (dirty) 1 else 0)
            put("remote", if (remote) 1 else 0)
        }
        db.update("moments", values, "id = ?", arrayOf(id))
    }

    fun visibleTransfers(userId: String): List<Transfer> = queryTransfers(
        "$TRANSFER_COLUMNS FROM transfers WHERE user_id = ? ORDER BY created_at DESC",
        arrayOf(userId),
    )

    fun findTransfer(userId: String, id: String): Transfer? = queryTransfers(
        "$TRANSFER_COLUMNS FROM transfers WHERE user_id = ? AND id = ?",
        arrayOf(userId, id),
    ).firstOrNull()

    fun upsertTransfer(userId: String, transfer: Transfer) {
        db.insertWithOnConflict("transfers", null, transferValues(userId, transfer), SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun replaceTransfers(userId: String, rows: List<Transfer>) {
        db.beginTransaction()
        try {
            db.delete("transfers", "user_id = ?", arrayOf(userId))
            for (row in rows) {
                db.insertWithOnConflict(
                    "transfers",
                    null,
                    transferValues(userId, row),
                    SQLiteDatabase.CONFLICT_REPLACE,
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun deleteTransfer(userId: String, id: String) {
        db.delete("transfers", "user_id = ? AND id = ?", arrayOf(userId, id))
    }

    private fun transferValues(userId: String, transfer: Transfer): ContentValues {
        return ContentValues().apply {
            put("id", transfer.id)
            put("user_id", userId)
            put("sender_device_id", transfer.senderDeviceId)
            put("original_name", transfer.originalName)
            put("mime", transfer.mime)
            put("byte_size", transfer.byteSize)
            put("created_at", transfer.createdAt)
            put("local_path", transfer.localPath)
        }
    }

    private fun assetsOf(momentId: String): List<Asset> {
        db.rawQuery(
            "SELECT id, client_asset_id, mime, byte_size, local_uri, transfer_id FROM assets WHERE moment_id = ? ORDER BY rowid",
            arrayOf(momentId),
        ).use { cursor ->
            val rows = ArrayList<Asset>(cursor.count)
            while (cursor.moveToNext()) {
                rows.add(
                    Asset(
                        id = cursor.getString(0),
                        clientAssetId = cursor.getString(1),
                        mime = cursor.getString(2),
                        byteSize = cursor.getLong(3),
                        localUri = cursor.stringOrNull(4),
                        transferId = cursor.stringOrNull(5),
                    ),
                )
            }
            return rows
        }
    }

    private fun queryTransfers(sql: String, args: Array<String>): List<Transfer> {
        db.rawQuery(sql, args).use { cursor ->
            val rows = ArrayList<Transfer>(cursor.count)
            while (cursor.moveToNext()) {
                rows.add(
                    Transfer(
                        id = cursor.getString(0),
                        senderDeviceId = cursor.getString(1),
                        originalName = cursor.getString(2),
                        mime = cursor.getString(3),
                        byteSize = cursor.getLong(4),
                        createdAt = cursor.getString(5),
                        localPath = cursor.stringOrNull(6),
                    ),
                )
            }
            return rows
        }
    }

    private fun queryTodos(sql: String, args: Array<String>): List<Todo> {
        db.rawQuery(sql, args).use { cursor ->
            val rows = ArrayList<Todo>(cursor.count)
            while (cursor.moveToNext()) {
                rows.add(
                    Todo(
                        id = cursor.getString(0),
                        title = cursor.getString(1),
                        note = cursor.stringOrNull(2),
                        dueAt = cursor.stringOrNull(3),
                        remindAt = cursor.stringOrNull(4),
                        completedAt = cursor.stringOrNull(5),
                        updatedAt = cursor.getString(6),
                        deleted = cursor.getInt(7) != 0,
                        dirty = cursor.getInt(8) != 0,
                        remote = cursor.getInt(9) != 0,
                        notifiedRemindAt = cursor.stringOrNull(10),
                    ),
                )
            }
            return rows
        }
    }

    private fun queryMoments(sql: String, args: Array<String>): List<Moment> {
        db.rawQuery(sql, args).use { cursor ->
            val rows = ArrayList<Moment>(cursor.count)
            while (cursor.moveToNext()) {
                rows.add(
                    Moment(
                        id = cursor.getString(0),
                        deviceId = cursor.getString(1),
                        body = cursor.getString(2),
                        takenAt = cursor.getString(3),
                        updatedAt = cursor.getString(4),
                        deleted = cursor.getInt(5) != 0,
                        dirty = cursor.getInt(6) != 0,
                        remote = cursor.getInt(7) != 0,
                        assets = emptyList(),
                    ),
                )
            }
            return rows
        }
    }

    private fun Cursor.stringOrNull(index: Int): String? = if (isNull(index)) null else getString(index)

    private class Helper(context: Context) : SQLiteOpenHelper(context, "doublepan.db", null, 3) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE todos (
                    id TEXT PRIMARY KEY,
                    user_id TEXT NOT NULL,
                    title TEXT NOT NULL,
                    note TEXT,
                    due_at TEXT,
                    remind_at TEXT,
                    completed_at TEXT,
                    updated_at TEXT NOT NULL,
                    deleted INTEGER NOT NULL,
                    dirty INTEGER NOT NULL,
                    remote INTEGER NOT NULL,
                    notified_remind_at TEXT
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE TABLE moments (
                    id TEXT PRIMARY KEY,
                    user_id TEXT NOT NULL,
                    device_id TEXT NOT NULL,
                    body TEXT NOT NULL,
                    taken_at TEXT NOT NULL,
                    updated_at TEXT NOT NULL,
                    deleted INTEGER NOT NULL,
                    dirty INTEGER NOT NULL,
                    remote INTEGER NOT NULL
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE TABLE assets (
                    id TEXT PRIMARY KEY,
                    moment_id TEXT NOT NULL,
                    client_asset_id TEXT NOT NULL,
                    mime TEXT NOT NULL,
                    byte_size INTEGER NOT NULL,
                    local_uri TEXT,
                    transfer_id TEXT
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE TABLE transfers (
                    id TEXT NOT NULL,
                    user_id TEXT NOT NULL,
                    sender_device_id TEXT NOT NULL,
                    original_name TEXT NOT NULL,
                    mime TEXT NOT NULL,
                    byte_size INTEGER NOT NULL,
                    created_at TEXT NOT NULL,
                    local_path TEXT,
                    PRIMARY KEY (user_id, id)
                )
                """.trimIndent(),
            )
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion < 2) {
                db.execSQL("ALTER TABLE todos ADD COLUMN notified_remind_at TEXT")
            }
            if (oldVersion < 3) {
                db.execSQL("ALTER TABLE assets ADD COLUMN transfer_id TEXT")
                db.execSQL(
                    """
                    CREATE TABLE transfers (
                        id TEXT NOT NULL,
                        user_id TEXT NOT NULL,
                        sender_device_id TEXT NOT NULL,
                        original_name TEXT NOT NULL,
                        mime TEXT NOT NULL,
                        byte_size INTEGER NOT NULL,
                        created_at TEXT NOT NULL,
                        local_path TEXT,
                        PRIMARY KEY (user_id, id)
                    )
                    """.trimIndent(),
                )
            }
        }
    }

    companion object {
        private const val TODO_COLUMNS =
            "SELECT id, title, note, due_at, remind_at, completed_at, updated_at, deleted, dirty, remote, notified_remind_at"
        private const val MOMENT_COLUMNS =
            "SELECT id, device_id, body, taken_at, updated_at, deleted, dirty, remote"
        private const val TRANSFER_COLUMNS =
            "SELECT id, sender_device_id, original_name, mime, byte_size, created_at, local_path"
    }
}
