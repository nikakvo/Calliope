// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Small helpers for the voices that run directly on ONNX Runtime.
#pragma once

#include <algorithm>
#include <cmath>
#include <set>
#include <stdexcept>
#include <string>
#include <vector>

#include "onnxruntime_cxx_api.h"

namespace calliope {

inline Ort::Env &ort_env() {
  static Ort::Env env(ORT_LOGGING_LEVEL_ERROR, "calliope-voice");
  return env;
}

template <typename T>
Ort::Value tensor(std::vector<T> &data, const std::vector<int64_t> &shape) {
  static const Ort::MemoryInfo mem = Ort::MemoryInfo::CreateCpu(OrtArenaAllocator, OrtMemTypeDefault);
  return Ort::Value::CreateTensor<T>(mem, data.data(), data.size(), shape.data(), shape.size());
}

inline size_t count(const Ort::Value &v) { return v.GetTensorTypeAndShapeInfo().GetElementCount(); }

inline std::vector<float> floats(const Ort::Value &v) {
  const float *p = v.GetTensorData<float>();
  return {p, p + count(v)};
}

inline void expect(bool ok, const char *what) {
  if (!ok) {
    throw std::runtime_error(std::string("unexpected model output: ") + what);
  }
}

/** A model file of a newer version may have other inputs: refuse it instead of failing later. */
inline void check_names(Ort::Session &s, const std::string &file, const std::set<std::string> &in,
                 const std::set<std::string> &out) {
  Ort::AllocatorWithDefaultOptions a;
  std::set<std::string> have;
  for (size_t i = 0; i < s.GetInputCount(); i++) {
    have.insert(s.GetInputNameAllocated(i, a).get());
  }
  std::set<std::string> gives;
  for (size_t i = 0; i < s.GetOutputCount(); i++) {
    gives.insert(s.GetOutputNameAllocated(i, a).get());
  }
  if (have != in || !std::includes(gives.begin(), gives.end(), out.begin(), out.end())) {
    throw std::runtime_error(file + " does not fit this version of Calliope");
  }
}

inline void limit_peak(std::vector<float> &w, float gain) {
  float peak = 0;
  for (auto &v : w) {
    v *= gain;
    peak = std::max(peak, std::abs(v));
  }
  if (peak > 0.97f) {
    const float g = 0.97f / peak;
    for (auto &v : w) {
      v *= g;
    }
  }
}

inline float from_db(float db) { return std::pow(10.0f, db / 20.0f); }

} // namespace calliope
