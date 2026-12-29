// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope

import android.app.Activity
import android.os.Bundle
import android.os.SystemClock
import com.nikakvo.calliope.engine.CpuInfo
import com.nikakvo.calliope.engine.EngineConfig
import com.nikakvo.calliope.engine.EspeakData
import com.nikakvo.calliope.engine.GlasText
import com.nikakvo.calliope.engine.Memory
import com.nikakvo.calliope.engine.PiperEngine
import com.nikakvo.calliope.engine.ProcInfo
import com.nikakvo.calliope.engine.SynthOptions
import com.nikakvo.calliope.engine.VoiceStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Measurements over adb (root, the activity is not exported):
 *   am start -n com.nikakvo.calliope/.BenchActivity --es name NAME --ei threads 4
 *     [--es voices k1,k2] [--es config "key=value;key=value"] [--ez pin true] [--ez purge true] [--ei runs 5]
 *     [--es say TEXT]: also writes TEXT as files/bench/KEY-SPEAKER.f32 (raw float samples) for every speaker
 *   --es read TEXT [--es voices k]: only reads TEXT as an app would hear it, to NAME.pcm (16 bit) and the plan to NAME.json
 *   --ez ipa true: asks espeak-ng every line of files/bench/espeak.tsv (voice, text, expected answer) and lists the differences [--es data DIR: other espeak-ng data]
 *   --es install k1,k2: downloads and installs these catalog voices the way the Catalog tab does
 *   --es remove k1,k2: deletes them
 * Uses its own engine (not the TTS service's) and writes files/bench/NAME.json.
 */
class BenchActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val name = intent.getStringExtra("name") ?: "bench"
        val threads = intent.getIntExtra("threads", 4)
        val pin = intent.getBooleanExtra("pin", true)
        val purge = intent.getBooleanExtra("purge", true)
        val runs = intent.getIntExtra("runs", 5)
        val cfg = (intent.getStringExtra("config") ?: "").split(';')
            .mapNotNull { e -> e.split('=', limit = 2).takeIf { it.size == 2 } }.associate { it[0] to it[1] }
        val outDir = File(filesDir, "bench").apply { mkdirs() }
        // Stays in the foreground while it runs: a background process only gets the little cores
        setContentView(android.widget.TextView(this).apply { text = "Calliope benchmark running..."; textSize = 20f })
        CoroutineScope(Dispatchers.Default).launch {
            val res = JSONObject().put("name", name).put("threads", threads).put("pin", pin).put("purge", purge)
                .put("config", JSONObject(cfg as Map<*, *>)).put("bigCores", JSONArray(CpuInfo.bigCores.toList()))
            try {
                val read = intent.getStringExtra("read")
                if (read != null) read(res, read, outDir, name)
                else if (intent.getBooleanExtra("ipa", false)) ipa(res, outDir)
                else if (intent.hasExtra("install") || intent.hasExtra("remove")) voices(res)
                else run(res, threads, pin, purge, runs, cfg, outDir, name)
                res.put("ok", true)
            } catch (e: Throwable) {
                res.put("ok", false).put("error", generateSequence(e) { it.cause }.joinToString(" <- "))
            }
            res.put("cpuset", ProcInfo.cpuset())
            File(outDir, "$name.json").writeText(res.toString(2))
            runOnUiThread { finish() }
        }
    }

    private suspend fun voices(res: JSONObject) {
        val core = com.nikakvo.calliope.ttsservice.CalliopeCore.get(this)
        fun keys(extra: String) = intent.getStringExtra(extra).orEmpty().split(',').filter { it.isNotEmpty() }
        val catalog = core.catalog.refresh()
        for (k in keys("install")) core.downloads.enqueueInstall(requireNotNull(catalog[k]) { "$k is not in the catalog" }, catalog.sha)
        for (k in keys("install")) {
            val s = core.downloads.states.first { it[k]?.active == false }.getValue(k)
            res.put(k, s.error ?: s.result)
        }
        for (k in keys("remove")) { core.deleteVoice(k); res.put(k, "removed") }
        core.refreshVoices()
        res.put("installed", JSONArray(core.store.list().map { it.key }))
    }

    private fun ipa(res: JSONObject, outDir: File) {
        val data = intent.getStringExtra("data") ?: EspeakData.ensure152(this).path
        val t0 = SystemClock.elapsedRealtime()
        val bad = JSONArray()
        var n = 0
        File(outDir, "espeak.tsv").forEachLine { line ->
            val (voice, text, want) = line.split('\t').takeIf { it.size == 3 } ?: return@forEachLine
            val got = com.nikakvo.calliope.engine.PiperNative.nIpa(data, voice, text, '_')?.split(Regex("\\s+"))?.filter { it.isNotEmpty() }?.joinToString(" ")
            n++
            if (got != want) bad.put(JSONArray(listOf(voice, text, want, got)))
        }
        val t0ms = SystemClock.elapsedRealtime() - t0
        // Cost of changing between the data of Piper and of TinyVoca
        val other = EspeakData.ensure(this).path
        val t1 = SystemClock.elapsedRealtimeNanos()
        repeat(50) {
            com.nikakvo.calliope.engine.PiperNative.nIpa(other, "en-us", "a", '_')
            com.nikakvo.calliope.engine.PiperNative.nIpa(data, "es", "a", '_')
        }
        res.put("changeMs", (SystemClock.elapsedRealtimeNanos() - t1) / 1e8)
        res.put("ms", t0ms).put("asked", n).put("different", bad)
    }

    private suspend fun read(res: JSONObject, text: String, outDir: File, name: String) {
        val core = com.nikakvo.calliope.ttsservice.CalliopeCore.get(this)
        core.engine()
        val main = intent.getStringExtra("voices")?.let { k -> core.installed().first { it.key == k } } ?: core.voiceForLanguage("bg")!!
        core.languageId.ensureLoaded()
        // Behind the lock screen only the little cores work: not the speed of the voice in real use
        val renderer = com.nikakvo.calliope.ttsservice.UtteranceRenderer(core, recordSpeed = false)
        val plan = renderer.plan(text, main)
        res.put("rate", plan.outRate).put("pieces", JSONArray(plan.pieces.map { "${it.voice.key}: ${it.piece.text}" }))
        val buf = java.io.ByteArrayOutputStream()
        val words = JSONArray() // what the reader app highlights, and when
        core.acquire(plan.voiceKeys)
        // Ahead of the player: audio made so far minus the time since the first sound. Below 0 = a gap
        val t0 = SystemClock.elapsedRealtime()
        var first = -1L
        var ahead = Long.MAX_VALUE
        var pss = 0L
        var chunks = 0
        renderer.render(plan, 1f, 1f).collect { a ->
            val now = SystemClock.elapsedRealtime()
            if (first < 0) first = now else ahead = minOf(ahead, buf.size() * 500L / plan.outRate - (now - first))
            if (chunks++ % 20 == 0) pss = maxOf(pss, Memory.pssKb().toLong())
            for (w in a.words) words.put("${w.frame * 1000 / plan.outRate} ${text.substring(w.start, w.end)}")
            buf.write(a.pcm)
        }
        core.release(plan.voiceKeys)
        res.put("words", words).put("firstMs", first - t0).put("totalMs", SystemClock.elapsedRealtime() - t0)
            .put("audioMs", buf.size() * 500L / plan.outRate).put("leastAheadMs", ahead).put("pssMaxKb", pss)
        File(outDir, "$name.pcm").writeBytes(buf.toByteArray())
    }

    private suspend fun run(
        res: JSONObject, threads: Int, pin: Boolean, purge: Boolean, runs: Int,
        cfg: Map<String, String>, outDir: File, name: String,
    ) {
        res.put("pss_start_kb", Memory.pssKb())
        val espeak = EspeakData.ensure(this)
        val engine = PiperEngine(espeak, EngineConfig(threads, pin, cfg, purge), GlasText.from(this, espeak), com.nikakvo.calliope.engine.TinyText.from(this))
        val only = intent.getStringExtra("voices")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }
        val voices = VoiceStore(filesDir).list().filter { only == null || it.key in only }
        val loads = JSONObject()
        for (v in voices) {
            val lv = engine.load(v)
            loads.put(v.key, JSONObject().put("loadMs", lv.loadMs).put("pss_kb", Memory.pssKb()).put("rate", v.sampleRate))
        }
        res.put("voices", loads)
        res.put("pss_loaded_kb", Memory.pssKb())

        val texts = mapOf(
            "bg" to listOf(
                "short" to "Здравей, как си днес?",
                "long" to "Когато слънцето най-сетне се показа над върховете, пастирите подкараха стадата към високите поляни, където тревата беше още мокра от росата.",
            ),
            "en" to listOf(
                "short" to "Hello, how are you today?",
                "long" to "When the sun finally rose above the peaks, the shepherds drove their flocks up to the high meadows, where the grass was still wet with dew.",
            ),
        )
        intent.getStringExtra("say")?.let { text ->
            // The numbers of the sounds, to compare with the original
            val rules = com.nikakvo.calliope.engine.TinyText.from(this)
            for (v in voices) if (v.tiny != null) res.put("ids_${v.key}", JSONArray(rules.of(v).encode(text, '.').map { it.ids.joinToString(" ") }))
            for (v in voices) for (s in 0 until v.numSpeakers) {
                val buf = java.io.ByteArrayOutputStream()
                engine.synthesize(text, v.key, SynthOptions(speaker = s)).collect { c ->
                    val b = java.nio.ByteBuffer.allocate(4 * c.samples.size).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                    b.asFloatBuffer().put(c.samples)
                    buf.write(b.array())
                }
                File(outDir, "${v.key}-$s.f32").writeBytes(buf.toByteArray())
            }
        }
        val tests = JSONArray()
        val own = intent.getStringExtra("text")?.split('|')?.mapIndexed { i, t -> "own$i" to t }
        val speaker = intent.getIntExtra("speaker", 0)
        for (v in voices) {
            val list = own ?: texts[v.family] ?: com.nikakvo.calliope.ttsservice.TestSentences(this).lines(v.family).sortedBy { it.length }
                .takeIf { it.isNotEmpty() }?.let { listOf("short" to it.first(), "long" to it.last()) } ?: continue
            for ((label, text) in list) {
                for (streaming in listOf(true, false)) {
                    val firsts = ArrayList<Long>()
                    val rtfs = ArrayList<Double>()
                    val texts = ArrayList<Double>()
                    repeat(runs + 1) { i ->
                        val t0 = SystemClock.elapsedRealtimeNanos()
                        var first = -1L
                        var samples = 0L
                        engine.synthesize(text, v.key, SynthOptions(speaker = speaker, streaming = streaming)).collect { c ->
                            if (first < 0) first = (SystemClock.elapsedRealtimeNanos() - t0) / 1_000_000
                            samples += c.samples.size
                            if (i > 0 && c.startMs > 0) texts += c.startMs
                        }
                        val total = (SystemClock.elapsedRealtimeNanos() - t0) / 1e6
                        if (i > 0) { // first run is warm-up
                            firsts.add(first)
                            rtfs.add(total / (samples * 1000.0 / v.sampleRate))
                        }
                    }
                    tests.put(JSONObject().put("voice", v.key).put("text", label).put("streaming", streaming)
                        .put("firstMs_median", firsts.sorted()[firsts.size / 2]).put("firstMs", JSONArray(firsts))
                        .put("textMs_median", texts.sorted().getOrNull(texts.size / 2) ?: 0.0)
                        .put("rtf_median", rtfs.sorted()[rtfs.size / 2]))
                }
            }
        }
        res.put("tests", tests)
        res.put("cpuset_during", ProcInfo.cpuset())
        res.put("pss_after_synth_kb", Memory.pssKb())
        engine.purge()
        res.put("pss_after_purge_kb", Memory.pssKb())

        // Stop latency at engine level: cancel a long non-streamed synthesis after 150 ms,
        // then time until the engine thread delivers the first chunk of the next text.
        voices.firstOrNull { it.family == "bg" }?.let { v ->
            val long = List(3) { texts.getValue("bg")[1].second }.joinToString(" ")
            val stops = JSONArray()
            repeat(3) {
                val job = CoroutineScope(Dispatchers.Default).launch {
                    engine.synthesize(long, v.key, SynthOptions(streaming = false)).collect { }
                }
                Thread.sleep(150)
                val t0 = SystemClock.elapsedRealtime()
                job.cancel()
                engine.cancelRunning()
                engine.synthesize("Да.", v.key, SynthOptions(streaming = true)).first()
                stops.put(SystemClock.elapsedRealtime() - t0)
                job.join()
            }
            res.put("stop_to_next_first_audio_ms", stops)
        }
        engine.close()
        res.put("pss_end_kb", Memory.pssKb())
    }
}
