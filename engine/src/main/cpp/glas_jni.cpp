// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// JNI bridge between com.nikakvo.calliope.engine.GlasNative and glas_voice.cpp.
#include <jni.h>

#include <stdexcept>
#include <string>
#include <vector>

#include "glas_voice.h"

using calliope::GlasStress;
using calliope::GlasVoice;

namespace {

std::string jstr(JNIEnv *env, jstring s) {
  const char *c = env->GetStringUTFChars(s, nullptr);
  std::string r(c != nullptr ? c : "");
  if (c != nullptr) {
    env->ReleaseStringUTFChars(s, c);
  }
  return r;
}

void throw_java(JNIEnv *env, const std::string &msg) {
  if (!env->ExceptionCheck()) {
    env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), msg.c_str());
  }
}

std::vector<int64_t> longs(JNIEnv *env, jlongArray a) {
  std::vector<int64_t> v(static_cast<size_t>(env->GetArrayLength(a)));
  env->GetLongArrayRegion(a, 0, static_cast<jsize>(v.size()), reinterpret_cast<jlong *>(v.data()));
  return v;
}

std::vector<int32_t> ints(JNIEnv *env, jintArray a) {
  std::vector<int32_t> v(static_cast<size_t>(env->GetArrayLength(a)));
  env->GetIntArrayRegion(a, 0, static_cast<jsize>(v.size()), v.data());
  return v;
}

std::vector<float> floats(JNIEnv *env, jfloatArray a) {
  std::vector<float> v(static_cast<size_t>(env->GetArrayLength(a)));
  env->GetFloatArrayRegion(a, 0, static_cast<jsize>(v.size()), v.data());
  return v;
}

std::vector<uint8_t> bools(JNIEnv *env, jbooleanArray a) {
  std::vector<uint8_t> v(static_cast<size_t>(env->GetArrayLength(a)));
  env->GetBooleanArrayRegion(a, 0, static_cast<jsize>(v.size()), v.data());
  return v;
}

jintArray to_java(JNIEnv *env, const std::vector<int32_t> &v) {
  jintArray a = env->NewIntArray(static_cast<jsize>(v.size()));
  if (a != nullptr) {
    env->SetIntArrayRegion(a, 0, static_cast<jsize>(v.size()), v.data());
  }
  return a;
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL Java_com_nikakvo_calliope_engine_GlasNative_nCreate(
    JNIEnv *env, jclass, jint kind, jstring dir, jint threads, jobjectArray keys, jobjectArray values,
    jlongArray text_ids, jlongArray sound_ids, jfloatArray mean_hz, jfloatArray gain_db) {
  try {
    Ort::SessionOptions o;
    o.SetIntraOpNumThreads(threads);
    o.SetInterOpNumThreads(1);
    o.DisableCpuMemArena();
    for (jsize i = 0; i < env->GetArrayLength(keys); i++) {
      auto *k = static_cast<jstring>(env->GetObjectArrayElement(keys, i));
      auto *v = static_cast<jstring>(env->GetObjectArrayElement(values, i));
      o.AddConfigEntry(jstr(env, k).c_str(), jstr(env, v).c_str());
      env->DeleteLocalRef(k);
      env->DeleteLocalRef(v);
    }
    const auto t = longs(env, text_ids);
    const auto s = longs(env, sound_ids);
    const auto m = floats(env, mean_hz);
    const auto g = floats(env, gain_db);
    if (t.empty() || s.size() != t.size() || m.size() != t.size() || g.size() != t.size()) {
      throw std::runtime_error("bad speaker table");
    }
    std::vector<calliope::GlasSpeaker> speakers;
    for (size_t i = 0; i < t.size(); i++) {
      speakers.push_back({t[i], s[i], m[i], g[i]});
    }
    return reinterpret_cast<jlong>(
        new GlasVoice(static_cast<calliope::GlasKind>(kind), jstr(env, dir), o, std::move(speakers)));
  } catch (const std::exception &e) {
    throw_java(env, std::string("voice load failed: ") + e.what());
  }
  return 0;
}

JNIEXPORT jintArray JNICALL Java_com_nikakvo_calliope_engine_GlasNative_nStart(
    JNIEnv *env, jclass, jlong p, jlongArray ids, jintArray word, jintArray syllable, jbooleanArray word_space,
    jint speaker, jfloat speed, jboolean streaming) {
  auto &v = *reinterpret_cast<GlasVoice *>(p);
  try {
    const auto ws = bools(env, word_space);
    const calliope::GlasSentence s{longs(env, ids), ints(env, word), ints(env, syllable),
                                   std::vector<bool>(ws.begin(), ws.end())};
    return to_java(env, v.start(s, speaker, static_cast<double>(speed), streaming != 0));
  } catch (const std::exception &e) {
    v.clear();
    if (!v.cancelled()) {
      throw_java(env, std::string("synthesis failed: ") + e.what());
    }
  }
  return nullptr;
}

JNIEXPORT jfloatArray JNICALL Java_com_nikakvo_calliope_engine_GlasNative_nNext(JNIEnv *env, jclass, jlong p) {
  auto &v = *reinterpret_cast<GlasVoice *>(p);
  try {
    std::vector<float> s;
    if (!v.next(s)) {
      return nullptr;
    }
    jfloatArray a = env->NewFloatArray(static_cast<jsize>(s.size()));
    if (a != nullptr) {
      env->SetFloatArrayRegion(a, 0, static_cast<jsize>(s.size()), s.data());
    }
    return a;
  } catch (const std::exception &e) {
    v.clear();
    if (!v.cancelled()) {
      throw_java(env, std::string("synthesis failed: ") + e.what());
    }
  }
  return nullptr;
}

JNIEXPORT void JNICALL Java_com_nikakvo_calliope_engine_GlasNative_nCancel(JNIEnv *, jclass, jlong p) {
  reinterpret_cast<GlasVoice *>(p)->cancel();
}

JNIEXPORT void JNICALL Java_com_nikakvo_calliope_engine_GlasNative_nReset(JNIEnv *, jclass, jlong p) {
  reinterpret_cast<GlasVoice *>(p)->reset();
}

JNIEXPORT void JNICALL Java_com_nikakvo_calliope_engine_GlasNative_nFree(JNIEnv *, jclass, jlong p) {
  delete reinterpret_cast<GlasVoice *>(p);
}

JNIEXPORT jlong JNICALL Java_com_nikakvo_calliope_engine_GlasNative_nStressCreate(JNIEnv *env, jclass,
                                                                                  jstring model) {
  try {
    Ort::SessionOptions o; // takes milliseconds: one thread is enough
    o.SetIntraOpNumThreads(1);
    o.DisableCpuMemArena();
    return reinterpret_cast<jlong>(new GlasStress(jstr(env, model), o));
  } catch (const std::exception &e) {
    throw_java(env, std::string("stress model load failed: ") + e.what());
  }
  return 0;
}

JNIEXPORT jintArray JNICALL Java_com_nikakvo_calliope_engine_GlasNative_nStress(
    JNIEnv *env, jclass, jlong p, jlongArray ids, jlongArray token_word, jint words, jint letters, jlongArray chars,
    jint vowels, jlongArray vowel_pos, jbooleanArray vowel_mask, jfloatArray capital) {
  try {
    return to_java(env, reinterpret_cast<GlasStress *>(p)->predict(
                            longs(env, ids), longs(env, token_word), words, letters, longs(env, chars), vowels,
                            longs(env, vowel_pos), bools(env, vowel_mask), floats(env, capital)));
  } catch (const std::exception &e) {
    throw_java(env, std::string("stress model failed: ") + e.what());
  }
  return nullptr;
}

JNIEXPORT void JNICALL Java_com_nikakvo_calliope_engine_GlasNative_nStressFree(JNIEnv *, jclass, jlong p) {
  delete reinterpret_cast<GlasStress *>(p);
}

} // extern "C"
