// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import com.nikakvo.calliope.text.DictEntry
import com.nikakvo.calliope.ttsservice.CalliopeCore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/** Settings -> Pronunciation dictionary: the user's words per language, with JSON import / export. */
@Composable
fun DictionaryScreen(core: CalliopeCore) {
    val c = C.colors
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val voices by core.voices.collectAsState()
    val entries by core.dictionary.entries.collectAsState()
    val families = remember(voices, entries) { (voices.map { it.family } + entries.map { it.language }).distinct().sorted() }
    var lang by rememberSaveable { mutableStateOf("") }
    var word by rememberSaveable { mutableStateOf("") }
    var say by rememberSaveable { mutableStateOf("") }
    var matchCase by rememberSaveable { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    val player = remember { TestPlayer(core) }
    var playJob by remember { mutableStateOf<Job?>(null) }
    LaunchedEffect(families) {
        if (lang !in families) lang = families.firstOrNull { it == Locale.getDefault().language } ?: families.firstOrNull() ?: ""
    }

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            msg = try {
                withContext(Dispatchers.IO) { ctx.contentResolver.openOutputStream(uri)!!.use { it.write(core.dictionary.export().toByteArray()) } }
                "Exported, entries: ${entries.size}."
            } catch (e: Exception) { "Export failed: ${e.message}" }
        }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            msg = try {
                val text = withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() } }
                val n = core.dictionary.import(text)
                "Import done, entries added or changed: $n."
            } catch (e: Exception) { "Import failed: ${e.message}" }
        }
    }

    fun play(text: String) {
        val v = core.voiceForLanguage(lang) ?: run { msg = "No voice installed for this language."; return }
        player.stopNow(); playJob?.cancel()
        playJob = scope.launch {
            try { player.playVoice(v, text) } catch (_: Exception) {} finally { playJob = null }
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Secondary(
            "Words a voice says wrong: write how to say them, spelled in the same language. Whole words only. " +
                "Used everywhere the language's voice reads (apps, Test tab, samples).",
        )
        if (families.isEmpty()) {
            CCard { Text("Install a voice first.", color = c.text, fontSize = 15.sp) }
            return@Column
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            families.forEach { f ->
                val n = entries.count { it.language == f }
                CChip(Locale(f).getDisplayLanguage(Locale.ENGLISH).ifEmpty { f } + if (n > 0) " ($n)" else "", selected = f == lang,
                    onClick = { lang = f }, dot = langColor(f))
            }
        }
        val list = entries.filter { it.language == lang }.sortedBy { it.word.lowercase() }
        CCard {
            CardTitle("Words")
            if (list.isEmpty()) Secondary("No words for this language yet.")
            list.forEach { e ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text("${e.word}  ->  ${e.say}", color = c.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        if (e.matchCase) Secondary("Match case")
                    }
                    CircleIconButton(CIcons.Play, "Play ${e.word}", onClick = { play(e.word) }, size = 36.dp)
                    CircleIconButton(CIcons.Close, "Delete ${e.word}", onClick = { core.dictionary.remove(e) }, size = 36.dp, tint = c.delete)
                }
            }
        }
        CCard {
            CardTitle("Add a word")
            val fieldColors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = c.card, unfocusedContainerColor = c.card,
                focusedBorderColor = c.primary, unfocusedBorderColor = c.outlineStrong,
            )
            OutlinedTextField(value = word, onValueChange = { word = it }, label = { Text("Word") }, singleLine = true,
                shape = RoundedCornerShape(16.dp), colors = fieldColors, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = say, onValueChange = { say = it }, label = { Text("Say it as") }, singleLine = true,
                shape = RoundedCornerShape(16.dp), colors = fieldColors, modifier = Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = matchCase, onCheckedChange = { matchCase = it })
                Text("Match case (only this exact spelling)", color = c.text, fontSize = 14.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Add", style = PillStyle.TONAL, enabled = word.isNotBlank() && say.isNotBlank(), onClick = {
                    core.dictionary.put(DictEntry(lang, word.trim(), say.trim(), matchCase))
                    msg = "Saved: ${word.trim()} -> ${say.trim()}"
                    word = ""; say = ""; matchCase = false
                })
                Pill("Play", icon = CIcons.Play, enabled = say.isNotBlank(), onClick = { play(say) })
            }
        }
        CCard {
            CardTitle("Import and export")
            Secondary("A JSON file with all languages.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Import", icon = CIcons.Import, onClick = { importer.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) })
                Pill("Export", enabled = entries.isNotEmpty(), onClick = { exporter.launch("calliope-dictionary.json") })
            }
        }
        msg?.let { Secondary(it) }
        Spacer(Modifier.height(8.dp))
    }
}
