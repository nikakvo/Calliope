// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include <string>

namespace calliope {

// Splits a Piper (VITS) voice model into <stem>.encoder.onnx and
// <stem>.decoder.onnx, the layout libpiper uses for streaming. It is a native
// port of piper1-gpl's split_voice_for_streaming.py (onnx.utils.Extractor):
//   encoder: graph inputs -> latent "z" (+ the model's extra outputs)
//   decoder: "z" (+ "sid" for multi-speaker voices) -> audio
// The latent is the first input of the decoder's conv_pre Conv node and is
// renamed to "z" in both parts. Works on the protobuf wire format directly, so
// it needs no protobuf library.
//
// Returns an empty string on success, otherwise an error message.
std::string split_voice_model(const std::string &model_path,
                              const std::string &encoder_path,
                              const std::string &decoder_path);

// Adds the phoneme durations (the single Ceil tensor) as a second output of an
// encoder split by an older version, so libpiper reports alignments. Does
// nothing when the encoder already has two outputs. Empty string on success.
std::string add_alignment_output(const std::string &encoder_path);

} // namespace calliope
