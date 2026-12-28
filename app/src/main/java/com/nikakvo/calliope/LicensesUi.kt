// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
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
    Component("Glas BG (bgmtts2 0.4.9, bgmtts3 0.1.1, bgmstress2 2.1.0)", "Bulgarian text rules, word lists and synthesis code for the Glas BG voices, " +
        "ported to Kotlin and C++", "MIT", "https://huggingface.co/monydochev/bgmtts3", "Copyright (c) 2026 Mony Dochev"),
    Component("TinyVoca", "Text rules of the TinyVoca voices, ported to Kotlin with changes: tiny-voca by Muhammed Nazeem and its versions for " +
        "Spanish (marcosmaceo), French (DanielSuncost), Dutch (tetsuo), Brazilian Portuguese (tiny-voca-ptbr-kokoro, Copyright 2026 Aleph Santos), " +
        "Russian (egnch), Sinhala (Emindu) and Turkish (oddadmix)", "Apache-2.0", "https://github.com/n4ze3m/tiny-voca"),
    Component("ruaccent", "Russian stress dictionary and stress models of the TinyVoca voice for Russian", "MIT", "https://github.com/Den4ikAI/ruaccent"),
    Component("Example sentences", "Piper test sentences (rhasspy/piper-samples, commit 48a0bbd), mostly the first sentences of " +
        "Wikipedia's article about the rainbow in each language, by Wikipedia contributors", "CC BY-SA 4.0",
        "https://creativecommons.org/licenses/by-sa/4.0/"),
)

/** One screen with every third-party license and the license of each installed voice. */
@Composable
fun LicensesScreen(core: CalliopeCore) {
    val c = C.colors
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
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        CCard {
            CardTitle("Components")
            components.forEach { comp ->
                Column {
                    Text(comp.name, color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Secondary(comp.what)
                    Secondary("License: ${comp.license}", color = c.primary)
                    comp.notice?.let { Secondary(it) }
                    Secondary(comp.source)
                }
            }
        }
        CCard {
            CardTitle("Full license texts")
            listOf(
                "GPL-3.0" to "GPL-3.0 (Calliope, Piper, espeak-ng)",
                "Apache-2.0" to "Apache-2.0 (Sonic, AndroidX, TinyVoca)",
                "MIT" to "MIT (ONNX Runtime, fastText, Glas BG)",
            ).forEach { (id, label) ->
                Pill(if (open == id) "Hide $label" else "Show $label", onClick = { open = if (open == id) null else id })
                if (open == id) fullText?.let { Secondary(it) }
            }
        }
        CCard {
            CardTitle("Installed voices")
            Secondary("From each voice's model card.")
            if (voices.isEmpty()) Secondary("No voices installed.")
            voices.sortedBy { it.key }.forEach { v ->
                val lic = ModelCard.licenses(core.store.card(v.key))
                Column {
                    Text(v.key, color = c.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Secondary(lic.joinToString("; ").ifEmpty { "Not stated in the model card" })
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}
