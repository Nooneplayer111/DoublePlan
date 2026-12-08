package app.doublepan.data

import android.net.Uri

data class Todo(
    val id: String,
    val title: String,
    val note: String?,
    val dueAt: String?,
    val remindAt: String?,
    val completedAt: String?,
    val updatedAt: String,
    val deleted: Boolean,
    val dirty: Boolean,
    val remote: Boolean,
    val notifiedRemindAt: String? = null,
)

data class Asset(
    val id: String,
    val clientAssetId: String,
    val mime: String,
    val byteSize: Long,
    val localUri: String?,
    val transferId: String? = null,
)

data class Transfer(
    val id: String,
    val senderDeviceId: String,
    val originalName: String,
    val mime: String,
    val byteSize: Long,
    val createdAt: String,
    val localPath: String? = null,
)

data class Moment(
    val id: String,
    val deviceId: String,
    val body: String,
    val takenAt: String,
    val updatedAt: String,
    val deleted: Boolean,
    val dirty: Boolean,
    val remote: Boolean,
    val assets: List<Asset>,
)

data class Session(
    val baseUrl: String,
    val token: String?,
    val userId: String?,
    val deviceId: String,
    val since: String?,
)

data class PickedPhoto(
    val uri: Uri,
    val mime: String,
    val byteSize: Long,
)

class AuthExpired : Exception()

class ApiException(val code: Int, message: String) : Exception(message)
