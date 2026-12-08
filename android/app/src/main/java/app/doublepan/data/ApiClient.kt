package app.doublepan.data

import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Talks to the phase-1 API. Request bodies and bearer tokens are not logged.
 * Asset payloads are metadata only: id, clientAssetId, mime, byteSize.
 */
class ApiClient {
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    fun register(baseUrl: String, username: String, password: String): Auth =
        auth("$baseUrl/api/auth/register", username, password)

    fun login(baseUrl: String, username: String, password: String): Auth =
        auth("$baseUrl/api/auth/login", username, password)

    fun logout(baseUrl: String, token: String) {
        val request = Request.Builder()
            .url("$baseUrl/api/auth/logout")
            .header("Authorization", "Bearer $token")
            .post("{}".toRequestBody(JSON))
            .build()
        call(request)
    }

    fun registerDevice(baseUrl: String, token: String, id: String, displayName: String) {
        val json = JSONObject()
        json.put("id", id)
        json.put("displayName", displayName)
        json.put("platform", "android")
        post("$baseUrl/api/devices", token, json)
    }

    fun createTodo(baseUrl: String, token: String, todo: Todo) {
        post("$baseUrl/api/todos", token, todoJson(todo, partial = false))
    }

    fun patchTodo(baseUrl: String, token: String, todo: Todo) {
        patch("$baseUrl/api/todos/${todo.id}", token, todoJson(todo, partial = true))
    }

    fun createMoment(baseUrl: String, token: String, moment: Moment) {
        post("$baseUrl/api/moments", token, momentJson(moment, includeId = true))
    }

    fun patchMoment(baseUrl: String, token: String, moment: Moment) {
        patch("$baseUrl/api/moments/${moment.id}", token, momentJson(moment, includeId = false))
    }

    fun sync(baseUrl: String, token: String, since: String?): SyncPage {
        val url = if (since.isNullOrBlank()) {
            "$baseUrl/api/sync"
        } else {
            "$baseUrl/api/sync?since=" + URLEncoder.encode(since, Charsets.UTF_8.name())
        }
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        val body = call(request) ?: JSONObject()
        return SyncPage(parseTodos(body.optJSONArray("todos")), parseMoments(body.optJSONArray("moments")))
    }

    private fun auth(url: String, username: String, password: String): Auth {
        val json = JSONObject()
        json.put("username", username)
        json.put("password", password)
        val body = post(url, token = null, json) ?: throw ApiException(500, "没有收到登录结果。")
        return Auth(body.getString("userId"), body.getString("token"))
    }

    private fun post(url: String, token: String?, json: JSONObject): JSONObject? {
        val builder = Request.Builder().url(url).post(json.toString().toRequestBody(JSON))
        if (token != null) {
            builder.header("Authorization", "Bearer $token")
        }
        return call(builder.build())
    }

    private fun patch(url: String, token: String, json: JSONObject): JSONObject? {
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .patch(json.toString().toRequestBody(JSON))
            .build()
        return call(request)
    }

    private fun call(request: Request): JSONObject? {
        try {
            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (response.code == 204) {
                    return null
                }
                if (!response.isSuccessful) {
                    throw ApiException(response.code, errorMessage(response.code, text))
                }
                if (text.isBlank()) {
                    return JSONObject()
                }
                return JSONObject(text)
            }
        } catch (e: ApiException) {
            throw e
        } catch (_: JSONException) {
            throw ApiException(500, "服务器返回了无法识别的内容。")
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("服务器地址无法使用。", e)
        } catch (e: IOException) {
            throw IOException("没有连上服务器。", e)
        }
    }

    private fun errorMessage(code: Int, text: String): String {
        val message = runCatching {
            if (text.isBlank()) "" else JSONObject(text).optString("message")
        }.getOrDefault("")
        return message.ifBlank { "请求失败（$code）" }
    }

    private fun todoJson(todo: Todo, partial: Boolean): JSONObject {
        val json = JSONObject()
        if (!partial) {
            json.put("id", todo.id)
        }
        json.put("title", todo.title)
        if (partial) {
            json.put("note", todo.note ?: JSONObject.NULL)
            json.put("completedAt", todo.completedAt ?: JSONObject.NULL)
            json.put("remindAt", todo.remindAt ?: JSONObject.NULL)
        } else if (todo.note != null) {
            json.put("note", todo.note)
        }
        if (!partial && todo.completedAt != null) {
            json.put("completedAt", todo.completedAt)
        }
        if (!partial && todo.remindAt != null) {
            json.put("remindAt", todo.remindAt)
        }
        json.put("updatedAt", todo.updatedAt)
        return json
    }

    private fun momentJson(moment: Moment, includeId: Boolean): JSONObject {
        val json = JSONObject()
        if (includeId) {
            json.put("id", moment.id)
            json.put("deviceId", moment.deviceId)
        }
        json.put("body", moment.body)
        json.put("takenAt", moment.takenAt)
        json.put("updatedAt", moment.updatedAt)
        val assets = JSONArray()
        for (asset in moment.assets) {
            val item = JSONObject()
            item.put("id", asset.id)
            item.put("clientAssetId", asset.clientAssetId)
            item.put("mime", asset.mime)
            item.put("byteSize", asset.byteSize)
            assets.put(item)
        }
        json.put("assets", assets)
        return json
    }

    private fun parseTodos(array: JSONArray?): List<Todo> {
        if (array == null) {
            return emptyList()
        }
        val rows = ArrayList<Todo>(array.length())
        for (index in 0 until array.length()) {
            val obj = array.getJSONObject(index)
            rows.add(
                Todo(
                    id = obj.getString("id"),
                    title = obj.getString("title"),
                    note = obj.textOrNull("note"),
                    dueAt = obj.textOrNull("dueAt"),
                    remindAt = obj.textOrNull("remindAt"),
                    completedAt = obj.textOrNull("completedAt"),
                    updatedAt = obj.getString("updatedAt"),
                    deleted = obj.textOrNull("deletedAt") != null,
                    dirty = false,
                    remote = true,
                ),
            )
        }
        return rows
    }

    private fun parseMoments(array: JSONArray?): List<Moment> {
        if (array == null) {
            return emptyList()
        }
        val rows = ArrayList<Moment>(array.length())
        for (index in 0 until array.length()) {
            val obj = array.getJSONObject(index)
            rows.add(
                Moment(
                    id = obj.getString("id"),
                    deviceId = obj.getString("deviceId"),
                    body = obj.optString("body"),
                    takenAt = obj.getString("takenAt"),
                    updatedAt = obj.getString("updatedAt"),
                    deleted = obj.textOrNull("deletedAt") != null,
                    dirty = false,
                    remote = true,
                    assets = parseAssets(obj.optJSONArray("assets")),
                ),
            )
        }
        return rows
    }

    private fun parseAssets(array: JSONArray?): List<Asset> {
        if (array == null) {
            return emptyList()
        }
        val rows = ArrayList<Asset>(array.length())
        for (index in 0 until array.length()) {
            val obj = array.getJSONObject(index)
            rows.add(
                Asset(
                    id = obj.getString("id"),
                    clientAssetId = obj.getString("clientAssetId"),
                    mime = obj.getString("mime"),
                    byteSize = obj.getLong("byteSize"),
                    localUri = null,
                ),
            )
        }
        return rows
    }

    private fun JSONObject.textOrNull(key: String): String? {
        if (!has(key) || isNull(key)) {
            return null
        }
        return getString(key)
    }

    data class Auth(val userId: String, val token: String)

    data class SyncPage(val todos: List<Todo>, val moments: List<Moment>)

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()
    }
}
