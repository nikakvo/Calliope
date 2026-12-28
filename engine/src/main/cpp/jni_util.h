// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include <jni.h>

#include <string>
#include <vector>

#include "onnxruntime_cxx_api.h"

namespace calliope {

inline std::string jstr(JNIEnv *env, jstring s) {
  const char *c = env->GetStringUTFChars(s, nullptr);
  std::string r(c != nullptr ? c : "");
  if (c != nullptr) {
    env->ReleaseStringUTFChars(s, c);
  }
  return r;
}

inline void throw_java(JNIEnv *env, const std::string &msg) {
  if (!env->ExceptionCheck()) {
    env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), msg.c_str());
  }
}

inline std::vector<int64_t> longs(JNIEnv *env, jlongArray a) {
  std::vector<int64_t> v(static_cast<size_t>(env->GetArrayLength(a)));
  env->GetLongArrayRegion(a, 0, static_cast<jsize>(v.size()), reinterpret_cast<jlong *>(v.data()));
  return v;
}

inline std::vector<int32_t> ints(JNIEnv *env, jintArray a) {
  std::vector<int32_t> v(static_cast<size_t>(env->GetArrayLength(a)));
  env->GetIntArrayRegion(a, 0, static_cast<jsize>(v.size()), v.data());
  return v;
}

inline std::vector<float> floats(JNIEnv *env, jfloatArray a) {
  std::vector<float> v(static_cast<size_t>(env->GetArrayLength(a)));
  env->GetFloatArrayRegion(a, 0, static_cast<jsize>(v.size()), v.data());
  return v;
}

inline std::vector<uint8_t> bools(JNIEnv *env, jbooleanArray a) {
  std::vector<uint8_t> v(static_cast<size_t>(env->GetArrayLength(a)));
  env->GetBooleanArrayRegion(a, 0, static_cast<jsize>(v.size()), v.data());
  return v;
}

inline jintArray to_java(JNIEnv *env, const std::vector<int32_t> &v) {
  jintArray a = env->NewIntArray(static_cast<jsize>(v.size()));
  if (a != nullptr) {
    env->SetIntArrayRegion(a, 0, static_cast<jsize>(v.size()), v.data());
  }
  return a;
}

inline jfloatArray to_java(JNIEnv *env, const std::vector<float> &v) {
  jfloatArray a = env->NewFloatArray(static_cast<jsize>(v.size()));
  if (a != nullptr) {
    env->SetFloatArrayRegion(a, 0, static_cast<jsize>(v.size()), v.data());
  }
  return a;
}

/** Session options of a voice: [threads] and the engine's config entries. */
inline Ort::SessionOptions session_options(JNIEnv *env, jint threads, jobjectArray keys, jobjectArray values) {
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
  return o;
}

} // namespace calliope
