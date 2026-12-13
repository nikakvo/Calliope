// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope

import java.util.Locale
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import com.nikakvo.calliope.ttsservice.LoadBadge
import com.nikakvo.calliope.ttsservice.VoiceCards
import com.nikakvo.calliope.ttsservice.catalog.CatalogState
import com.nikakvo.calliope.ttsservice.catalog.DlPhase
import com.nikakvo.calliope.ttsservice.catalog.ModelDates
import com.nikakvo.calliope.engine.VoiceMeta
import com.nikakvo.calliope.engine.VoiceInfo
import com.nikakvo.calliope.ttsservice.CalliopeCore
import com.nikakvo.calliope.ttsservice.SampleTexts
import com.nikakvo.calliope.ttsservice.catalog.ModelCard
import com.nikakvo.calliope.ttsservice.catalog.UpdateKind
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun updateLabel(k: UpdateKind): String = when (k) {
    UpdateKind.MODEL -> "Update available - new version (retrained model)"
    UpdateKind.CONFIG -> "Update available - settings file changed (model unchanged)"
    UpdateKind.CARD -> "Update available - model card changed"
    UpdateKind.REMOVED -> "No longer in the catalog - keeps working"
    UpdateKind.NONE -> ""
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun VoicesTab(core: CalliopeCore, samples: SamplePlayer, beforeDownload: () -> Unit, nav: Nav) {
    val c = C.colors
    val voices by core.voices.collectAsState()
    val status by core.status.collectAsState()
    val pending by core.pending.collectAsState()
    val updates by core.catalog.updates.collectAsState()
    val downloads by core.downloads.states.collectAsState()
    val catalogState by core.catalog.state.collectAsState()
    val loadTimes by core.loadTimes.collectAsState()
    val storeVersion by core.storeVersion.collectAsState()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf<VoiceInfo?>(null) }
    var speakerFor by remember { mutableStateOf<VoiceInfo?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    val kept by core.kept.collectAsState()
    val loadedIds by core.loadedIds.collectAsState()
    val loadingIds by core.loading.collectAsState()
    var limitMsg by remember { mutableStateOf<Pair<String, String>?>(null) }
    val sampler = remember { VoiceSampler(core, samples) }
    var sampleJob by remember { mutableStateOf<Job?>(null) }
    var sampleKey by remember { mutableStateOf<String?>(null) }
    var sampleInfo by remember { mutableStateOf<Map<String, String>>(emptyMap()) }

    // Sizes and licenses read from disk (refreshed when the voice list changes)
    val sizes = remember(voices, pending, refresh, storeVersion) { voices.associate { it.key to core.store.sizeOnDisk(it.key) } }
    val licenses = remember(voices, pending, refresh, storeVersion) { voices.associate { it.key to ModelCard.licenses(core.store.card(it.key)) } }
    val total = sizes.values.sum()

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
                    core.importVoice(key, ctx.contentResolver.openInputStream(model.first)!!, ctx.contentResolver.openInputStream(config.first)!!)
                }
                "Installed ${v.key} (${v.languageName}, ${v.sampleRate} Hz)."
            } catch (e: Exception) {
                "Import failed: ${e.message}"
            }
            busy = null
        }
    }

    if (voices.isEmpty()) {
        EmptyVoices(core, status.ready, status.error, busy, message, nav) { picker.launch(arrayOf("*/*")) }
        return
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 14.dp)) {
            Column(Modifier.weight(1f)) {
                Text("${voices.size} voice${if (voices.size == 1) "" else "s"} installed", color = c.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Secondary("${mb(total)} on this phone - warm limit ${status.warmLimit}")
            }
            Pill("Import", icon = CIcons.Import, iconTint = c.primary, enabled = busy == null, onClick = { picker.launch(arrayOf("*/*")) })
        }
        Secondary("Import: pick the .onnx and .onnx.json of a voice together.")
        // A downloaded update that waits for Keep new / Go back is not an available download
        val realUpdates = updates.values.filter {
            (it.kind == UpdateKind.MODEL || it.kind == UpdateKind.CONFIG || it.kind == UpdateKind.CARD) && it.installedKey !in pending && !it.skipped
        }
        val waiting = voices.count { it.key in pending }
        val headerParts = listOfNotNull(
            if (realUpdates.isNotEmpty() && catalogState.catalog != null) "${realUpdates.size} update${if (realUpdates.size == 1) "" else "s"} available" else null,
            if (waiting > 0) "$waiting waiting for your choice" else null,
        )
        if (headerParts.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(headerParts.joinToString(" - "), color = c.info, fontSize = 14.sp, modifier = Modifier.weight(1f))
                if (realUpdates.isNotEmpty() && catalogState.catalog != null) Pill("Update all", style = PillStyle.INFO, onClick = {
                    beforeDownload()
                    val sha = catalogState.catalog!!.sha
                    realUpdates.filter { downloads[it.installedKey]?.active != true && it.installedKey !in pending }
                        .forEach { core.downloads.enqueueUpdate(it, sha) }
                })
            }
        }
        busy?.let { Secondary(it, color = c.primary) }
        message?.let { Secondary(it, color = c.primary) }
        voices.groupBy { it.family }.forEach { (family, list) ->
            val lc = langColor(family)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(start = 4.dp, top = 6.dp)) {
                Dot(lc, 9.dp)
                Text(list.first().languageName, color = c.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            val chosen = remember(refresh, voices) { core.voiceForLanguage(family)?.key }
            list.forEach { v ->
                val upd = updates[v.key]
                val dl = downloads[v.key]
                val meta = remember(v, refresh, storeVersion) { core.store.meta(v.key) }
                val isChosen = v.key == chosen
                val isKept = v.key in kept
                val badge = VoiceCards.badge(isKept, v.id in loadedIds, v.id in loadingIds)
                CCard(
                    outline = if (v.key in pending) c.info.copy(alpha = 0.6f) else if (isChosen) lc.copy(alpha = 0.4f) else null,
                    padding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                ) {
                    // The whole card selects the voice for its language (one selectable item for TalkBack);
                    // the buttons below keep their own clicks
                    Row(
                        Modifier.fillMaxWidth().selectable(selected = isChosen, role = Role.RadioButton, onClick = {
                            core.settings.setVoiceFor(family, v.key); refresh++
                        }).padding(start = 14.dp, end = 14.dp, top = 14.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Radio(isChosen, lc)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            // The badge sits right of the name, or on the next line when the name is long
                            FlowRow(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                itemVerticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(buildAnnotatedString {
                                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = c.text)) { append(v.key.removeSuffix("-${v.quality}")) }
                                    withStyle(SpanStyle(color = c.textSecondary)) { append(" - ${v.quality}") }
                                }, fontSize = 16.sp)
                                LoadBadgeView(badge)
                            }
                            Text(
                                if (isChosen) "Used for ${v.languageName}" else "Tap to use it for ${v.languageName}",
                                fontSize = 13.sp, color = if (isChosen) lc else c.textSecondary,
                            )
                            Spacer(Modifier.height(4.dp))
                            val ms = loadTimes[v.id]
                            Secondary("${v.sampleRate} Hz - ${mb(sizes[v.key] ?: 0)}" + (ms?.let { " - loaded in $it ms" } ?: ""))
                            // Measured speed on this phone (real use)
                            val sp = remember(v.key, loadTimes, loadedIds) { core.speeds.get(v.key) }
                            if (sp != null) {
                                val parts = listOfNotNull(
                                    sp.rtf?.let { "RTF ${"%.2f".format(Locale.US, it)}" },
                                    sp.firstChunkMs?.let { "first audio ${it.toInt()} ms" },
                                )
                                val n = maxOf(sp.rtfCount, sp.firstCount)
                                Secondary("Measured: " + parts.joinToString(" - ") + if (n == 1) " (1 measurement)" else " (median of $n)")
                            }
                            val lic = licenses[v.key].orEmpty()
                            Secondary(
                                (if (lic.isNotEmpty()) lic.joinToString("; ") else "No model card (imported from a file)") +
                                    (modelDateLine(meta, catalogState)?.let { " - ${it.replaceFirstChar { ch -> ch.lowercase() }}" } ?: ""),
                            )
                            if (meta != null && meta.catalogKey != v.key) Secondary("Catalog name: ${meta.catalogKey}")
                        }
                    }
                    Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp, top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val sp = remember(v.key, loadTimes, loadedIds) { core.speeds.get(v.key) }
                        if (sp?.slow == true) {
                            WarnBox("Too slow for smooth reading on this phone (RTF ${sp.rtf?.let { "%.2f".format(Locale.US, it) } ?: "-"}" +
                                (sp.firstChunkMs?.let { ", first audio ${it.toInt()} ms" } ?: "") + "). A medium or low voice reads without gaps.")
                        }
                        if (v.numSpeakers > 1) {
                            val s = core.settings.speakerFor(v.key)
                            LinkText("Speaker $s" + (v.speakerNames[s]?.let { " ($it)" } ?: "") + " of ${v.numSpeakers} - change", { speakerFor = v })
                        }
                        if (upd != null && v.key !in pending) {
                            if (upd.skipped) Secondary("Newer version skipped", color = c.textSecondary)
                            else Secondary(updateLabel(upd.kind), color = if (upd.kind == UpdateKind.REMOVED) c.textSecondary else c.info)
                        }
                        val waitsForChoice = v.key in pending
                        if (waitsForChoice) Secondary("New version downloaded - compare and choose.", color = c.info)
                        // The finished download says the same as the line above: show only running or failed ones then
                        val dlShown = dl?.takeUnless { waitsForChoice && it.phase == DlPhase.DONE }
                        dlShown?.let { DownloadProgress(it) }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()) {
                            val sampling = sampleJob != null && sampleKey == v.key
                            Pill(if (sampling) "Stop" else "Sample", style = PillStyle.TONAL, icon = if (sampling) CIcons.Stop else CIcons.Play,
                                iconTint = c.primary, onClick = {
                                    if (sampling) {
                                        sampler.stopNow(); sampleJob?.cancel()
                                    } else {
                                        sampler.stopNow(); sampleJob?.cancel()
                                        sampleKey = v.key
                                        sampleInfo = sampleInfo + (v.key to "Synthesizing...")
                                        sampleJob = scope.launch {
                                            val r = try { sampler.play(v) { live -> sampleInfo = sampleInfo + (v.key to live) } }
                                                catch (e: kotlinx.coroutines.CancellationException) { "Stopped" }
                                                catch (e: Exception) { "Cannot play the sample: ${e.message}" }
                                            sampleInfo = sampleInfo + (v.key to r)
                                            sampleJob = null
                                        }
                                    }
                                })
                            Pill(if (isKept) "Unload" else "Load", onClick = {
                                limitMsg = null
                                scope.launch {
                                    if (isKept) core.unkeepVoice(v.key)
                                    else core.keepVoice(v.key)?.let { limitMsg = v.key to it }
                                }
                            })
                            if (v.key in pending) Pill("Compare", style = PillStyle.INFO, onClick = { nav.compareKey = v.key; nav.screen = Screen.COMPARE })
                            else if (upd != null && upd.kind != UpdateKind.REMOVED && dl?.active != true && catalogState.catalog != null) {
                                val bytes = upd.files.sumOf { it.size }
                                Pill("Update (${if (bytes < 1_048_576) "${bytes / 1024 + 1} KB" else mb(bytes)})", style = PillStyle.INFO, onClick = {
                                    beforeDownload()
                                    message = try { core.downloads.enqueueUpdate(upd, catalogState.catalog!!.sha); null } catch (e: Exception) { "Cannot start: ${e.message}" }
                                })
                            }
                            if (dl?.active == true) Pill("Cancel", style = PillStyle.DELETE, onClick = { core.downloads.cancel(v.key) })
                            if (dlShown != null && !dlShown.active) Pill("OK", onClick = { core.downloads.forget(v.key) })
                            Spacer(Modifier.weight(1f))
                            Pill("Delete", style = PillStyle.DELETE, onClick = { confirmDelete = v })
                        }
                        limitMsg?.takeIf { it.first == v.key }?.let { Secondary(it.second, color = c.delete) }
                        sampleInfo[v.key]?.let { Secondary(it) }
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }

    confirmDelete?.let { v ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            containerColor = c.banner,
            title = { Text("Delete ${v.key}?") },
            text = { Text("Frees ${mb(sizes[v.key] ?: 0)}. The voice files are removed from the phone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = null
                    scope.launch {
                        val freed = sizes[v.key] ?: 0
                        core.deleteVoice(v.key)
                        message = "Deleted ${v.key}, freed ${mb(freed)}."
                    }
                }) { Text("Delete", color = c.delete) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
        )
    }
    speakerFor?.let { v ->
        SpeakerDialog(v.numSpeakers, v.speakerNames, core.settings.speakerFor(v.key), onDismiss = { speakerFor = null }) {
            core.settings.setSpeakerFor(v.key, it); speakerFor = null; refresh++
        }
    }
}

/** Radio circle in the language colour. */
@Composable
private fun Radio(selected: Boolean, color: Color) {
    val c = C.colors
    Box(
        Modifier.padding(top = 2.dp).size(22.dp).clip(CircleShape).border(2.dp, if (selected) color else c.outlineStrong, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Box(Modifier.size(10.dp).clip(CircleShape).background(color))
    }
}

/**
 * No voices: "Give Calliope a voice" with the phone's language suggested when the catalog
 * has it. Nothing is downloaded by itself; the catalog list (small) is fetched to know the
 * languages.
 */
@Composable
private fun EmptyVoices(
    core: CalliopeCore, ready: Boolean, error: String?, busy: String?, message: String?, nav: Nav, onImport: () -> Unit,
) {
    val c = C.colors
    val catalogState by core.catalog.state.collectAsState()
    val scope = rememberCoroutineScope()
    fun loadCatalog() {
        if (core.catalog.state.value.catalog == null && !core.catalog.state.value.refreshing) {
            scope.launch { try { core.catalog.refresh() } catch (_: Exception) {} }
        }
    }
    // Fetch the list (small) when shown and again each time the app comes back (network may be back)
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        loadCatalog()
        onPauseOrDispose { }
    }
    val catalog = catalogState.catalog
    val sys = java.util.Locale.getDefault().language
    val suggestion = remember(catalog, sys) { catalog?.languages(emptySet())?.firstOrNull { it.family == sys } }
    val nLangs = remember(catalog) { catalog?.voices?.map { it.family }?.distinct()?.size }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Spacer(Modifier.height(28.dp))
        AppIcon(132.dp, 34.dp, glow = true)
        Spacer(Modifier.height(10.dp))
        if (error != null) {
            CenteredTitle("Calliope cannot start")
            Text("Engine error: $error", color = c.delete, fontSize = 15.sp, textAlign = TextAlign.Center)
            return@Column
        }
        if (!ready) {
            CenteredTitle("Loading voices...")
            return@Column
        }
        CenteredTitle("Give Calliope a voice")
        Text(
            "Pick the languages you read in. Voices are downloaded only when you ask, then everything works offline.",
            color = c.textSecondary, fontSize = 15.sp, lineHeight = 22.sp, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        if (suggestion != null) {
            val lc = langColor(suggestion.family)
            CCard(outline = lc.copy(alpha = 0.45f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CodeBadge(suggestion.family)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(suggestion.nameEnglish.ifEmpty { suggestion.family }, color = c.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Secondary("Your phone's language")
                    }
                    Pill("Show voices", style = PillStyle.TONAL, onClick = { nav.openCatalog(suggestion.family) })
                }
            }
        } else if (catalog == null && catalogState.refreshing) {
            Secondary("Loading the voice catalog...")
        } else if (catalog == null && catalogState.error != null) {
            Secondary("The voice catalog could not be loaded: ${catalogState.error}", color = c.onWarn)
            LinkText("Retry", { loadCatalog() })
        }
        GradientButton(
            if (nLangs != null) "Browse all $nLangs languages" else "Browse all languages",
            { nav.openCatalog(null) }, modifier = Modifier.fillMaxWidth(), height = 56.dp,
        )
        LinkText("Import voice files", onImport)
        busy?.let { Secondary(it, color = c.primary) }
        message?.let { Secondary(it, color = c.primary) }
        Spacer(Modifier.height(24.dp))
    }
}

/** Old vs new version of a voice (own screen): play both with the same sentence, then keep one. */
@Composable
fun CompareScreen(core: CalliopeCore, key: String, onDone: () -> Unit) {
    val c = C.colors
    val scope = rememberCoroutineScope()
    val player = remember { TestPlayer(core) }
    val old = remember(key) { core.store.get(key) }
    val new = remember(key) { core.store.pending(key) }
    val oldMeta = remember(key) { core.store.meta(key) }
    val newMeta = remember(key) { core.store.pendingMeta(key) }
    val oldCard = remember(key) { core.store.card(key) }
    val newCard = remember(key) { core.store.pendingCard(key) }
    var job by remember { mutableStateOf<Job?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }
    androidx.compose.runtime.DisposableEffect(key) {
        onDispose { player.stopNow(); job?.cancel(); core.scope.launch { core.releasePreview() } }
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (old == null || new == null) {
            CCard { Text("The downloaded version of $key is not there any more.", color = c.text, fontSize = 15.sp) }
            Pill("OK", onClick = onDone)
            return@Column
        }
        val text = core.sentences.short(old.family) ?: SampleTexts.forFamily(old.family)
        fun play(v: VoiceInfo, label: String) {
            player.stopNow(); job?.cancel()
            info = "Playing $label..."
            job = scope.launch {
                info = try {
                    val r = player.playVoice(v, text)
                    "$label: first audio ${r.firstAudioMs} ms, ${r.audioMs} ms of audio"
                } catch (e: kotlinx.coroutines.CancellationException) { "Stopped" } catch (e: Exception) { "Cannot play $label: ${e.message}" }
                job = null
            }
        }
        // Keep new / Keep old decide; Go back (and the back gesture) only leaves, both versions stay
        fun finish(keep: Boolean) {
            player.stopNow(); job?.cancel()
            working = true
            scope.launch {
                try {
                    if (keep) core.keepPending(key) else core.keepOld(key)
                    core.releasePreview()
                } finally { onDone() }
            }
        }
        val oldLic = ModelCard.licenses(oldCard)
        val newLic = ModelCard.licenses(newCard)
        val licenseChanged = ModelCard.licenseChanged(oldCard, newCard)
        val modelChanged = oldMeta?.modelMd5 != newMeta?.modelMd5
        CCard {
            CardTitle("What changed", c.info)
            Text(if (modelChanged) "The model was retrained." else "Only the settings file or model card changed.", color = c.text, fontSize = 15.sp)
            Secondary("Old: model md5 ${oldMeta?.modelMd5?.take(8)}, ${mb(oldMeta?.modelBytes ?: 0)}, commit ${oldMeta?.repoSha?.take(7)?.ifEmpty { "-" }}")
            Secondary("New: model md5 ${newMeta?.modelMd5?.take(8)}, ${mb(newMeta?.modelBytes ?: 0)}, commit ${newMeta?.repoSha?.take(7)}")
            if (licenseChanged) {
                WarnBox("The license changed. Old: ${oldLic.joinToString("; ").ifEmpty { "not stated" }}. New: ${newLic.joinToString("; ").ifEmpty { "not stated" }}.")
            } else {
                Secondary("License: ${newLic.joinToString("; ").ifEmpty { "not stated in the model card" }}")
            }
        }
        CCard {
            CardTitle("Listen")
            Secondary("Sample sentence: $text")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Play old", icon = CIcons.Play, enabled = !working, onClick = { play(old, "old") })
                Pill("Play new", icon = CIcons.Play, enabled = !working, onClick = { play(new, "new") })
                if (job != null) Pill("Stop", icon = CIcons.Stop, onClick = { player.stopNow(); job?.cancel() })
            }
            info?.let { Secondary(it) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Pill("Go back", enabled = !working, onClick = { player.stopNow(); job?.cancel(); onDone() })
            Pill("Keep old", enabled = !working, onClick = { finish(false) })
            GradientButton("Keep new", { finish(true) }, enabled = !working, modifier = Modifier.weight(1f), height = 48.dp)
        }
    }
}

private fun displayName(ctx: android.content.Context, uri: Uri): String {
    ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) return c.getString(0) ?: ""
    }
    return uri.lastPathSegment ?: ""
}

/** "Model from <date>" line of an installed voice; null when no real date is known. */
private fun modelDateLine(meta: VoiceMeta?, st: CatalogState): String? {
    if (meta == null) return null
    val cv = st.catalog?.let { it.resolve(meta.catalogKey) ?: it.resolve(meta.key) }
    val info = ModelDates.installed(meta.modelDate, meta.modelMd5, cv?.model?.md5, cv?.let { st.modelDates[it.key] })
    return ModelDates.label(info) { day(it) }
}


@Composable
private fun LoadBadgeView(b: LoadBadge) {
    val c = C.colors
    val text = VoiceCards.badgeText(b) ?: return
    val (bg, fg) = when (b) {
        LoadBadge.LOADED -> c.tonal to (if (c.dark) Color(0xFFCDBEFF) else c.onTonal)
        LoadBadge.LOADED_ON_DEMAND -> c.tonal.copy(alpha = 0.6f) to c.textSecondary
        else -> c.outline to c.textSecondary
    }
    SmallBadge(text, bg, fg)
}
