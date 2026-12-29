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
                                                                            jobjectArray styles,
                                                                            jint threads, jobjectArray keys,
                                                                            jobjectArray values) {
  try {
    std::vector<std::string> files;
    for (jsize i = 0; i < env->GetArrayLength(styles); i++) {
      auto s = static_cast<jstring>(env->GetObjectArrayElement(styles, i));
      files.push_back(jstr(env, s));
      env->DeleteLocalRef(s);
    }
    return reinterpret_cast<jlong>(new TinyVoice(jstr(env, model), files, session_options(env, threads, keys, values)));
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

JNIEXPORT jlong JNICALL Java_com_nikakvo_calliope_engine_TinyNative_nTextCreate(JNIEnv *env, jclass, jbyteArray model) {
  try {
    std::vector<char> bytes(env->GetArrayLength(model));
    env->GetByteArrayRegion(model, 0, static_cast<jsize>(bytes.size()), reinterpret_cast<jbyte *>(bytes.data()));
    Ort::SessionOptions o;
    o.SetIntraOpNumThreads(1);
    o.SetInterOpNumThreads(1);
    o.DisableCpuMemArena();
    return reinterpret_cast<jlong>(new TinyTextModel(bytes, o));
  } catch (const std::exception &e) {
    throw_java(env, std::string("text model load failed: ") + e.what());
  }
  return 0;
}

JNIEXPORT jfloatArray JNICALL Java_com_nikakvo_calliope_engine_TinyNative_nTextRun(JNIEnv *env, jclass, jlong p,
                                                                                   jlongArray ids) {
  try {
    return to_java(env, reinterpret_cast<TinyTextModel *>(p)->run(longs(env, ids)));
  } catch (const std::exception &e) {
    throw_java(env, std::string("text model failed: ") + e.what());
  }
  return nullptr;
}

JNIEXPORT void JNICALL Java_com_nikakvo_calliope_engine_TinyNative_nTextFree(JNIEnv *, jclass, jlong p) {
  delete reinterpret_cast<TinyTextModel *>(p);
}

} // extern "C"
