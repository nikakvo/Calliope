// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nikakvo.calliope.ttsservice.CalliopeCore
import com.nikakvo.calliope.ttsservice.catalog.ModelCard

private class Component(val name: String, val what: String, val license: String, val source: String, val notice: String? = null)

private const val MIT_TEXT = "Permission is hereby granted, free of charge, to any person obtaining a copy of this software and " +
    "associated documentation files (the \"Software\"), to deal in the Software without restriction, including without limitation " +
    "the rights to use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the Software, and to permit " +
    "persons to whom the Software is furnished to do so, subject to the following conditions:\n\nThe above copyright notice and " +
    "this permission notice shall be included in all copies or substantial portions of the Software.\n\nTHE SOFTWARE IS PROVIDED " +
    "\"AS IS\", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, " +
    "FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY " +
    "CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION " +
    "WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE."

private val components = listOf(
    Component("Calliope", "This app", "GPL-3.0-or-later", "https://www.gnu.org/licenses/gpl-3.0.html"),
    Component("Piper (libpiper) 1.9.0", "Speech synthesis, OHF-Voice/piper1-gpl, with Calliope's patches", "GPL-3.0",
        "https://github.com/OHF-Voice/piper1-gpl"),
    Component("espeak-ng", "Turns text into phonemes (data from piper-tts 1.9.0)", "GPL-3.0-or-later",
        "https://github.com/espeak-ng/espeak-ng"),
    Component("ONNX Runtime 1.32.0", "Runs the voice models", "MIT", "https://github.com/microsoft/onnxruntime",
        "Copyright (c) Microsoft Corporation"),
    Component("fastText 0.9.2 (code)", "Language detection inside the text", "MIT", "https://github.com/facebookresearch/fastText",
        "Copyright (c) 2016-present, Facebook, Inc."),
    Component("fastText lid.176.ftz (model)", "Language identification model, unchanged, by Facebook (fasttext.cc)",
        "CC BY-SA 3.0", "https://fasttext.cc/docs/en/language-identification.html - license: https://creativecommons.org/licenses/by-sa/3.0/"),
    Component("Sonic (AndroidX Media3 1.11.1)", "Speed and pitch changes", "Apache-2.0", "https://www.apache.org/licenses/LICENSE-2.0"),
    Component("AndroidX, Jetpack Compose, Kotlin, kotlinx.coroutines", "App framework libraries", "Apache-2.0",
        "https://www.apache.org/licenses/LICENSE-2.0"),
    Component("Example sentences", "Piper test sentences (rhasspy/piper-samples, commit 48a0bbd), mostly the first sentences of " +
        "Wikipedia's article about the rainbow in each language, by Wikipedia contributors", "CC BY-SA 4.0",
        "https://creativecommons.org/licenses/by-sa/4.0/"),
)

/** One screen with every third-party license and the license of each installed voice. */
@Composable
fun LicensesDialog(core: CalliopeCore, onDone: () -> Unit) {
    val voices by core.voices.collectAsState()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // Which full license text is open (null = none); GPL and Apache texts come from assets
    var open by remember { mutableStateOf<String?>(null) }
    val fullText = remember(open) {
        when (open) {
            null -> null
            "MIT" -> MIT_TEXT
            else -> try { ctx.assets.open("licenses/$open.txt").bufferedReader().use { it.readText() } } catch (e: Exception) { "Cannot read the license text: ${e.message}" }
        }
    }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Licenses") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                components.forEach { c ->
                    Text(c.name, fontWeight = FontWeight.SemiBold)
                    Text(c.what, style = MaterialTheme.typography.bodySmall)
                    Text("License: ${c.license}", style = MaterialTheme.typography.bodySmall)
                    c.notice?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    Text(c.source, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(10.dp))
                }
                Text("Full license texts", fontWeight = FontWeight.SemiBold)
                listOf(
                    "GPL-3.0" to "GPL-3.0 (Calliope, Piper, espeak-ng)",
                    "Apache-2.0" to "Apache-2.0 (Sonic, AndroidX)",
                    "MIT" to "MIT (ONNX Runtime, fastText)",
                ).forEach { (id, label) ->
                    TextButton(onClick = { open = if (open == id) null else id }) { Text(if (open == id) "Hide $label" else "Show $label") }
                    if (open == id) fullText?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
                HorizontalDivider(Modifier.padding(vertical = 10.dp))
                Text("Installed voices", fontWeight = FontWeight.SemiBold)
                Text("From each voice's model card (rhasspy/piper-voices).", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(6.dp))
                if (voices.isEmpty()) Text("No voices installed.", style = MaterialTheme.typography.bodySmall)
                voices.sortedBy { it.key }.forEach { v ->
                    val lic = ModelCard.licenses(core.store.card(v.key))
                    Text(v.key, fontWeight = FontWeight.Medium)
                    Text(lic.joinToString("; ").ifEmpty { "Not stated in the model card" }, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(6.dp))
                }
            }
        },
        confirmButton = { TextButton(onClick = onDone) { Text("Close") } },
    )
}
