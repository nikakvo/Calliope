// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// TinyVoca voices on ONNX Runtime: one model from sounds to audio, the same
// inputs and outputs for every language, some with the noise as one more input (https://github.com/n4ze3m/tiny-voca).
// Canora voices (https://huggingface.co/empiriolabsai) have a model of their own with a style file for each speaker.
// The European Portuguese one also takes and gives what a question needs, see tiny_question.h.
#pragma once

#include <atomic>
#include <cstdint>
#include <string>
#include <vector>

#include "onnxruntime_cxx_api.h"

namespace calliope {

class TinyVoice {
public:
  /** [styles]: the style files of a Canora voice, by speaker number; none for the others. */
  TinyVoice(const std::string &model, const std::vector<std::string> &styles, const Ort::SessionOptions &options);

  /**
   * Speaks a sentence; returns the samples of every token, take() gives the audio. A stress on the question
   * mark asks a model with a question rise for one.
   */
  std::vector<int32_t> speak(std::vector<int64_t> ids, std::vector<int64_t> stress, int speaker, float speed,
                             float gain_db);
  std::vector<float> take() { return std::move(audio_); }

  /** Any thread: ends the running synthesis with an exception; stays so until reset(). */
  void cancel();
  void reset();
  bool cancelled() const { return cancelled_; }

private:
  std::vector<Ort::Value> run_canora(std::vector<int64_t> &ids, int speaker, float speed);

  Ort::Session session_;
  Ort::RunOptions run_;
  std::atomic<bool> cancelled_{false};
  std::vector<float> audio_;
  std::vector<float> noise_; // for the models that ask for it, the others make their own
  bool rises_ = false;       // has the inputs for a question
  std::vector<std::vector<float>> styles_; // Canora: per speaker a row of 256 for every sentence length
};

/** A small text model (word stress of Russian): one sequence of numbers in, "logits" out. */
class TinyTextModel {
public:
  TinyTextModel(const std::vector<char> &model, const Ort::SessionOptions &options);
  std::vector<float> run(std::vector<int64_t> ids);

private:
  Ort::Session session_;
  bool types_ = false; // also asks for token_type_ids
};

} // namespace calliope
