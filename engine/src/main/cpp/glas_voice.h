// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Glas BG voices (bgmtts2, bgmtts3, bgmtts3-fast) on ONNX Runtime, ported from
// the Python packages (https://huggingface.co/monydochev, MIT License).
#pragma once

#include <atomic>
#include <cstdint>
#include <memory>
#include <string>
#include <utility>
#include <vector>

#include "onnxruntime_cxx_api.h"

namespace calliope {

constexpr int kGlasRate = 24000;

enum class GlasKind { V2 = 2, V3 = 3, Fast = 4 };

/** Per speaker, in the order the app shows them. */
struct GlasSpeaker {
  int64_t text_id = 0;
  int64_t sound_id = 0;
  float mean_hz = 0;  // V3 only
  float gain_db = 0;
};

struct GlasSentence {
  std::vector<int64_t> ids;
  std::vector<int32_t> word, syllable;  // unit of every token, -1 = none (V3)
  std::vector<bool> word_space;         // a space between two words (V2)
};

class GlasVoice {
public:
  GlasVoice(GlasKind kind, const std::string &dir, const Ort::SessionOptions &options,
            std::vector<GlasSpeaker> speakers);

  /** Prepares a sentence; returns the output samples of every token. */
  const std::vector<int32_t> &start(const GlasSentence &s, int speaker, double speed, bool streaming);

  /** Next audio; false at the end of the sentence. */
  bool next(std::vector<float> &out);

  /** Any thread: ends the running synthesis with an exception; stays so until reset(). */
  void cancel();
  void reset();
  bool cancelled() const { return cancelled_; }
  void clear();

private:
  std::vector<Ort::Value> run(Ort::Session &s, const std::vector<const char *> &in,
                              std::vector<Ort::Value> &values, const std::vector<const char *> &out);
  void start_v2(const GlasSentence &s, double speed, bool streaming);
  void start_v3(const GlasSentence &s, double speed, bool streaming);
  void start_fast(const GlasSentence &s, double speed);
  void cut_v3();
  std::vector<float> window_v2();
  std::vector<float> window_v3();
  std::vector<float> join(std::vector<float> &y, int g0, bool first, bool last, int a, int b);

  GlasKind kind_;
  std::vector<GlasSpeaker> speakers_;
  std::unique_ptr<Ort::Session> text_, prosody_, sound_;
  Ort::RunOptions run_;
  std::atomic<bool> cancelled_{false};

  // the sentence being spoken
  GlasSpeaker who_;
  std::vector<int32_t> token_samples_;
  std::vector<float> whole_;  // V3 (not streamed) and Fast: the sentence in one run
  bool whole_ready_ = false;
  int frames_ = 0;
  int channels_ = 0;
  std::vector<int64_t> ids_;
  std::vector<float> asr_, aln_, f0_, energy_;
  std::vector<double> phase_;
  int begin_ = 0, end_ = 0;
  std::vector<std::pair<int, int>> windows_;
  size_t next_ = 0;
  std::vector<float> tail_;
};

/** The word stress model, shared by all Glas BG voices. */
class GlasStress {
public:
  GlasStress(const std::string &path, const Ort::SessionOptions &options);
  /** Stressed vowels of every word: bit v = vowel v (compounds can have two). */
  std::vector<int32_t> predict(std::vector<int64_t> ids, std::vector<int64_t> token_word, int words,
                               int letters, std::vector<int64_t> chars, int vowels,
                               std::vector<int64_t> vowel_pos, const std::vector<uint8_t> &vowel_mask,
                               std::vector<float> capital);

private:
  Ort::Session session_;
  bool second_ = false; // bgmstress2: also gives the other stresses of a compound
};

/** Softens s / sh sounds: where the band above 4.5 kHz dominates it goes down by up to 6 dB. */
void glas_de_ess(std::vector<float> &x);

} // namespace calliope
