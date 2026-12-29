// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nikakvo.calliope.ttsservice.CalliopeCore
import com.nikakvo.calliope.ttsservice.catalog.AppCheck
import com.nikakvo.calliope.ttsservice.catalog.AppRelease
import com.nikakvo.calliope.ttsservice.catalog.UpdateCheckJob
import com.nikakvo.calliope.ttsservice.catalog.UpdateKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
fun SettingsTab(core: CalliopeCore, nav: Nav) {
    val c = C.colors
    val s = core.settings
    val scope = rememberCoroutineScope()
    val appUpd by core.appUpdates.state.collectAsState()
    var threads by remember { mutableFloatStateOf(s.threads.toFloat()) }
    var warm by remember { mutableFloatStateOf(s.warmVoices.toFloat()) }
    var shortRun by remember { mutableFloatStateOf(s.minForeignWords.toFloat()) }
    var speed by remember { mutableFloatStateOf(s.speedFactor) }
    var pitch by remember { mutableFloatStateOf(s.pitchFactor) }
    var pause by remember { mutableFloatStateOf(s.sentencePauseMs.toFloat()) }
    var metrics by remember { mutableStateOf(s.metricsLog) }
    var detect by remember { mutableStateOf(s.detectLanguages) }
    var glasEnglish by remember { mutableStateOf(s.mainReadsEnglish) }
    val installedVoices by core.voices.collectAsState()
    val dictEntries by core.dictionary.entries.collectAsState()
    val ctx = LocalContext.current
    val version = core.appUpdates.currentVersion

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        appUpd.available?.let { AppUpdateCard(it, version) }
        BackgroundStatusCard()

        CCard {
            CardTitle("Reading")
            SliderRow("Speed", "x${"%.2f".format(Locale.US, speed)}", "On top of the speed the app asks for.", speed, 0.5f..2f, 29) {
                speed = it; s.speedFactor = it
            }
            SliderRow("Pitch", "x${"%.2f".format(Locale.US, pitch)}", "On top of the pitch the app asks for.", pitch, 0.5f..2f, 29) {
                pitch = it; s.pitchFactor = it
            }
            SliderRow("Pause after a sentence", "${pause.toInt()} ms", "At normal speed.", pause, 0f..1000f, 19) {
                pause = it; s.sentencePauseMs = it.toInt()
            }
            SwitchRow(
                "Detect languages inside text",
                "Reads an English quote in a Spanish book, or a Russian phrase in a Bulgarian one, with the voice of its language.",
                detect,
                { detect = it; s.detectLanguages = it; if (it) core.scope.launch { core.languageId.ensureLoaded() } },
            )
            if (installedVoices.any { it.alsoReads.isNotEmpty() }) SwitchRow(
                "Glas BG reads English itself",
                "Glas BG 3 and 3 Fast keep their own voice for English inside Bulgarian text. Off: your English voice reads it.",
                glasEnglish,
                { glasEnglish = it; s.mainReadsEnglish = it },
            )
            if (!detect) SliderRow(
                "Foreign words read by their own voice from", "${shortRun.toInt()} words",
                "Shorter runs in another script are read by the main voice.", shortRun, 1f..10f, 8,
            ) { shortRun = it; s.minForeignWords = it.toInt() }
        }

        CCard {
            CardTitle("Engine", c.tabTest)
            SliderRow("Synthesis threads", "${threads.toInt()}", "Reloads the voices. Default 5.", threads, 1f..8f, 6, accent = c.tabTest) { threads = it }
            if (threads.toInt() != s.threads) {
                Pill("Apply and reload voices", { s.threads = threads.toInt(); scope.launch { core.reload() } }, style = PillStyle.TONAL)
            }
            SliderRow(
                "Warm limit", "${warm.toInt()}",
                "Voices that can stay loaded (Load on the voice cards). Each needs 100+ MB of RAM; lowering it unloads the voices loaded last.",
                warm, 1f..8f, 6, accent = c.tabTest,
            ) { warm = it }
            if (warm.toInt() != s.warmVoices) {
                Pill("Apply warm limit", { s.warmVoices = warm.toInt(); scope.launch { core.reload() } }, style = PillStyle.TONAL)
            }
            SwitchRow("Log measurements", "First audio and timing of every utterance, in the app's files.", metrics,
                { metrics = it; s.metricsLog = it }, accent = c.tabTest)
        }

        DownloadSettings(core)

        CCard {
            CardTitle("Appearance")
            Text("Theme", color = c.text, fontSize = 16.sp)
            Secondary("System follows the phone's dark mode setting.")
            Segmented(listOf(0 to "System", 1 to "Dark", 2 to "Light"), ThemeMode.mode) {
                s.themeMode = it; ThemeMode.mode = it; AppNightMode.apply(ctx, it)
            }
        }

        CCard(padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 6.dp)) {
            val langs = dictEntries.map { it.language }.distinct().sorted()
            NavRow(
                CIcons.Book, c.orange, "Pronunciation dictionary",
                if (dictEntries.isEmpty()) "No words yet" else "${dictEntries.size} word${if (dictEntries.size == 1) "" else "s"} - " +
                    langs.joinToString(", ") { Locale(it).getDisplayLanguage(Locale.ENGLISH).ifEmpty { it } },
            ) { nav.screen = Screen.DICTIONARY }
            NavRow(CIcons.Gauge, Color(0xFFFF7FBF).let { if (c.dark) it else Color(0xFFB1306B) }, "Benchmark",
                "Load time, first audio, RTF, memory, heat") { nav.screen = Screen.BENCHMARK }
            NavRow(CIcons.Info, c.tabTest, "About & licenses",
                "Calliope $version - GPL-3.0-or-later" + if (appUpd.available != null) " - update available" else "") { nav.screen = Screen.ABOUT }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun DownloadSettings(core: CalliopeCore) {
    val c = C.colors
    val s = core.settings
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val catalogState by core.catalog.state.collectAsState()
    var wifiOnly by remember { mutableStateOf(s.wifiOnly) }
    var autoCheck by remember { mutableStateOf(s.autoCheck) }
    var appCheck by remember { mutableStateOf(s.appUpdateCheck) }
    var interval by remember { mutableIntStateOf(s.checkIntervalHours) }
    var checkMsg by remember { mutableStateOf<String?>(null) }
    CCard {
        CardTitle("Downloads and updates", c.tabCatalog)
        SwitchRow(
            "Download voices only on Wi-Fi",
            "Voices and voice update checks wait for Wi-Fi. The catalog list and samples (small) also load on mobile data.",
            wifiOnly, { wifiOnly = it; s.wifiOnly = it; core.downloads.rescheduleAll(); UpdateCheckJob.sync(ctx) }, accent = c.tabCatalog,
        )
        SwitchRow(
            "Check for voice updates",
            "Asks Hugging Face for the repo commit; the voice list is fetched only when it changed.",
            autoCheck, { autoCheck = it; s.autoCheck = it; UpdateCheckJob.sync(ctx) }, accent = c.tabCatalog,
        )
        if (autoCheck) {
            Segmented(listOf(12 to "12 hours", 24 to "Daily", 168 to "Weekly"), interval) {
                interval = it; s.checkIntervalHours = it; UpdateCheckJob.sync(ctx)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Secondary(
                "Last check: ${ago(catalogState.checkedAt)}" + (catalogState.catalog?.let { "\ncommit ${it.sha.take(7)}" } ?: "") +
                    (catalogState.error?.let { "\nfailed: $it" } ?: ""),
                Modifier.weight(1f),
            )
            Pill(if (catalogState.refreshing) "Checking..." else "Check now", enabled = !catalogState.refreshing, onClick = {
                scope.launch {
                    checkMsg = try {
                        val cat = core.catalog.refresh()
                        val n = withContext(Dispatchers.IO) {
                            core.catalog.installedRefs().count { cat.diff(it).kind != UpdateKind.NONE }
                        }
                        if (n == 0) "All installed voices are up to date." else "$n installed voice(s) differ from the catalog - see the Voices tab."
                    } catch (e: Exception) { "Check failed: ${e.message}" }
                }
            })
        }
        checkMsg?.let { Secondary(it) }
        SwitchRow(
            "Check for app updates",
            "Asks GitHub once a day for a newer Calliope (a few KB, also on mobile data).",
            appCheck, { appCheck = it; s.appUpdateCheck = it; UpdateCheckJob.sync(ctx) }, accent = c.tabCatalog,
        )
    }
}

/** Segmented button (12 hours / Daily / Weekly). */
@Composable
private fun <T> Segmented(options: List<Pair<T, String>>, selected: T, onPick: (T) -> Unit) {
    val c = C.colors
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(Color.Transparent)
            .padding(0.dp),
    ) {
        options.forEachIndexed { i, (v, label) ->
            val sel = v == selected
            val shape = when (i) {
                0 -> RoundedCornerShape(topStart = 14.dp, bottomStart = 14.dp)
                options.lastIndex -> RoundedCornerShape(topEnd = 14.dp, bottomEnd = 14.dp)
                else -> RoundedCornerShape(0.dp)
            }
            Surface(
                onClick = { onPick(v) }, shape = shape, color = if (sel) (if (c.dark) Color(0xFF1E3354) else Color(0xFFDDEBFF)) else Color.Transparent,
                border = BorderStroke(1.dp, c.outlineStrong), modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.height(48.dp)) {
                    Text(label, color = if (sel) (if (c.dark) Color(0xFFDCEBFF) else Color(0xFF16406E)) else c.text,
                        fontSize = 14.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
    }
}

/** A newer Calliope on GitHub: version, short release notes, button to the release page. */
@Composable
fun AppUpdateCard(r: AppRelease, current: String) {
    val c = C.colors
    val ctx = LocalContext.current
    CCard(outline = c.info.copy(alpha = 0.6f)) {
        CardTitle("App update", c.info)
        Text("Calliope ${r.version} is available", color = c.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        val released = runCatching { day(java.time.Instant.parse(r.publishedAt).toEpochMilli()) }.getOrNull()
        Secondary((released?.let { "Released $it - " } ?: "") + "installed: $current")
        if (r.notes.isNotBlank()) Text(markdown(r.notes, maxLines = 12, c), color = c.text, fontSize = 13.5.sp, lineHeight = 19.sp)
        Pill("Open release page", style = PillStyle.INFO, onClick = {
            try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(r.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
        })
    }
}

/**
 * Small markdown renderer for release notes: headings, bullets, **bold**, `code` and
 * [links](url) as their text. Long notes are cut after [maxLines] lines.
 */
fun markdown(src: String, maxLines: Int, c: CalliopeColors): AnnotatedString = buildAnnotatedString {
    val lines = src.replace("\r", "").lines().map { it.trimEnd() }.dropWhile { it.isBlank() }
    var shown = 0
    var prevBlank = false
    for (raw in lines) {
        if (shown >= maxLines) { append("..."); break }
        if (raw.isBlank()) { if (!prevBlank && shown > 0) append("\n"); prevBlank = true; continue }
        prevBlank = false
        if (shown > 0 && !endsWithNewline()) append("\n")
        val t = raw.trimStart()
        when {
            t.startsWith("#") -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { inline(t.trimStart('#').trim(), c) }
            t.startsWith("- ") || t.startsWith("* ") -> { append("\u2022 "); inline(t.drop(2), c) }
            else -> inline(t, c)
        }
        shown++
    }
}

private fun AnnotatedString.Builder.endsWithNewline(): Boolean = length > 0 && toAnnotatedString().text.endsWith("\n")

private val inlineRe = Regex("\\*\\*(.+?)\\*\\*|`([^`]+)`|\\[([^\\]]+)]\\(([^)]+)\\)")

private fun AnnotatedString.Builder.inline(s: String, c: CalliopeColors) {
    var i = 0
    for (m in inlineRe.findAll(s)) {
        append(s.substring(i, m.range.first))
        when {
            m.groups[1] != null -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(m.groupValues[1]) }
            m.groups[2] != null -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(m.groupValues[2]) }
            else -> withStyle(SpanStyle(color = c.primary)) { append(m.groupValues[3]) }
        }
        i = m.range.last + 1
    }
    append(s.substring(i))
}

// ---- About ------------------------------------------------------------------------

@Composable
fun AboutScreen(core: CalliopeCore, nav: Nav) {
    val c = C.colors
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val st by core.appUpdates.state.collectAsState()
    val version = core.appUpdates.currentVersion
    fun open(url: String) = try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        CCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(88.dp, 22.dp)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Calliope $version", color = c.name, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    Secondary("Offline text-to-speech engine for Piper, TinyVoca, Kitten and Glas BG voices.")
                }
            }
            Secondary(
                "GPL-3.0-or-later. Built on Piper (libpiper), espeak-ng, ONNX Runtime and fastText. " +
                    "Each voice has its own license (see the voice's model card). Calliope connects only to Hugging Face " +
                    "(voice catalog and downloads) and GitHub (some of the voices, new app releases).",
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Developed by Tears Burn - ", color = c.text, fontSize = 14.sp)
                Text(
                    "github.com/nikakvo", color = c.primary, fontSize = 14.sp, textDecoration = TextDecoration.Underline,
                    modifier = Modifier.clickable(role = Role.Button, onClickLabel = "Open github.com/nikakvo in the browser") { open("https://github.com/nikakvo") }
                        .padding(vertical = 12.dp),
                )
            }
        }
        CCard(padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 6.dp)) {
            NavRow(CIcons.Book, c.tabTest, "Licenses", "Every component and installed voice") { nav.screen = Screen.LICENSES }
        }
        st.available?.let { AppUpdateCard(it, version) }
        CCard {
            CardTitle("App updates", c.info)
            Secondary("Asks GitHub for the latest release of ${st.repo}. Calliope never installs anything itself.")
            val line = when (val r = st.last) {
                null -> "Not checked yet."
                is AppCheck.UpToDate -> "Up to date (${r.latest})"
                is AppCheck.Available -> "Calliope ${r.release.version} is available"
                AppCheck.NoRelease -> "No release published yet"
                is AppCheck.Failed -> "Check failed: ${r.message}"
            }
            Text(line, color = when (st.last) {
                is AppCheck.Failed -> c.delete
                is AppCheck.Available -> c.info
                is AppCheck.UpToDate -> c.green
                else -> c.text
            }, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            if (st.checkedAt > 0) Secondary("Last check: ${ago(st.checkedAt)}")
            Pill(if (st.checking) "Checking..." else "Check for new release", enabled = !st.checking, style = PillStyle.TONAL,
                onClick = { scope.launch { core.appUpdates.check() } })
        }
        Spacer(Modifier.height(8.dp))
    }
}
