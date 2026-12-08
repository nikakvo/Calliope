// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.ttsservice

import android.media.AudioFormat
import android.os.PowerManager
import android.os.SystemClock
import android.speech.tts.SynthesisCallback
import android.speech.tts.SynthesisRequest
import android.speech.tts.TextToSpeech
import android.speech.tts.TextToSpeechService
import android.speech.tts.Voice
import android.util.Log
import com.nikakvo.calliope.engine.VoiceInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.util.Locale

/** The Android system TTS engine. */
class CalliopeTtsService : TextToSpeechService() {

    private lateinit var core: CalliopeCore
    private lateinit var renderer: UtteranceRenderer
    private lateinit var wakeLock: PowerManager.WakeLock

    @Volatile private var current: Job? = null
    @Volatile private var stopRequestedAt = 0L
    @Volatile private var currentLang = arrayOf("", "", "")

    private var monitor: PlaybackMonitor? = null

    override fun onCreate() {
        core = CalliopeCore.get(this)
        if (core.settings.metricsLog) monitor = PlaybackMonitor(this, core.metrics).also { it.start() }
        renderer = UtteranceRenderer(core)
        wakeLock = (getSystemService(POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "calliope:synthesis")
            .apply { setReferenceCounted(false) }
        super.onCreate()
    }

    override fun onDestroy() {
        monitor?.stop()
        super.onDestroy()
    }

    // ---- languages and voices ---------------------------------------------

    private fun voicesFor(lang: String?, country: String?): Pair<Int, VoiceInfo?> {
        val family = core.familyForIso3(lang ?: "") ?: return TextToSpeech.LANG_NOT_SUPPORTED to null
        val v = core.voiceForLanguage(family, null) ?: return TextToSpeech.LANG_NOT_SUPPORTED to null
        if (country.isNullOrEmpty()) return TextToSpeech.LANG_AVAILABLE to v
        val match = core.installed().firstOrNull { it.family == family && iso3Country(it.locale).equals(country, true) }
        return if (match != null) TextToSpeech.LANG_COUNTRY_AVAILABLE to (core.voiceForLanguage(family, match.locale.country))
        else TextToSpeech.LANG_AVAILABLE to v
    }

    override fun onIsLanguageAvailable(lang: String?, country: String?, variant: String?): Int {
        awaitVoicesQuietly()
        return voicesFor(lang, country).first
    }

    override fun onLoadLanguage(lang: String?, country: String?, variant: String?): Int {
        awaitVoicesQuietly()
        val (r, v) = voicesFor(lang, country)
        if (r >= TextToSpeech.LANG_AVAILABLE) {
            currentLang = arrayOf(lang ?: "", country ?: "", "")
            // Warm up the voice the app is about to use
            v?.let {
                core.scope.launch {
                    // Load only: the voice is not in use until an utterance takes it
                    try { core.acquire(listOf(it.key)); core.release(listOf(it.key)) } catch (e: Exception) { }
                }
            }
        }
        return r
    }

    override fun onGetLanguage(): Array<String> = currentLang

    override fun onGetVoices(): List<Voice> {
        awaitVoicesQuietly()
        return core.installed().map { v ->
            Voice(
                v.key, v.locale,
                if (v.quality == "high" || v.quality == "medium") Voice.QUALITY_HIGH else Voice.QUALITY_NORMAL,
                Voice.LATENCY_LOW, false, emptySet(),
            )
        }
    }

    override fun onIsValidVoiceName(voiceName: String?): Int =
        if (core.installed().any { it.key == voiceName }) TextToSpeech.SUCCESS else TextToSpeech.ERROR

    override fun onLoadVoice(voiceName: String?): Int = onIsValidVoiceName(voiceName)

    override fun onGetDefaultVoiceNameFor(lang: String?, country: String?, variant: String?): String? {
        awaitVoicesQuietly()
        return voicesFor(lang, country).second?.key
    }

    private fun awaitVoicesQuietly() {
        if (core.status.value.ready) return
        try { runBlocking { withTimeout(10_000) { core.engine() } } } catch (e: Exception) { /* reported in the app */ }
    }

    private fun iso3Country(l: Locale) = try { l.isO3Country } catch (e: Exception) { l.country }

    // ---- synthesis -----------------------------------------------------------

    override fun onStop() {
        stopRequestedAt = SystemClock.elapsedRealtime()
        current?.cancel()
        core.engineIfReady()?.cancelRunning()
    }

    override fun onSynthesizeText(request: SynthesisRequest, callback: SynthesisCallback) {
        val t0 = SystemClock.elapsedRealtime()
        stopRequestedAt = 0L
        wakeLock.acquire(10 * 60 * 1000L)
        val stats = RenderStats()
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        val m = JSONObject().put("event", "utt").put("t0", t0).put("screenOn", pm.isInteractive).put("len", request.charSequenceText?.length ?: 0)
            .put("lang", "${request.language}-${request.country}").put("rate", request.speechRate)
            .put("pitch", request.pitch).put("uid", request.callerUid)
            .put("thermal", core.thermal.status).put("headroom", core.thermal.headroom().let { if (it.isNaN()) JSONObject.NULL else Math.round(it * 1000) / 1000.0 })
        try {
            try {
                runBlocking { withTimeout(20_000) { core.engine() } }
            } catch (e: Exception) {
                Log.e(TAG, "engine not ready", e)
                callback.error(TextToSpeech.ERROR_SERVICE)
                return
            }
            val main = request.voiceName?.let { n -> core.installed().firstOrNull { it.key == n } }
                ?: voicesFor(request.language, request.country).second
                ?: core.installed().firstOrNull()
            if (main == null) {
                callback.error(TextToSpeech.ERROR_NOT_INSTALLED_YET)
                return
            }
            val plan = renderer.plan(request.charSequenceText ?: "", main)
            core.settings.countFamilyUse(plan.pieces.map { it.voice.family }.distinct())
            m.put("voice", main.key).put("pieces", plan.pieces.size).put("voices", plan.voiceKeys.joinToString(","))
                .put("outRate", plan.outRate).put("planMs", Math.round(plan.planMs * 100) / 100.0)
                .put("langs", plan.pieces.map { it.piece.family }.distinct().joinToString(","))
            plan.detection?.let { d -> m.put("lidCalls", d.detectorCalls).put("lidUs", d.detectorNanos / 1000) }
            if (callback.start(plan.outRate, AudioFormat.ENCODING_PCM_16BIT, 1) != TextToSpeech.SUCCESS) return
            if (plan.pieces.isEmpty()) {
                callback.done()
                return
            }
            val speed = (request.speechRate / 100f) * core.settings.speedFactor
            val pitch = (request.pitch / 100f) * core.settings.pitchFactor
            val maxBuf = callback.maxBufferSize.coerceAtLeast(2048)
            var bytes = 0L
            var first = -1L
            var stopped = false
            var wordCount = 0
            try {
                runBlocking {
                    current = coroutineContext[Job]
                    if (stopRequestedAt != 0L) current?.cancel()
                    renderer.render(plan, speed.coerceIn(0.1f, 6f), pitch.coerceIn(0.25f, 4f), onVoiceLoad = { ms ->
                        m.put("voiceLoadMs", ms)
                    }, onSynthesisDone = {
                        m.put("synthDoneMs", SystemClock.elapsedRealtime() - t0)
                    }, stats = stats).collect { a ->
                        if (first < 0 && !a.silence) first = SystemClock.elapsedRealtime() - t0
                        // Word highlight: positions in frames of this utterance, offsets in the request text
                        for (w in a.words) {
                            callback.rangeStart(w.frame.toInt(), w.start, w.end)
                            wordCount++
                        }
                        var off = 0
                        while (off < a.pcm.size) {
                            val n = minOf(maxBuf, a.pcm.size - off)
                            if (callback.audioAvailable(a.pcm, off, n) != TextToSpeech.SUCCESS) {
                                throw CancellationException("framework stopped the utterance")
                            }
                            off += n
                            bytes += n
                        }
                    }
                }
            } catch (e: CancellationException) {
                stopped = true
            } finally {
                current = null
            }
            m.put("cpuset", com.nikakvo.calliope.engine.ProcInfo.cpuset())
                .put("cpus", stats.cpus.sorted().joinToString(","))
                .put("engineMs", Math.round(stats.engineMs))
                .put("synthAudioMs", Math.round(stats.synthAudioMs))
                .put("rtf", if (stats.synthAudioMs > 0) Math.round(stats.engineMs / stats.synthAudioMs * 1000) / 1000.0 else 0.0)
                .put("trimLeadMs", Math.round(stats.trimmedLeadMs)).put("trimTrailMs", Math.round(stats.trimmedTrailMs))
                .put("phonMs", Math.round(stats.phonemizeMs)).put("firstChunkMs", Math.round(stats.firstChunkMs))
                .put("text", (request.charSequenceText ?: "").toString().take(60))
                .put("purgeMs", Math.round(stats.purgeMs * 10) / 10.0)
                .put("spoken", plan.pieces.joinToString(" | ") { "${it.voice.family}:${it.piece.text}" }.take(160))
            m.put("firstMs", first).put("audioMs", bytes * 1000 / 2 / plan.outRate).put("words", wordCount)
            if (stopped) {
                if (stopRequestedAt != 0L) m.put("stopMs", SystemClock.elapsedRealtime() - stopRequestedAt)
                m.put("stopped", true)
            } else {
                callback.done()
            }
        } catch (e: Exception) {
            Log.e(TAG, "synthesis failed", e)
            m.put("error", e.toString())
            callback.error(TextToSpeech.ERROR_SYNTHESIS)
        } finally {
            m.put("endMs", SystemClock.elapsedRealtime() - t0).put("thermalEnd", core.thermal.status)
            wakeLock.release()
            if (core.settings.metricsLog) core.metrics.write(m)
        }
    }

    companion object {
        private const val TAG = "CalliopeTts"
    }
}
