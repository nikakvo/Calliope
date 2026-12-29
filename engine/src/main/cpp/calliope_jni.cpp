// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// JNI bridge between com.nikakvo.calliope.engine.PiperNative and libpiper.
#include <android/log.h>
#include <jni.h>
#include <malloc.h>
#include <sched.h>
#include <unistd.h>

#include <atomic>
#include <exception>
#include <mutex>
#include <string>
#include <vector>

#include <piper.h>

#include "onnx_split.h"

// espeak-ng is linked into libpiper and exported by it (speak_lib.h is not installed)
extern "C" {
int espeak_Initialize(int output, int buflength, const char *path, int options);
int espeak_SetVoiceByName(const char *name);
const char *espeak_TextToPhonemes(const void **textptr, int textmode, int phonememode);
extern int espeak_ipa_in_context; // our patch 0006: 1 = the sounds as espeak-ng 1.52.0 writes them
}

#define LOG_TAG "CalliopeJni"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

// espeak-ng keeps process-global state (voice, data path). Creating a voice
// and phonemizing (piper_synthesize_start) must not run concurrently.
std::mutex g_espeak_mutex;

// The data espeak-ng has loaded. Piper and the TinyVoca voices use different versions of it.
std::string g_espeak_data;

// Makes espeak-ng use the data in [path]; call with g_espeak_mutex held.
bool use_espeak_data(const std::string &path) {
  constexpr int kSynchronous = 2; // AUDIO_OUTPUT_SYNCHRONOUS
  constexpr int kNoExit = 0x8000; // espeakINITIALIZE_DONT_EXIT
  if (g_espeak_data != path) {
    g_espeak_data.clear();
    if (espeak_Initialize(kSynchronous, 0, path.c_str(), kNoExit) <= 0) {
      return false;
    }
    g_espeak_data = path;
  }
  return true;
}

struct Handle {
  piper_synthesizer *synth = nullptr;
  std::string espeak_data;
  int sample_rate = 0;
  bool done = true;
  std::atomic<bool> cancelled{false};
  // Phonemes (one codepoint per phoneme id, separators removed) and their
  // sample counts, from the last chunk that started a sentence; empty otherwise
  std::vector<jint> phonemes;
  std::vector<jint> alignments;
};

jintArray to_jint_array(JNIEnv *env, const std::vector<jint> &v) {
  jintArray a = env->NewIntArray(static_cast<jsize>(v.size()));
  if (a != nullptr && !v.empty()) {
    env->SetIntArrayRegion(a, 0, static_cast<jsize>(v.size()), v.data());
  }
  return a;
}

std::string jstr(JNIEnv *env, jstring s) {
  if (s == nullptr) {
    return {};
  }
  const char *c = env->GetStringUTFChars(s, nullptr);
  std::string out(c != nullptr ? c : "");
  if (c != nullptr) {
    env->ReleaseStringUTFChars(s, c);
  }
  return out;
}

std::vector<std::string> jstr_array(JNIEnv *env, jobjectArray a) {
  std::vector<std::string> out;
  if (a == nullptr) {
    return out;
  }
  const jsize n = env->GetArrayLength(a);
  for (jsize i = 0; i < n; i++) {
    auto *s = static_cast<jstring>(env->GetObjectArrayElement(a, i));
    out.push_back(jstr(env, s));
    env->DeleteLocalRef(s);
  }
  return out;
}

void throw_java(JNIEnv *env, const std::string &msg) {
  jclass cls = env->FindClass("java/lang/IllegalStateException");
  if (cls != nullptr) {
    env->ThrowNew(cls, msg.c_str());
  }
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL Java_com_nikakvo_calliope_engine_PiperNative_nCreate(
    JNIEnv *env, jclass, jstring model, jstring config, jstring espeak_data,
    jint threads, jobjectArray keys, jobjectArray values) {
  const std::string m = jstr(env, model);
  const std::string c = jstr(env, config);
  const std::string d = jstr(env, espeak_data);
  const auto k = jstr_array(env, keys);
  const auto v = jstr_array(env, values);
  std::vector<const char *> kp, vp;
  for (size_t i = 0; i < k.size() && i < v.size(); i++) {
    kp.push_back(k[i].c_str());
    vp.push_back(v[i].c_str());
  }
  piper_create_options opts;
  piper_init_create_options(&opts);
  opts.model_path = m.c_str();
  opts.config_path = c.c_str();
  opts.espeak_data_path = d.c_str();
  opts.num_threads = threads;
  opts.session_config_keys = kp.data();
  opts.session_config_values = vp.data();
  opts.session_config_count = kp.size();
  piper_synthesizer *synth = nullptr;
  try {
    std::lock_guard<std::mutex> lock(g_espeak_mutex);
    // It loads its own espeak-ng data
    g_espeak_data.clear();
    synth = piper_create_with_options(&opts);
  } catch (const std::exception &e) {
    throw_java(env, std::string("voice load failed: ") + e.what());
    return 0;
  } catch (...) {
    throw_java(env, "voice load failed");
    return 0;
  }
  if (synth == nullptr) {
    throw_java(env, "voice load failed (piper_create returned null)");
    return 0;
  }
  auto *h = new Handle();
  h->synth = synth;
  h->espeak_data = d;
  return reinterpret_cast<jlong>(h);
}

// Voice defaults from the .onnx.json: length_scale, noise_scale, noise_w_scale
JNIEXPORT jfloatArray JNICALL
Java_com_nikakvo_calliope_engine_PiperNative_nDefaults(JNIEnv *env, jclass, jlong p) {
  auto *h = reinterpret_cast<Handle *>(p);
  const auto o = piper_default_synthesize_options(h->synth);
  const float vals[3] = {o.length_scale, o.noise_scale, o.noise_w_scale};
  jfloatArray a = env->NewFloatArray(3);
  env->SetFloatArrayRegion(a, 0, 3, vals);
  return a;
}

JNIEXPORT jint JNICALL Java_com_nikakvo_calliope_engine_PiperNative_nStart(
    JNIEnv *env, jclass, jlong p, jstring text, jint speaker, jfloat length_scale,
    jfloat noise_scale, jfloat noise_w, jboolean streaming) {
  auto *h = reinterpret_cast<Handle *>(p);
  const std::string t = jstr(env, text);
  piper_synthesize_options o = piper_default_synthesize_options(h->synth);
  o.speaker_id = speaker;
  if (length_scale > 0) {
    o.length_scale = length_scale;
  }
  if (noise_scale >= 0) {
    o.noise_scale = noise_scale;
  }
  if (noise_w >= 0) {
    o.noise_w_scale = noise_w;
  }
  piper_set_streaming(h->synth, streaming ? 1 : 0);
  h->cancelled = false;
  try {
    std::lock_guard<std::mutex> lock(g_espeak_mutex);
    if (!use_espeak_data(h->espeak_data)) {
      throw std::runtime_error("espeak-ng data cannot be loaded");
    }
    const int r = piper_synthesize_start(h->synth, t.c_str(), &o);
    h->done = (r != PIPER_OK);
    return r;
  } catch (const std::exception &e) {
    h->done = true;
    throw_java(env, std::string("synthesis failed: ") + e.what());
  } catch (...) {
    h->done = true;
    throw_java(env, "synthesis failed");
  }
  return PIPER_ERR_GENERIC;
}

// Next audio chunk as float samples, or null when the text is done.
JNIEXPORT jfloatArray JNICALL
Java_com_nikakvo_calliope_engine_PiperNative_nNext(JNIEnv *env, jclass, jlong p) {
  auto *h = reinterpret_cast<Handle *>(p);
  if (h->done) {
    return nullptr;
  }
  piper_audio_chunk ch{};
  int r = PIPER_ERR_GENERIC;
  try {
    r = piper_synthesize_next(h->synth, &ch);
  } catch (const std::exception &e) {
    h->done = true;
    if (h->cancelled) {
      return nullptr; // stopped by nCancel
    }
    throw_java(env, std::string("synthesis failed: ") + e.what());
    return nullptr;
  } catch (...) {
    h->done = true;
    throw_java(env, "synthesis failed");
    return nullptr;
  }
  if (r < 0) {
    h->done = true;
    throw_java(env, "synthesis failed (piper_synthesize_next)");
    return nullptr;
  }
  h->sample_rate = ch.sample_rate;
  h->done = ch.is_last || r == PIPER_DONE;
  // Phonemes come as [p, p, 0, q, q, 0, ...]: every nonzero codepoint stands
  // for one phoneme id and so for one alignment (see piper.h)
  h->phonemes.clear();
  h->alignments.clear();
  if (ch.phonemes != nullptr && ch.alignments != nullptr && ch.num_alignments > 0) {
    for (size_t i = 0; i < ch.num_phonemes; i++) {
      if (ch.phonemes[i] != 0) {
        h->phonemes.push_back(static_cast<jint>(ch.phonemes[i]));
      }
    }
    if (h->phonemes.size() == ch.num_alignments) {
      h->alignments.assign(ch.alignments, ch.alignments + ch.num_alignments);
    } else {
      h->phonemes.clear(); // ids and alignments do not line up: no word timing
    }
  }
  jfloatArray a = env->NewFloatArray(static_cast<jsize>(ch.num_samples));
  if (a != nullptr && ch.num_samples > 0) {
    env->SetFloatArrayRegion(a, 0, static_cast<jsize>(ch.num_samples), ch.samples);
  }
  return a;
}

// Phoneme codepoints of the sentence the last nNext chunk started, or null
JNIEXPORT jintArray JNICALL
Java_com_nikakvo_calliope_engine_PiperNative_nLastPhonemes(JNIEnv *env, jclass, jlong p) {
  auto *h = reinterpret_cast<Handle *>(p);
  return h->alignments.empty() ? nullptr : to_jint_array(env, h->phonemes);
}

// Sample count of every phoneme of nLastPhonemes (same length), or null
JNIEXPORT jintArray JNICALL
Java_com_nikakvo_calliope_engine_PiperNative_nLastAlignments(JNIEnv *env, jclass, jlong p) {
  auto *h = reinterpret_cast<Handle *>(p);
  return h->alignments.empty() ? nullptr : to_jint_array(env, h->alignments);
}

// Stops the running synthesis of this voice (any thread)
JNIEXPORT void JNICALL Java_com_nikakvo_calliope_engine_PiperNative_nCancel(JNIEnv *, jclass,
                                                                             jlong p) {
  auto *h = reinterpret_cast<Handle *>(p);
  h->cancelled = true;
  piper_cancel(h->synth);
}

JNIEXPORT void JNICALL Java_com_nikakvo_calliope_engine_PiperNative_nFree(JNIEnv *, jclass,
                                                                           jlong p) {
  auto *h = reinterpret_cast<Handle *>(p);
  if (h == nullptr) {
    return;
  }
  piper_free(h->synth);
  delete h;
}

JNIEXPORT jstring JNICALL Java_com_nikakvo_calliope_engine_PiperNative_nSplit(
    JNIEnv *env, jclass, jstring model, jstring enc, jstring dec) {
  std::string err;
  try {
    err = calliope::split_voice_model(jstr(env, model), jstr(env, enc), jstr(env, dec));
  } catch (const std::exception &e) {
    err = std::string("split failed: ") + e.what();
  } catch (...) {
    err = "split failed";
  }
  return err.empty() ? nullptr : env->NewStringUTF(err.c_str());
}

// Adds the phoneme durations output to an encoder split by an older version
JNIEXPORT jstring JNICALL Java_com_nikakvo_calliope_engine_PiperNative_nAddAlignment(
    JNIEnv *env, jclass, jstring enc) {
  std::string err;
  try {
    err = calliope::add_alignment_output(jstr(env, enc));
  } catch (const std::exception &e) {
    err = std::string("alignment output failed: ") + e.what();
  } catch (...) {
    err = "alignment output failed";
  }
  return err.empty() ? nullptr : env->NewStringUTF(err.c_str());
}

// IPA of a text from espeak-ng, or null when it cannot be made
JNIEXPORT jstring JNICALL Java_com_nikakvo_calliope_engine_PiperNative_nIpa(
    JNIEnv *env, jclass, jstring espeak_data, jstring voice, jstring text, jchar separator) {
  constexpr int kUtf8 = 1;        // espeakCHARS_UTF8
  constexpr int kIpa = 2;         // espeakPHONEMES_IPA
  const std::string d = jstr(env, espeak_data);
  const std::string v = jstr(env, voice);
  const std::string t = jstr(env, text);
  std::string out;
  {
    std::lock_guard<std::mutex> lock(g_espeak_mutex);
    if (!use_espeak_data(d) || espeak_SetVoiceByName(v.c_str()) != 0) {
      return nullptr;
    }
    // "_" is asked for by the text rules of the TinyVoca and Kitten voices only
    espeak_ipa_in_context = separator == '_';
    const void *p = t.c_str();
    while (p != nullptr) {
      const char *ph = espeak_TextToPhonemes(&p, kUtf8, kIpa | separator << 8);
      if (ph != nullptr) {
        out += (out.empty() ? "" : " ") + std::string(ph);
      }
    }
    espeak_ipa_in_context = 0;
  }
  return env->NewStringUTF(out.c_str());
}

// Return freed heap pages to the system (scudo/jemalloc)
JNIEXPORT void JNICALL Java_com_nikakvo_calliope_engine_PiperNative_nPurge(JNIEnv *, jclass) {
#ifdef M_PURGE_ALL
  if (mallopt(M_PURGE_ALL, 0) == 1) {
    return;
  }
#endif
#ifdef M_PURGE
  mallopt(M_PURGE, 0);
#endif
}

// Pin the calling thread to the given CPUs (0-based). Returns true on success.
JNIEXPORT jboolean JNICALL
Java_com_nikakvo_calliope_engine_PiperNative_nPinThread(JNIEnv *env, jclass, jintArray cpus) {
  const jsize n = env->GetArrayLength(cpus);
  std::vector<jint> c(static_cast<size_t>(n));
  env->GetIntArrayRegion(cpus, 0, n, c.data());
  cpu_set_t set;
  CPU_ZERO(&set);
  for (auto cpu : c) {
    if (cpu >= 0 && cpu < CPU_SETSIZE) {
      CPU_SET(cpu, &set);
    }
  }
  return sched_setaffinity(0, sizeof(set), &set) == 0 ? JNI_TRUE : JNI_FALSE;
}

// CPU the calling thread runs on now
JNIEXPORT jint JNICALL Java_com_nikakvo_calliope_engine_PiperNative_nCurrentCpu(JNIEnv *, jclass) {
  return sched_getcpu();
}

JNIEXPORT jstring JNICALL Java_com_nikakvo_calliope_engine_PiperNative_nVersion(JNIEnv *env,
                                                                                jclass) {
  return env->NewStringUTF(piper_version());
}

} // extern "C"
