// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nikakvo.calliope.engine.Memory
import com.nikakvo.calliope.engine.VoiceInfo
import com.nikakvo.calliope.ttsservice.CalliopeCore
import com.nikakvo.calliope.ttsservice.RenderStats
import com.nikakvo.calliope.ttsservice.ThermalMonitor
import com.nikakvo.calliope.ttsservice.UtteranceRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date

/** One benchmark result of a voice (all values measured, -1 = not measured). */
class BenchResult(
    val at: Long, val sentence: String, val loadMs: Long, val wasLoaded: Boolean, val firstAudioMs: Long,
    val synthMs: Long, val audioMs: Long, val rtf: Double, val pssMb: Long, val thermal: Int, val headroom: Float,
    val error: String? = null,
) {
    fun toJson(): JSONObject = JSONObject().put("at", at).put("sentence", sentence).put("loadMs", loadMs).put("wasLoaded", wasLoaded)
        .put("firstAudioMs", firstAudioMs).put("synthMs", synthMs).put("audioMs", audioMs).put("rtf", rtf).put("pssMb", pssMb)
        .put("thermal", thermal).put("headroom", if (headroom.isNaN()) JSONObject.NULL else headroom.toDouble()).put("error", error ?: JSONObject.NULL)

    companion object {
        fun fromJson(o: JSONObject) = BenchResult(
            o.getLong("at"), o.optString("sentence"), o.getLong("loadMs"), o.optBoolean("wasLoaded"), o.getLong("firstAudioMs"),
            o.getLong("synthMs"), o.getLong("audioMs"), o.getDouble("rtf"), o.getLong("pssMb"), o.getInt("thermal"),
            if (o.isNull("headroom")) Float.NaN else o.getDouble("headroom").toFloat(), if (o.isNull("error")) null else o.optString("error"),
        )
    }
}

/**
 * Settings -> Benchmark: each chosen voice reads a fixed sentence of its language (the
 * Test tab example), without playing it. Measures load time, first audio, RTF, PSS and
 * the thermal state; keeps the last result per voice.
 */
class Benchmark(private val core: CalliopeCore) {
    private val renderer = UtteranceRenderer(core)
    private val prefs = core.settings.prefs

    fun last(key: String): BenchResult? = prefs.getString("bench_$key", null)?.let {
        try { BenchResult.fromJson(JSONObject(it)) } catch (e: Exception) { null }
    }

    suspend fun run(v: VoiceInfo): BenchResult = withContext(Dispatchers.Default) {
        val sentence = core.sentences.example(v.family) ?: "Calliope"
        val wasLoaded = core.engine().isLoaded(v.id)
        val stats = RenderStats()
        var loadMs = 0L
        val r = try {
            val plan = renderer.planSingle(sentence, v)
            renderer.render(plan, 1f, 1f, onVoiceLoad = { loadMs = it }, stats = stats).collect()
            BenchResult(
                System.currentTimeMillis(), sentence, if (wasLoaded) core.loadTimes.value[v.id] ?: -1 else loadMs, wasLoaded,
                // First audio: phonemization + first chunk of the streamed first piece, measured by the engine
                Math.round(stats.phonemizeMs + stats.firstChunkMs), Math.round(stats.engineMs), Math.round(stats.synthAudioMs),
                if (stats.synthAudioMs > 0) stats.engineMs / stats.synthAudioMs else -1.0,
                Memory.pssKb() / 1024, core.thermal.status, core.thermal.headroom(),
            )
        } catch (e: Exception) {
            BenchResult(System.currentTimeMillis(), sentence, -1, wasLoaded, -1, -1, -1, -1.0, Memory.pssKb() / 1024,
                core.thermal.status, core.thermal.headroom(), e.message ?: e.toString())
        }
        // A voice loaded only for the benchmark is freed at once (memory of the next voice stays comparable)
        if (!wasLoaded) core.unloadIfIdle(v.id)
        prefs.edit().putString("bench_${v.key}", r.toJson().toString()).apply()
        r
    }
}

private fun resultLines(r: BenchResult): List<String> {
    if (r.error != null) return listOf("Failed: ${r.error}")
    val load = when {
        r.wasLoaded && r.loadMs >= 0 -> "Load: already loaded (last load ${r.loadMs} ms)"
        r.wasLoaded -> "Load: already loaded"
        else -> "Load: ${r.loadMs} ms"
    }
    return listOf(
        load,
        "First audio: ${r.firstAudioMs} ms, synthesis ${r.synthMs} ms for ${r.audioMs} ms of audio (RTF ${"%.3f".format(r.rtf)})",
        "Memory (PSS) after: ${r.pssMb} MB, thermal: ${ThermalMonitor.statusName(r.thermal)}" +
            (if (r.headroom.isNaN()) "" else ", headroom ${"%.2f".format(r.headroom)}"),
        "Run: ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(r.at))}",
    )
}

@Composable
fun BenchmarkDialog(core: CalliopeCore, onDone: () -> Unit) {
    val voices by core.voices.collectAsState()
    val bench = remember { Benchmark(core) }
    val scope = rememberCoroutineScope()
    var chosen by remember { mutableStateOf(voices.map { it.key }.toSet()) }
    var running by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var version by remember { mutableIntStateOf(0) }
    AlertDialog(
        onDismissRequest = { if (job == null) onDone() },
        title = { Text("Benchmark") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Each chosen voice reads the example sentence of its language (not played). Voices that are not loaded " +
                        "load first and unload again later as usual.",
                    style = MaterialTheme.typography.bodySmall,
                )
                running?.let { Text("Running: $it", color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 6.dp)) }
                voices.sortedBy { it.key }.forEach { v ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                        Checkbox(checked = v.key in chosen, enabled = job == null,
                            onCheckedChange = { chosen = if (it) chosen + v.key else chosen - v.key })
                        Text(v.key, fontWeight = FontWeight.Medium)
                    }
                    val r = remember(version, v.key) { bench.last(v.key) }
                    if (r == null) Text("No result yet", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 48.dp))
                    else resultLines(r).forEach { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 48.dp)) }
                }
                Spacer(Modifier.height(6.dp))
            }
        },
        confirmButton = {
            if (job == null) TextButton(enabled = chosen.isNotEmpty(), onClick = {
                job = scope.launch {
                    try {
                        for (v in voices.filter { it.key in chosen }.sortedBy { it.key }) {
                            running = v.key
                            bench.run(v)
                            version++
                        }
                    } finally {
                        running = null; job = null
                    }
                }
            }) { Text("Run") }
            else TextButton(onClick = { job?.cancel() }) { Text("Stop") }
        },
        dismissButton = { TextButton(enabled = job == null, onClick = onDone) { Text("Close") } },
    )
}
