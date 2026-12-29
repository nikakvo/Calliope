// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.sp
import com.nikakvo.calliope.ttsservice.catalog.CatalogLanguage
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nikakvo.calliope.ttsservice.CalliopeCore
import com.nikakvo.calliope.ttsservice.catalog.CatalogVoice
import com.nikakvo.calliope.ttsservice.catalog.DlPhase
import com.nikakvo.calliope.ttsservice.catalog.DownloadState
import com.nikakvo.calliope.ttsservice.catalog.HfClient
import com.nikakvo.calliope.ttsservice.catalog.ModelCard
import com.nikakvo.calliope.ttsservice.catalog.Net
import com.nikakvo.calliope.ttsservice.catalog.NetState
import com.nikakvo.calliope.ttsservice.catalog.UpdateKind
import com.nikakvo.calliope.ttsservice.catalog.VoiceCollection
import androidx.activity.compose.BackHandler
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun mb(bytes: Long): String = String.format(Locale.US, "%.1f MB", bytes / 1_048_576.0)

/** Date and time in a fixed English format: the UI is English whatever the phone language is. */
fun dateTime(ms: Long): String = SimpleDateFormat("d MMM yyyy, HH:mm", Locale.ENGLISH).format(Date(ms))

fun ago(ms: Long): String = if (ms <= 0) "never" else dateTime(ms)

/** A date in the same fixed English format as the "checked" line. */
fun day(ms: Long): String = SimpleDateFormat("d MMM yyyy", Locale.ENGLISH).format(Date(ms))

/** Short line for a running or finished download (real byte counts only). */
fun downloadLine(s: DownloadState): String = when (s.phase) {
    DlPhase.QUEUED -> "Queued" + if (s.bytesDone > 0) " - ${mb(s.bytesDone)} of ${mb(s.bytesTotal)} already here" else ""
    DlPhase.WAITING_NETWORK -> "${s.error ?: "Waiting for network"} - ${mb(s.bytesDone)} of ${mb(s.bytesTotal)}"
    DlPhase.DOWNLOADING -> "Downloading ${mb(s.bytesDone)} of ${mb(s.bytesTotal)} (${s.bytesDone * 100 / maxOf(1, s.bytesTotal)}%)"
    DlPhase.VERIFYING -> "Verifying - ${mb(s.bytesDone)} of ${mb(s.bytesTotal)}"
    DlPhase.INSTALLING -> "Installing"
    DlPhase.DONE -> "Done: ${s.result ?: "installed"}"
    DlPhase.FAILED -> "Failed: ${s.error ?: "unknown error"}"
}

@Composable
fun DownloadProgress(s: DownloadState, onCancel: (() -> Unit)? = null) {
    val c = C.colors
    if (s.active && s.bytesTotal > 0) {
        val track = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp))
        if (s.phase == DlPhase.INSTALLING) LinearProgressIndicator(track, color = c.tabCatalog, trackColor = c.tonal)
        else LinearProgressIndicator(progress = { s.bytesDone.toFloat() / s.bytesTotal }, modifier = track,
            color = c.tabCatalog, trackColor = c.tonal, drawStopIndicator = {})
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Secondary(downloadLine(s), Modifier.weight(1f), color = if (s.phase == DlPhase.FAILED) c.delete else c.textSecondary)
        if (onCancel != null && s.active) {
            Text("Cancel", color = c.delete, fontSize = 13.5.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.clickable(role = Role.Button, onClick = onCancel).padding(horizontal = 6.dp, vertical = 12.dp))
        }
    }
}

/** [Nav.catalogSection]: the voices of all collections, by language. */
private const val ALL_LANGUAGES = "ALL_LANGUAGES"

private enum class CatalogFilter { ALL, INSTALLED, UPDATES }

@Composable
fun CatalogTab(core: CalliopeCore, samples: SamplePlayer, beforeDownload: () -> Unit, nav: Nav) {
    val c = C.colors
    val catalogState by core.catalog.state.collectAsState()
    val voices by core.voices.collectAsState()
    val downloads by core.downloads.states.collectAsState()
    val updates by core.catalog.updates.collectAsState()
    val pending by core.pending.collectAsState()
    val sample by samples.state.collectAsState()
    val storeVersion by core.storeVersion.collectAsState()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(CatalogFilter.ALL) }
    var expandedLangs by rememberSaveable { mutableStateOf("") }
    var expandedVoice by rememberSaveable { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val expanded = expandedLangs.split(',').filter { it.isNotEmpty() }.toSet()
    fun toggle(f: String) { expandedLangs = (if (f in expanded) expanded - f else expanded + f).joinToString(",") }

    LaunchedEffect(Unit) {
        val st = core.catalog.state.value
        if (st.catalog == null || System.currentTimeMillis() - st.checkedAt > 3_600_000L) {
            try { core.catalog.refresh() } catch (_: Exception) {}
        }
    }
    val catalog = catalogState.catalog
    // Opened from the empty state for one language: show it, opened
    LaunchedEffect(nav.catalogFocus, catalog) {
        val f = nav.catalogFocus ?: return@LaunchedEffect
        val lang = catalog?.languages(emptySet())?.firstOrNull { it.family == f } ?: return@LaunchedEffect
        query = lang.nameEnglish.ifEmpty { f }
        filter = CatalogFilter.ALL
        expandedLangs = f
        nav.catalogFocus = null
    }
    // catalog key -> installed key (follows renames through aliases)
    val installedByCatalog = remember(voices, catalog, storeVersion) {
        if (catalog == null) emptyMap() else core.catalog.installedRefs().mapNotNull { r ->
            (catalog.resolve(r.catalogKey) ?: catalog.resolve(r.key))?.let { it.key to r.key }
        }.toMap()
    }
    // Skipped versions ("Keep old") and downloaded updates waiting for a choice are not available updates
    val realUpdates = updates.filterValues {
        it.kind != UpdateKind.NONE && it.kind != UpdateKind.REMOVED && !it.skipped && it.installedKey !in pending
    }
    // Search and the Installed / Updates filters look into all sections
    val everywhere = query.isNotBlank() || filter != CatalogFilter.ALL
    val section = VoiceCollection.entries.firstOrNull { it.name == nav.catalogSection }.takeIf { !everywhere }
    val showSections = !everywhere && nav.catalogSection == null
    val allLangs = remember(catalog, query, installedByCatalog, section) {
        catalog?.languages(installedByCatalog.keys, query, section) ?: emptyList()
    }
    BackHandler(everywhere || nav.catalogSection != null) {
        if (everywhere) { query = ""; filter = CatalogFilter.ALL } else nav.catalogSection = null
    }
    val langs = when (filter) {
        CatalogFilter.ALL -> allLangs
        CatalogFilter.INSTALLED -> allLangs.mapNotNull { l -> l.voices.filter { it.key in installedByCatalog }.takeIf { it.isNotEmpty() }?.let { l.copy(voices = it) } }
        CatalogFilter.UPDATES -> allLangs.mapNotNull { l ->
            l.voices.filter { v -> installedByCatalog[v.key]?.let { it in realUpdates } == true }.takeIf { it.isNotEmpty() }?.let { l.copy(voices = it) }
        }
    }

    if (catalog == null) {
        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (catalogState.refreshing || catalogState.error == null) {
                CCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(Modifier.size(22.dp), color = c.tabCatalog, strokeWidth = 2.5.dp)
                        Text("Loading the voice catalog...", color = c.text, fontSize = 15.sp)
                    }
                    Secondary("The voices come from Hugging Face and GitHub: Piper (mostly rhasspy/piper-voices), Glas BG (monydochev), TinyVoca (several authors) and Kitten TTS 2 (KittenML).")
                }
            } else {
                CCard(outline = c.orange.copy(alpha = 0.5f)) {
                    CardTitle("No voice catalog", c.orange)
                    Text("The list of voices could not be loaded. Check the internet connection and try again.", color = c.text, fontSize = 15.sp)
                    Secondary("Error: ${catalogState.error}")
                    Pill("Retry", style = PillStyle.TONAL, onClick = { scope.launch { try { core.catalog.refresh() } catch (_: Exception) {} } })
                }
            }
        }
        return
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        val nLangs = remember(catalog) { catalog.voices.map { it.family }.distinct().size }
        OutlinedTextField(
            value = query, onValueChange = { query = it }, singleLine = true,
            placeholder = { Text("Search ${catalog.voices.size} voices, $nLangs languages", color = c.textSecondary) },
            leadingIcon = { Icon(CIcons.Search, contentDescription = null, tint = c.tabCatalog) },
            trailingIcon = if (query.isNotEmpty()) ({
                IconButton(onClick = { query = "" }) { Icon(CIcons.Close, contentDescription = "Clear search", tint = c.textSecondary) }
            }) else null,
            shape = RoundedCornerShape(50),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = c.card, unfocusedContainerColor = c.card,
                focusedBorderColor = c.tabCatalog.copy(alpha = 0.6f), unfocusedBorderColor = c.outline, cursorColor = c.tabCatalog,
            ),
            modifier = Modifier.fillMaxWidth().padding(top = 14.dp).heightIn(min = 48.dp),
        )
        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CChip("All", filter == CatalogFilter.ALL, { filter = CatalogFilter.ALL })
            CChip("Installed ${installedByCatalog.size}", filter == CatalogFilter.INSTALLED, { filter = CatalogFilter.INSTALLED })
            CChip("Updates ${realUpdates.size}", filter == CatalogFilter.UPDATES, { filter = CatalogFilter.UPDATES },
                dot = if (realUpdates.isNotEmpty()) c.info else null)
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
            Secondary(
                "Catalog commit ${catalog.sha.take(7)} - checked ${ago(catalogState.checkedAt)}" +
                    (catalogState.error?.let { "\nLast check failed: $it" } ?: ""),
                Modifier.weight(1f), color = if (catalogState.error != null) c.onWarn else c.textSecondary,
            )
            LinkText(if (catalogState.refreshing) "Checking..." else "Refresh", {
                if (!catalogState.refreshing) scope.launch { message = try { core.catalog.refresh(); null } catch (e: Exception) { "Check failed: ${e.message}" } }
            }, color = c.tabCatalog)
        }
        message?.let { Secondary(it, color = c.primary) }

        if (!everywhere && nav.catalogSection != null) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClickLabel = "All sections") { nav.catalogSection = null }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(CIcons.Back, contentDescription = "Back to all sections", tint = c.tabCatalog, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(12.dp))
                Text(section?.title ?: "All languages", color = c.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        if (showSections) {
            LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item { Spacer(Modifier.height(2.dp)) }
                items(VoiceCollection.entries.filter { s -> catalog.voices.any { it.collection == s } }, key = { it.name }) { s ->
                    val list = catalog.voices.filter { it.collection == s }
                    SectionCard(
                        s.title, s.about, list, list.count { it.key in installedByCatalog },
                        list.count { v -> installedByCatalog[v.key]?.let { it in realUpdates } == true },
                    ) { nav.catalogSection = s.name }
                }
                item(key = ALL_LANGUAGES) {
                    SectionCard("All languages", "The voices of all sections together, by language.", catalog.voices, 0, 0) { nav.catalogSection = ALL_LANGUAGES }
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
            return@Column
        }

        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { Spacer(Modifier.height(2.dp)) }
            if (langs.isEmpty()) item {
                Secondary(when (filter) {
                    CatalogFilter.INSTALLED -> "No installed voice matches."
                    CatalogFilter.UPDATES -> "No updates for the installed voices."
                    else -> "No language or voice matches \"$query\"."
                })
            }
            items(langs, key = { it.family }) { lang ->
                val open = lang.family in expanded || ((query.isNotBlank() || section != null) && langs.size == 1)
                LanguageCard(lang, open, onToggle = { toggle(lang.family) }) {
                    lang.voices.forEach { v ->
                        HorizontalDivider(color = c.divider)
                        val installedKey = installedByCatalog[v.key]
                        CatalogVoiceRow(
                            core, v, catalog.sha, installedKey, catalogState.modelDates[v.key],
                            showCollection = section == null,
                            update = installedKey?.let { updates[it] }?.kind,
                            skipped = installedKey?.let { updates[it] }?.skipped == true,
                            waitsForChoice = installedKey != null && installedKey in pending,
                            download = downloads[installedKey ?: v.key],
                            expanded = expandedVoice == v.key,
                            onToggle = { expandedVoice = if (expandedVoice == v.key) null else v.key },
                            samples = samples, sample = sample,
                            onDownload = {
                                beforeDownload()
                                message = try {
                                    core.downloads.enqueueInstall(v, catalog.sha)
                                    if (core.settings.wifiOnly && Net.state(ctx) != NetState.UNMETERED) "${v.key}: waits for Wi-Fi (Wi-Fi only is on)" else null
                                } catch (e: Exception) {
                                    "Cannot start the download: ${e.message}"
                                }
                            },
                            onUpdate = {
                                val u = installedKey?.let { updates[it] } ?: return@CatalogVoiceRow
                                beforeDownload()
                                message = try { core.downloads.enqueueUpdate(u, catalog.sha); null } catch (e: Exception) { "Cannot start: ${e.message}" }
                            },
                        )
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun SectionCard(title: String, about: String, voices: List<CatalogVoice>, installed: Int, updates: Int, onOpen: () -> Unit) {
    val c = C.colors
    val families = voices.map { it.family }.distinct()
    CCard(padding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Open", onClick = onOpen).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, color = c.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Secondary(about)
                val language = if (families.size == 1) voices.first().nameEnglish else "${families.size} languages"
                Secondary("$language - ${voices.size} voice${if (voices.size == 1) "" else "s"}", color = c.tabCatalog)
                if (installed > 0) Secondary("$installed installed", color = c.green)
                if (updates > 0) Secondary("$updates update${if (updates == 1) "" else "s"} available", color = c.info)
            }
            Spacer(Modifier.width(10.dp))
            Icon(CIcons.ChevronRight, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(22.dp))
        }
    }
}

@Composable
private fun LanguageCard(lang: CatalogLanguage, open: Boolean, onToggle: () -> Unit, content: @Composable () -> Unit) {
    val c = C.colors
    CCard(padding = androidx.compose.foundation.layout.PaddingValues(0.dp), outline = if (open) c.outlineStrong else null) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = if (open) "Collapse" else "Expand", onClick = onToggle)
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CodeBadge(lang.family)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = c.text)) { append(lang.nameEnglish.ifEmpty { lang.family }) }
                    if (lang.nameNative.isNotEmpty() && lang.nameNative != lang.nameEnglish) {
                        withStyle(SpanStyle(color = c.textSecondary)) { append(" - ${lang.nameNative}") }
                    }
                }, fontSize = 16.sp)
                Secondary("${lang.voices.size} voice${if (lang.voices.size == 1) "" else "s"}")
            }
            Icon(if (open) CIcons.ChevronUp else CIcons.ChevronDown, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(22.dp))
        }
        if (open) Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 6.dp)) { content() }
    }
}

@Composable
private fun CatalogVoiceRow(
    core: CalliopeCore, v: CatalogVoice, sha: String, installedKey: String?, modelDate: Long?, showCollection: Boolean, update: UpdateKind?,
    skipped: Boolean, waitsForChoice: Boolean, download: DownloadState?,
    expanded: Boolean, onToggle: () -> Unit, samples: SamplePlayer, sample: SampleState,
    onDownload: () -> Unit, onUpdate: () -> Unit,
) {
    val c = C.colors
    var speaker by rememberSaveable(v.key) { mutableIntStateOf(0) }
    var pickSpeaker by remember { mutableStateOf(false) }
    var card by remember(v.key) { mutableStateOf<String?>(null) }
    var cardError by remember(v.key) { mutableStateOf<String?>(null) }
    if (expanded) {
        LaunchedEffect(v.key) {
            try { card = core.catalog.card(v, sha) } catch (e: Exception) { cardError = e.message ?: "cannot load" }
        }
    }
    // A downloaded update waiting for Keep new / Go back is not offered again
    val hasUpdate = installedKey != null && !waitsForChoice && update != null && update != UpdateKind.REMOVED && update != UpdateKind.NONE
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable(role = Role.Button, onClickLabel = "Details", onClick = onToggle)) {
                Text(buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = c.text)) { append(v.name) }
                    withStyle(SpanStyle(color = c.textSecondary)) { append(" - ${v.quality}") }
                }, fontSize = 15.sp)
                // Only real values: size, speakers, model date from Hugging Face when known
                val parts = listOfNotNull(
                    if (showCollection) v.collection.short else null,
                    mb(v.totalBytes),
                    if (v.numSpeakers > 1) "${v.numSpeakers} speakers" else null,
                    v.countryEnglish.takeIf { it.isNotEmpty() },
                    modelDate?.let { "model ${day(it)}" },
                )
                Secondary(parts.joinToString(" - "))
                // Speed on this phone, once the voice has been used
                installedKey?.let { k -> remember(k) { core.speeds.get(k) } }?.rtf?.takeIf { it > 0 }?.let {
                    Secondary("measured on this phone: ${"%.0f".format(Locale.US, 1 / it)}x real time")
                }
                v.glas?.newer?.let { Secondary("$it needs a newer Calliope", color = c.textSecondary) }
                when {
                    waitsForChoice -> Secondary("new version downloaded - compare it in Voices", color = c.info)
                    hasUpdate && skipped -> Secondary("newer version skipped", color = c.textSecondary)
                    hasUpdate -> Secondary("update available", color = c.info)
                    installedKey != null -> Secondary(if (installedKey != v.key) "installed as $installedKey" else "installed", color = c.green)
                }
            }
            // Glas BG: one sample with all speakers, from the voice's own repo
            val id = "${v.key}#$speaker"
            val playing = sample.id == id && sample.error == null
            CircleIconButton(
                if (playing) CIcons.Stop else CIcons.Play,
                if (playing) "Stop sample of ${v.name}" else "Play sample of ${v.name}",
                onClick = { if (playing) samples.stop() else samples.play(id, HfClient.fileUrl(v.sha.ifEmpty { sha }, v.samplePath(speaker), v.repo), v.sampleAsset(speaker)) },
                tint = c.primary,
            )
            when {
                download != null && download.active -> {}
                download != null && download.phase == DlPhase.FAILED -> Pill("Retry", style = PillStyle.TONAL, onClick = { core.downloads.retry(download.key) })
                hasUpdate -> Pill("Update", style = PillStyle.INFO, onClick = onUpdate)
                installedKey == null -> Pill("Download", style = PillStyle.TONAL, onClick = onDownload)
            }
        }
        if (belongsTo(sample.id, v.key)) {
            if (sample.loading) Secondary("Loading the sample...")
            sample.error?.let { Secondary(it, color = c.delete) }
        }
        download?.takeUnless { waitsForChoice && it.phase == DlPhase.DONE }?.let { d ->
            DownloadProgress(d, onCancel = if (d.active) ({ core.downloads.cancel(d.key) }) else null)
            if (d.phase == DlPhase.FAILED) LinkText("Discard", { core.downloads.cancel(d.key) }, color = c.delete)
        }
        if (expanded) {
            val lic = ModelCard.licenses(card)
            Secondary(
                when {
                    card != null && lic.isNotEmpty() -> "License: ${lic.joinToString("; ")}"
                    card != null -> "License: not stated in the model card"
                    cardError != null -> "License: model card not loaded ($cardError)"
                    else -> "License: loading the model card..."
                },
            )
            Secondary("${v.key} - ${v.languageLabel}")
            v.glas?.let { Secondary("${v.repo.substringAfter('/')} ${it.version} by Mony Dochev" + if (it.kind == com.nikakvo.calliope.engine.GlasKind.V2) "" else " - with English sounds") }
            v.tiny?.let {
                Secondary("${v.repo.substringAfter(':')} by ${it.credit}")
                if (it.note.isNotEmpty()) Secondary(it.note)
            }
            if (v.numSpeakers > 1 && v.glas == null) {
                LinkText("Sample speaker $speaker" + (v.speakers[speaker]?.let { " ($it)" } ?: "") + " - change", { pickSpeaker = true })
            }
            if (installedKey != null) Secondary("Manage it in the Voices tab.")
        }
    }
    if (pickSpeaker) {
        SpeakerDialog(v.numSpeakers, v.speakers, speaker, onDismiss = { pickSpeaker = false }) { speaker = it; pickSpeaker = false }
    }
}

private fun belongsTo(sampleId: String?, key: String) = sampleId?.startsWith("$key#") == true

@Composable
fun SpeakerDialog(count: Int, names: Map<Int, String>, selected: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Speaker ($count)") },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items((0 until count).toList()) { i ->
                    Text(
                        "$i" + (names[i]?.let { "  -  $it" } ?: "") + if (i == selected) "   (selected)" else "",
                        fontWeight = if (i == selected) FontWeight.Bold else FontWeight.Normal,
                        modifier = Modifier.fillMaxWidth().clickable { onPick(i) }.padding(vertical = 10.dp),
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
