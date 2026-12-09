package app.doublepan.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import app.doublepan.reminder.ReminderScheduler
import app.doublepan.reminder.sameInstant
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class Repository(context: Context) {
    private val app = context.applicationContext
    private val sessionStore = SessionStore(app)
    private val local = LocalStore(app)
    private val api = ApiClient()
    private val mutex = Mutex()

    fun current(): Session = sessionStore.read()

    fun loggedIn(): Boolean = !sessionStore.read().token.isNullOrBlank()

    suspend fun todos(): List<Todo> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val userId = sessionStore.read().userId ?: return@withLock emptyList()
            local.visibleTodos(userId)
        }
    }

    suspend fun moments(): List<Moment> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val userId = sessionStore.read().userId ?: return@withLock emptyList()
            val files = transferFiles(userId)
            local.visibleMoments(userId).map { moment ->
                moment.copy(assets = moment.assets.map { asset -> linkDownloaded(asset, files) })
            }
        }
    }

    suspend fun transfers(): List<Transfer> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val userId = sessionStore.read().userId ?: return@withLock emptyList()
            local.visibleTransfers(userId)
        }
    }

    suspend fun login(baseUrl: String, username: String, password: String, register: Boolean): String? {
        val url = normalize(baseUrl)
        val name = username.trim()
        if (name.isEmpty()) {
            throw IllegalArgumentException("请填写用户名。")
        }
        if (name.length > 255) {
            throw IllegalArgumentException("用户名太长。")
        }
        if (password.length < 8) {
            throw IllegalArgumentException("密码至少 8 位。")
        }
        if (password.toByteArray(Charsets.UTF_8).size > 72) {
            throw IllegalArgumentException("密码太长。")
        }
        return withContext(Dispatchers.IO) {
            mutex.withLock {
                sessionStore.saveBaseUrl(url)
                val auth = if (register) api.register(url, name, password) else api.login(url, name, password)
                sessionStore.saveAuth(auth.userId, auth.token)
                syncLocked()
            }
        }
    }

    suspend fun logout() = withContext(Dispatchers.IO) {
        mutex.withLock {
            val session = sessionStore.read()
            val token = session.token
            if (!token.isNullOrBlank()) {
                try {
                    api.logout(session.baseUrl, token)
                } catch (_: Exception) {
                    // The token is dropped on this phone either way.
                }
            }
            val userId = session.userId
            if (userId != null) {
                ReminderScheduler(app).cancelAll(userId)
            }
            sessionStore.clearAuth()
        }
    }

    suspend fun sync(): String? = withContext(Dispatchers.IO) {
        mutex.withLock { syncLocked() }
    }

    suspend fun addTodo(title: String): String? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val userId = sessionStore.read().userId ?: throw AuthExpired()
            val trimmed = title.trim()
            if (trimmed.isEmpty()) {
                throw IllegalArgumentException("请填写待办。")
            }
            if (trimmed.length > 500) {
                throw IllegalArgumentException("待办太长。")
            }
            local.upsertTodo(
                userId,
                Todo(
                    id = UUID.randomUUID().toString(),
                    title = trimmed,
                    note = null,
                    dueAt = null,
                    remindAt = null,
                    completedAt = null,
                    updatedAt = Instant.now().toString(),
                    deleted = false,
                    dirty = true,
                    remote = false,
                ),
            )
            syncLocked()
        }
    }

    suspend fun toggleTodo(id: String): String? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val userId = sessionStore.read().userId ?: throw AuthExpired()
            val current = local.findTodo(id) ?: return@withLock null
            if (current.deleted) {
                return@withLock null
            }
            val completedAt = if (current.completedAt == null) Instant.now().toString() else null
            local.upsertTodo(
                userId,
                current.copy(
                    completedAt = completedAt,
                    updatedAt = nextStamp(current.updatedAt),
                    dirty = true,
                ),
            )
            syncLocked()
        }
    }

    suspend fun setReminder(id: String, remindAt: String?): String? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val userId = sessionStore.read().userId ?: throw AuthExpired()
            val current = local.findTodo(id) ?: return@withLock null
            if (current.deleted || current.completedAt != null) {
                return@withLock null
            }
            val normalized = if (remindAt == null) {
                null
            } else {
                val parsed = parseInstant(remindAt) ?: throw IllegalArgumentException("提醒时间无法使用。")
                parsed.toString()
            }
            local.upsertTodo(
                userId,
                current.copy(
                    remindAt = normalized,
                    updatedAt = nextStamp(current.updatedAt),
                    dirty = true,
                    notifiedRemindAt = if (sameInstant(current.remindAt, normalized)) {
                        current.notifiedRemindAt
                    } else {
                        null
                    },
                ),
            )
            syncLocked()
        }
    }

    fun preparePhotos(uris: List<Uri>): Pair<List<PickedPhoto>, String?> {
        val photos = ArrayList<PickedPhoto>()
        var warning: String? = null
        for (uri in uris.distinct().take(4)) {
            val photo = try {
                inspect(uri)
            } catch (_: Exception) {
                warning = "有照片读不出来，没有加入。"
                continue
            }
            if (photo.byteSize > MAX_PHOTO_BYTES) {
                warning = "有照片超过 16MB，没有加入。"
                continue
            }
            photos.add(photo)
        }
        return photos to warning
    }

    suspend fun addMoment(body: String, photos: List<PickedPhoto>, transferId: String? = null): String? =
        withContext(Dispatchers.IO) {
        mutex.withLock {
            val session = sessionStore.read()
            val userId = session.userId ?: throw AuthExpired()
            val text = body.trim().take(16_000)
            val now = Instant.now().toString()
            val assets = photos.take(4).map { photo ->
                Asset(
                    id = UUID.randomUUID().toString(),
                    clientAssetId = UUID.randomUUID().toString(),
                    mime = photo.mime.trim().ifBlank { "application/octet-stream" }.take(255),
                    byteSize = photo.byteSize.coerceIn(0, MAX_PHOTO_BYTES),
                    localUri = photo.uri.toString(),
                )
            }.toMutableList()
            if (!transferId.isNullOrBlank()) {
                if (!isUuid(transferId)) {
                    throw IllegalArgumentException("照片编号无法使用。")
                }
                val attached = local.findTransfer(userId, transferId)
                    ?: throw IllegalArgumentException("先上传这张照片。")
                val file = File(transferDir(userId), attached.id)
                assets.add(
                    Asset(
                        id = UUID.randomUUID().toString(),
                        clientAssetId = UUID.randomUUID().toString(),
                        mime = attached.mime,
                        byteSize = attached.byteSize,
                        localUri = if (file.isFile) Uri.fromFile(file).toString() else attached.localPath,
                        transferId = attached.id,
                    ),
                )
            }
            if (text.isEmpty() && assets.isEmpty()) {
                throw IllegalArgumentException("写一点文字，或选一张照片。")
            }
            local.upsertMoment(
                userId,
                Moment(
                    id = UUID.randomUUID().toString(),
                    deviceId = session.deviceId,
                    body = text,
                    takenAt = now,
                    updatedAt = now,
                    deleted = false,
                    dirty = true,
                    remote = false,
                    assets = assets,
                ),
            )
            syncLocked()
        }
        }

    suspend fun uploadPhoto(uri: Uri): String? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val session = sessionStore.read()
            val token = session.token ?: throw AuthExpired()
            val userId = session.userId ?: throw AuthExpired()
            val photo = try {
                inspect(uri)
            } catch (_: Exception) {
                throw IllegalArgumentException("照片读不出来。")
            }
            if (photo.byteSize > MAX_PHOTO_BYTES) {
                throw IllegalArgumentException("照片超过 16MB，没有上传。")
            }
            val dir = transferDir(userId)
            val temp = File(dir, "upload-${UUID.randomUUID()}")
            try {
                api.registerDevice(session.baseUrl, token, session.deviceId, deviceName())
                val uploaded = api.upload(
                    session.baseUrl,
                    token,
                    session.deviceId,
                    uploadName(displayName(uri), photo.mime),
                    photo.mime
                        .replace("\r", "")
                        .replace("\n", "")
                        .trim()
                        .ifBlank { "application/octet-stream" }
                        .take(255),
                    photo.byteSize,
                    {
                        app.contentResolver.openInputStream(uri) ?: throw IOException("照片读不出来。")
                    },
                    temp,
                )
                if (!isUuid(uploaded.id)) {
                    throw IllegalArgumentException("服务器返回了无法识别的内容。")
                }
                val dest = File(dir, uploaded.id)
                if (dest.exists()) {
                    dest.delete()
                }
                if (!temp.renameTo(dest)) {
                    temp.copyTo(dest, overwrite = true)
                }
                local.upsertTransfer(userId, uploaded.copy(localPath = Uri.fromFile(dest).toString()))
                null
            } catch (e: ApiException) {
                if (e.code == 401) {
                    ReminderScheduler(app).cancelAll(userId)
                    sessionStore.clearAuth()
                    throw AuthExpired()
                }
                throw e
            } finally {
                if (temp.exists()) {
                    temp.delete()
                }
            }
        }
    }

    suspend fun downloadTransfer(id: String): String? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val session = sessionStore.read()
            val token = session.token ?: throw AuthExpired()
            val userId = session.userId ?: throw AuthExpired()
            if (!isUuid(id)) {
                throw IllegalArgumentException("照片编号无法使用。")
            }
            val row = local.findTransfer(userId, id) ?: throw IllegalArgumentException("没有这张照片。")
            val dir = transferDir(userId)
            val dest = File(dir, id)
            val temp = File(dir, "download-${UUID.randomUUID()}")
            try {
                FileOutputStream(temp).use { output ->
                    api.download(session.baseUrl, token, id, output)
                }
                if (dest.exists()) {
                    dest.delete()
                }
                if (!temp.renameTo(dest)) {
                    temp.copyTo(dest, overwrite = true)
                }
                local.upsertTransfer(userId, row.copy(localPath = Uri.fromFile(dest).toString()))
                null
            } catch (e: ApiException) {
                if (e.code == 401) {
                    ReminderScheduler(app).cancelAll(userId)
                    sessionStore.clearAuth()
                    throw AuthExpired()
                }
                throw e
            } finally {
                if (temp.exists()) {
                    temp.delete()
                }
            }
        }
    }

    suspend fun deleteTransfer(id: String): String? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val session = sessionStore.read()
            val token = session.token ?: throw AuthExpired()
            val userId = session.userId ?: throw AuthExpired()
            if (!isUuid(id)) {
                throw IllegalArgumentException("照片编号无法使用。")
            }
            try {
                api.deleteTransfer(session.baseUrl, token, id)
            } catch (e: ApiException) {
                if (e.code == 401) {
                    ReminderScheduler(app).cancelAll(userId)
                    sessionStore.clearAuth()
                    throw AuthExpired()
                }
                throw e
            }
            local.deleteTransfer(userId, id)
            File(transferDir(userId), id).delete()
            null
        }
    }

    private fun inspect(uri: Uri): PickedPhoto {
        try {
            app.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
            // The picker grant may still be valid for this session.
        }
        val mime = app.contentResolver.getType(uri) ?: "application/octet-stream"
        return PickedPhoto(uri, mime, sizeOf(uri))
    }

    private fun sizeOf(uri: Uri): Long {
        app.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (index >= 0 && !cursor.isNull(index)) {
                    val size = cursor.getLong(index)
                    if (size >= 0) {
                        return size
                    }
                }
            }
        }
        app.contentResolver.openAssetFileDescriptor(uri, "r")?.use { descriptor ->
            if (descriptor.length >= 0) {
                return descriptor.length
            }
        }
        return 0
    }

    private fun syncLocked(): String? {
        val session = sessionStore.read()
        val token = session.token ?: throw AuthExpired()
        val userId = session.userId ?: throw AuthExpired()
        try {
            api.registerDevice(session.baseUrl, token, session.deviceId, deviceName())
            val problem = push(session, userId)
            pull(session, userId)
            refreshTransfers(session, userId)
            return problem
        } catch (e: ApiException) {
            if (e.code == 401) {
                ReminderScheduler(app).cancelAll(userId)
                sessionStore.clearAuth()
                throw AuthExpired()
            }
            return e.message ?: "同步失败。"
        } catch (_: IOException) {
            return "没有连上服务器，内容已留在这台手机。"
        } finally {
            val current = sessionStore.read()
            if (current.userId == userId && !current.token.isNullOrBlank()) {
                ReminderScheduler(app).reschedule(userId)
            }
        }
    }

    private fun push(session: Session, userId: String): String? {
        val token = session.token ?: throw AuthExpired()
        var problem: String? = null
        for (todo in local.dirtyTodos(userId)) {
            val failure = pushTodo(session.baseUrl, token, todo)
            if (problem == null) {
                problem = failure
            }
        }
        for (moment in local.dirtyMoments(userId)) {
            val failure = pushMoment(session.baseUrl, token, moment)
            if (problem == null) {
                problem = failure
            }
        }
        return problem
    }

    private fun pushTodo(baseUrl: String, token: String, todo: Todo): String? {
        try {
            if (todo.remote) {
                api.patchTodo(baseUrl, token, todo)
            } else {
                api.createTodo(baseUrl, token, todo)
            }
            local.markTodo(todo.id, dirty = false, remote = true)
            return null
        } catch (e: ApiException) {
            if (e.code == 401) {
                throw e
            }
            if (e.code == 409 && !todo.remote) {
                local.markTodo(todo.id, dirty = true, remote = true)
                return pushTodo(baseUrl, token, todo.copy(remote = true))
            }
            if (e.code == 409) {
                return null
            }
            return e.message ?: "待办没有同步。"
        }
    }

    private fun pushMoment(baseUrl: String, token: String, moment: Moment): String? {
        try {
            if (moment.remote) {
                api.patchMoment(baseUrl, token, moment)
            } else {
                api.createMoment(baseUrl, token, moment)
            }
            local.markMoment(moment.id, dirty = false, remote = true)
            return null
        } catch (e: ApiException) {
            if (e.code == 401) {
                throw e
            }
            if (e.code == 409 && !moment.remote) {
                local.markMoment(moment.id, dirty = true, remote = true)
                return pushMoment(baseUrl, token, moment.copy(remote = true))
            }
            if (e.code == 409) {
                return null
            }
            return e.message ?: "片刻没有同步。"
        }
    }

    private fun pull(session: Session, userId: String) {
        val token = session.token ?: throw AuthExpired()
        val page = api.sync(session.baseUrl, token, session.since)
        var latest = session.since?.let { parseInstant(it) }
        for (todo in page.todos) {
            applyTodo(userId, todo)
            latest = later(latest, todo.updatedAt)
        }
        for (moment in page.moments) {
            applyMoment(userId, moment)
            latest = later(latest, moment.updatedAt)
        }
        if (latest != null) {
            sessionStore.saveSince(latest.toString())
        }
    }

    private fun applyTodo(userId: String, incoming: Todo) {
        val localTodo = local.findTodo(incoming.id)
        if (!incoming.deleted && localTodo != null && localTodo.dirty && isAfter(localTodo.updatedAt, incoming.updatedAt)) {
            return
        }
        val notified = if (localTodo != null && sameInstant(localTodo.notifiedRemindAt, incoming.remindAt)) {
            incoming.remindAt
        } else {
            null
        }
        local.upsertTodo(userId, incoming.copy(dirty = false, remote = true, notifiedRemindAt = notified))
    }

    private fun applyMoment(userId: String, incoming: Moment) {
        val localMoment = local.findMoment(incoming.id)
        if (!incoming.deleted && localMoment != null && localMoment.dirty && isAfter(localMoment.updatedAt, incoming.updatedAt)) {
            return
        }
        val uris = localMoment?.assets?.associate { asset -> asset.id to asset.localUri }.orEmpty()
        val assets = incoming.assets.map { asset -> asset.copy(localUri = uris[asset.id]) }
        local.upsertMoment(userId, incoming.copy(assets = assets, dirty = false, remote = true))
    }

    private fun isAfter(left: String, right: String): Boolean {
        val leftInstant = parseInstant(left) ?: return false
        val rightInstant = parseInstant(right) ?: return true
        return leftInstant.isAfter(rightInstant)
    }

    private fun later(current: Instant?, stamp: String): Instant? {
        val parsed = parseInstant(stamp) ?: return current
        return if (current == null || parsed.isAfter(current)) parsed else current
    }

    private fun parseInstant(value: String): Instant? = runCatching { Instant.parse(value) }.getOrNull()

    private fun nextStamp(previous: String): String {
        val now = Instant.now()
        val prev = parseInstant(previous) ?: return now.toString()
        return if (now.isAfter(prev)) now.toString() else prev.plusMillis(1).toString()
    }

    private fun refreshTransfers(session: Session, userId: String) {
        val token = session.token ?: throw AuthExpired()
        val remote = api.listTransfers(session.baseUrl, token)
        val dir = transferDir(userId)
        val keep = HashSet<String>()
        val rows = ArrayList<Transfer>(remote.size)
        for (row in remote) {
            if (!isUuid(row.id)) {
                continue
            }
            keep.add(row.id)
            val file = File(dir, row.id)
            rows.add(row.copy(localPath = if (file.isFile) Uri.fromFile(file).toString() else null))
        }
        dir.listFiles()?.forEach { file ->
            if (file.isFile && file.name !in keep) {
                file.delete()
            }
        }
        local.replaceTransfers(userId, rows)
    }

    private fun linkDownloaded(asset: Asset, files: Map<String, File>): Asset {
        if (!asset.localUri.isNullOrBlank() || asset.transferId == null) {
            return asset
        }
        val file = files[asset.transferId] ?: return asset
        return asset.copy(localUri = Uri.fromFile(file).toString())
    }

    private fun transferFiles(userId: String): Map<String, File> {
        if (!isUuid(userId)) {
            return emptyMap()
        }
        val files = File(app.filesDir, "transfers/$userId").listFiles() ?: return emptyMap()
        val map = HashMap<String, File>()
        for (file in files) {
            if (file.isFile && isUuid(file.name)) {
                map[file.name] = file
            }
        }
        return map
    }

    private fun transferDir(userId: String): File {
        if (!isUuid(userId)) {
            throw IllegalArgumentException("账号无法使用。")
        }
        return File(app.filesDir, "transfers/$userId").apply { mkdirs() }
    }

    private fun displayName(uri: Uri): String {
        var name: String? = null
        app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0 && !cursor.isNull(index)) {
                    name = cursor.getString(index)
                }
            }
        }
        return name ?: "photo"
    }

    private fun uploadName(raw: String, mime: String): String {
        val base = raw.substringAfterLast('/').substringAfterLast('\\').trim()
        val safe = buildString {
            for (ch in base) {
                if (length >= 200) {
                    break
                }
                if (ch.code in 32..126 && ch != '"' && ch != ';' && ch != '\\') {
                    append(ch)
                }
            }
        }
        if (safe.any { it != '.' }) {
            return safe
        }
        val ext = when {
            mime.contains("png") -> "png"
            mime.contains("webp") -> "webp"
            mime.contains("gif") -> "gif"
            mime.contains("heic") || mime.contains("heif") -> "heic"
            else -> "jpg"
        }
        return "photo.$ext"
    }

    private fun isUuid(value: String): Boolean = UUID_RE.matches(value)

    private fun deviceName(): String {
        val parts = listOf(Build.MANUFACTURER, Build.MODEL)
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.equals("unknown", ignoreCase = true) }
            .distinct()
        return parts.joinToString(" ").ifBlank { "Android" }.take(255)
    }

    private fun normalize(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            throw IllegalArgumentException("地址要以 http:// 或 https:// 开头。")
        }
        if (trimmed.any { it.isWhitespace() }) {
            throw IllegalArgumentException("地址里不能有空格。")
        }
        return trimmed
    }

    companion object {
        const val MAX_PHOTO_BYTES = 16L * 1024 * 1024
        private val UUID_RE = Regex(
            "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$",
        )
    }
}
