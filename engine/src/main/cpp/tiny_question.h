// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// The end of a yes/no question of the European Portuguese TinyVoca voices, ported from tiny-voca-pt-pt by
// Jose Rui (https://github.com/joseruimemory/tiny-voca-pt-pt, Apache License 2.0). The model leaves it to
// its caller: the pitch rises from the last stressed vowel on, and where the man whispers there, his voice
// is made stronger.
#pragma once

#include <cstdint>
#include <vector>

namespace calliope {

/** What the model predicts for every frame of 256 samples. */
struct TinyProsody {
  std::vector<int64_t> durations; // frames of every token
  std::vector<float> pitch, voicing, energy, ratio, f0;
};

struct TinyRise {
  std::vector<float> offset; // added to the logarithm of the pitch; empty when the sentence has no place for a rise
  int first = 0, last = 0;   // frames
};

TinyRise question_rise(const TinyProsody &p, const std::vector<int64_t> &ids, const std::vector<int64_t> &stress);

/** False when the end of the rise is a whisper in [audio]; f0 is that of the audio, with the rise. */
bool rise_heard(const std::vector<float> &audio, const TinyProsody &p, const TinyRise &rise);

/** How many dB more voice than noise every frame needs. */
std::vector<float> voice_boost(const TinyProsody &p, const TinyRise &rise);

/** Tried in this order until the end is not louder than the rest. */
constexpr float kBoostScales[] = {1.0f, 0.8f, 0.6f, 0.45f, 0.3f, 0.2f};

} // namespace calliope
