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

private const val CMUDICT_TEXT = "Copyright (C) 1993-2015 Carnegie Mellon University. All rights reserved.\n\n" +
    "Redistribution and use in source and binary forms, with or without modification, are permitted provided that the following " +
    "conditions are met:\n\n" +
    "1. Redistributions of source code must retain the above copyright notice, this list of conditions and the following disclaimer. " +
    "The contents of this file are deemed to be source code.\n\n" +
    "2. Redistributions in binary form must reproduce the above copyright notice, this list of conditions and the following " +
    "disclaimer in the documentation and/or other materials provided with the distribution.\n\n" +
    "This work was supported in part by funding from the Defense Advanced Research Projects Agency, the Office of Naval Research and " +
    "the National Science Foundation of the United States of America, and by member companies of the Carnegie Mellon Sphinx Speech " +
    "Consortium. We acknowledge the contributions of many volunteers to the expansion and improvement of this dictionary.\n\n" +
    "THIS SOFTWARE IS PROVIDED BY CARNEGIE MELLON UNIVERSITY ``AS IS'' AND ANY EXPRESSED OR IMPLIED WARRANTIES, INCLUDING, BUT NOT " +
    "LIMITED TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL " +
    "CARNEGIE MELLON UNIVERSITY NOR ITS EMPLOYEES BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR " +
    "CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR " +
    "PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT " +
    "(INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF " +
    "SUCH DAMAGE."

private const val UNIDIC_TEXT = "Copyright (c) 2011-2021, The UniDic Consortium. All rights reserved.\n\n" +
    "Redistribution and use in source and binary forms, with or without modification, are permitted provided that the following " +
    "conditions are met:\n\n" +
    "* Redistributions of source code must retain the above copyright notice, this list of conditions and the following " +
    "disclaimer.\n\n" +
    "* Redistributions in binary form must reproduce the above copyright notice, this list of conditions and the following " +
    "disclaimer in the documentation and/or other materials provided with the distribution.\n\n" +
    "* Neither the name of the UniDic Consortium nor the names of its contributors may be used to endorse or promote products " +
    "derived from this software without specific prior written permission.\n\n" +
    "THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS \"AS IS\" AND ANY EXPRESS OR IMPLIED WARRANTIES, " +
    "INCLUDING, BUT NOT LIMITED TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE DISCLAIMED. " +
    "IN NO EVENT SHALL THE COPYRIGHT OWNER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR " +
    "CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR " +
    "PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR " +
    "TORT (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE " +
    "POSSIBILITY OF SUCH DAMAGE."

private val components = listOf(
    Component("Calliope", "This app", "GPL-3.0-or-later", "https://www.gnu.org/licenses/gpl-3.0.html"),
    Component("Piper (libpiper) 1.9.3", "Speech synthesis, OHF-Voice/piper1-gpl, with Calliope's patches", "GPL-3.0",
        "https://github.com/OHF-Voice/piper1-gpl"),
    Component("espeak-ng", "Turns text into phonemes (data from piper-tts 1.9.3)", "GPL-3.0-or-later",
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
    Component("Kitten TTS 2 (kittenml 0.9.9)", "Text rules, ported to Kotlin, and the Kitten voices, downloaded by you from their maker KittenML",
        "Apache-2.0", "https://huggingface.co/KittenML/kitten-tts-2-nano"),
    Component("misaki 0.9.4", "English word lists of the Kitten voices, by hexgrad, with words of the CMU Pronouncing Dictionary (Copyright (C) 1993-2015 Carnegie Mellon University, BSD-2-Clause)",
        "Apache-2.0", "https://github.com/hexgrad/misaki"),
    Component("TinyVoca", "Text rules of the TinyVoca voices, ported to Kotlin with changes: tiny-voca by Muhammed Nazeem and its versions for " +
        "English (dizione), Spanish (marcosmaceo), French (DanielSuncost), Dutch (tetsuo), Brazilian Portuguese (tiny-voca-ptbr-kokoro, Copyright 2026 Aleph Santos), " +
        "Russian (egnch), Sinhala (Emindu), Turkish (oddadmix), Chinese (qora-voca-zh, Copyright 2026 ValueMoonLab) Greek (tiny-voca-gr by Konstantinos Perifanos), Hindi and ten other Indian languages (tiny-voca-hindi and tiny-voca-indic-30m by RL10x), Malayalam (malayalam-tiny-voca by AslamSDM), Arabic (tiny-voca-arabic by oddadmix), Danish (tiny-voca-da by gowombat, with the NST lexicon of Språkbanken, CC0-1.0), Indonesian (tiny-voca-id, Copyright 2026 the tiny-voca-id contributors), Italian (tiny-voca-it by carbogninalberto), Kazakh (Tiny Voca Kazakh by Smit-TV), Luganda (tiny-voca-lg by Henry Hale), Persian and Urdu (oddadmix), Portuguese (tiny-voca-pt-pt with pronuncia-pt 0.4.6, Copyright 2026 José Rui), Telugu (telugu-tiny-voca by JaiJaya) and Uzbek (Inomjonov)", "Apache-2.0", "https://github.com/n4ze3m/tiny-voca"),
    Component("BelG2P", "Belarusian text rules of the TinyVoca voice SmallBE TTS (archivartaunik), changed to run without logs and on Android 10; by Aleś Bułojčyk " +
        "and contributors, numbers and short forms by archivartaunik, ported to Kotlin", "LGPL-3.0", "https://github.com/Belarus/BelG2P"),
    Component("German dizione", "German text rules and word list of the TinyVoca voice Kartoffel (Sebastian Bodza), ported to Kotlin with changes; from dizione by Muhammed Nazeem", "Apache-2.0", "https://huggingface.co/SebastianBodza/Kartoffel-TinyVoca-Nano"),
    Component("German Wiktionary and WikiPron", "Pronunciation of 700 000 German words, made into a compact list", "CC-BY-SA-4.0", "https://de.wiktionary.org"),
    Component("GrammarDB 1.0.1", "Belarusian word forms with stress, made into a compact list; by Aleś Bułojčyk and contributors", "CC-BY-SA-4.0", "https://github.com/Belarus/GrammarDB"),
    Component("SmallBE TTS", "Belarusian TinyVoca voice, downloaded by you from its maker archivartaunik", "MIT", "https://huggingface.co/archivartaunik/SmallBE_TTS"),
    Component("Pocket Voices (Korean, Japanese, Vietnamese)", "Korean, Japanese and Vietnamese text rules, ported to Kotlin, and the TinyVoca voices by datmt, changed (tone, place in the syllable and stress in one input) and hosted in nikakvo/calliope-voices; trained on synthetic speech of VoxCPM2 by OpenBMB (Apache-2.0)", "Apache-2.0", "https://huggingface.co/datmt24/pocket-voices"),
    Component("UniDic 2.1.2", "Japanese words with their readings and accents, by the UniDic Consortium, as prepared by Pocket Voices", "BSD-3-Clause", "https://clrd.ninjal.ac.jp/unidic/", UNIDIC_TEXT),
    Component("hanja_hangul", "Readings of Hanja in the Korean text rules, by Masoris Karam Kim", "CC0-1.0", "https://github.com/masoris/hanja_hangul"),
    Component("piper1-gpl text rules", "Rules for Xhosa, Sesotho, Setswana, Lithuanian, Hebrew and Thai, ported to Kotlin; tables from orthography2ipa (Apache-2.0), Epitran (MIT) and CLDR (Unicode-3.0)", "GPL-3.0-or-later", "https://github.com/OHF-Voice/piper1-gpl"),
    Component("Lithuanian accents", "Word list from liepa-tts (Vilnius University) and g2p-lt-lexicon (Arunas Smaliukas)", "CC-BY-4.0", "https://github.com/svogunas/g2p-lt-lexicon"),
    Component("TLTK", "Thai syllables and their reading by Wirote Aroonmanakun, ported to Kotlin with its counts and word list", "MIT", "https://pypi.org/project/tltk/"),
    Component("Nakdimon", "Model that adds Hebrew vowel points, changed (8 bit weights)", "MIT", "https://github.com/elazarg/nakdimon"),
    Component("piper-he-noa", "Hebrew voice noa by thewh1teagle, a Piper voice with changed inputs, hosted in nikakvo/calliope-voices", "CC-BY-4.0", "https://huggingface.co/thewh1teagle/piper-he-noa"),
    Component("renikud", "Model that reads Hebrew without vowel points, changed (the choice is part of the graph), downloaded with the Hebrew voice; the reading of its answers from renikud-plus (Apache-2.0)", "CC-BY-4.0", "https://huggingface.co/renikud/renikud"),
    Component("hebrew-num2words", "Hebrew numbers, ported to Kotlin with changes", "Apache-2.0", "https://pypi.org/project/hebrew-num2words/"),
    Component("mg-voca", "Malagasy text rules, ported to Kotlin with changes, and the TinyVoca voices, downloaded by you from their maker darioooooo0o; trained on the Afrivoice Malagasy dataset by Digital Umuganda (CC BY 4.0)", "Apache-2.0", "https://huggingface.co/darioooooo0o/malagasy-tts-mgvoca"),
    Component("CATT", "Vowel marks of the Arabic TinyVoca voice, downloaded with it; by Abjad AI, exported to ONNX", "Apache-2.0", "https://github.com/abjadai/catt"),
    Component("persian-g2p-tiny", "Readings of the Persian TinyVoca voice, downloaded with it; by mehdi-hf, exported to ONNX", "MIT", "https://huggingface.co/mehdi-hf/persian-g2p-tiny"),
    Component("wymowa", "Polish text rules and word lists of the TinyVoca voice, ported to Kotlin with changes: slyszeglosy by Damian Trojnar, " +
        "mikolai-tts-tyci by adamo1139", "Apache-2.0", "https://github.com/adamo1139/mikolai-tts-tyci"),
    Component("Epitran 1.36.0", "Marathi letters to sounds for the TinyVoca voice, ported to Kotlin", "MIT", "https://github.com/dmort27/epitran", "Copyright (c) 2016 David Mortensen"),
    Component("indic-numtowords 1.1.0", "Number words of the TinyVoca voices for Indian languages, made into tables", "MIT", "https://github.com/AI4Bharat/indic-numtowords", "Copyright (c) 2022 AI4Bhārat"),
    Component("Natura dictionaries 20251001", "Spelling lists of the Portuguese TinyVoca voice, derived from the Hunspell dictionaries for European Portuguese", "LGPL-2.1, distributed under GPL-3.0",
        "https://natura.di.uminho.pt", "Copyright (C) 2006-2009 José João de Almeida, Rui Vilela, Alberto Simões, Universidade do Minho"),
    Component("Navoiy TTS", "Number rules of the Uzbek TinyVoca voice, ported to Kotlin with changes", "Apache-2.0", "https://huggingface.co/aisha-org/navoiy-tts", "Copyright 2026 Aisha AI"),
    Component("CMUdict", "English word list of the TinyVoca voice, changed by dizione and packed for this app; English words in Vietnamese spelling by datmt", "BSD-2-Clause", "https://github.com/cmusphinx/cmudict", CMUDICT_TEXT),
    Component("Wikipedia Homograph Data", "By Google; the weights that tell English words spelled alike apart were trained on it", "Apache-2.0",
        "https://github.com/google-research-datasets/WikipediaHomographData"),
    Component("jieba", "Cuts Chinese sentences into words: word list, model and method, for the TinyVoca voice", "MIT", "https://github.com/fxsjy/jieba", "Copyright (c) 2013 Sun Junyi"),
    Component("pypinyin 0.56.0", "Readings of Chinese characters and phrases for the TinyVoca voice", "MIT", "https://github.com/mozillazg/python-pinyin",
        "Copyright (c) 2016 mozillazg, 闲耘"),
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
                "Apache-2.0" to "Apache-2.0 (Sonic, AndroidX, TinyVoca, Kitten TTS 2, misaki)",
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
