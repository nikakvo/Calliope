// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
#include "tiny_question.h"

#include <algorithm>
#include <cmath>
#include <limits>

namespace calliope {
namespace {

constexpr int kRate = 24000, kHop = 256;
constexpr int kFirstVowel = 38; // the vowels are the last symbols of the model
constexpr float kSemitone = 0.057762265f;

// Semitones over the median of the sentence, from the stressed vowel to the end in steps of 5 %
constexpr float kTarget[] = {0.7f,   -0.14f, -1.29f, -2.55f, -3.58f, -4.38f, -4.85f, -5.21f, -5.04f, -4.64f, -3.09f,
                             -2.55f, -1.67f, -1.21f, 0.35f,  2.02f,  3.94f,  6.35f,  7.79f,  9.27f,  10.04f};
constexpr int kSteps = 20;
constexpr float kScale = 0.4f;
constexpr double kLead = 0.08, kShortest = 0.06; // seconds
constexpr float kGateDb = 25.0f, kVoiceDb = 0.0f, kEnergyScale = 2.0f;
constexpr float kTargetDb = 20.0f, kMaxDb = 20.0f;
constexpr double kAperiodicity = 0.4;

template <typename T>
T lower_median(std::vector<T> v) {
  const auto mid = v.begin() + static_cast<std::ptrdiff_t>((v.size() - 1) / 2);
  std::nth_element(v.begin(), mid, v.end());
  return *mid;
}

float quantile(std::vector<float> v, double q) {
  std::sort(v.begin(), v.end());
  const double at = q * static_cast<double>(v.size() - 1);
  const auto low = static_cast<size_t>(at);
  const auto high = std::min(low + 1, v.size() - 1);
  return static_cast<float>(v[low] + (v[high] - v[low]) * (at - static_cast<double>(low)));
}

/** Mean of the frames around each one, fewer at the ends. */
std::vector<float> smooth(const std::vector<float> &v, int reach) {
  const int n = static_cast<int>(v.size());
  std::vector<float> out(v.size());
  for (int i = 0; i < n; i++) {
    const int from = std::max(0, i - reach), to = std::min(n - 1, i + reach);
    float sum = 0;
    for (int j = from; j <= to; j++) sum += v[j];
    out[i] = sum / static_cast<float>(to - from + 1);
  }
  return out;
}

} // namespace

TinyRise question_rise(const TinyProsody &p, const std::vector<int64_t> &ids, const std::vector<int64_t> &stress) {
  const int n = static_cast<int>(p.pitch.size());
  TinyRise rise;
  int first = -1;
  int64_t start = 0;
  for (size_t i = 0; i < ids.size(); i++) {
    if (ids[i] >= kFirstVowel && stress[i] == 1) first = static_cast<int>(start);
    start += p.durations[i];
  }
  std::vector<float> voiced;
  int last_voiced = 0, last_heard = -1;
  const float gate = quantile(p.energy, 0.95) - kGateDb / (20.0f / std::log(10.0f) * kEnergyScale);
  for (int i = 0; i < n; i++) {
    if (p.voicing[i] <= 0) continue;
    voiced.push_back(p.pitch[i]);
    last_voiced = i;
    if (p.energy[i] > gate && p.ratio[i] > kVoiceDb) last_heard = i;
  }
  if (first < 0 || voiced.size() < 3) return rise;
  const int last = last_heard >= 0 ? last_heard : last_voiced;
  constexpr double frame = static_cast<double>(kHop) / kRate;
  if ((last - first) * frame <= kShortest) return rise;

  const float median = lower_median(voiced);
  const auto around = smooth(p.pitch, 1);
  std::vector<float> offset(p.pitch.size());
  for (int i = first; i <= last; i++) {
    const float at = static_cast<float>(i - first) / static_cast<float>(last - first) * kSteps;
    const int step = std::min(static_cast<int>(at), kSteps - 1);
    const float semitones = kTarget[step] + (at - static_cast<float>(step)) * (kTarget[step + 1] - kTarget[step]);
    offset[i] = std::max(0.0f, median + semitones * kSemitone * kScale - around[i]);
  }
  const int lead = std::max(1, static_cast<int>(std::nearbyint(kLead / frame)));
  for (int i = std::max(0, first - lead); i < first; i++) {
    offset[i] = static_cast<float>(i - (first - lead)) / static_cast<float>(lead) * offset[first];
  }
  std::fill(offset.begin() + last + 1, offset.end(), offset[last]);
  rise.offset = std::move(offset);
  rise.first = first;
  rise.last = last;
  return rise;
}

bool rise_heard(const std::vector<float> &audio, const TinyProsody &p, const TinyRise &rise) {
  std::vector<int> frames;
  for (int i = rise.first; i <= rise.last; i++) {
    if (p.voicing[i] > 0) frames.push_back(i);
  }
  std::vector<double> values;
  const int samples = static_cast<int>(audio.size());
  for (size_t f = frames.size() / 2; f < frames.size(); f++) {
    // How little the sound repeats after one period (YIN): near 0 for a voice, near 1 for a whisper
    const int lag = std::max(2, static_cast<int>(std::nearbyint(kRate / p.f0[frames[f]])));
    const int centre = frames[f] * kHop + kHop / 2;
    const int from = std::max(0, centre - 512), size = std::min(samples, centre + 512) - from;
    if (size <= lag + 2) continue;
    const float *x = audio.data() + from;
    double sum = 0, least = std::numeric_limits<double>::infinity();
    for (int k = 1; k <= lag + 1; k++) {
      double d = 0;
      for (int j = 0; j + k < size; j++) {
        const double e = static_cast<double>(x[j]) - x[j + k];
        d += e * e;
      }
      sum += d;
      if (k >= lag - 1) least = std::min(least, d * k / std::max(sum, 1e-12));
    }
    values.push_back(least);
  }
  return values.empty() || lower_median(values) <= kAperiodicity;
}

std::vector<float> voice_boost(const TinyProsody &p, const TinyRise &rise) {
  std::vector<float> raw(p.ratio.size());
  for (size_t i = rise.first; i < raw.size(); i++) {
    if (p.voicing[i] > 0) raw[i] = std::clamp(kTargetDb - p.ratio[i], 0.0f, kMaxDb);
  }
  return smooth(raw, 2);
}

} // namespace calliope
