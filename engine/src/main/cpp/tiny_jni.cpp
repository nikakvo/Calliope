// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// JNI bridge between com.nikakvo.calliope.engine.TinyNative and tiny_voice.cpp.
#include "jni_util.h"
#include "tiny_voice.h"

using namespace calliope;

extern "C" {

JNIEXPORT jlong JNICALL Java_com_nikakvo_calliope_engine_TinyNative_nCreate(JNIEnv *env, jclass, jstring model,
                                                                            jint threads, jobjectArray keys,
                                                                            jobjectArray values) {
  try {
    return reinterpret_cast<jlong>(new TinyVoice(jstr(env, model), session_options(env, threads, keys, values)));
  } catch (const std::exception &e) {
    throw_java(env, std::string("voice load failed: ") + e.what());
  }
  return 0;
}

JNIEXPORT jintArray JNICALL Java_com_nikakvo_calliope_engine_TinyNative_nSpeak(JNIEnv *env, jclass, jlong p,
                                                                               jlongArray ids, jlongArray stress,
                                                                               jint speaker, jfloat speed,
                                                                               jfloat gain_db) {
  auto &v = *reinterpret_cast<TinyVoice *>(p);
  try {
    return to_java(env, v.speak(longs(env, ids), longs(env, stress), speaker, speed, gain_db));
  } catch (const std::exception &e) {
    if (!v.cancelled()) {
      throw_java(env, std::string("synthesis failed: ") + e.what());
    }
  }
  return nullptr;
}

JNIEXPORT jfloatArray JNICALL Java_com_nikakvo_calliope_engine_TinyNative_nAudio(JNIEnv *env, jclass, jlong p) {
  return to_java(env, reinterpret_cast<TinyVoice *>(p)->take());
}

JNIEXPORT void JNICALL Java_com_nikakvo_calliope_engine_TinyNative_nCancel(JNIEnv *, jclass, jlong p) {
  reinterpret_cast<TinyVoice *>(p)->cancel();
}

JNIEXPORT void JNICALL Java_com_nikakvo_calliope_engine_TinyNative_nReset(JNIEnv *, jclass, jlong p) {
  reinterpret_cast<TinyVoice *>(p)->reset();
}

JNIEXPORT void JNICALL Java_com_nikakvo_calliope_engine_TinyNative_nFree(JNIEnv *, jclass, jlong p) {
  delete reinterpret_cast<TinyVoice *>(p);
}

} // extern "C"
