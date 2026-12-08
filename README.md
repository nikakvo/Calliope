# Calliope

Calliope is an offline text-to-speech engine for Android. It plays Piper voices
(https://huggingface.co/rhasspy/piper-voices) and works as the system TTS engine, so book readers
(Librera, Moon+ Reader and others), TalkBack and every other app that uses Android text-to-speech
can speak with it. It is not a reader app itself.

- Fully offline: speech is synthesized on the phone.
- Mixed text: inside one utterance, runs in another script (for example English words in a
  Bulgarian book) are read by a voice of that language. Language detection inside the text
  (letters only some languages use, then the fastText lid.176 model on the phone) also finds
  same-script quotes, such as an English title in a Spanish book. It can be turned off.
- Numbers, dates, money, units, Roman numerals and common abbreviations are written out before
  speaking (Bulgarian and English), so the voices do not spell them.
- Pronunciation dictionary: per language, "word -> how to say it", with JSON import and export.
- Smooth long reading: the first sentence of every utterance is streamed, the rest is synthesized
  ahead while audio plays, silence at the edges of every piece is trimmed, and synthesis can be
  stopped at once.
- Warm voices: only the most used voices stay loaded; other installed voices load when needed.

Calliope is named after the Greek muse whose name means "beautiful voice".

## Project layout

- `engine` - libpiper (OHF-Voice/piper1-gpl) through JNI, voice store and import (the voice model
  is split into encoder and decoder for streaming), audio processing (silence trim, resampling).
- `text` - text cleanup, sentence splitting, language runs and detection, number and abbreviation
  normalization, user dictionary. Plain Kotlin, unit tested.
- `ttsservice` - the Android `TextToSpeechService`, voice selection, warm voices, settings.
- `app` - the user interface (Voices, Test, Settings).
- `native` - reproducible libpiper build for Android: `build-libpiper.sh` and the local patches.

## Build

Needs JDK 21, the Android SDK and NDK r30 (`ANDROID_NDK_HOME`), cmake, ninja, curl, unzip, zip.

```
./native/build-libpiper.sh      # libpiper + ONNX Runtime + espeak-ng-data (pinned, checksummed)
./native/fetch-langid.sh        # fastText lid.176.ftz language model (checksummed)
./gradlew :app:assembleRelease
```

`build-libpiper.sh` clones piper1-gpl at a fixed tag, applies `native/patches/*.patch`, links against
the prebuilt `libonnxruntime.so` of the official `onnxruntime-android` AAR and takes espeak-ng-data
from the matching `piper-tts` wheel. The fastText 0.9.2 sources used for language detection are
vendored in `engine/src/main/cpp/third_party/fasttext`. Run
`./gradlew :text:test :engine:testDebugUnitTest :ttsservice:testDebugUnitTest` for the unit tests.

## Voices

Import a voice in the Voices tab: select its `.onnx` model and `.onnx.json` config together.

## License

GPL-3.0-or-later (see LICENSE). libpiper and espeak-ng are GPL-3.0; ONNX Runtime and the fastText
code are MIT. The fastText lid.176 model (https://fasttext.cc) is CC BY-SA 3.0 and ships unchanged
as a separate asset. The app's Settings -> About -> Licenses lists every component. Each voice has
its own license in its MODEL_CARD on Hugging Face.
