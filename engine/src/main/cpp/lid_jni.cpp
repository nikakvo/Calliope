// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// JNI bindings for fastText language identification (lid.176.ftz).

#include <jni.h>

#include <map>
#include <sstream>
#include <string>
#include <vector>

#include "fasttext.h"

namespace {
constexpr size_t kLabelPrefix = 9;  // "__label__"
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_nikakvo_calliope_engine_LidNative_nLoad(JNIEnv* env, jclass, jstring jpath) {
  const char* path = env->GetStringUTFChars(jpath, nullptr);
  auto* ft = new fasttext::FastText();
  try {
    ft->loadModel(path);
  } catch (...) {
    delete ft;
    ft = nullptr;
  }
  env->ReleaseStringUTFChars(jpath, path);
  return reinterpret_cast<jlong>(ft);
}

// Probabilities (not renormalized) of each label in [jlabels] for [jtext]; 0 for labels
// the model does not know.
extern "C" JNIEXPORT jfloatArray JNICALL
Java_com_nikakvo_calliope_engine_LidNative_nPredict(JNIEnv* env, jclass, jlong handle, jstring jtext,
                                                    jobjectArray jlabels) {
  auto* ft = reinterpret_cast<fasttext::FastText*>(handle);
  const jsize n = env->GetArrayLength(jlabels);
  std::vector<float> out(static_cast<size_t>(n), 0.0f);
  if (ft != nullptr) {
    const char* text = env->GetStringUTFChars(jtext, nullptr);
    std::string line(text);
    env->ReleaseStringUTFChars(jtext, text);
    for (auto& c : line) {
      if (c == '\n' || c == '\r') c = ' ';
    }
    line.push_back('\n');
    std::istringstream in(line);
    std::vector<std::pair<fasttext::real, std::string>> pred;
    try {
      ft->predictLine(in, pred, -1, 0.0);
    } catch (...) {
      pred.clear();
    }
    std::map<std::string, float> p;
    for (auto& e : pred) {
      if (e.second.size() > kLabelPrefix) p[e.second.substr(kLabelPrefix)] = e.first;
    }
    for (jsize i = 0; i < n; i++) {
      auto js = static_cast<jstring>(env->GetObjectArrayElement(jlabels, i));
      const char* l = env->GetStringUTFChars(js, nullptr);
      auto it = p.find(l);
      if (it != p.end()) out[static_cast<size_t>(i)] = it->second;
      env->ReleaseStringUTFChars(js, l);
      env->DeleteLocalRef(js);
    }
  }
  jfloatArray res = env->NewFloatArray(n);
  env->SetFloatArrayRegion(res, 0, n, out.data());
  return res;
}

extern "C" JNIEXPORT void JNICALL
Java_com_nikakvo_calliope_engine_LidNative_nFree(JNIEnv*, jclass, jlong handle) {
  delete reinterpret_cast<fasttext::FastText*>(handle);
}
