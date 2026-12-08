package app.doublepan

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.doublepan.data.AuthExpired
import app.doublepan.data.Moment
import app.doublepan.data.Repository
import app.doublepan.data.SessionStore
import app.doublepan.data.Todo
import app.doublepan.data.Transfer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class UiState(
    val baseUrl: String = SessionStore.DEFAULT_BASE_URL,
    val loggedIn: Boolean = false,
    val busy: Boolean = false,
    val message: String? = null,
    val todos: List<Todo> = emptyList(),
    val moments: List<Moment> = emptyList(),
    val transfers: List<Transfer> = emptyList(),
)

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = Repository(app)
    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            reload(null)
            if (repo.loggedIn()) {
                val message = try {
                    repo.sync()
                } catch (_: AuthExpired) {
                    "登录已失效，请重新登录。"
                } catch (error: Exception) {
                    error.message
                }
                reload(message)
            }
        }
    }

    fun submit(username: String, password: String, baseUrl: String, register: Boolean) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true, message = null) }
            try {
                reload(repo.login(baseUrl, username, password, register))
            } catch (_: AuthExpired) {
                reload("登录已失效，请重新登录。")
            } catch (error: Exception) {
                _state.update { it.copy(busy = false, message = error.message ?: "登录失败") }
            }
        }
    }

    fun addTodo(title: String) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true, message = null) }
            try {
                reload(repo.addTodo(title))
            } catch (_: AuthExpired) {
                reload("登录已失效，请重新登录。")
            } catch (error: Exception) {
                _state.update { it.copy(busy = false, message = error.message ?: "没有加上") }
            }
        }
    }

    fun setReminder(id: String, remindAt: String?) {
        viewModelScope.launch {
            try {
                reload(repo.setReminder(id, remindAt))
            } catch (_: AuthExpired) {
                reload("登录已失效，请重新登录。")
            } catch (error: Exception) {
                _state.update { it.copy(message = error.message ?: "没有设上提醒") }
            }
        }
    }

    fun toggleTodo(id: String) {
        viewModelScope.launch {
            try {
                reload(repo.toggleTodo(id))
            } catch (_: AuthExpired) {
                reload("登录已失效，请重新登录。")
            } catch (error: Exception) {
                _state.update { it.copy(message = error.message ?: "没有改成") }
            }
        }
    }

    fun addMoment(body: String, uris: List<Uri>, transferId: String?) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true, message = null) }
            try {
                val (photos, warning) = withContext(Dispatchers.IO) { repo.preparePhotos(uris) }
                if (body.isBlank() && photos.isEmpty() && transferId.isNullOrBlank()) {
                    reload(warning ?: "写一点文字，或选一张照片。")
                    return@launch
                }
                val synced = repo.addMoment(body, photos, transferId)
                reload(listOfNotNull(warning, synced).joinToString(" ").ifBlank { null })
            } catch (_: AuthExpired) {
                reload("登录已失效，请重新登录。")
            } catch (error: Exception) {
                _state.update { it.copy(busy = false, message = error.message ?: "没有保存") }
            }
        }
    }

    fun upload(uri: Uri) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true, message = null) }
            try {
                reload(repo.uploadPhoto(uri))
            } catch (_: AuthExpired) {
                reload("登录已失效，请重新登录。")
            } catch (error: Exception) {
                _state.update { it.copy(busy = false, message = error.message ?: "没有上传") }
            }
        }
    }

    fun download(id: String) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true, message = null) }
            try {
                reload(repo.downloadTransfer(id))
            } catch (_: AuthExpired) {
                reload("登录已失效，请重新登录。")
            } catch (error: Exception) {
                _state.update { it.copy(busy = false, message = error.message ?: "没有下载") }
            }
        }
    }

    fun deleteTransfer(id: String) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true, message = null) }
            try {
                reload(repo.deleteTransfer(id))
            } catch (_: AuthExpired) {
                reload("登录已失效，请重新登录。")
            } catch (error: Exception) {
                _state.update { it.copy(busy = false, message = error.message ?: "没有删除") }
            }
        }
    }

    fun sync() {
        viewModelScope.launch {
            _state.update { it.copy(busy = true, message = null) }
            try {
                reload(repo.sync())
            } catch (_: AuthExpired) {
                reload("登录已失效，请重新登录。")
            } catch (error: Exception) {
                _state.update { it.copy(busy = false, message = error.message ?: "同步失败") }
            }
        }
    }

    fun logout() {
        viewModelScope.launch {
            _state.update { it.copy(busy = true, message = null) }
            try {
                repo.logout()
            } catch (_: Exception) {
                // Local sign-out still proceeds.
            }
            reload(null)
        }
    }

    private suspend fun reload(message: String?) {
        val session = repo.current()
        val loggedIn = !session.token.isNullOrBlank()
        _state.value = UiState(
            baseUrl = session.baseUrl,
            loggedIn = loggedIn,
            busy = false,
            message = message,
            todos = if (loggedIn) repo.todos() else emptyList(),
            moments = if (loggedIn) repo.moments() else emptyList(),
            transfers = if (loggedIn) repo.transfers() else emptyList(),
        )
    }
}
