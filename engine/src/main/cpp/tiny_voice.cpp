// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
#include "tiny_voice.h"

#include <algorithm>
#include <fstream>
#include <numeric>
#include <random>

#include "ort_util.h"
#include "tiny_question.h"

namespace calliope {
namespace {

constexpr size_t kMaxTokens = 512;
constexpr size_t kMaxNoise = 3000 * 256; // the longest sentence the models can speak

// Kitten: a style row for every number of tokens
constexpr size_t kStyleRows = 510;
constexpr size_t kStyle = 256;
constexpr int32_t kKittenLead = 5; // frames of 25 ms
constexpr int64_t kKittenEnd = 10; // "…", which these models want before the last token

/** All speakers of a voices_<language>.npz: a zip of uncompressed numpy arrays, in the order of the file. */
std::vector<std::vector<float>> read_styles(const std::string &path) {
  std::ifstream f(path, std::ios::binary);
  const auto fits = [](bool ok) {
    if (!ok) throw std::runtime_error("the speakers do not fit this version of Calliope");
  };
  std::vector<std::vector<float>> all;
  unsigned char h[30];
  const auto u16 = [&h](size_t at) { return static_cast<size_t>(h[at] | h[at + 1] << 8); };
  while (f.read(reinterpret_cast<char *>(h), 4) && h[0] == 'P' && h[1] == 'K' && h[2] == 3 && h[3] == 4) {
    fits(f.read(reinterpret_cast<char *>(h) + 4, 26) && u16(8) == 0 && (h[6] & 9) == 0); // as is, sizes in front
    f.seekg(static_cast<std::streamoff>(u16(26) + u16(28)), std::ios::cur);
    char magic[10];
    fits(f.read(magic, 10) && std::string(magic, 8) == std::string("\x93NUMPY\x01\x00", 8));
    std::string about(static_cast<unsigned char>(magic[8]) | static_cast<unsigned char>(magic[9]) << 8, ' ');
    fits(f.read(about.data(), static_cast<std::streamsize>(about.size())) && about.find("'<f4'") != std::string::npos &&
         about.find("False") != std::string::npos && about.find("(510, 256)") != std::string::npos);
    auto &v = all.emplace_back(kStyleRows * kStyle);
    fits(!!f.read(reinterpret_cast<char *>(v.data()), static_cast<std::streamsize>(v.size() * sizeof(float))));
  }
  fits(!all.empty() && f && h[2] == 1); // the list of files follows
  return all;
}

// Of the model with a question rise
constexpr int64_t kQuestionMark = 7;
constexpr int kWhisperingSpeaker = 1;

/** Puts the loudest end that does not exceed the rest of the sentence into [audio]. */
template <typename Speak>
void strengthen_end(std::vector<float> &audio, const Speak &speak) {
  size_t from = 0, to = 0;
  float rest = 0;
  for (const float scale : kBoostScales) {
    const std::vector<float> w = speak(scale);
    expect(w.size() == audio.size(), "audio length");
    if (scale == 1.0f) {
      while (from < w.size() && w[from] == audio[from]) from++;
      to = w.size();
      while (to > from && w[to - 1] == audio[to - 1]) to--;
      float end = 0;
      for (size_t i = 0; i < audio.size(); i++) {
        float &peak = i >= from && i < to ? end : rest;
        peak = std::max(peak, std::abs(audio[i]));
      }
      if (from == to || end > rest) return;
    }
    if (std::all_of(w.begin() + from, w.begin() + to, [&](float v) { return std::abs(v) <= rest; })) {
      std::copy(w.begin() + from, w.begin() + to, audio.begin() + from);
      return;
    }
  }
}

/** The samples of every token, from the "durations" of a model. */
std::vector<int32_t> token_samples(const Ort::Value &durations, size_t tokens, size_t audio, int32_t *frame = nullptr) {
  expect(count(durations) == tokens, "durations");
  std::vector<int32_t> samples(tokens);
  // The durations are whole numbers, but not of the same type in every model
  if (durations.GetTensorTypeAndShapeInfo().GetElementType() == ONNX_TENSOR_ELEMENT_DATA_TYPE_INT64) {
    const auto *d = durations.GetTensorData<int64_t>();
    std::transform(d, d + tokens, samples.begin(), [](int64_t v) { return static_cast<int32_t>(v); });
  } else {
    expect(durations.GetTensorTypeAndShapeInfo().GetElementType() == ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT, "durations");
    const auto *d = durations.GetTensorData<float>();
    std::transform(d, d + tokens, samples.begin(), [](float v) { return static_cast<int32_t>(std::lrint(v)); });
  }
  // Frames so far; how many samples one has depends on the sample rate of the model
  const auto frames = std::accumulate(samples.begin(), samples.end(), int64_t{0});
  expect(frames > 0 && audio % frames == 0, "audio length");
  const auto hop = static_cast<int32_t>(audio / frames);
  for (auto &s : samples) s *= hop;
  if (frame != nullptr) *frame = hop;
  return samples;
}

} // namespace

TinyVoice::TinyVoice(const std::string &model, const std::string &styles, const Ort::SessionOptions &options)
    : session_(ort_env(), model.c_str(), options) {
  if (!styles.empty()) {
    check_names(session_, "the model", {"input_ids", "style", "speed"}, {"waveform", "durations"});
    styles_ = read_styles(styles);
    return;
  }
  std::set<std::string> in{"tokens", "stress", "voice", "speed", "pitch_shift", "pitch_range"};
  rises_ = session_.GetInputCount() == 9;
  if (rises_) {
    in.insert({"pitch_offset", "voice_boost"});
  }
  if (session_.GetInputCount() == 7 || rises_) {
    in.insert("noise");
    std::mt19937 random(1);
    std::normal_distribution<float> normal;
    noise_.resize(kMaxNoise);
    std::generate(noise_.begin(), noise_.end(), [&] { return normal(random); });
  }
  std::set<std::string> out{"audio", "durations"};
  if (rises_) {
    out.insert({"pitch", "voicing", "energy", "voice_ratio", "f0"});
  }
  check_names(session_, "the model", in, out);
}

void TinyVoice::cancel() {
  cancelled_ = true;
  run_.SetTerminate();
}

void TinyVoice::reset() {
  cancelled_ = false;
  run_.UnsetTerminate();
}

std::vector<int32_t> TinyVoice::speak_kitten(std::vector<int64_t> ids, int speaker, float speed) {
  expect(speaker >= 0 && static_cast<size_t>(speaker) < styles_.size(), "speaker");
  ids.insert(ids.end() - 1, kKittenEnd);
  const size_t row = std::min(ids.size(), kStyleRows) - 1;
  const auto from = styles_[static_cast<size_t>(speaker)].begin() + static_cast<ptrdiff_t>(row * kStyle);
  std::vector<float> style(from, from + kStyle), spd{speed};
  std::vector<Ort::Value> in;
  in.push_back(tensor(ids, {1, static_cast<int64_t>(ids.size())}));
  in.push_back(tensor(style, {1, static_cast<int64_t>(kStyle)}));
  in.push_back(tensor(spd, {1}));
  const char *in_names[] = {"input_ids", "style", "speed"};
  const char *out_names[] = {"waveform", "durations"};
  const auto out = session_.Run(run_, in_names, in.data(), in.size(), out_names, 2);
  audio_ = floats(out[0]);
  int32_t hop = 0;
  auto samples = token_samples(out[1], ids.size(), audio_.size(), &hop);
  // What the last token makes is not speech: one frame of it stays, as in the original
  const int32_t cut = std::max(0, samples.back() - hop);
  audio_.resize(audio_.size() - static_cast<size_t>(cut));
  samples.back() -= cut;
  // The pause before the first sound is up to 0.9 s of noise in French; the sound itself begins in its last 0.1 s
  const int32_t lead = std::max(0, samples.front() - kKittenLead * hop);
  audio_.erase(audio_.begin(), audio_.begin() + lead);
  samples.front() -= lead;
  const size_t fade = std::min<size_t>(120, audio_.size() / 8);
  for (size_t i = 0; i < fade; i++) {
    const float g = static_cast<float>(i) / static_cast<float>(fade - 1 + (fade == 1));
    audio_[i] *= g;
    audio_[audio_.size() - 1 - i] *= g;
  }
  // The caller does not know the added token
  samples[samples.size() - 2] += samples.back();
  samples.pop_back();
  return samples;
}

std::vector<int32_t> TinyVoice::speak(std::vector<int64_t> ids, std::vector<int64_t> stress, int speaker, float speed,
                                      float gain_db) {
  if (ids.empty() || ids.size() > kMaxTokens || stress.size() != ids.size()) {
    throw std::runtime_error("bad sentence length");
  }
  if (!styles_.empty()) {
    auto samples = speak_kitten(std::move(ids), speaker, speed);
    limit_peak(audio_, from_db(gain_db));
    return samples;
  }
  const auto n = static_cast<int64_t>(ids.size());
  bool question = false;
  for (size_t i = 0; i < ids.size() && rises_; i++) {
    if (ids[i] == kQuestionMark && stress[i] != 0) {
      question = true;
      stress[i] = 0;
    }
  }
  std::vector<int64_t> voice{speaker};
  std::vector<float> spd{speed}, shift{0.0f}, range{1.0f};
  std::vector<Ort::Value> in;
  in.push_back(tensor(ids, {1, n}));
  in.push_back(tensor(stress, {1, n}));
  in.push_back(tensor(voice, {1}));
  in.push_back(tensor(spd, {1}));
  in.push_back(tensor(shift, {1}));
  in.push_back(tensor(range, {1}));
  if (!noise_.empty()) {
    in.push_back(tensor(noise_, {1, static_cast<int64_t>(noise_.size())}));
  }
  std::vector<float> offset(1), boost(1); // short ones count as followed by zeros
  const char *in_names[] = {"tokens", "stress", "voice", "speed", "pitch_shift", "pitch_range", "noise", "pitch_offset", "voice_boost"};
  const char *out_names[] = {"audio", "durations", "pitch", "voicing", "energy", "voice_ratio", "f0"};
  if (rises_) {
    in.push_back(tensor(offset, {1, 1}));
    in.push_back(tensor(boost, {1, 1}));
  }
  auto out = session_.Run(run_, in_names, in.data(), in.size(), out_names, question ? 7 : 2);
  audio_ = floats(out[0]);
  if (question) {
    TinyProsody p{{}, floats(out[2]), floats(out[3]), floats(out[4]), floats(out[5]), {}};
    expect(count(out[1]) == ids.size(), "durations");
    p.durations.assign(out[1].GetTensorData<int64_t>(), out[1].GetTensorData<int64_t>() + ids.size());
    const auto frames = static_cast<size_t>(std::accumulate(p.durations.begin(), p.durations.end(), int64_t{0}));
    expect(frames > 0 && p.pitch.size() == frames && p.voicing.size() == frames && p.energy.size() == frames && p.ratio.size() == frames, "prosody");
    const TinyRise rise = question_rise(p, ids, stress);
    if (!rise.offset.empty()) {
      const auto again = [&] {
        in[7] = tensor(offset, {1, static_cast<int64_t>(offset.size())});
        in[8] = tensor(boost, {1, static_cast<int64_t>(boost.size())});
        return session_.Run(run_, in_names, in.data(), in.size(), out_names, 7);
      };
      offset = rise.offset;
      auto risen = again();
      audio_ = floats(risen[0]);
      p.f0 = floats(risen[6]);
      expect(p.f0.size() == frames && audio_.size() == frames * 256, "pitch");
      if (speaker == kWhisperingSpeaker && !rise_heard(audio_, p, rise)) {
        const std::vector<float> full = voice_boost(p, rise);
        strengthen_end(audio_, [&](float scale) {
          boost = full;
          for (auto &v : boost) v *= scale;
          return floats(again()[0]);
        });
      }
    }
  }

  auto samples = token_samples(out[1], ids.size(), audio_.size());
  limit_peak(audio_, from_db(gain_db));
  return samples;
}

TinyTextModel::TinyTextModel(const std::vector<char> &model, const Ort::SessionOptions &options)
    : session_(ort_env(), model.data(), model.size(), options), types_(session_.GetInputCount() == 3) {
  std::set<std::string> in{"input_ids", "attention_mask"};
  if (types_) {
    in.insert("token_type_ids");
  }
  check_names(session_, "the text model", in, {"logits"});
}

std::vector<float> TinyTextModel::run(std::vector<int64_t> ids) {
  const auto n = static_cast<int64_t>(ids.size());
  std::vector<int64_t> mask(ids.size(), 1), types(ids.size(), 0);
  std::vector<Ort::Value> in;
  in.push_back(tensor(ids, {1, n}));
  in.push_back(tensor(mask, {1, n}));
  if (types_) {
    in.push_back(tensor(types, {1, n}));
  }
  const char *in_names[] = {"input_ids", "attention_mask", "token_type_ids"};
  const char *out_names[] = {"logits"};
  auto out = session_.Run(Ort::RunOptions{nullptr}, in_names, in.data(), in.size(), out_names, 1);
  return floats(out[0]);
}

} // namespace calliope
