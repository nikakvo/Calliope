// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nikakvo.calliope.engine.Memory
import com.nikakvo.calliope.engine.VoiceInfo
import com.nikakvo.calliope.ttsservice.CalliopeCore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val core = CalliopeCore.get(this)
        setContent { CalliopeTheme { CalliopeApp(core) } }
    }
}

@Composable
fun CalliopeTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val scheme = if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
    MaterialTheme(colorScheme = scheme, content = content)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalliopeApp(core: CalliopeCore) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = listOf("Voices", "Test", "Settings")
    Scaffold(topBar = { TopAppBar(title = { Text("Calliope") }) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            StatusBanner(core)
            PrimaryTabRow(selectedTabIndex = tab) {
                tabs.forEachIndexed { i, t -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t) }) }
            }
            when (tab) {
                0 -> VoicesTab(core)
                1 -> TestTab(core)
                else -> SettingsTab(core)
            }
        }
    }
}

@Composable
fun StatusBanner(core: CalliopeCore) {
    val status by core.status.collectAsState()
    val voices by core.voices.collectAsState()
    val ctx = LocalContext.current
    var pssMb by remember { mutableLongStateOf(-1L) }
    var defaultEngine by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            pssMb = withContext(Dispatchers.IO) { Memory.pssKb() } / 1024
            defaultEngine = try { Settings.Secure.getString(ctx.contentResolver, "tts_default_synth") } catch (e: Exception) { null }
            delay(2000)
        }
    }
    val isDefault = defaultEngine == ctx.packageName
    Card(
        Modifier.fillMaxWidth().padding(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (status.error != null) MaterialTheme.colorScheme.errorContainer
            else MaterialTheme.colorScheme.secondaryContainer,
        ),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(R.drawable.calliope_art), contentDescription = null, modifier = Modifier.size(48.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            val headline = when {
                status.error != null -> "Engine error: ${status.error}"
                !status.ready -> "Loading voices..."
                voices.isEmpty() -> "No voices installed"
                else -> "Ready - ${status.loaded} of ${voices.size} voices loaded (warm limit ${status.warmLimit})"
            }
            Text(headline, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(
                "Memory (PSS): ${if (pssMb >= 0) "$pssMb MB" else "unknown"}  |  System TTS: " +
                    when (defaultEngine) { null -> "unknown"; ctx.packageName -> "Calliope"; else -> defaultEngine!! },
                style = MaterialTheme.typography.bodySmall,
            )
            if (!isDefault) {
                Spacer(Modifier.height(6.dp))
                OutlinedButton(onClick = {
                    ctx.startActivity(Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }) { Text("Set as system TTS") }
            }
        }
        }
    }
}

// ---- Voices -------------------------------------------------------------------

@Composable
fun VoicesTab(core: CalliopeCore) {
    val voices by core.voices.collectAsState()
    val status by core.status.collectAsState()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf<VoiceInfo?>(null) }
    var refresh by remember { mutableIntStateOf(0) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        val named = uris.map { it to displayName(ctx, it) }
        val model = named.firstOrNull { it.second.endsWith(".onnx", true) }
        val config = named.firstOrNull { it.second.endsWith(".onnx.json", true) }
        if (model == null || config == null) {
            message = "Pick both files of a voice: the .onnx model and its .onnx.json config."
            return@rememberLauncherForActivityResult
        }
        val key = model.second.removeSuffix(".onnx").removeSuffix(".ONNX")
        busy = "Importing $key..."
        scope.launch {
            message = try {
                val v = withContext(Dispatchers.IO) {
                    core.importVoice(
                        key,
                        ctx.contentResolver.openInputStream(model.first)!!,
                        ctx.contentResolver.openInputStream(config.first)!!,
                    )
                }
                "Installed ${v.key} (${v.languageName}, ${v.sampleRate} Hz)."
            } catch (e: Exception) {
                "Import failed: ${e.message}"
            }
            busy = null
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(enabled = busy == null, onClick = { picker.launch(arrayOf("*/*")) }) { Text("Import voice") }
            Spacer(Modifier.width(12.dp))
            Text("Select the .onnx and .onnx.json files together", style = MaterialTheme.typography.bodySmall)
        }
        busy?.let { Text(it, Modifier.padding(vertical = 8.dp)) }
        message?.let { Text(it, Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.primary) }
        Spacer(Modifier.height(8.dp))
        val loadTimes by core.loadTimes.collectAsState()
        voices.groupBy { it.family }.forEach { (family, list) ->
            Text(list.first().languageName, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
            val chosen = core.voiceForLanguage(family)?.key
            list.forEach { v ->
                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = v.key == chosen, onClick = { core.settings.setVoiceFor(family, v.key); refresh++ })
                        Column(Modifier.weight(1f)) {
                            Text(v.key, fontWeight = FontWeight.Medium)
                            val ms = loadTimes[v.key]
                            Text(
                                "${v.quality}, ${v.sampleRate} Hz, ${"%.1f".format(v.modelBytes / 1e6)} MB" +
                                    (ms?.let { ", loaded in $it ms" } ?: ", not loaded"),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        TextButton(onClick = { confirmDelete = v }) { Text("Delete") }
                    }
                }
            }
        }
        if (voices.isEmpty() && status.ready) {
            Text("Import a Piper voice (.onnx + .onnx.json) from https://huggingface.co/rhasspy/piper-voices.")
        }
        Spacer(Modifier.height(24.dp))
    }

    confirmDelete?.let { v ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete ${v.key}?") },
            text = { Text("The voice files are removed from the phone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = null
                    scope.launch { core.deleteVoice(v.key); message = "Deleted ${v.key}." }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
        )
    }
}

private fun displayName(ctx: android.content.Context, uri: Uri): String {
    ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) return c.getString(0) ?: ""
    }
    return uri.lastPathSegment ?: ""
}

// ---- Test -----------------------------------------------------------------------

@Composable
fun TestTab(core: CalliopeCore) {
    val voices by core.voices.collectAsState()
    val families = voices.map { it.family }.distinct()
    var family by rememberSaveable { mutableStateOf("") }
    if (family !in families && families.isNotEmpty()) family = if ("bg" in families) "bg" else families.first()
    var text by rememberSaveable {
        mutableStateOf("Днес четем книгата „The Lord of the Rings“ на английски. Тя е интересна, нали? Hello, this is the English voice speaking.")
    }
    val player = remember { TestPlayer(core) }
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    var live by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<TestResult?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            families.forEach { f ->
                FilterChip(selected = f == family, onClick = { family = f }, label = { Text(Locale(f).getDisplayLanguage(Locale.ENGLISH)) })
            }
        }
        Text("Main language (the language a reader app would ask for)", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(value = text, onValueChange = { text = it }, modifier = Modifier.fillMaxWidth(), minLines = 4)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = job == null && family.isNotEmpty(), onClick = {
                error = null; result = null; live = "Synthesizing..."
                job = scope.launch {
                    try {
                        val plan = player.plan(text, family) ?: throw IllegalStateException("no voice for $family")
                        result = player.play(plan) { ms -> live = "First audio after $ms ms, playing..." }
                        live = null
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        live = "Stopped"
                    } catch (e: Exception) {
                        error = e.message ?: e.toString(); live = null
                    } finally {
                        job = null
                    }
                }
            }) { Text("Play") }
            OutlinedButton(enabled = job != null, onClick = { job?.cancel(); core.engineIfReady()?.cancelRunning() }) { Text("Stop") }
        }
        live?.let { Text(it, Modifier.padding(top = 8.dp)) }
        error?.let { Text(it, Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.error) }
        result?.let { r ->
            Card(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                Column(Modifier.padding(12.dp)) {
                    Text("Measured", fontWeight = FontWeight.SemiBold)
                    Text("First audio: ${r.firstAudioMs} ms" + if (r.voiceLoadMs > 0) " (includes ${r.voiceLoadMs} ms voice load)" else "")
                    Text("Synthesis: ${r.synthMs} ms for ${r.audioMs} ms of audio (RTF ${"%.3f".format(r.rtf)})")
                    Text("Output: ${r.outRate} Hz")
                    Spacer(Modifier.height(6.dp))
                    Text("Pieces", fontWeight = FontWeight.SemiBold)
                    r.pieces.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
    }
}

// ---- Settings -------------------------------------------------------------------

@Composable
fun SettingsTab(core: CalliopeCore) {
    val s = core.settings
    val scope = rememberCoroutineScope()
    var threads by remember { mutableFloatStateOf(s.threads.toFloat()) }
    var warm by remember { mutableFloatStateOf(s.warmVoices.toFloat()) }
    var shortRun by remember { mutableFloatStateOf(s.minForeignWords.toFloat()) }
    var speed by remember { mutableFloatStateOf(s.speedFactor) }
    var pitch by remember { mutableFloatStateOf(s.pitchFactor) }
    var pause by remember { mutableFloatStateOf(s.sentencePauseMs.toFloat()) }
    var metrics by remember { mutableStateOf(s.metricsLog) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)) {
        SettingSlider("Synthesis threads: ${threads.toInt()}", "Reloads the voices. Default 5.", threads, 1f..8f, 6) { threads = it }
        if (threads.toInt() != s.threads) {
            Button(onClick = { s.threads = threads.toInt(); scope.launch { core.reload() } }) { Text("Apply and reload voices") }
        }
        SettingSlider(
            "Warm voices: ${warm.toInt()}",
            "Voices kept loaded for instant start (each needs 100+ MB of RAM). Others load when needed.",
            warm, 1f..8f, 6,
        ) { warm = it }
        if (warm.toInt() != s.warmVoices) {
            Button(onClick = { s.warmVoices = warm.toInt(); scope.launch { core.reload() } }) { Text("Apply warm voices") }
        }
        SettingSlider(
            "Foreign words read by their own voice from: ${shortRun.toInt()} words",
            "Shorter runs in another script are read by the main voice.", shortRun, 1f..10f, 8,
        ) { shortRun = it; s.minForeignWords = it.toInt() }
        SettingSlider("Speed: x${"%.2f".format(speed)}", "On top of the speed the app asks for.", speed, 0.5f..2f, 29) {
            speed = it; s.speedFactor = it
        }
        SettingSlider("Pitch: x${"%.2f".format(pitch)}", "On top of the pitch the app asks for.", pitch, 0.5f..2f, 29) {
            pitch = it; s.pitchFactor = it
        }
        SettingSlider("Pause after a sentence: ${pause.toInt()} ms", "At normal speed.", pause, 0f..1000f, 19) {
            pause = it; s.sentencePauseMs = it.toInt()
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Log measurements")
                Text("Writes first audio and timing of every utterance to the app's files.", style = MaterialTheme.typography.bodySmall)
            }
            Switch(checked = metrics, onCheckedChange = { metrics = it; s.metricsLog = it })
        }
        AboutCard()
    }
}

@Composable
private fun AboutCard() {
    val ctx = LocalContext.current
    val version = remember {
        try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName } catch (e: Exception) { null }
    }
    Card(Modifier.fillMaxWidth().padding(top = 20.dp)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.calliope_art), contentDescription = null, modifier = Modifier.size(88.dp))
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text("Calliope ${version ?: ""}".trim(), fontWeight = FontWeight.SemiBold)
                Text("Offline text-to-speech engine for Piper voices.", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(6.dp))
                Text(
                    "GPL-3.0-or-later. Built on Piper (libpiper), espeak-ng and ONNX Runtime. " +
                        "Each voice has its own license (see the voice's model card).",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun SettingSlider(
    title: String, hint: String, value: Float, range: ClosedFloatingPointRange<Float>, steps: Int, onChange: (Float) -> Unit,
) {
    Column(Modifier.padding(top = 12.dp)) {
        Text(title)
        Text(hint, style = MaterialTheme.typography.bodySmall)
        Slider(value = value, onValueChange = onChange, valueRange = range, steps = steps)
    }
}
