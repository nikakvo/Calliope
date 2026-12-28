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
                if (read != null) read(res, read, outDir, name) else run(res, threads, pin, purge, runs, cfg, outDir, name)
                res.put("ok", true)
            } catch (e: Throwable) {
                res.put("ok", false).put("error", e.toString())
            }
            res.put("cpuset", ProcInfo.cpuset())
            File(outDir, "$name.json").writeText(res.toString(2))
            runOnUiThread { finish() }
        }
    }

    private suspend fun read(res: JSONObject, text: String, outDir: File, name: String) {
        val core = com.nikakvo.calliope.ttsservice.CalliopeCore.get(this)
        core.engine()
        val main = intent.getStringExtra("voices")?.let { k -> core.installed().first { it.key == k } } ?: core.voiceForLanguage("bg")!!
        core.languageId.ensureLoaded()
        val renderer = com.nikakvo.calliope.ttsservice.UtteranceRenderer(core)
        val plan = renderer.plan(text, main)
        res.put("rate", plan.outRate).put("pieces", JSONArray(plan.pieces.map { "${it.voice.key}: ${it.piece.text}" }))
        val buf = java.io.ByteArrayOutputStream()
        renderer.render(plan, 1f, 1f).collect { buf.write(it.pcm) }
        File(outDir, "$name.pcm").writeBytes(buf.toByteArray())
    }

    private suspend fun run(
        res: JSONObject, threads: Int, pin: Boolean, purge: Boolean, runs: Int,
        cfg: Map<String, String>, outDir: File, name: String,
    ) {
        res.put("pss_start_kb", Memory.pssKb())
        val espeak = EspeakData.ensure(this)
        val engine = PiperEngine(espeak, EngineConfig(threads, pin, cfg, purge), GlasText.from(this, espeak))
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
        for (v in voices) {
            val list = texts[v.family] ?: continue
            for ((label, text) in list) {
                for (streaming in listOf(true, false)) {
                    val firsts = ArrayList<Long>()
                    val rtfs = ArrayList<Double>()
                    repeat(runs + 1) { i ->
                        val t0 = SystemClock.elapsedRealtimeNanos()
                        var first = -1L
                        var samples = 0L
                        engine.synthesize(text, v.key, SynthOptions(streaming = streaming)).collect { c ->
                            if (first < 0) first = (SystemClock.elapsedRealtimeNanos() - t0) / 1_000_000
                            samples += c.samples.size
                        }
                        val total = (SystemClock.elapsedRealtimeNanos() - t0) / 1e6
                        if (i > 0) { // first run is warm-up
                            firsts.add(first)
                            rtfs.add(total / (samples * 1000.0 / v.sampleRate))
                        }
                    }
                    tests.put(JSONObject().put("voice", v.key).put("text", label).put("streaming", streaming)
                        .put("firstMs_median", firsts.sorted()[firsts.size / 2]).put("firstMs", JSONArray(firsts))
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
