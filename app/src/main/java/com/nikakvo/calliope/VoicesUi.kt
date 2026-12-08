// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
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
import com.nikakvo.calliope.ttsservice.catalog.ModelDates
import com.nikakvo.calliope.engine.VoiceMeta
import com.nikakvo.calliope.engine.VoiceInfo
import com.nikakvo.calliope.ttsservice.CalliopeCore
import com.nikakvo.calliope.ttsservice.SampleTexts
import com.nikakvo.calliope.ttsservice.catalog.ModelCard
import com.nikakvo.calliope.ttsservice.catalog.UpdateKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun updateLabel(k: UpdateKind): String = when (k) {
    UpdateKind.MODEL -> "New version (retrained model)"
    UpdateKind.CONFIG -> "Settings file changed (model unchanged)"
    UpdateKind.CARD -> "Model card changed"
    UpdateKind.REMOVED -> "No longer in the catalog - keeps working"
    UpdateKind.NONE -> ""
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun VoicesTab(core: CalliopeCore, samples: SamplePlayer, beforeDownload: () -> Unit) {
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
    var compare by remember { mutableStateOf<String?>(null) }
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

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
        Text(
            "${voices.size} voice${if (voices.size == 1) "" else "s"} installed - ${mb(total)} on this phone",
            fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp),
        )
        val realUpdates = updates.values.filter { it.kind == UpdateKind.MODEL || it.kind == UpdateKind.CONFIG || it.kind == UpdateKind.CARD }
        if (realUpdates.isNotEmpty() && catalogState.catalog != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${realUpdates.size} update${if (realUpdates.size == 1) "" else "s"} available", modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    beforeDownload()
                    val sha = catalogState.catalog!!.sha
                    realUpdates.filter { downloads[it.installedKey]?.active != true && it.installedKey !in pending }
                        .forEach { core.downloads.enqueueUpdate(it, sha) }
                }) { Text("Update all") }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(enabled = busy == null, onClick = { picker.launch(arrayOf("*/*")) }) { Text("Import from files") }
            Spacer(Modifier.width(12.dp))
            Text("Pick the .onnx and .onnx.json together", style = MaterialTheme.typography.bodySmall)
        }
        busy?.let { Text(it, Modifier.padding(vertical = 8.dp)) }
        message?.let { Text(it, Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.primary) }
        voices.groupBy { it.family }.forEach { (family, list) ->
            Text(list.first().languageName, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
            val chosen = remember(refresh, voices) { core.voiceForLanguage(family)?.key }
            list.forEach { v ->
                val upd = updates[v.key]
                val dl = downloads[v.key]
                val meta = remember(v, refresh, storeVersion) { core.store.meta(v.key) }
                val isChosen = v.key == chosen
                val isKept = v.key in kept
                val badge = VoiceCards.badge(isKept, v.id in loadedIds, v.id in loadingIds)
                Card(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    colors = if (v.key in pending) CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer) else CardDefaults.cardColors(),
                ) {
                    // The whole card selects the voice for its language (one selectable item for TalkBack);
                    // the buttons below keep their own clicks
                    Column(
                        Modifier.selectable(selected = isChosen, role = Role.RadioButton, onClick = {
                            core.settings.setVoiceFor(family, v.key); refresh++
                        }).padding(8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = isChosen, onClick = null, modifier = Modifier.padding(horizontal = 8.dp))
                            Column(Modifier.weight(1f)) {
                                // The badge sits right of the name, or on the next line when the name is long
                                FlowRow(
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    itemVerticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(v.key, fontWeight = FontWeight.Medium)
                                    LoadBadgeView(badge)
                                }
                                Text(
                                    if (isChosen) "Used for ${v.languageName}" else "Tap to use it for ${v.languageName}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isChosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                val ms = loadTimes[v.id]
                                Text(
                                    "${v.quality}, ${v.sampleRate} Hz, ${mb(sizes[v.key] ?: 0)} on disk" + (ms?.let { ", loaded in $it ms" } ?: ""),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                // Measured speed on this phone (real use); warns when too slow for smooth reading
                                val sp = remember(v.key, loadTimes, loadedIds) { core.speeds.get(v.key) }
                                if (sp != null) {
                                    val parts = listOfNotNull(
                                        sp.rtf?.let { "RTF ${"%.2f".format(it)}" },
                                        sp.firstChunkMs?.let { "first audio chunk ${it.toInt()} ms" },
                                    )
                                    Text(
                                        (if (sp.slow) "Too slow for smooth reading on this phone: " else "Measured here: ") + parts.joinToString(", ") +
                                            maxOf(sp.rtfCount, sp.firstCount).let { n -> if (n == 1) " (1 measurement)" else " (median of $n measurements)" } +
                                            if (sp.slow) ". A smaller voice (medium or low) reads without gaps." else "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (sp.slow) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                val lic = licenses[v.key].orEmpty()
                                Text(
                                    if (lic.isNotEmpty()) "License: ${lic.joinToString("; ")}" else "License: no model card (imported from a file)",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                modelDateLine(meta, catalogState)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                                if (meta != null && meta.catalogKey != v.key) {
                                    Text("Catalog name: ${meta.catalogKey}", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                    Column(Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp)) {
                        if (v.numSpeakers > 1) {
                            val sp = core.settings.speakerFor(v.key)
                            TextButton(onClick = { speakerFor = v }) {
                                Text("Speaker $sp" + (v.speakerNames[sp]?.let { " ($it)" } ?: "") + " of ${v.numSpeakers} - change")
                            }
                        }
                        if (upd != null && v.key !in pending) {
                            Text(updateLabel(upd.kind), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                        }
                        if (v.key in pending) {
                            Text("A new version is downloaded. Compare and choose.", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                        }
                        dl?.let { DownloadProgress(it) }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (v.key in pending) Button(onClick = { compare = v.key }) { Text("Compare") }
                            else if (upd != null && upd.kind != UpdateKind.REMOVED && dl?.active != true && catalogState.catalog != null) {
                                val bytes = upd.files.sumOf { it.size }
                                Button(onClick = {
                                    beforeDownload()
                                    message = try { core.downloads.enqueueUpdate(upd, catalogState.catalog!!.sha); null } catch (e: Exception) { "Cannot start: ${e.message}" }
                                }) { Text("Update (${if (bytes < 1_048_576) "${bytes / 1024 + 1} KB" else mb(bytes)})") }
                            }
                            if (dl?.active == true) OutlinedButton(onClick = { core.downloads.cancel(v.key) }) { Text("Cancel") }
                            if (dl != null && !dl.active) TextButton(onClick = { core.downloads.forget(v.key) }) { Text("OK") }
                            OutlinedButton(onClick = {
                                limitMsg = null
                                scope.launch {
                                    if (isKept) core.unkeepVoice(v.key)
                                    else core.keepVoice(v.key)?.let { limitMsg = v.key to it }
                                }
                            }) { Text(if (isKept) "Unload" else "Load") }
                            OutlinedButton(onClick = {
                                if (sampleJob != null && sampleKey == v.key) {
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
                            }) { Text(if (sampleJob != null && sampleKey == v.key) "Stop" else "Sample") }
                            TextButton(onClick = { confirmDelete = v }) { Text("Delete") }
                        }
                        limitMsg?.takeIf { it.first == v.key }?.let {
                            Text(it.second, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                        sampleInfo[v.key]?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
        }
        if (voices.isEmpty() && status.ready) {
            Text("No voices yet. Open the Catalog tab to download Piper voices.", Modifier.padding(top = 12.dp))
        }
        Spacer(Modifier.height(24.dp))
    }

    confirmDelete?.let { v ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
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
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
        )
    }
    speakerFor?.let { v ->
        SpeakerDialog(v.numSpeakers, v.speakerNames, core.settings.speakerFor(v.key), onDismiss = { speakerFor = null }) {
            core.settings.setSpeakerFor(v.key, it); speakerFor = null; refresh++
        }
    }
    compare?.let { key -> CompareDialog(core, key, onDone = { compare = null; refresh++ }) }
}

/** Old vs new version of a voice: play both with the same sentence, then keep one. */
@Composable
fun CompareDialog(core: CalliopeCore, key: String, onDone: () -> Unit) {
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
    if (old == null || new == null) {
        AlertDialog(onDismissRequest = onDone, title = { Text("Nothing to compare") },
            text = { Text("The downloaded version of $key is not there any more.") },
            confirmButton = { TextButton(onClick = onDone) { Text("OK") } })
        return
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
    fun finish(keep: Boolean) {
        player.stopNow(); job?.cancel()
        working = true
        scope.launch {
            try {
                if (keep) core.keepPending(key) else core.dropPending(key)
                core.releasePreview()
            } finally { onDone() }
        }
    }
    val oldLic = ModelCard.licenses(oldCard)
    val newLic = ModelCard.licenses(newCard)
    val licenseChanged = ModelCard.licenseChanged(oldCard, newCard)
    AlertDialog(
        onDismissRequest = { player.stopNow(); job?.cancel(); scope.launch { core.releasePreview() }; onDone() },
        title = { Text("Update of $key") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                val modelChanged = oldMeta?.modelMd5 != newMeta?.modelMd5
                Text(if (modelChanged) "The model was retrained." else "Only the settings file or model card changed.")
                Spacer(Modifier.height(6.dp))
                Text("Old: model md5 ${oldMeta?.modelMd5?.take(8)}, ${mb(oldMeta?.modelBytes ?: 0)}, commit ${oldMeta?.repoSha?.take(7)?.ifEmpty { "-" }}", style = MaterialTheme.typography.bodySmall)
                Text("New: model md5 ${newMeta?.modelMd5?.take(8)}, ${mb(newMeta?.modelBytes ?: 0)}, commit ${newMeta?.repoSha?.take(7)}", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(6.dp))
                if (licenseChanged) {
                    Text("The license changed", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                    Text("Old: ${oldLic.joinToString("; ").ifEmpty { "not stated" }}", color = MaterialTheme.colorScheme.error)
                    Text("New: ${newLic.joinToString("; ").ifEmpty { "not stated" }}", color = MaterialTheme.colorScheme.error)
                } else {
                    Text("License: ${newLic.joinToString("; ").ifEmpty { "not stated in the model card" }}")
                }
                Spacer(Modifier.height(8.dp))
                Text("Sample sentence: $text", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                    OutlinedButton(enabled = !working, onClick = { play(old, "old") }) { Text("Play old") }
                    OutlinedButton(enabled = !working, onClick = { play(new, "new") }) { Text("Play new") }
                }
                if (job != null) TextButton(onClick = { player.stopNow(); job?.cancel() }) { Text("Stop") }
                info?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = { Button(enabled = !working, onClick = { finish(true) }) { Text("Keep new") } },
        dismissButton = { TextButton(enabled = !working, onClick = { finish(false) }) { Text("Go back") } },
    )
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
    val text = VoiceCards.badgeText(b) ?: return
    val (bg, fg) = when (b) {
        LoadBadge.LOADED -> MaterialTheme.colorScheme.primary to MaterialTheme.colorScheme.onPrimary
        LoadBadge.LOADED_ON_DEMAND -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }
    androidx.compose.material3.Surface(color = bg, contentColor = fg, shape = MaterialTheme.shapes.small, modifier = Modifier.padding(start = 8.dp)) {
        Text(text, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
    }
}
