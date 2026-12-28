// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Glas BG voices (bgmtts2, bgmtts3, bgmtts3-fast) on ONNX Runtime, ported from
// the Python packages (https://huggingface.co/monydochev, MIT License).
#include "glas_voice.h"

#include <algorithm>
#include <cmath>
#include <random>
#include <set>
#include <stdexcept>

namespace calliope {
namespace {

constexpr int kHop = 600;      // V2, V3: samples per frame (25 ms)
constexpr int kF0Hop = 300;    // V2, V3: samples per F0 / energy value
constexpr int kFastHop = 256;  // Fast: samples per frame
constexpr int kHarmonics = 9;  // sine harmonics of the generator's source
constexpr int kKeep = 1440;    // 60 ms kept around the speech
constexpr int kContext = 6;    // frames of context on both sides of a window
constexpr int kFirst = 12;     // V2: frames of the first streamed window
constexpr int kFirst3 = 40;    // V3: the same, about 1 s
constexpr int kMinRest3 = 20;  // V3: no last window shorter than this
constexpr int kMaxWindow = 96;
constexpr int kFade = 480;  // 20 ms crossfade between windows
constexpr int kEndCut = 50;
constexpr size_t kMaxTokens = 510;
constexpr double kPi = 3.14159265358979323846;

Ort::Env &ort_env() {
  static Ort::Env env(ORT_LOGGING_LEVEL_ERROR, "calliope-glas");
  return env;
}

template <typename T>
Ort::Value tensor(std::vector<T> &data, const std::vector<int64_t> &shape) {
  static const Ort::MemoryInfo mem = Ort::MemoryInfo::CreateCpu(OrtArenaAllocator, OrtMemTypeDefault);
  return Ort::Value::CreateTensor<T>(mem, data.data(), data.size(), shape.data(), shape.size());
}

size_t count(const Ort::Value &v) { return v.GetTensorTypeAndShapeInfo().GetElementCount(); }

std::vector<float> floats(const Ort::Value &v) {
  const float *p = v.GetTensorData<float>();
  return {p, p + count(v)};
}

void expect(bool ok, const char *what) {
  if (!ok) {
    throw std::runtime_error(std::string("unexpected model output: ") + what);
  }
}

/** A model file of a newer version may have other inputs: refuse it instead of failing later. */
void check_names(Ort::Session &s, const std::string &file, const std::set<std::string> &in,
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

/** Frames x tokens alignment: 1 where a frame belongs to a token. */
std::vector<float> alignment(const std::vector<int> &d, size_t frames) {
  std::vector<float> aln(d.size() * frames, 0.0f);
  size_t at = 0;
  for (size_t i = 0; i < d.size(); i++) {
    for (int k = 0; k < d[i]; k++, at++) {
      aln[i * frames + at] = 1.0f;
    }
  }
  return aln;
}

/** Scales frame counts to another tempo; the rounding error does not add up. */
void apply_speed(std::vector<int> &d, double speed) {
  if (std::abs(speed - 1.0) < 1e-3) {
    return;
  }
  double sum = 0;
  long prev = 0;
  for (auto &x : d) {
    sum += x / speed;
    const long c = std::lrint(sum);
    x = static_cast<int>(c - prev);
    prev = c;
  }
}

/** Replaces the values of every unit (word, syllable) by their mean; tokens without a unit get 0. */
std::vector<float> unit_mean(const float *x, const std::vector<int32_t> &unit) {
  const int n = unit.empty() ? 0 : *std::max_element(unit.begin(), unit.end()) + 1;
  std::vector<double> sum(static_cast<size_t>(std::max(n, 0)), 0.0);
  std::vector<int> cnt(sum.size(), 0);
  for (size_t i = 0; i < unit.size(); i++) {
    if (unit[i] >= 0) {
      sum[static_cast<size_t>(unit[i])] += static_cast<double>(x[i]);
      cnt[static_cast<size_t>(unit[i])]++;
    }
  }
  std::vector<float> out(unit.size(), 0.0f);
  for (size_t i = 0; i < unit.size(); i++) {
    if (unit[i] >= 0) {
      const auto u = static_cast<size_t>(unit[i]);
      out[i] = static_cast<float>(sum[u] / cnt[u]);
    }
  }
  return out;
}

void limit_peak(std::vector<float> &w, float gain) {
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

float from_db(float db) { return std::pow(10.0f, db / 20.0f); }

} // namespace

void glas_de_ess(std::vector<float> &samples) {
  if (samples.size() < 64) {
    return;
  }
  constexpr double kDb = 6.0, kHz = 4500.0, kRatio = 0.35;
  const double w = std::tan(kPi * kHz / kGlasRate);
  const double q = std::sqrt(0.5);
  const double nrm = 1 / (1 + w / q + w * w);
  const double a1 = 2 * (w * w - 1) * nrm;
  const double a2 = (1 - w / q + w * w) * nrm;
  const double al = std::exp(-1 / (0.004 * kGlasRate));
  const size_t n = samples.size();
  // Every filter runs forward and backward: no phase shift
  auto high = [&](std::vector<double> &x, bool back) {
    double x1 = 0, x2 = 0, y1 = 0, y2 = 0;
    for (size_t k = 0; k < n; k++) {
      double &v = x[back ? n - 1 - k : k];
      const double y = nrm * (v - 2 * x1 + x2) - a1 * y1 - a2 * y2;
      x2 = x1;
      x1 = v;
      y2 = y1;
      y1 = y;
      v = y;
    }
  };
  auto smooth = [&](std::vector<double> &x) {
    double y = 0;
    for (size_t k = 0; k < n; k++) {
      x[k] = y = al * y + (1 - al) * x[k];
    }
    y = 0;
    for (size_t k = n; k-- > 0;) {
      x[k] = y = al * y + (1 - al) * x[k];
    }
  };
  std::vector<double> band(samples.begin(), samples.end());
  high(band, false);
  high(band, true);
  std::vector<double> eb(n), ex(n);
  for (size_t i = 0; i < n; i++) {
    eb[i] = band[i] * band[i];
    ex[i] = static_cast<double>(samples[i]) * static_cast<double>(samples[i]);
  }
  smooth(eb);
  smooth(ex);
  for (size_t i = 0; i < n; i++) {
    const double r = eb[i] / (ex[i] + 1e-9);
    const double t = std::clamp((r - kRatio) / 0.3, 0.0, 1.0);
    if (t > 0) {
      const double g = 1 - std::pow(10.0, -kDb * t * t * (3 - 2 * t) / 20);
      samples[i] = static_cast<float>(static_cast<double>(samples[i]) - g * band[i]);
    }
  }
}

GlasVoice::GlasVoice(GlasKind kind, const std::string &dir, const Ort::SessionOptions &options,
                     std::vector<GlasSpeaker> speakers)
    : kind_(kind), speakers_(std::move(speakers)) {
  auto open = [&](const char *file, const std::set<std::string> &in, const std::set<std::string> &out) {
    auto s = std::make_unique<Ort::Session>(ort_env(), (dir + "/" + file).c_str(), options);
    check_names(*s, file, in, out);
    return s;
  };
  switch (kind_) {
  case GlasKind::V2:
    text_ = open("text.onnx", {"tokens", "voice"}, {"dur", "h", "t_en"});
    prosody_ = open("prosody.onnx", {"h", "t_en", "aln"}, {"asr", "f0", "n"});
    sound_ = open("sound.onnx", {"asr", "f0", "n", "voice", "phase"}, {"wav"});
    break;
  case GlasKind::V3:
    text_ = open("text.onnx", {"tokens", "voice"}, {"h", "logdur", "sent", "word", "syl"});
    prosody_ = open("prosody.onnx", {"h", "aln"}, {"f0res", "n", "uv"});
    sound_ = open("sound.onnx", {"tokens", "voice", "aln", "f0", "n"}, {"wav"});
    break;
  case GlasKind::Fast:
    text_ = open("text.onnx", {"tokens", "voice"}, {"h", "style", "dout"});
    sound_ = open("sound.onnx", {"h", "style", "idx", "pos", "noise"}, {"wav"});
    break;
  default:
    throw std::runtime_error("unknown kind of voice");
  }
}

std::vector<Ort::Value> GlasVoice::run(Ort::Session &s, const std::vector<const char *> &in,
                                       std::vector<Ort::Value> &values, const std::vector<const char *> &out) {
  return s.Run(run_, in.data(), values.data(), values.size(), out.data(), out.size());
}

void GlasVoice::clear() {
  windows_.clear();
  next_ = 0;
  whole_.clear();
  whole_ready_ = false;
  tail_.clear();
}

void GlasVoice::cancel() {
  cancelled_ = true;
  run_.SetTerminate();
}

void GlasVoice::reset() {
  cancelled_ = false;
  run_.UnsetTerminate();
}

const std::vector<int32_t> &GlasVoice::start(const GlasSentence &s, int speaker, double speed, bool streaming) {
  clear();
  if (s.ids.empty() || s.ids.size() > kMaxTokens || s.word.size() != s.ids.size() ||
      s.syllable.size() != s.ids.size() || s.word_space.size() != s.ids.size()) {
    throw std::runtime_error("bad sentence length");
  }
  who_ = speakers_.at(static_cast<size_t>(speaker));
  token_samples_.assign(s.ids.size(), 0);
  switch (kind_) {
  case GlasKind::V2: start_v2(s, speed, streaming); break;
  case GlasKind::V3: start_v3(s, speed, streaming); break;
  case GlasKind::Fast: start_fast(s, speed); break;
  }
  return token_samples_;
}

bool GlasVoice::next(std::vector<float> &out) {
  if (cancelled_) {
    return false;
  }
  if (whole_ready_) {
    out = std::move(whole_);
    clear();
    return true;
  }
  if (next_ >= windows_.size()) {
    return false;
  }
  out = kind_ == GlasKind::V2 ? window_v2() : window_v3();
  return true;
}

// ---- bgmtts2: sentence prosody, then the generator on growing windows -------

void GlasVoice::start_v2(const GlasSentence &s, double speed, bool streaming) {
  auto ids = s.ids;
  const auto len = static_cast<int64_t>(ids.size());
  std::vector<int64_t> voice{who_.text_id};
  std::vector<Ort::Value> in;
  in.push_back(tensor(ids, {1, len}));
  in.push_back(tensor(voice, {1}));
  auto text = run(*text_, {"tokens", "voice"}, in, {"dur", "h", "t_en"});
  expect(count(text[0]) >= ids.size(), "dur");

  const float *dur = text[0].GetTensorData<float>();
  std::vector<int> d(ids.size());
  double sum = 0;
  long prev = 0;
  int total = 0;
  for (size_t i = 0; i < d.size(); i++) {
    sum += static_cast<double>(dur[i]) / speed;
    const long c = std::lrint(sum); // cumulative rounding keeps the exact tempo
    d[i] = std::max(1, static_cast<int>(c - prev));
    prev = c;
    if (i == 0) {
      d[i] = std::min(d[i], 4); // silence before the sentence
    }
    if (s.word_space[i]) {
      d[i] = std::min(d[i], 1); // no gap inside a phrase
    }
    total += d[i];
  }
  frames_ = total;
  const auto t = static_cast<size_t>(total);
  auto aln = alignment(d, t);
  std::vector<Ort::Value> pin;
  pin.push_back(std::move(text[1]));
  pin.push_back(std::move(text[2]));
  pin.push_back(tensor(aln, {1, len, total}));
  auto pro = run(*prosody_, {"h", "t_en", "aln"}, pin, {"asr", "f0", "n"});
  channels_ = static_cast<int>(pro[0].GetTensorTypeAndShapeInfo().GetShape().at(1));
  asr_ = floats(pro[0]);
  f0_ = floats(pro[1]);
  energy_ = floats(pro[2]);
  expect(asr_.size() == t * static_cast<size_t>(channels_) && f0_.size() == 2 * t && energy_.size() == 2 * t,
         "prosody");

  // Phase of the sine source before every F0 value
  phase_.assign((f0_.size() + 1) * kHarmonics, 0.0);
  for (int k = 0; k < kHarmonics; k++) {
    double cyc = 0;
    for (size_t i = 0; i < f0_.size(); i++) {
      cyc += kF0Hop * std::fmod(static_cast<double>(f0_[i]) * (k + 1) / kGlasRate, 1.0);
      cyc -= std::floor(cyc);
      phase_[(i + 1) * kHarmonics + static_cast<size_t>(k)] = 2 * kPi * cyc;
    }
  }

  // Speech span from the predicted energy, widened by 60 ms
  int first = -1;
  int last = -1;
  for (size_t i = 0; i < energy_.size(); i++) {
    if (energy_[i] > 0) {
      if (first < 0) {
        first = static_cast<int>(i);
      }
      last = static_cast<int>(i);
    }
  }
  begin_ = first < 0 ? 0 : std::max(0, first * kF0Hop - kKeep);
  end_ = first < 0 ? total * kHop : std::min(total * kHop, (last + 1) * kF0Hop + kKeep);

  int pos = 0;
  for (size_t i = 0; i < d.size(); i++) {
    const int a = std::clamp(pos, begin_, end_);
    pos += d[i] * kHop;
    token_samples_[i] = std::clamp(pos, begin_, end_) - a;
  }

  const int e = (end_ + kHop - 1) / kHop;
  int a = begin_ / kHop;
  int n = streaming ? kFirst : kMaxWindow;
  while (a < e) {
    int b = std::min(e, a + n);
    if (e - b < kFirst / 2) {
      b = e; // no tiny last window
    }
    windows_.emplace_back(a, b);
    a = b;
    n = std::min(kMaxWindow, n * 2);
  }
}

std::vector<float> GlasVoice::window_v2() {
  const size_t i = next_++;
  const auto [a, b] = windows_[i];
  const bool last = i + 1 == windows_.size();
  const int wa = std::max(0, a - kContext);
  const int wb = std::min(frames_, b + kContext);
  const int w = wb - wa;
  std::vector<float> asr(static_cast<size_t>(channels_) * static_cast<size_t>(w));
  for (int c = 0; c < channels_; c++) {
    const auto row = asr_.begin() + static_cast<ptrdiff_t>(c) * frames_;
    std::copy(row + wa, row + wb, asr.begin() + static_cast<ptrdiff_t>(c) * w);
  }
  std::vector<float> f0(f0_.begin() + 2 * wa, f0_.begin() + 2 * wb);
  std::vector<float> en(energy_.begin() + 2 * wa, energy_.begin() + 2 * wb);
  std::vector<float> phase(kHarmonics);
  for (int k = 0; k < kHarmonics; k++) {
    phase[static_cast<size_t>(k)] = static_cast<float>(phase_[static_cast<size_t>(2 * wa * kHarmonics + k)]);
  }
  std::vector<int64_t> voice{who_.sound_id};
  std::vector<Ort::Value> in;
  in.push_back(tensor(asr, {1, channels_, w}));
  in.push_back(tensor(f0, {1, 2 * w}));
  in.push_back(tensor(en, {1, 2 * w}));
  in.push_back(tensor(voice, {1}));
  in.push_back(tensor(phase, {1, kHarmonics}));
  auto wav = run(*sound_, {"asr", "f0", "n", "voice", "phase"}, in, {"wav"});
  auto y = floats(wav[0]);
  return join(y, wa * kHop, i == 0, last, a, b);
}

/** Cuts frames [a, b) out of the window [y] (first sample at [g0]) and crossfades them with the last window. */
std::vector<float> GlasVoice::join(std::vector<float> &y, int g0, bool first, bool last, int a, int b) {
  glas_de_ess(y); // over the whole window, context included
  const int half = kFade / 2;
  const int lo = (first ? begin_ : a * kHop - half) - g0;
  const int hi = std::min(static_cast<int>(y.size()), (last ? end_ : b * kHop + half) - g0);
  if (lo < 0 || hi <= lo) {
    return {};
  }
  std::vector<float> seg(y.begin() + lo, y.begin() + hi);
  const float gain = from_db(who_.gain_db);
  for (auto &v : seg) {
    v = std::clamp(v * gain, -0.99f, 0.99f);
  }
  const size_t f = std::min(tail_.size(), seg.size());
  for (size_t k = 0; k < f; k++) {
    const auto g = static_cast<float>(0.5 - 0.5 * std::cos(kPi * (static_cast<double>(k) + 0.5) / kFade));
    seg[k] = tail_[k] * (1.0f - g) + seg[k] * g;
  }
  tail_.clear();
  if (!last && seg.size() > kFade) {
    tail_.assign(seg.end() - kFade, seg.end());
    seg.resize(seg.size() - kFade);
  }
  return seg;
}

// ---- bgmtts3: text, melody, sound -------------------------------------------

void GlasVoice::start_v3(const GlasSentence &s, double speed, bool streaming) {
  auto ids = s.ids;
  const auto len = static_cast<int64_t>(ids.size());
  std::vector<int64_t> voice{who_.text_id};
  std::vector<Ort::Value> in;
  in.push_back(tensor(ids, {1, len}));
  in.push_back(tensor(voice, {1}));
  auto text = run(*text_, {"tokens", "voice"}, in, {"h", "logdur", "sent", "word", "syl"});
  expect(count(text[1]) == ids.size() && count(text[3]) == ids.size() && count(text[4]) == ids.size(), "text");

  const float *ld = text[1].GetTensorData<float>();
  std::vector<int> d(ids.size());
  for (size_t i = 0; i < d.size(); i++) {
    d[i] = std::max(0, static_cast<int>(std::lrint(std::expm1(static_cast<double>(ld[i])))));
  }
  apply_speed(d, speed);
  d[0] = std::max(d[0], 1);
  int total = 0;
  for (const int x : d) {
    total += x;
  }
  const auto t = static_cast<size_t>(total);
  auto aln = alignment(d, t);
  std::vector<Ort::Value> pin;
  pin.push_back(std::move(text[0]));
  pin.push_back(tensor(aln, {1, len, total}));
  auto pro = run(*prosody_, {"h", "aln"}, pin, {"f0res", "n", "uv"});
  expect(count(pro[0]) == 2 * t && count(pro[1]) == 2 * t && count(pro[2]) == 2 * t, "prosody");

  // Melody in semitones around the voice's mean: sentence + word + syllable + the rest
  const float sent = text[2].GetTensorData<float>()[0];
  const auto word = unit_mean(text[3].GetTensorData<float>(), s.word);
  const auto syl = unit_mean(text[4].GetTensorData<float>(), s.syllable);
  const float *res = pro[0].GetTensorData<float>();
  const float *uv = pro[2].GetTensorData<float>();
  std::vector<float> f0(2 * t, 0.0f);
  size_t at = 0;
  for (size_t i = 0; i < d.size(); i++) {
    for (int k = 0; k < 2 * d[i]; k++, at++) {
      if (uv[at] > 0) {
        f0[at] = who_.mean_hz * std::pow(2.0f, (sent + word[i] + syl[i] + res[at]) / 12.0f);
      }
    }
  }
  for (size_t i = 0; i < d.size(); i++) {
    token_samples_[i] = d[i] * kHop;
  }
  if (streaming && total > kFirst3 + kMinRest3) {
    ids_ = std::move(ids);
    aln_ = std::move(aln);
    f0_ = std::move(f0);
    energy_ = floats(pro[1]);
    frames_ = total;
    begin_ = 0;
    end_ = total * kHop - kEndCut;
    cut_v3();
    return;
  }
  std::vector<int64_t> dec{who_.sound_id};
  std::vector<Ort::Value> din;
  din.push_back(tensor(ids, {1, len}));
  din.push_back(tensor(dec, {1}));
  din.push_back(tensor(aln, {1, len, total}));
  din.push_back(tensor(f0, {1, 2 * total}));
  din.push_back(std::move(pro[1]));
  auto wav = run(*sound_, {"tokens", "voice", "aln", "f0", "n"}, din, {"wav"});
  whole_ = floats(wav[0]);
  whole_.resize(whole_.size() > kEndCut ? whole_.size() - kEndCut : 0);
  glas_de_ess(whole_);
  limit_peak(whole_, from_db(who_.gain_db));
  whole_ready_ = true;
}

/**
 * The decoder starts its sine source at phase 0 in every window, so a border inside a voiced sound
 * would click: every border goes to the quietest unvoiced frame near the wanted place.
 */
void GlasVoice::cut_v3() {
  int a = 0;
  int n = kFirst3;
  while (frames_ - a > n + kMinRest3) {
    const int lo = a + n * 6 / 10;
    const int hi = std::min(frames_ - kMinRest3 / 2, a + n * 14 / 10);
    int b = lo;
    float best = INFINITY;
    for (int i = lo; i < hi; i++) {
      const auto k = static_cast<size_t>(2 * i);
      const bool voiced = f0_[k - 1] > 0 || f0_[k] > 0;
      const float e = std::max(energy_[k - 1], energy_[k]) + (voiced ? 100.0f : 0.0f);
      if (e < best) {
        best = e;
        b = i;
      }
    }
    windows_.emplace_back(a, b);
    a = b;
    n = std::min(kMaxWindow, n * 2);
  }
  windows_.emplace_back(a, frames_);
}

std::vector<float> GlasVoice::window_v3() {
  const size_t i = next_++;
  const auto [a, b] = windows_[i];
  const int wa = std::max(0, a - kContext);
  const int wb = std::min(frames_, b + kContext);
  const int w = wb - wa;
  const auto len = static_cast<int64_t>(ids_.size());
  std::vector<float> aln(ids_.size() * static_cast<size_t>(w));
  for (int64_t k = 0; k < len; k++) {
    const auto row = aln_.begin() + static_cast<ptrdiff_t>(k) * frames_;
    std::copy(row + wa, row + wb, aln.begin() + static_cast<ptrdiff_t>(k) * w);
  }
  std::vector<float> f0(f0_.begin() + 2 * wa, f0_.begin() + 2 * wb);
  std::vector<float> en(energy_.begin() + 2 * wa, energy_.begin() + 2 * wb);
  std::vector<int64_t> voice{who_.sound_id};
  std::vector<Ort::Value> in;
  in.push_back(tensor(ids_, {1, len}));
  in.push_back(tensor(voice, {1}));
  in.push_back(tensor(aln, {1, len, w}));
  in.push_back(tensor(f0, {1, 2 * w}));
  in.push_back(tensor(en, {1, 2 * w}));
  auto wav = run(*sound_, {"tokens", "voice", "aln", "f0", "n"}, in, {"wav"});
  auto y = floats(wav[0]);
  return join(y, wa * kHop, i == 0, i + 1 == windows_.size(), a, b);
}

// ---- bgmtts3-fast: text, then melody and sound in one graph --------------------

void GlasVoice::start_fast(const GlasSentence &s, double speed) {
  auto ids = s.ids;
  const auto len = static_cast<int64_t>(ids.size());
  std::vector<int64_t> voice{who_.text_id};
  std::vector<Ort::Value> in;
  in.push_back(tensor(ids, {1, len}));
  in.push_back(tensor(voice, {1}));
  auto text = run(*text_, {"tokens", "voice"}, in, {"h", "style", "dout"});
  expect(count(text[2]) == 2 * ids.size(), "dout");

  const float *o = text[2].GetTensorData<float>();
  std::vector<int> d(ids.size());
  for (size_t i = 0; i < d.size(); i++) {
    const double raw = std::expm1(std::clamp(static_cast<double>(o[2 * i]), 0.0, 5.5));
    d[i] = o[2 * i + 1] > 0 ? std::max(1, static_cast<int>(std::lrint(raw))) : 0;
  }
  apply_speed(d, speed);
  d[0] = std::max(d[0], 1);
  std::vector<int64_t> idx;
  std::vector<float> pos;
  for (size_t i = 0; i < d.size(); i++) {
    const auto n = static_cast<float>(d[i]);
    for (int k = 0; k < d[i]; k++) {
      const float rel = static_cast<float>(k) / n;
      idx.push_back(static_cast<int64_t>(i));
      pos.insert(pos.end(), {rel, 1 - rel, std::sin(static_cast<float>(kPi) * rel), std::log1p(n) / 4});
    }
    token_samples_[i] = d[i] * kFastHop;
  }
  const auto t = static_cast<int64_t>(idx.size());
  std::mt19937 rng(1); // the same text always sounds the same
  std::normal_distribution<float> normal;
  std::vector<float> noise(static_cast<size_t>(t) * kFastHop);
  for (auto &v : noise) {
    v = normal(rng);
  }
  std::vector<Ort::Value> sin;
  sin.push_back(std::move(text[0]));
  sin.push_back(std::move(text[1]));
  sin.push_back(tensor(idx, {t}));
  sin.push_back(tensor(pos, {t, 4}));
  sin.push_back(tensor(noise, {1, t * kFastHop}));
  auto wav = run(*sound_, {"h", "style", "idx", "pos", "noise"}, sin, {"wav"});
  whole_ = floats(wav[0]);
  limit_peak(whole_, from_db(who_.gain_db));
  whole_ready_ = true;
}

// ---- word stress ------------------------------------------------------------

GlasStress::GlasStress(const std::string &path, const Ort::SessionOptions &options)
    : session_(ort_env(), path.c_str(), options) {
  check_names(session_, "stress model", {"ids", "att", "tok_word", "chars", "vpos", "vmask", "cap"}, {"logits"});
  Ort::AllocatorWithDefaultOptions a;
  for (size_t i = 0; i < session_.GetOutputCount(); i++) {
    second_ = second_ || std::string(session_.GetOutputNameAllocated(i, a).get()) == "second";
  }
}

std::vector<int32_t> GlasStress::predict(std::vector<int64_t> ids, std::vector<int64_t> token_word, int words,
                                         int letters, std::vector<int64_t> chars, int vowels,
                                         std::vector<int64_t> vowel_pos, const std::vector<uint8_t> &vowel_mask,
                                         std::vector<float> capital) {
  const auto n = static_cast<int64_t>(ids.size());
  std::vector<int64_t> att(ids.size(), 1);
  auto mask = std::make_unique<bool[]>(vowel_mask.size());
  std::copy(vowel_mask.begin(), vowel_mask.end(), mask.get());
  const std::vector<int64_t> vs{words, vowels};
  static const Ort::MemoryInfo mem = Ort::MemoryInfo::CreateCpu(OrtArenaAllocator, OrtMemTypeDefault);
  std::vector<Ort::Value> in;
  in.push_back(tensor(ids, {1, n}));
  in.push_back(tensor(att, {1, n}));
  in.push_back(tensor(token_word, {1, n}));
  in.push_back(tensor(chars, {words, letters}));
  in.push_back(tensor(vowel_pos, vs));
  in.push_back(Ort::Value::CreateTensor<bool>(mem, mask.get(), vowel_mask.size(), vs.data(), vs.size()));
  in.push_back(tensor(capital, {words}));
  const char *in_names[] = {"ids", "att", "tok_word", "chars", "vpos", "vmask", "cap"};
  const char *out_names[] = {"logits", "second"};
  auto out = session_.Run(Ort::RunOptions{nullptr}, in_names, in.data(), 7, out_names, second_ ? 2 : 1);
  for (const auto &o : out) {
    expect(count(o) == static_cast<size_t>(words) * static_cast<size_t>(vowels), "stress");
  }
  const float *l = out[0].GetTensorData<float>();
  const float *more = second_ ? out[1].GetTensorData<float>() : nullptr;
  std::vector<int32_t> stressed(static_cast<size_t>(words));
  for (int w = 0; w < words; w++) {
    const auto at = static_cast<ptrdiff_t>(w) * vowels;
    const auto best = std::max_element(l + at, l + at + vowels) - (l + at);
    int32_t bits = 1 << std::min<ptrdiff_t>(best, 30);
    for (int v = 0; more && v < std::min(vowels, 31); v++) {
      if (vowel_mask[static_cast<size_t>(at + v)] && more[at + v] > 0) { // probability above 0.5
        bits |= 1 << v;
      }
    }
    stressed[static_cast<size_t>(w)] = bits;
  }
  return stressed;
}

} // namespace calliope
