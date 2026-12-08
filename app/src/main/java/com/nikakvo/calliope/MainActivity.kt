// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.nikakvo.calliope.ttsservice.catalog.UpdateCheckJob
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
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
import com.nikakvo.calliope.ttsservice.CalliopeCore
import com.nikakvo.calliope.ttsservice.TestExamples
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Text for the Test tab handed over by an intent (language + text extras), so phone tests
 * can use any language without the keyboard: am start -n com.nikakvo.calliope/.MainActivity
 * --es test_lang es --es test_text "...". Only fills the field; nothing is played.
 */
object TestInput {
    val pending = kotlinx.coroutines.flow.MutableStateFlow<Pair<String, String>?>(null)

    fun take(intent: Intent?) {
        val text = intent?.getStringExtra("test_text") ?: return
        pending.value = (intent.getStringExtra("test_lang") ?: "") to text
    }
}

class MainActivity : ComponentActivity() {
    private val samples = SamplePlayer()

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        TestInput.take(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val core = CalliopeCore.get(this)
        UpdateCheckJob.sync(this)
        val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
        // Download progress is shown in a notification: ask once, before the first download
        val beforeDownload = {
            if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
                !core.settings.prefs.getBoolean("asked_notifications", false)
            ) {
                core.settings.prefs.edit().putBoolean("asked_notifications", true).apply()
                notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        TestInput.take(intent)
        setContent { CalliopeTheme { CalliopeApp(core, samples, beforeDownload) } }
    }

    override fun onStop() {
        super.onStop()
        samples.stop()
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
fun CalliopeApp(core: CalliopeCore, samples: SamplePlayer, beforeDownload: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = listOf("Voices", "Catalog", "Test", "Settings")
    val handed by TestInput.pending.collectAsState()
    LaunchedEffect(handed) { if (handed != null) tab = 2 }
    // First start: the background reading guide, once
    var guideDone by remember { mutableStateOf(core.settings.prefs.getBoolean("background_guide_done", false)) }
    if (!guideDone) {
        Scaffold(topBar = { TopAppBar(title = { Text("Calliope") }) }) { pad ->
            Column(Modifier.padding(pad)) {
                BackgroundGuideScreen { core.settings.prefs.edit().putBoolean("background_guide_done", true).apply(); guideDone = true }
            }
        }
        return
    }
    Scaffold(topBar = { TopAppBar(title = { Text("Calliope") }) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            StatusBanner(core)
            PrimaryTabRow(selectedTabIndex = tab) {
                tabs.forEachIndexed { i, t -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t) }) }
            }
            when (tab) {
                0 -> VoicesTab(core, samples, beforeDownload)
                1 -> CatalogTab(core, samples, beforeDownload)
                2 -> TestTab(core)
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

// ---- Test -----------------------------------------------------------------------

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun TestTab(core: CalliopeCore) {
    val voices by core.voices.collectAsState()
    // One chip per installed language, nothing hard-coded
    val families = remember(voices) { voices.map { it.family }.distinct() }
    var family by rememberSaveable { mutableStateOf("") }
    var text by rememberSaveable { mutableStateOf("") }
    var noExample by rememberSaveable { mutableStateOf(false) }
    val player = remember { TestPlayer(core) }
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    var live by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<TestResult?>(null) }
    var spoken by remember { mutableStateOf<IntRange?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    fun pick(f: String) {
        family = f
        val ex = TestExamples.build(
            f, families, { core.scriptOfFamily(it) }, { core.sentences.example(it) }, { core.sentences.short(it) },
            preferred = listOf(Locale.getDefault().language) + families.sortedByDescending { core.settings.familyUse(it) },
        )
        text = ex ?: ""
        noExample = ex == null
        result = null; error = null; live = null
    }
    val handed by TestInput.pending.collectAsState()
    LaunchedEffect(handed, families) {
        val h = handed ?: return@LaunchedEffect
        if (families.isEmpty()) return@LaunchedEffect
        if (h.first in families) family = h.first
        text = h.second; noExample = false; result = null; error = null; live = null
        TestInput.pending.value = null
    }
    LaunchedEffect(families) {
        if (families.isNotEmpty() && family !in families) {
            val sys = Locale.getDefault().language
            pick(if (sys in families) sys else families.first())
        } else if (families.isEmpty()) family = ""
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)) {
        // One row that scrolls sideways (Tears' choice over wrapping lines)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            families.forEach { f ->
                FilterChip(selected = f == family, onClick = { if (job == null) pick(f) }, label = { Text(languageLabel(f, voices)) })
            }
        }
        if (families.isEmpty()) Text("No voices installed. Download one in the Catalog tab.")
        Text("Main language (the language a reader app would ask for). Tap a language to load its example.", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = text, onValueChange = { text = it }, modifier = Modifier.fillMaxWidth(), minLines = 4,
            // The word being spoken (same word timing as the TTS service's rangeStart)
            visualTransformation = spokenWordHighlight(spoken, MaterialTheme.colorScheme.primaryContainer),
            placeholder = if (noExample) ({ Text("No example for this language - type your own text") }) else null,
            // The placeholder only shows while the field has focus; the hint must be visible at once
            supportingText = if (noExample && text.isEmpty()) ({ Text("No example for this language - type your own text") }) else null,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = job == null && family.isNotEmpty() && text.isNotBlank(), onClick = {
                error = null; result = null; live = "Synthesizing..."
                job = scope.launch {
                    try {
                        val plan = player.plan(text, family) ?: throw IllegalStateException("no voice for $family")
                        result = player.play(plan, onLoadStart = { keys -> live = "Loading voice ${keys.joinToString()}..." },
                            onWord = { spoken = it }) { ms ->
                            live = "First audio after $ms ms, playing..."
                        }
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
            OutlinedButton(enabled = job != null, onClick = { player.stopNow(); job?.cancel() }) { Text("Stop") }
        }
        live?.let { Text(it, Modifier.padding(top = 8.dp)) }
        error?.let { Text(it, Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.error) }
        result?.let { r ->
            Card(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                Column(Modifier.padding(12.dp)) {
                    Text("Measured", fontWeight = FontWeight.SemiBold)
                    Text(firstAudioLine(r))
                    Text("Synthesis: ${r.synthMs} ms for ${r.audioMs} ms of audio (RTF ${"%.3f".format(r.rtf)})")
                    Text("Output: ${r.outRate} Hz")
                    Text("Text analysis: ${"%.1f".format(r.planMs)} ms (language detection: ${r.detectCalls} calls, ${r.detectUs} us)")
                    Spacer(Modifier.height(6.dp))
                    Text("Pieces", fontWeight = FontWeight.SemiBold)
                    r.pieces.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
        Text(
            "Example sentences: Piper test sentences (rhasspy/piper-samples), mostly from Wikipedia, CC BY-SA 4.0.",
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 16.dp),
        )
    }
}

/** Background on the word being spoken ([range] in the field's text, null = none). */
private fun spokenWordHighlight(range: IntRange?, color: androidx.compose.ui.graphics.Color) =
    androidx.compose.ui.text.input.VisualTransformation { t ->
        val b = androidx.compose.ui.text.AnnotatedString.Builder(t)
        if (range != null && range.first >= 0 && range.last < t.length) {
            b.addStyle(androidx.compose.ui.text.SpanStyle(background = color), range.first, range.last + 1)
        }
        androidx.compose.ui.text.input.TransformedText(b.toAnnotatedString(), androidx.compose.ui.text.input.OffsetMapping.Identity)
    }

/** "Български (Bulgarian)": native name + English name of an installed language. */
private fun languageLabel(family: String, voices: List<com.nikakvo.calliope.engine.VoiceInfo>): String {
    val loc = Locale(family)
    val english = voices.firstOrNull { it.family == family }?.languageName?.takeIf { it.isNotEmpty() } ?: loc.getDisplayLanguage(Locale.ENGLISH)
    val native = loc.getDisplayLanguage(loc).replaceFirstChar { it.titlecase(loc) }
    return if (native.isEmpty() || native.equals(english, true) || native == family) english else "$native ($english)"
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
    var detect by remember { mutableStateOf(s.detectLanguages) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)) {
        SettingSlider("Synthesis threads: ${threads.toInt()}", "Reloads the voices. Default 5.", threads, 1f..8f, 6) { threads = it }
        if (threads.toInt() != s.threads) {
            Button(onClick = { s.threads = threads.toInt(); scope.launch { core.reload() } }) { Text("Apply and reload voices") }
        }
        SettingSlider(
            "Warm limit: ${warm.toInt()}",
            "How many voices can be kept loaded (Load on the voice cards) for instant start; each needs 100+ MB of RAM. " +
                "Other voices load when an app needs them. Lowering it unloads the voices loaded last.",
            warm, 1f..8f, 6,
        ) { warm = it }
        if (warm.toInt() != s.warmVoices) {
            Button(onClick = { s.warmVoices = warm.toInt(); scope.launch { core.reload() } }) { Text("Apply warm limit") }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Detect languages inside text")
                Text("Reads an English quote in a Spanish book, or a Russian phrase in a Bulgarian one, with the voice of its language.",
                    style = MaterialTheme.typography.bodySmall)
            }
            Switch(checked = detect, onCheckedChange = { detect = it; s.detectLanguages = it; if (it) core.scope.launch { core.languageId.ensureLoaded() } })
        }
        if (!detect) SettingSlider(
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
        BackgroundStatusCard()
        var bench by remember { mutableStateOf(false) }
        if (bench) BenchmarkDialog(core) { bench = false }
        Text("Benchmark", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 20.dp))
        Text("Measures load time, first audio, speed (RTF), memory and heat for each installed voice.", style = MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick = { bench = true }) { Text("Open benchmark") }
        DictionarySection(core)
        DownloadSettings(core)
        AboutCard(core)
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun DownloadSettings(core: CalliopeCore) {
    val s = core.settings
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val catalogState by core.catalog.state.collectAsState()
    var wifiOnly by remember { mutableStateOf(s.wifiOnly) }
    var autoCheck by remember { mutableStateOf(s.autoCheck) }
    var interval by remember { mutableIntStateOf(s.checkIntervalHours) }
    var checkMsg by remember { mutableStateOf<String?>(null) }
    Text("Downloads and updates", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 20.dp))
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
        Column(Modifier.weight(1f)) {
            Text("Download voices only on Wi-Fi")
            Text("Voices and update checks wait for an unmetered network. The catalog list and samples (small) also load on mobile data when you open them.",
                style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = wifiOnly, onCheckedChange = {
            wifiOnly = it; s.wifiOnly = it
            core.downloads.rescheduleAll(); UpdateCheckJob.sync(ctx)
        })
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
        Column(Modifier.weight(1f)) {
            Text("Check for voice updates automatically")
            Text("Asks Hugging Face for the repo commit; the voice list is fetched only when it changed.", style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = autoCheck, onCheckedChange = { autoCheck = it; s.autoCheck = it; UpdateCheckJob.sync(ctx) })
    }
    if (autoCheck) {
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(12 to "Every 12 hours", 24 to "Daily", 168 to "Weekly").forEach { (h, label) ->
                FilterChip(selected = interval == h, onClick = { interval = h; s.checkIntervalHours = h; UpdateCheckJob.sync(ctx) }, label = { Text(label) })
            }
        }
    }
    Text(
        "Last check: ${ago(catalogState.checkedAt)}" + (catalogState.catalog?.let { " (commit ${it.sha.take(7)})" } ?: "") +
            (catalogState.error?.let { " - failed: $it" } ?: ""),
        style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp),
    )
    OutlinedButton(enabled = !catalogState.refreshing, onClick = {
        scope.launch {
            checkMsg = try {
                val c = core.catalog.refresh()
                val n = withContext(Dispatchers.IO) {
                    core.catalog.installedRefs().count { c.diff(it).kind != com.nikakvo.calliope.ttsservice.catalog.UpdateKind.NONE }
                }
                if (n == 0) "All installed voices are up to date." else "$n installed voice(s) differ from the catalog - see the Voices tab."
            } catch (e: Exception) { "Check failed: ${e.message}" }
        }
    }) { Text(if (catalogState.refreshing) "Checking..." else "Check now") }
    checkMsg?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
}

@Composable
private fun AboutCard(core: CalliopeCore) {
    val ctx = LocalContext.current
    var licenses by remember { mutableStateOf(false) }
    if (licenses) LicensesDialog(core) { licenses = false }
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
                    "GPL-3.0-or-later. Built on Piper (libpiper), espeak-ng, ONNX Runtime and fastText. " +
                        "Each voice has its own license (see the voice's model card).",
                    style = MaterialTheme.typography.bodySmall,
                )
                TextButton(onClick = { licenses = true }) { Text("Licenses") }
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
