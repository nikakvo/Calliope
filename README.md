<p align="center">
  <img src="docs/banner.png" alt="Calliope - offline text-to-speech engine for Android" width="100%">
</p>

# Calliope

Calliope is an offline text-to-speech engine for Android built on [Piper](https://github.com/OHF-Voice/piper1-gpl)
voices, TinyVoca voices for 40 languages, Kitten TTS 2 voices for 8 languages and the Glas BG voices for
Bulgarian. It works as the system text-to-speech engine, so book readers (Librera, Moon+ Reader and others), TalkBack, navigation apps and every other app that
uses Android text-to-speech can speak with it. It is an engine, not a reader app: you keep reading in the app
you like, and Calliope does the speaking.

Calliope is named after the Greek muse whose name means "beautiful voice".

<p align="center">
  <img src="docs/screenshot-voices.png" alt="Voices" width="49%">
  <img src="docs/screenshot-settings.png" alt="Settings" width="49%">
</p>

## Features

- **System TTS for any app**: book readers, TalkBack, navigation and everything else that uses Android
  text-to-speech.
- **Piper voices catalog**: every voice of [rhasspy/piper-voices](https://huggingface.co/rhasspy/piper-voices),
  with samples. Nothing is downloaded until you pick a voice.
- **TinyVoca voices for 40 languages**: small models (14 to 42 MB) by many authors, trained for the languages they
  speak, with text rules for each language in the app: numbers, dates, short forms, word stress. Many have several
  speakers or styles.
- **Kitten TTS 2 voices for 8 languages**: 37 natural speakers by [KittenML](https://huggingface.co/KittenML), 19 to
  30 MB per language.
- **Glas BG voices for Bulgarian**: three generations by [Mony Dochev](https://huggingface.co/monydochev) with
  five or six speakers each (women and men), word stress by context
  ([bgmstress2](https://huggingface.co/monydochev/bgmstress2)) and intonation over the whole sentence.
- **Mixed text**: an English quote inside a Bulgarian or Spanish book is read by an English voice. Runs in
  another script are found by their letters; same-script quotes by the fastText language model on the phone.
  It can be turned off. Glas BG 3 and 3 Fast read English inside Bulgarian text with their own voice (a switch in
  Settings gives it to the English voice instead).
- **Smooth long reading**: the first sentence of every utterance is streamed, the rest is synthesized ahead
  while audio plays, and only the voices you use stay loaded. On a recent phone the first words start in
  about a tenth of a second, and reading keeps going with the screen off.
- **Text normalization**: dates, numbers, money, units, Roman numerals and common abbreviations are written
  out before speaking (Bulgarian, English and the languages of the TinyVoca voices).
- **Pronunciation dictionary**: per language, "word -> how to say it", with JSON import and export.
- **Voice updates**: only changed files are downloaded, and a retrained voice can be compared with the old
  one before you keep it.
- **Measured values**: first audio, speed (RTF) and memory of every voice, plus a benchmark.
- **Background reading guide** that shows the real battery and autostart state of your phone.
- **Dark and light theme**, and a check for new Calliope releases.

## Using Calliope as the system TTS

1. Install Calliope and open it once. The first screen explains background reading; then the Voices tab
   suggests a voice for your phone's language.
2. Download at least one voice (Voices or Catalog tab).
3. Open Android Settings -> Accessibility -> Text-to-speech output (the place differs between phones;
   searching Settings for "Text-to-speech" finds it) and choose **Calliope** as the preferred engine.
4. Android then shows its standard warning for every engine that is not part of the system: "This speech
   synthesis engine may be able to collect all the text that will be spoken, including personal data like
   passwords and credit card numbers...". Calliope has to receive the text to speak it, but it never sends
   text anywhere: speech synthesis, language detection and text processing never use the network.
5. Start reading aloud in your reader app. The reader sends the language of the book; Calliope picks the
   voice for that language and switches voices for foreign quotes by itself.

## Voices

- The APK contains no voices. The Catalog tab lists every voice of
  [rhasspy/piper-voices](https://huggingface.co/rhasspy/piper-voices) with search, language filter and
  samples. Downloads resume after a network loss and every file is checked against the catalog checksum.
- The catalog has a section for each family: Mony Dochev (Glas BG), Kitten TTS 2, TinyVoca and Piper. Search and the language filter
  work across all of them.
- TinyVoca: Arabic, Belarusian, Bengali, Chinese, Danish, Dutch, English, French, German, Greek, Gujarati, Hindi,
  Indonesian, Italian, Japanese, Kannada, Kazakh, Korean, Luganda, Malagasy, Malayalam, Manipuri, Marathi, Odia, Persian,
  Polish, Portuguese (Brazil and Portugal), Punjabi, Russian, Sanskrit, Sindhi, Sinhala, Spanish, Swahili, Tamil, Telugu,
  Turkish, Urdu, Uzbek and Vietnamese. Author, license and changes are on each voice card. Models that had to be converted
  or changed for Calliope are kept in [nikakvo/calliope-voices](https://github.com/nikakvo/calliope-voices). A new version
  of a TinyVoca voice comes with a new version of Calliope.
- Kitten TTS 2 ([kitten-tts-2-nano](https://huggingface.co/KittenML/kitten-tts-2-nano)): English (10 speakers), German,
  Hindi, Italian, Portuguese (Brazil), Russian and Spanish (4 each) and French (3).
- Piper voices with text rules of their own (Hebrew, Lithuanian, Sesotho, Setswana, Thai, Xhosa) get them from Calliope.
- Glas BG (Bulgarian, in the same catalog): **Glas BG 2** ([bgmtts2](https://huggingface.co/monydochev/bgmtts2),
  32 MB, 5 speakers) starts speaking first, **Glas BG 3** ([bgmtts3](https://huggingface.co/monydochev/bgmtts3),
  35 MB, 6 speakers) also has English sounds, **Glas BG 3 Fast**
  ([bgmtts3-fast](https://huggingface.co/monydochev/bgmtts3-fast), 50 MB, 6 speakers) needs the least CPU time.
  The speaker is chosen on the voice card. New versions are offered like those of the Piper voices; one that needs
  a newer Calliope is only announced.
- One voice per language is used for reading; you choose it on the voice card ("Used for ...").
- Updates: Calliope checks the voice repository (only its commit, a few KB; the list is fetched again only
  when it changed). A changed config or model card downloads only that small file; a retrained model is
  downloaded next to the old one, and the update screen lets you play both and choose "Keep new" or "Keep old".
- Import: voice files you already have can be added in the Voices tab - select the `.onnx` model and its
  `.onnx.json` config together.

## Network

Calliope connects to two services only:

- **Hugging Face** (huggingface.co): the voice catalog, voice samples, voice downloads and the voice update
  check. Downloads and update checks can be limited to Wi-Fi.
- **GitHub**: some TinyVoca voices, the Hebrew Piper voice noa and their samples are downloaded from
  raw.githubusercontent.com when you ask for them. Once a day the GitHub API (api.github.com) is asked for the
  latest release of nikakvo/Calliope (a few KB, also on mobile data; can be turned off in Settings). A newer version is shown as a notification and a card
  with the release notes and a link to the release page. Calliope never downloads or installs an APK itself.

Nothing else. Speech never leaves your phone.

## Background reading (battery and autostart)

Reader apps send Calliope one sentence after another. With the screen off, an aggressive battery saver can
pause Calliope between sentences and reading stalls. The guide on the first start and the Background
reading card in Settings show the real state of your phone:

- **Battery optimization**: "Allow running in the background" opens Android's standard dialog
  (Not restricted is the goal).
- **Autostart** (on phones that have it, such as Xiaomi, Huawei, Honor, Oppo, OnePlus, Realme, Vivo and
  Asus): a button opens the phone's own Autostart screen. Where the state cannot be read, the card says so.
- "App info" opens the app's battery and restriction settings for phones with extra switches.

Calliope uses the CPU only while it speaks.

## Installing

Download `Calliope-<version>.apk` from the [Releases](https://github.com/nikakvo/Calliope/releases) page and open it. Android asks you once to allow installs from your browser or file manager ("Install unknown apps").

### Android developer verification (from 2027)

Google is adding developer verification to certified Android devices. Since 30 September 2026 it applies only to apps installed from participating app stores in Brazil, Indonesia, Singapore and Thailand; in 2027 Google expands it worldwide to all apps. Calliope's developer is not registered with Google's developer verification, so once it applies on your phone, Calliope can be installed only after a one-time setup that Google calls the **advanced flow** ([Google's description](https://android-developers.googleblog.com/2026/03/android-developer-verification.html), [FAQ](https://developer.android.com/developer-verification/guides/faq)):

1. Turn on Developer options (usually Settings -> About phone -> tap "Build number" seven times; the name differs on some phones).
2. Start the advanced flow and confirm that nobody is talking you into it (a short check against scam calls).
3. Restart the phone and unlock it again.
4. Wait the one-time protective period of one day, then come back and confirm with your fingerprint, face unlock or PIN.
5. Choose whether installs from unverified developers stay allowed for 7 days or indefinitely.
6. Open the Calliope APK. Android still shows a warning that the app comes from an unverified developer: tap **Install anyway**.

Developer options can be turned off again afterwards; the setting stays. Updates of such apps need the advanced flow to stay enabled. Installing with `adb install Calliope-<version>.apk` from a computer is not affected and has no waiting period.

## Building

Needs JDK 21, the Android SDK and NDK r30 (`ANDROID_NDK_HOME`), cmake, ninja, curl, unzip, zip.

```
./native/build-libpiper.sh      # libpiper + ONNX Runtime + espeak-ng-data (pinned, checksummed)
./native/fetch-langid.sh        # fastText lid.176.ftz language model (checksummed)
./gradlew :app:assembleRelease
```

`./build.sh` runs all unit tests and builds a signed release APK. Signing settings come from the
environment (`KEYSTORE`, `KEY_ALIAS`, passwords), a git-ignored `build.local.env`, or a git-ignored
`keystore.properties`; the APK is copied to `OUT_DIR` (default `dist`).

`build-libpiper.sh` clones piper1-gpl at a fixed tag, applies `native/patches/*.patch`, links against the
prebuilt `libonnxruntime.so` of the official `onnxruntime-android` AAR and takes espeak-ng-data from the
matching `piper-tts` wheel. The fastText 0.9.2 sources used for language detection are vendored in
`engine/src/main/cpp/third_party/fasttext`. Unit tests alone:
`./gradlew :text:test :engine:testDebugUnitTest :ttsservice:testDebugUnitTest`.

Project layout:

- `engine` - libpiper and the Glas BG, TinyVoca and Kitten synthesis through JNI, voice store and import (each model is split into encoder and decoder for
  streaming), audio processing (silence trim, resampling, speed and pitch).
- `text` - text cleanup, sentence splitting, language runs and detection, normalization, user dictionary, text
  rules of Glas BG (their word lists are made by `tools/glas-assets.py`), TinyVoca, Kitten and some Piper voices.
  Plain Kotlin, unit tested.
- `ttsservice` - the Android `TextToSpeechService`, voice selection, warm voices, catalog, downloads,
  updates, settings.
- `app` - the user interface (Voices, Catalog, Test, Settings, dictionary, benchmark, about).
- `native` - reproducible libpiper build for Android: `build-libpiper.sh` and the local patches.

## Licenses

Calliope is licensed under **GPL-3.0-or-later** (see [LICENSE](LICENSE)).

- libpiper ([OHF-Voice/piper1-gpl](https://github.com/OHF-Voice/piper1-gpl)) and espeak-ng: GPL-3.0
- ONNX Runtime and the fastText code: MIT
- Glas BG text rules, word lists and synthesis code (ported), Copyright (c) 2026 Mony Dochev: MIT
- TinyVoca text rules (ported from their authors) and their word lists: several open licenses, each listed in the app
- fastText language model lid.176 ([fasttext.cc](https://fasttext.cc/docs/en/language-identification.html)):
  CC BY-SA 3.0, shipped unchanged as a separate asset
- Sonic (speed and pitch) and AndroidX: Apache-2.0
- Kitten TTS 2 text rules (ported from kittenml) and the English word lists of misaki: Apache-2.0; words of the CMU
  Pronouncing Dictionary: BSD-2-Clause
- Test sentences (from rhasspy/piper-samples, mostly Wikipedia text): CC BY-SA 4.0
- Voices: each voice has its own license, shown on its card and in its MODEL_CARD on Hugging Face. Glas BG 2 and 3: MIT.
  Glas BG 3 Fast: CC BY 4.0, by Mony Dochev, adapted from Kartoffel-TinyVoca-v0.4 by Sebastian Bodza

Settings -> About & licenses in the app lists every component with its full license text.

Developed by [Tears Burn](https://github.com/nikakvo).
