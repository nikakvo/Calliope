// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
#include "tiny_voice.h"

#include "ort_util.h"

namespace calliope {
namespace {

constexpr int kHop = 256; // samples per frame
constexpr size_t kMaxTokens = 512;

} // namespace

TinyVoice::TinyVoice(const std::string &model, const Ort::SessionOptions &options)
    : session_(ort_env(), model.c_str(), options) {
  check_names(session_, "the model", {"tokens", "stress", "voice", "speed", "pitch_shift", "pitch_range"},
              {"audio", "durations"});
}

void TinyVoice::cancel() {
  cancelled_ = true;
  run_.SetTerminate();
}

void TinyVoice::reset() {
  cancelled_ = false;
  run_.UnsetTerminate();
}

std::vector<int32_t> TinyVoice::speak(std::vector<int64_t> ids, std::vector<int64_t> stress, int speaker, float speed,
                                      float gain_db) {
  if (ids.empty() || ids.size() > kMaxTokens || stress.size() != ids.size()) {
    throw std::runtime_error("bad sentence length");
  }
  const auto n = static_cast<int64_t>(ids.size());
  std::vector<int64_t> voice{speaker};
  std::vector<float> spd{speed}, shift{0.0f}, range{1.0f};
  std::vector<Ort::Value> in;
  in.push_back(tensor(ids, {1, n}));
  in.push_back(tensor(stress, {1, n}));
  in.push_back(tensor(voice, {1}));
  in.push_back(tensor(spd, {1}));
  in.push_back(tensor(shift, {1}));
  in.push_back(tensor(range, {1}));
  const char *in_names[] = {"tokens", "stress", "voice", "speed", "pitch_shift", "pitch_range"};
  const char *out_names[] = {"audio", "durations"};
  auto out = session_.Run(run_, in_names, in.data(), in.size(), out_names, 2);

  expect(count(out[1]) == ids.size(), "durations");
  std::vector<int32_t> samples(ids.size());
  // The durations are whole numbers, but not of the same type in every model
  if (out[1].GetTensorTypeAndShapeInfo().GetElementType() == ONNX_TENSOR_ELEMENT_DATA_TYPE_INT64) {
    const auto *d = out[1].GetTensorData<int64_t>();
    std::transform(d, d + ids.size(), samples.begin(), [](int64_t v) { return static_cast<int32_t>(v) * kHop; });
  } else {
    expect(out[1].GetTensorTypeAndShapeInfo().GetElementType() == ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT, "durations");
    const auto *d = out[1].GetTensorData<float>();
    std::transform(d, d + ids.size(), samples.begin(), [](float v) { return static_cast<int32_t>(std::lrint(v)) * kHop; });
  }
  audio_ = floats(out[0]);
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
