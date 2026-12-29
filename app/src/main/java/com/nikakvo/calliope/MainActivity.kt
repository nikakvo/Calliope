// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope

import android.Manifest
import com.nikakvo.calliope.ttsservice.CalliopeSettings
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nikakvo.calliope.engine.Memory
import com.nikakvo.calliope.ttsservice.CalliopeCore
import com.nikakvo.calliope.ttsservice.TestExamples
import com.nikakvo.calliope.ttsservice.catalog.Notifications
import com.nikakvo.calliope.ttsservice.catalog.UpdateCheckJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Text for the Test tab handed over by an intent (language + text extras), so phone tests
 * can use any language without the keyboard: am start -n com.nikakvo.calliope/.MainActivity
 * --es test_lang es --es test_text "...". Only fills the field; nothing is played.
 */
object TestInput {
    val pending = MutableStateFlow<Pair<String, String>?>(null)

    fun take(intent: Intent?) {
        val text = intent?.getStringExtra("test_text") ?: return
        pending.value = (intent.getStringExtra("test_lang") ?: "") to text
    }
}

/** Opening the app from the "new release" notification shows the update card. */
object ShowAppUpdate {
    val pending = MutableStateFlow(false)
    fun take(intent: Intent?) {
        if (intent?.getBooleanExtra(Notifications.EXTRA_SHOW_APP_UPDATE, false) == true) pending.value = true
    }
}

/** Sub-screens over the tabs (each has a top app bar with back). */
enum class Screen { MAIN, DICTIONARY, BENCHMARK, ABOUT, LICENSES, COMPARE }

/** Where the app is: tab, sub-screen and the language the Catalog should open with. */
class Nav(tab: Int, screen: Screen) {
    var tab by mutableIntStateOf(tab)
    var screen by mutableStateOf(screen)
    /** Catalog opened from the empty state for one language (family code), or null. */
    var catalogFocus by mutableStateOf<String?>(null)
    /** Open section of the Catalog: a VoiceCollection name, ALL_LANGUAGES, or null for the list of sections. */
    var catalogSection by mutableStateOf<String?>(null)
    var compareKey by mutableStateOf<String?>(null)

    fun openCatalog(family: String?) { catalogFocus = family; tab = 1; screen = Screen.MAIN }
}

class MainActivity : ComponentActivity() {
    private val samples by lazy { SamplePlayer(assets) }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        TestInput.take(intent)
        ShowAppUpdate.take(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Window theme and bar icons from the Theme setting before the window exists (no wrong-colour frame)
        val mode = CalliopeSettings(this).themeMode
        AppNightMode.apply(this, mode)
        val startDark = AppNightMode.isDark(this, mode)
        setTheme(AppNightMode.windowTheme(startDark))
        val clear = android.graphics.Color.TRANSPARENT
        val startStyle = if (startDark) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear)
        enableEdgeToEdge(statusBarStyle = startStyle, navigationBarStyle = startStyle)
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
        ShowAppUpdate.take(intent)
        ThemeMode.mode = mode
        setContent {
            // System bar icons follow the app theme (it can differ from the system setting)
            val dark = isDarkTheme()
            LaunchedEffect(dark) {
                val clear = android.graphics.Color.TRANSPARENT
                val style = if (dark) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            CalliopeTheme { CalliopeApp(core, samples, beforeDownload) }
        }
    }

    override fun onStop() {
        super.onStop()
        samples.stop()
    }
}

@Composable
fun CalliopeApp(core: CalliopeCore, samples: SamplePlayer, beforeDownload: () -> Unit) {
    val c = C.colors
    var savedTab by rememberSaveable { mutableIntStateOf(0) }
    var savedScreen by rememberSaveable { mutableStateOf(Screen.MAIN.name) }
    val nav = remember { Nav(savedTab, Screen.valueOf(savedScreen)) }
    LaunchedEffect(nav.tab, nav.screen) { savedTab = nav.tab; savedScreen = nav.screen.name }
    val handed by TestInput.pending.collectAsState()
    LaunchedEffect(handed) { if (handed != null) { nav.tab = 2; nav.screen = Screen.MAIN } }
    val showUpdate by ShowAppUpdate.pending.collectAsState()
    LaunchedEffect(showUpdate) { if (showUpdate) { nav.tab = 3; nav.screen = Screen.MAIN; ShowAppUpdate.pending.value = false } }

    Box(Modifier.fillMaxSize().background(c.background).safeDrawingPadding()) {
        // First start: the background reading guide, once
        var guideDone by remember { mutableStateOf(core.settings.prefs.getBoolean("background_guide_done", false)) }
        if (!guideDone) {
            BackgroundGuideScreen { core.settings.prefs.edit().putBoolean("background_guide_done", true).apply(); guideDone = true }
            return@Box
        }
        if (nav.screen != Screen.MAIN) BackHandler { nav.screen = if (nav.screen == Screen.LICENSES) Screen.ABOUT else Screen.MAIN }
        when (nav.screen) {
            Screen.DICTIONARY -> SubScreen("Pronunciation dictionary", { nav.screen = Screen.MAIN }) { DictionaryScreen(core) }
            Screen.BENCHMARK -> SubScreen("Benchmark", { nav.screen = Screen.MAIN }) { BenchmarkScreen(core) }
            Screen.ABOUT -> SubScreen("About & licenses", { nav.screen = Screen.MAIN }) { AboutScreen(core, nav) }
            Screen.LICENSES -> SubScreen("Licenses", { nav.screen = Screen.ABOUT }) { LicensesScreen(core) }
            Screen.COMPARE -> {
                val key = nav.compareKey
                if (key == null) nav.screen = Screen.MAIN
                else SubScreen("Update of $key", { nav.screen = Screen.MAIN }) { CompareScreen(core, key) { nav.compareKey = null; nav.screen = Screen.MAIN } }
            }
            Screen.MAIN -> Column(Modifier.fillMaxSize()) {
                StatusBanner(core)
                TabBar(nav.tab) { nav.tab = it }
                when (nav.tab) {
                    0 -> VoicesTab(core, samples, beforeDownload, nav)
                    1 -> CatalogTab(core, samples, beforeDownload, nav)
                    2 -> TestTab(core, nav)
                    else -> SettingsTab(core, nav)
                }
            }
        }
    }
}

private class TabSpec(val label: String, val icon: ImageVector, val color: (CalliopeColors) -> Color)

private val tabSpecs = listOf(
    TabSpec("Voices", CIcons.Voices) { it.tabVoices },
    TabSpec("Catalog", CIcons.Catalog) { it.tabCatalog },
    TabSpec("Test", CIcons.Test) { it.tabTest },
    TabSpec("Settings", CIcons.Settings) { it.tabSettings },
)

/** Four top tabs: icon always in its colour, selected = bright label + 3 dp indicator. */
@Composable
fun TabBar(selected: Int, onSelect: (Int) -> Unit) {
    val c = C.colors
    Column {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
            tabSpecs.forEachIndexed { i, t ->
                val col = t.color(c)
                val sel = i == selected
                Column(
                    Modifier.weight(1f)
                        .clickable(role = Role.Tab) { onSelect(i) }
                        .semantics { contentDescription = t.label + if (sel) ", selected" else "" },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(Modifier.height(8.dp))
                    Icon(t.icon, contentDescription = null, tint = col, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.height(3.dp))
                    Text(t.label, color = if (sel) (if (c.dark) Color(0xFFF4F0FF) else c.text) else c.textSecondary,
                        fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(7.dp))
                    Box(Modifier.fillMaxWidth(0.9f).height(3.dp).background(if (sel) col else Color.Transparent, RoundedCornerShape(2.dp)))
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.divider))
    }
}

@Composable
fun StatusBanner(core: CalliopeCore) {
    val c = C.colors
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
    val engineName = remember(defaultEngine) {
        when (defaultEngine) {
            null, "" -> "not selected"
            ctx.packageName -> "Calliope"
            else -> try {
                ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(defaultEngine!!, 0)).toString()
            } catch (e: Exception) { defaultEngine!! }
        }
    }
    val dot = when {
        status.error != null -> c.red
        !status.ready || voices.isEmpty() || !isDefault -> c.orange
        else -> c.green
    }
    val headline = when {
        status.error != null -> "Engine error: ${status.error}"
        !status.ready -> "Loading voices..."
        voices.isEmpty() -> "No voices installed yet"
        else -> "Ready - ${status.loaded} of ${voices.size} voices loaded"
    }
    val shape = RoundedCornerShape(24.dp)
    Row(
        Modifier
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 10.dp)
            .fillMaxWidth()
            .shadow(18.dp, shape, ambientColor = c.glow, spotColor = c.glow)
            .background(c.banner, shape)
            .border(1.dp, c.bannerOutline, shape)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(58.dp, 16.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("Calliope", color = c.name, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Dot(dot, 8.dp, glow = true)
                Text(headline, color = c.text, fontSize = 13.5.sp, maxLines = 2)
            }
            Text(
                "Memory ${if (pssMb >= 0) "$pssMb MB" else "unknown"} - System TTS: $engineName",
                color = c.textSecondary, fontSize = 12.sp,
            )
            if (!isDefault) {
                Text(
                    "Set as system TTS", color = c.primary, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clickable(role = Role.Button) {
                            ctx.startActivity(Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                        .padding(vertical = 6.dp),
                )
            }
        }
    }
}

// ---- Test -----------------------------------------------------------------------

/** A run of the test text read by one voice: range in the field's text, language, voice. */
private data class TextRun(val range: IntRange, val family: String, val voice: String)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TestTab(core: CalliopeCore, nav: Nav) {
    val c = C.colors
    val voices by core.voices.collectAsState()
    val status by core.status.collectAsState()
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
    var resultPss by remember { mutableLongStateOf(-1L) }
    var resultVoices by remember { mutableIntStateOf(0) }
    var spoken by remember { mutableStateOf<IntRange?>(null) }
    var runs by remember { mutableStateOf<List<TextRun>>(emptyList()) }
    var runsMain by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    fun pick(f: String) {
        family = f
        val ex = TestExamples.build(
            f, families, { core.scriptOfFamily(it) }, { core.sentences.example(it) }, { core.sentences.short(it) },
            preferred = listOf(Locale.getDefault().language) + families.sortedByDescending { core.settings.familyUse(it) },
        )
        text = ex ?: ""
        noExample = ex == null
        result = null; error = null; live = null; runs = emptyList()
    }
    val handed by TestInput.pending.collectAsState()
    LaunchedEffect(handed, families) {
        val h = handed ?: return@LaunchedEffect
        if (families.isEmpty()) return@LaunchedEffect
        if (h.first in families) family = h.first
        text = h.second; noExample = false; result = null; error = null; live = null; runs = emptyList()
        TestInput.pending.value = null
    }
    LaunchedEffect(families) {
        if (families.isNotEmpty() && family !in families) {
            val sys = Locale.getDefault().language
            pick(if (sys in families) sys else families.first())
        } else if (families.isEmpty()) family = ""
    }

    if (families.isEmpty()) {
        EmptyTab(
            if (!status.ready) "Loading voices..." else "No voices to test yet",
            "Download a voice in the Catalog, then type or paste any text here and hear how Calliope reads it.",
            "Open the Catalog", enabled = status.ready,
        ) { nav.openCatalog(null) }
        return
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // One row that scrolls sideways (Tears' choice over wrapping lines)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            families.forEach { f ->
                CChip(languageLabel(f, voices), selected = f == family, onClick = { if (job == null) pick(f) }, dot = langColor(f))
            }
        }
        val runColors = runs.associate { it.family to langColor(it.family) }
        OutlinedTextField(
            value = text, onValueChange = { text = it; runs = emptyList() }, modifier = Modifier.fillMaxWidth(), minLines = 4,
            shape = RoundedCornerShape(22.dp),
            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 16.sp, lineHeight = 24.sp, color = c.text),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = c.card, unfocusedContainerColor = c.card,
                focusedBorderColor = c.tabTest.copy(alpha = 0.6f), unfocusedBorderColor = c.outline, cursorColor = c.tabTest,
            ),
            // Runs in the colour of their voice's language, the word being spoken highlighted
            visualTransformation = testTextStyle(runs, runsMain, runColors, spoken, c.highlight),
            placeholder = if (noExample) ({ Text("No example for this language - type your own text") }) else null,
            supportingText = if (noExample && text.isEmpty()) ({ Text("No example for this language - type your own text") }) else null,
        )
        if (runs.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                runs.distinctBy { it.voice }.forEach { r ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Dot(langColor(r.family), 8.dp)
                        Secondary("${r.family} ${r.voice.substringAfter('-').substringBefore('-')}")
                    }
                }
            }
        } else {
            Secondary("Main language: the language a reader app would ask for. Tap a language to load its example.")
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CircleIconButton(CIcons.Stop, "Stop", enabled = job != null, size = 52.dp, tint = c.text, onClick = { player.stopNow(); job?.cancel() })
            GradientButton("Speak", icon = CIcons.Play, modifier = Modifier.weight(1f),
                enabled = job == null && family.isNotEmpty() && text.isNotBlank(), onClick = {
                    error = null; result = null; live = "Synthesizing..."
                    job = scope.launch {
                        try {
                            val plan = player.plan(text, family) ?: throw IllegalStateException("no voice for $family")
                            runsMain = plan.main.family
                            runs = plan.pieces.mapNotNull { pp ->
                                val src = pp.piece.source ?: return@mapNotNull null
                                src.span(0, src.length)?.let { TextRun(it, pp.voice.family, pp.voice.key) }
                            }
                            val r = player.play(plan, onLoadStart = { keys -> live = "Loading voice ${keys.joinToString()}..." },
                                onWord = { spoken = it }) { ms -> live = "First audio after $ms ms, playing..." }
                            resultPss = withContext(Dispatchers.IO) { Memory.pssKb() } / 1024
                            resultVoices = plan.voiceKeys.size
                            result = r
                            live = null
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            live = "Stopped"
                        } catch (e: Exception) {
                            error = e.message ?: e.toString(); live = null
                        } finally {
                            job = null
                        }
                    }
                })
        }
        live?.let { Secondary(it) }
        error?.let { Secondary(it, color = c.delete) }
        result?.let { r -> MeasuredCard(r, resultPss, resultVoices) }
        Secondary("Example sentences: Piper test sentences (rhasspy/piper-samples), mostly from Wikipedia, CC BY-SA 4.0.")
    }
}

@Composable
private fun MeasuredCard(r: TestResult, pssMb: Long, voicesUsed: Int) {
    val c = C.colors
    CCard {
        CardTitle("Measured", c.tabTest)
        Row {
            Metric("First audio", "${r.firstAudioMs} ms", c.info, Modifier.weight(1f))
            Metric("RTF", "%.2f".format(Locale.US, r.rtf), c.green, Modifier.weight(1f))
            Metric("Memory", if (pssMb >= 0) "$pssMb MB" else "-", c.primary, Modifier.weight(1f))
        }
        Row {
            Metric("Text analysis", "%.1f ms".format(Locale.US, r.planMs), c.text, Modifier.weight(1f))
            Metric("Langid calls", "${r.detectCalls}", c.text, Modifier.weight(1f))
            Metric("Voices used", "$voicesUsed", c.text, Modifier.weight(1f))
        }
        Secondary(firstAudioLine(r))
        Secondary("Synthesis: ${r.synthMs} ms for ${r.audioMs} ms of audio (RTF ${"%.3f".format(Locale.US, r.rtf)}), output ${r.outRate} Hz, " +
            "language detection ${r.detectUs} us")
        Text("Pieces", color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        r.pieces.forEach { Secondary(it) }
    }
}

@Composable
private fun Metric(label: String, value: String, color: Color, modifier: Modifier) {
    Column(modifier) {
        Secondary(label)
        Text(value, color = color, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Empty state of a tab: icon, title, text and one button. */
@Composable
fun EmptyTab(title: String, text: String, button: String, enabled: Boolean = true, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Spacer(Modifier.height(24.dp))
        AppIcon(96.dp, 26.dp, glow = true)
        Spacer(Modifier.height(4.dp))
        CenteredTitle(title)
        Text(text, color = C.colors.textSecondary, fontSize = 15.sp, lineHeight = 22.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        GradientButton(button, onClick, enabled = enabled, modifier = Modifier.fillMaxWidth())
    }
}

/** Colours each run by its language (the main language keeps the text colour) and highlights the spoken word. */
private fun testTextStyle(
    runs: List<TextRun>, main: String, colors: Map<String, Color>, spoken: IntRange?, highlight: Color,
) = androidx.compose.ui.text.input.VisualTransformation { t ->
    val b = androidx.compose.ui.text.AnnotatedString.Builder(t)
    for (r in runs) {
        if (r.family == main) continue
        val col = colors[r.family] ?: continue
        if (r.range.first >= 0 && r.range.last < t.length && r.range.first <= r.range.last) {
            b.addStyle(androidx.compose.ui.text.SpanStyle(color = col), r.range.first, r.range.last + 1)
        }
    }
    if (spoken != null && spoken.first >= 0 && spoken.last < t.length) {
        b.addStyle(androidx.compose.ui.text.SpanStyle(background = highlight), spoken.first, spoken.last + 1)
    }
    androidx.compose.ui.text.input.TransformedText(b.toAnnotatedString(), androidx.compose.ui.text.input.OffsetMapping.Identity)
}

/** "Български (Bulgarian)": native name + English name of an installed language. */
fun languageLabel(family: String, voices: List<com.nikakvo.calliope.engine.VoiceInfo>): String {
    val loc = Locale(family)
    val english = voices.firstOrNull { it.family == family }?.languageName?.takeIf { it.isNotEmpty() } ?: loc.getDisplayLanguage(Locale.ENGLISH)
    val native = loc.getDisplayLanguage(loc).replaceFirstChar { it.titlecase(loc) }
    return if (native.isEmpty() || native.equals(english, true) || native == family) english else "$native ($english)"
}
