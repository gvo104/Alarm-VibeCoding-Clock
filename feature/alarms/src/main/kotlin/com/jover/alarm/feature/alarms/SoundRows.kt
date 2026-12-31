package com.jover.alarm.feature.alarms

import android.media.RingtoneManager
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.jover.alarm.core.alarm.AlarmOutput
import com.jover.alarm.core.schedule.*
import java.io.File
import kotlinx.coroutines.*

private val patterns = listOf("Выключена", "Стандартная", "Короткая", "Двойная", "Длинная", "Пульсирующая")

@Composable
internal fun SoundRows(s: RingSettings, source: (Field) -> Source?, change: (Field, RingSettings) -> Unit) {
    var page by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    SettingRow("Мелодия", s.toneName.ifBlank { "Системная" }, source(Field.TONE)) { page = "Мелодия" }
    SettingRow("Вибрация", patterns[s.vibration.ordinal], source(Field.VIBRATION)) { page = "Вибрация" }
    if (page.isEmpty()) return
    val output = remember { AlarmOutput(context) }
    DisposableEffect(Unit) { onDispose { output.stop() } }
    val close = { page = "" }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.safeDrawingPadding().padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(page, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = close) { Text("Назад") }
                }
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (page == "Вибрация") Vibration.entries.forEach { v ->
                        val candidate = s.copy(vibration = v)
                        SoundChoice(patterns[v.ordinal], v == s.vibration, { change(Field.VIBRATION, candidate); close() },
                            if (v == Vibration.OFF) null else ({ output.start(candidate.copy(tone = "silent"), true) }))
                    } else ToneLibrary(s, output) { change(Field.TONE, it); close() }
                }
            }
        }
    }
}

@Composable
private fun SoundChoice(label: String, selected: Boolean, choose: () -> Unit, preview: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f).clickable(onClick = choose).padding(vertical = 16.dp),
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
        if (preview != null) TextButton(onClick = preview) { Text("Проба") }
    }
}

@Composable
private fun ToneLibrary(s: RingSettings, output: AlarmOutput, select: (RingSettings) -> Unit) {
    val context = LocalContext.current
    val folder = File(context.filesDir, "tones")
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            error = !withContext(Dispatchers.IO) {
                val resolver = context.contentResolver
                runCatching {
                    val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "Мелодия"
                    folder.mkdirs()
                    val file = File(folder, "${java.util.UUID.randomUUID()}_${name.replace('/', '_')}")
                    try {
                        checkNotNull(resolver.openInputStream(uri)).use { input ->
                            file.outputStream().use { input.copyTo(it) }
                        }
                        check(file.length() > 0)
                    } catch (e: Exception) {
                        file.delete()
                        throw e
                    }
                }.isSuccess
            }
            revision++
        }
    }
    val tones by produceState<List<Pair<String, String>>>(emptyList(), revision) {
        value = withContext(Dispatchers.IO) {
            buildList {
                folder.listFiles()?.forEach { add(Uri.fromFile(it).toString() to it.name.substringAfter('_')) }
                val manager = RingtoneManager(context)
                manager.setType(RingtoneManager.TYPE_ALARM)
                manager.cursor?.use { cursor ->
                    while (cursor.moveToNext()) {
                        val uri = manager.getRingtoneUri(cursor.position) ?: continue
                        add(uri.toString() to cursor.getString(RingtoneManager.TITLE_COLUMN_INDEX))
                    }
                }
            }
        }
    }
    TextButton(onClick = { output.stop(); picker.launch(arrayOf("audio/*")) }) { Text("+ Добавить с устройства") }
    if (error) Text("Не удалось скопировать мелодию")
    for ((id, name) in listOf("default" to "Системная", "silent" to "Без звука") + tones) {
        val candidate = s.copy(tone = id, toneName = name)
        SoundChoice(name, id == s.tone, { select(candidate) },
            if (id == "silent") null else ({ output.start(candidate.copy(vibration = Vibration.OFF), true) }))
    }
}
