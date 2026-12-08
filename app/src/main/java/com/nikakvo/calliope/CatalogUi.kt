// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope

import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import java.util.Locale

fun mb(bytes: Long): String = String.format(Locale.US, "%.1f MB", bytes / 1_048_576.0)

fun ago(ms: Long): String = if (ms <= 0) "never" else DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(ms))

/** A date in the system locale's short format (same style as the "checked" line). */
fun day(ms: Long): String = DateFormat.getDateInstance(DateFormat.SHORT).format(Date(ms))

/** Short line for a running or finished download (real byte counts only). */
fun downloadLine(s: DownloadState): String = when (s.phase) {
    DlPhase.QUEUED -> "Queued" + if (s.bytesDone > 0) " - ${mb(s.bytesDone)} of ${mb(s.bytesTotal)} already here" else ""
    DlPhase.WAITING_NETWORK -> "${s.error ?: "Waiting for network"} - ${mb(s.bytesDone)} of ${mb(s.bytesTotal)}"
    DlPhase.DOWNLOADING -> "Downloading ${mb(s.bytesDone)} of ${mb(s.bytesTotal)} (${s.bytesDone * 100 / maxOf(1, s.bytesTotal)}%)"
    DlPhase.VERIFYING -> "Checking md5 - ${mb(s.bytesDone)} of ${mb(s.bytesTotal)}"
    DlPhase.INSTALLING -> "Installing (splitting the model for streaming)"
    DlPhase.DONE -> "Done: ${s.result ?: "installed"}"
    DlPhase.FAILED -> "Failed: ${s.error ?: "unknown error"}"
}

@Composable
fun DownloadProgress(s: DownloadState) {
    Text(downloadLine(s), style = MaterialTheme.typography.bodySmall,
        color = if (s.phase == DlPhase.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
    if (s.active && s.bytesTotal > 0) {
        if (s.phase == DlPhase.INSTALLING) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 4.dp))
        else LinearProgressIndicator(progress = { s.bytesDone.toFloat() / s.bytesTotal }, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
    }
}

@Composable
fun CatalogTab(core: CalliopeCore, samples: SamplePlayer, beforeDownload: () -> Unit) {
    val catalogState by core.catalog.state.collectAsState()
    val voices by core.voices.collectAsState()
    val downloads by core.downloads.states.collectAsState()
    val updates by core.catalog.updates.collectAsState()
    val sample by samples.state.collectAsState()
    val storeVersion by core.storeVersion.collectAsState()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        val st = core.catalog.state.value
        if (st.catalog == null || System.currentTimeMillis() - st.checkedAt > 3_600_000L) {
            try { core.catalog.refresh() } catch (_: Exception) {}
        }
    }
    val catalog = catalogState.catalog
    // catalog key -> installed key (follows renames through aliases)
    val installedByCatalog = remember(voices, catalog, storeVersion) {
        if (catalog == null) emptyMap() else core.catalog.installedRefs().mapNotNull { r ->
            (catalog.resolve(r.catalogKey) ?: catalog.resolve(r.key))?.let { it.key to r.key }
        }.toMap()
    }
    val langs = remember(catalog, query, installedByCatalog) { catalog?.languages(installedByCatalog.keys, query) ?: emptyList() }

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        OutlinedTextField(
            value = query, onValueChange = { query = it }, singleLine = true,
            label = { Text("Search language, country or voice") }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        )
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
            Text(
                when {
                    catalogState.refreshing && catalog == null -> "Loading the voice catalog..."
                    catalog == null -> "Catalog not loaded" + (catalogState.error?.let { ": $it" } ?: "")
                    else -> "${catalog.voices.size} voices in ${catalog.voices.map { it.family }.distinct().size} languages" +
                        " - commit ${catalog.sha.take(7)}, checked ${ago(catalogState.checkedAt)}"
                },
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f),
            )
            TextButton(enabled = !catalogState.refreshing, onClick = {
                scope.launch { message = try { core.catalog.refresh(); null } catch (e: Exception) { "Check failed: ${e.message}" } }
            }) { Text(if (catalogState.refreshing) "Checking..." else "Refresh") }
        }
        if (catalog != null && catalogState.error != null) {
            Text("Last check failed: ${catalogState.error}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        message?.let { Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall) }
        sample.error?.let { Text("Sample: $it", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }

        LazyColumn(Modifier.fillMaxSize()) {
            for (lang in langs) {
                item(key = "h-${lang.family}") {
                    Text(
                        listOf(lang.nameNative, lang.nameEnglish).filter { it.isNotEmpty() }.distinct().joinToString(" - ") +
                            "  (${lang.voices.size})",
                        style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                    )
                }
                items(lang.voices, key = { it.key }) { v ->
                    val installedKey = installedByCatalog[v.key]
                    CatalogVoiceRow(
                        core, v, catalog!!.sha, installedKey, catalogState.modelDates[v.key],
                        update = installedKey?.let { updates[it] }?.kind,
                        download = downloads[installedKey ?: v.key],
                        expanded = expanded == v.key,
                        onToggle = { expanded = if (expanded == v.key) null else v.key },
                        samples = samples, sampleId = sample.id, sampleLoading = sample.loading,
                        onDownload = {
                            beforeDownload()
                            message = try {
                                core.downloads.enqueueInstall(v, catalog.sha)
                                if (core.settings.wifiOnly && Net.state(ctx) != NetState.UNMETERED) "${v.key}: waits for Wi-Fi (Wi-Fi only is on)" else null
                            } catch (e: Exception) {
                                "Cannot start the download: ${e.message}"
                            }
                        },
                    )
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun CatalogVoiceRow(
    core: CalliopeCore, v: CatalogVoice, sha: String, installedKey: String?, modelDate: Long?, update: UpdateKind?, download: DownloadState?,
    expanded: Boolean, onToggle: () -> Unit, samples: SamplePlayer, sampleId: String?, sampleLoading: Boolean, onDownload: () -> Unit,
) {
    var speaker by rememberSaveable(v.key) { mutableIntStateOf(0) }
    var pickSpeaker by remember { mutableStateOf(false) }
    var card by remember(v.key) { mutableStateOf<String?>(null) }
    var cardError by remember(v.key) { mutableStateOf<String?>(null) }
    if (expanded) {
        LaunchedEffect(v.key) {
            try { card = core.catalog.card(v, sha) } catch (e: Exception) { cardError = e.message ?: "cannot load" }
        }
    }
    Card(
        Modifier.fillMaxWidth().padding(vertical = 3.dp).clickable { onToggle() },
        colors = if (installedKey != null) CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer) else CardDefaults.cardColors(),
    ) {
        Column(Modifier.padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${v.name}  -  ${v.quality}", fontWeight = FontWeight.Medium)
                    Text(
                        "${v.languageLabel} - ${v.numSpeakers} speaker${if (v.numSpeakers == 1) "" else "s"} - ${mb(v.totalBytes)}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    // Only a real date from Hugging Face; nothing when it is not known
                    modelDate?.let { Text("Model updated ${day(it)}", style = MaterialTheme.typography.bodySmall) }
                }
                Text(
                    when {
                        download != null && download.active -> "${download.bytesDone * 100 / maxOf(1, download.bytesTotal)}%"
                        installedKey != null && update != null && update != UpdateKind.REMOVED -> "Update"
                        installedKey != null -> "Installed"
                        else -> ""
                    },
                    color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge,
                )
            }
            if (installedKey != null && installedKey != v.key) {
                Text("Installed as $installedKey (renamed in the catalog)", style = MaterialTheme.typography.bodySmall)
            }
            download?.let { DownloadProgress(it) }
            if (expanded) {
                Spacer(Modifier.height(6.dp))
                val lic = ModelCard.licenses(card)
                Text(
                    when {
                        card != null && lic.isNotEmpty() -> "License: ${lic.joinToString("; ")}"
                        card != null -> "License: not stated in the model card"
                        cardError != null -> "License: model card not loaded ($cardError)"
                        else -> "License: loading the model card..."
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(v.key, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    val id = "${v.key}#$speaker"
                    if (sampleId == id) {
                        OutlinedButton(onClick = { samples.stop() }) { Text(if (sampleLoading) "Loading..." else "Stop") }
                    } else {
                        OutlinedButton(onClick = { samples.play(id, HfClient.fileUrl(sha, v.samplePath(speaker))) }) { Text("Play sample") }
                    }
                    if (v.numSpeakers > 1) {
                        TextButton(onClick = { pickSpeaker = true }) {
                            Text("Speaker ${speaker}" + (v.speakers[speaker]?.let { " ($it)" } ?: ""))
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    when {
                        download != null && download.active -> OutlinedButton(onClick = { core.downloads.cancel(download.key) }) { Text("Cancel download") }
                        download != null && download.phase == DlPhase.FAILED -> {
                            Button(onClick = { core.downloads.retry(download.key) }) { Text("Retry") }
                            TextButton(onClick = { core.downloads.cancel(download.key) }) { Text("Discard") }
                        }
                        installedKey == null -> Button(onClick = onDownload) { Text("Download ${mb(v.totalBytes)}") }
                        else -> Text("Installed - manage it in the Voices tab", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
    if (pickSpeaker) {
        SpeakerDialog(v.numSpeakers, v.speakers, speaker, onDismiss = { pickSpeaker = false }) { speaker = it; pickSpeaker = false }
    }
}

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
