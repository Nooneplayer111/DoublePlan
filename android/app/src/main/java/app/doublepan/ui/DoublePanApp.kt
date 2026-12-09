package app.doublepan.ui

import android.Manifest
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.doublepan.AppViewModel
import app.doublepan.DoublePanTheme
import app.doublepan.R
import app.doublepan.data.Asset
import app.doublepan.data.Moment
import app.doublepan.data.Todo
import app.doublepan.data.Transfer
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun DoublePanApp(viewModel: AppViewModel) {
    val state by viewModel.state.collectAsState()
    Surface(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .imePadding(),
        ) {
            if (state.loggedIn) {
                HomeScreen(
                    busy = state.busy,
                    message = state.message,
                    todos = state.todos,
                    moments = state.moments,
                    transfers = state.transfers,
                    onSync = viewModel::sync,
                    onLogout = viewModel::logout,
                    onAddTodo = viewModel::addTodo,
                    onToggleTodo = viewModel::toggleTodo,
                    onSetReminder = viewModel::setReminder,
                    onAddMoment = viewModel::addMoment,
                    onUpload = viewModel::upload,
                    onDownload = viewModel::download,
                    onDeleteTransfer = viewModel::deleteTransfer,
                )
            } else {
                LoginScreen(
                    initialBaseUrl = state.baseUrl,
                    busy = state.busy,
                    message = state.message,
                    onSubmit = viewModel::submit,
                )
            }
        }
    }
}

@Composable
private fun LoginScreen(
    initialBaseUrl: String,
    busy: Boolean,
    message: String?,
    onSubmit: (username: String, password: String, baseUrl: String, register: Boolean) -> Unit,
) {
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var baseUrl by remember { mutableStateOf(initialBaseUrl) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(text = "DoublePan", style = MaterialTheme.typography.headlineMedium)
        Text(
            text = "待办、片刻和照片",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(24.dp))
        OutlinedTextField(
            value = username,
            onValueChange = { username = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("用户名") },
            singleLine = true,
        )
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("密码") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            supportingText = { Text("至少 8 位") },
        )
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedTextField(
            value = baseUrl,
            onValueChange = { baseUrl = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("服务器地址") },
            singleLine = true,
            supportingText = { Text("模拟器默认连到电脑的 8080 端口") },
        )
        if (message != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(text = message, color = MaterialTheme.colorScheme.error)
        }
        Spacer(modifier = Modifier.height(16.dp))
        Row {
            Button(
                onClick = { onSubmit(username, password, baseUrl, false) },
                enabled = !busy,
            ) {
                Text("登录")
            }
            Spacer(modifier = Modifier.width(12.dp))
            OutlinedButton(
                onClick = { onSubmit(username, password, baseUrl, true) },
                enabled = !busy,
            ) {
                Text("注册")
            }
        }
    }
}

@Composable
private fun HomeScreen(
    busy: Boolean,
    message: String?,
    todos: List<Todo>,
    moments: List<Moment>,
    transfers: List<Transfer>,
    onSync: () -> Unit,
    onLogout: () -> Unit,
    onAddTodo: (String) -> Unit,
    onToggleTodo: (String) -> Unit,
    onSetReminder: (String, String?) -> Unit,
    onAddMoment: (String, List<Uri>, String?) -> Unit,
    onUpload: (Uri) -> Unit,
    onDownload: (String) -> Unit,
    onDeleteTransfer: (String) -> Unit,
) {
    var tab by remember { mutableIntStateOf(0) }
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "DoublePan",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onSync, enabled = !busy) { Text("同步") }
            TextButton(onClick = onLogout, enabled = !busy) { Text("退出") }
        }
        if (busy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        if (message != null) {
            Text(
                text = message,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                color = MaterialTheme.colorScheme.error,
            )
        }
        TabRow(selectedTabIndex = tab) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("待办") })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("片刻") })
            Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("照片") })
        }
        when (tab) {
            0 -> TodoPane(
                todos = todos,
                busy = busy,
                onAdd = onAddTodo,
                onToggle = onToggleTodo,
                onSetReminder = onSetReminder,
            )
            1 -> MomentPane(
                moments = moments,
                transfers = transfers,
                busy = busy,
                onSave = onAddMoment,
            )
            else -> PhotoPane(
                transfers = transfers,
                busy = busy,
                onUpload = onUpload,
                onDownload = onDownload,
                onDelete = onDeleteTransfer,
            )
        }
    }
}

@Composable
private fun TodoPane(
    todos: List<Todo>,
    busy: Boolean,
    onAdd: (String) -> Unit,
    onToggle: (String) -> Unit,
    onSetReminder: (String, String?) -> Unit,
) {
    val context = LocalContext.current
    var askedNotification by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(RequestPermission()) { }
    fun ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT < 33 || askedNotification) {
            return
        }
        val granted = context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) {
            askedNotification = true
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    LaunchedEffect(todos) {
        val waiting = todos.any { it.completedAt == null && it.remindAt != null }
        if (waiting) {
            ensureNotificationPermission()
        }
    }
    var title by remember { mutableStateOf("") }
    Column(modifier = Modifier.fillMaxSize()) {
        LazyColumn(modifier = Modifier.weight(1f)) {
            if (todos.isEmpty()) {
                item {
                    Text(
                        text = "还没有待办。",
                        modifier = Modifier.padding(16.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(todos, key = { it.id }) { todo ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = todo.completedAt != null,
                        onCheckedChange = { onToggle(todo.id) },
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = todo.title,
                            textDecoration = if (todo.completedAt != null) TextDecoration.LineThrough else null,
                        )
                        if (todo.completedAt == null) {
                            ReminderLine(
                                remindAt = todo.remindAt,
                                onPick = {
                                    pickReminder(context) { instant ->
                                        onSetReminder(todo.id, instant)
                                        ensureNotificationPermission()
                                    }
                                },
                                onClear = { onSetReminder(todo.id, null) },
                            )
                        }
                    }
                }
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("添加待办") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(
                    onDone = {
                        if (title.isNotBlank()) {
                            onAdd(title)
                            title = ""
                        }
                    },
                ),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                onClick = {
                    onAdd(title)
                    title = ""
                },
                enabled = !busy && title.isNotBlank(),
            ) {
                Text("添加")
            }
        }
    }
}

@Composable
private fun ReminderLine(
    remindAt: String?,
    onPick: () -> Unit,
    onClear: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = if (remindAt == null) "设置提醒" else "提醒 ${formatWhen(remindAt)}",
            modifier = Modifier.clickable(onClick = onPick),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
        )
        if (remindAt != null) {
            Text(
                text = "取消",
                modifier = Modifier
                    .padding(start = 12.dp)
                    .clickable(onClick = onClear),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun pickReminder(context: android.content.Context, onPicked: (String) -> Unit) {
    val now = LocalDateTime.now()
    DatePickerDialog(
        context,
        { _, year, month, day ->
            TimePickerDialog(
                context,
                R.style.Theme_DoublePan_TimePicker,
                { _, hour, minute ->
                    val instant = LocalDateTime.of(year, month + 1, day, hour, minute)
                        .atZone(ZoneId.systemDefault())
                        .toInstant()
                    onPicked(instant.toString())
                },
                now.hour,
                now.minute,
                true,
            ).show()
        },
        now.year,
        now.monthValue - 1,
        now.dayOfMonth,
    ).show()
}

@Composable
private fun MomentPane(
    moments: List<Moment>,
    transfers: List<Transfer>,
    busy: Boolean,
    onSave: (String, List<Uri>, String?) -> Unit,
) {
    var body by remember { mutableStateOf("") }
    var photos by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var attachedId by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(PickMultipleVisualMedia(4)) { uris ->
        photos = uris.take(4)
    }
    Column(modifier = Modifier.fillMaxSize()) {
        LazyColumn(modifier = Modifier.weight(1f)) {
            if (moments.isEmpty()) {
                item {
                    Text(
                        text = "还没有片刻。",
                        modifier = Modifier.padding(16.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(moments, key = { it.id }) { moment ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(text = moment.body.ifBlank { "（只有照片）" })
                        Text(
                            text = formatWhen(moment.takenAt),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (moment.assets.isNotEmpty()) {
                            PhotoRow(moment.assets)
                        }
                    }
                }
            }
        }
        Column(modifier = Modifier.padding(16.dp)) {
            OutlinedTextField(
                value = body,
                onValueChange = { body = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("写一点什么") },
                minLines = 2,
            )
            if (photos.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    photos.forEach { uri ->
                        Thumb(uri = uri, missingLabel = "照片")
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                }
            }
            if (transfers.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "附上已上传的照片",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    transfers.forEach { transfer ->
                        TextButton(
                            onClick = {
                                attachedId = if (attachedId == transfer.id) null else transfer.id
                            },
                            enabled = !busy,
                        ) {
                            Text(
                                if (attachedId == transfer.id) {
                                    "已附 ${transfer.originalName}"
                                } else {
                                    transfer.originalName
                                },
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "相册照片留在这台手机。附上已上传的照片后，另一台手机也能打开。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(
                    onClick = {
                        picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
                    },
                    enabled = !busy,
                ) {
                    Text(if (photos.isEmpty()) "选照片" else "已选 ${photos.size} 张")
                }
                Spacer(modifier = Modifier.width(12.dp))
                Button(
                    onClick = {
                        onSave(body, photos, attachedId)
                        body = ""
                        photos = emptyList()
                        attachedId = null
                    },
                    enabled = !busy && (body.isNotBlank() || photos.isNotEmpty() || attachedId != null),
                ) {
                    Text("保存")
                }
            }
        }
    }
}

@Composable
private fun PhotoPane(
    transfers: List<Transfer>,
    busy: Boolean,
    onUpload: (Uri) -> Unit,
    onDownload: (String) -> Unit,
    onDelete: (String) -> Unit,
) {
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        if (uri != null) {
            onUpload(uri)
        }
    }
    Column(modifier = Modifier.fillMaxSize()) {
        LazyColumn(modifier = Modifier.weight(1f)) {
            if (transfers.isEmpty()) {
                item {
                    Text(
                        text = "还没有上传的照片。选一张后，同一账号再次登录就能看到并下载。",
                        modifier = Modifier.padding(16.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(transfers, key = { it.id }) { transfer ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val uri = transfer.localPath?.let { runCatching { Uri.parse(it) }.getOrNull() }
                        if (uri == null) {
                            MissingPhoto("未下载")
                        } else {
                            Thumb(uri = uri, missingLabel = "照片")
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = transfer.originalName)
                            Text(
                                text = "${formatSize(transfer.byteSize)} · ${formatWhen(transfer.createdAt)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row {
                                if (transfer.localPath == null) {
                                    TextButton(onClick = { onDownload(transfer.id) }, enabled = !busy) {
                                        Text("下载")
                                    }
                                }
                                TextButton(onClick = { onDelete(transfer.id) }, enabled = !busy) {
                                    Text("删除")
                                }
                            }
                        }
                    }
                }
            }
        }
        Row(modifier = Modifier.padding(16.dp)) {
            Button(
                onClick = { picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) },
                enabled = !busy,
            ) {
                Text("选照片上传")
            }
        }
    }
}

@Composable
private fun PhotoRow(assets: List<Asset>) {
    Row(
        modifier = Modifier
            .padding(top = 8.dp)
            .horizontalScroll(rememberScrollState()),
    ) {
        assets.forEach { asset ->
            val uri = asset.localUri?.let { runCatching { Uri.parse(it) }.getOrNull() }
            if (uri == null) {
                MissingPhoto()
            } else {
                Thumb(uri = uri, missingLabel = "照片")
            }
            Spacer(modifier = Modifier.width(8.dp))
        }
    }
}

@Composable
private fun Thumb(uri: Uri, missingLabel: String) {
    val context = LocalContext.current
    val bitmap by produceState<ImageBitmap?>(initialValue = null, uri) {
        value = withContext(Dispatchers.IO) {
            runCatching { decodeThumb(context, uri) }.getOrNull()
        }
    }
    val image = bitmap
    if (image == null) {
        MissingPhoto(missingLabel)
    } else {
        Image(
            bitmap = image,
            contentDescription = "照片",
            modifier = Modifier
                .size(72.dp)
                .clip(RoundedCornerShape(8.dp)),
            contentScale = ContentScale.Crop,
        )
    }
}

@Composable
private fun MissingPhoto(label: String = "照片") {
    Box(
        modifier = Modifier
            .size(72.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = label, style = MaterialTheme.typography.labelSmall)
    }
}

private fun decodeThumb(context: android.content.Context, uri: Uri): ImageBitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { input ->
        BitmapFactory.decodeStream(input, null, bounds)
    } ?: return null
    var sample = 1
    val largest = max(bounds.outWidth, bounds.outHeight)
    while (largest / sample > 400) {
        sample *= 2
    }
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    val bitmap = context.contentResolver.openInputStream(uri)?.use { input ->
        BitmapFactory.decodeStream(input, null, options)
    } ?: return null
    return bitmap.asImageBitmap()
}

private fun formatSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
}

private fun formatWhen(iso: String): String {
    val instant = runCatching { Instant.parse(iso) }.getOrNull() ?: return iso
    return WHEN.format(instant)
}

private val WHEN: DateTimeFormatter =
    DateTimeFormatter.ofPattern("M月d日 HH:mm").withZone(ZoneId.systemDefault())

@Preview(showBackground = true)
@Composable
private fun LoginPreview() {
    DoublePanTheme {
        LoginScreen(
            initialBaseUrl = "http://10.0.2.2:8080",
            busy = false,
            message = null,
            onSubmit = { _, _, _, _ -> },
        )
    }
}
