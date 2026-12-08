// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
#include "onnx_split.h"

#include <fcntl.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>

#include <cstdint>
#include <cstdio>
#include <cstring>
#include <deque>
#include <string>
#include <string_view>
#include <unordered_map>
#include <unordered_set>
#include <vector>

namespace calliope {
namespace {

// ---- protobuf wire format -------------------------------------------------

constexpr int kVarint = 0;
constexpr int kI64 = 1;
constexpr int kLen = 2;
constexpr int kI32 = 5;

struct Field {
  uint32_t number = 0;
  int wire = 0;
  const uint8_t *begin = nullptr; // whole field, tag included
  size_t size = 0;
  const uint8_t *payload = nullptr; // kLen payload
  size_t payload_size = 0;
  uint64_t value = 0; // kVarint value
  std::string_view str() const {
    return {reinterpret_cast<const char *>(payload), payload_size};
  }
};

bool read_varint(const uint8_t *&p, const uint8_t *end, uint64_t &out) {
  out = 0;
  for (int shift = 0; shift < 64 && p < end; shift += 7) {
    const uint8_t b = *p++;
    out |= static_cast<uint64_t>(b & 0x7f) << shift;
    if ((b & 0x80) == 0) {
      return true;
    }
  }
  return false;
}

bool parse_fields(const uint8_t *data, size_t size, std::vector<Field> &out) {
  const uint8_t *p = data;
  const uint8_t *end = data + size;
  while (p < end) {
    Field f;
    f.begin = p;
    uint64_t tag = 0;
    if (!read_varint(p, end, tag)) {
      return false;
    }
    f.number = static_cast<uint32_t>(tag >> 3);
    f.wire = static_cast<int>(tag & 7);
    switch (f.wire) {
    case kVarint:
      if (!read_varint(p, end, f.value)) {
        return false;
      }
      break;
    case kI64:
      if (end - p < 8) {
        return false;
      }
      p += 8;
      break;
    case kI32:
      if (end - p < 4) {
        return false;
      }
      p += 4;
      break;
    case kLen: {
      uint64_t len = 0;
      if (!read_varint(p, end, len) || len > static_cast<uint64_t>(end - p)) {
        return false;
      }
      f.payload = p;
      f.payload_size = static_cast<size_t>(len);
      p += len;
      break;
    }
    default:
      return false; // groups are not used by ONNX
    }
    f.size = static_cast<size_t>(p - f.begin);
    out.push_back(f);
  }
  return true;
}

void put_varint(std::string &s, uint64_t v) {
  while (v >= 0x80) {
    s.push_back(static_cast<char>((v & 0x7f) | 0x80));
    v >>= 7;
  }
  s.push_back(static_cast<char>(v));
}

void put_tag(std::string &s, uint32_t number, int wire) {
  put_varint(s, (static_cast<uint64_t>(number) << 3) | static_cast<uint64_t>(wire));
}

void put_len_field(std::string &s, uint32_t number, std::string_view payload) {
  put_tag(s, number, kLen);
  put_varint(s, payload.size());
  s.append(payload.data(), payload.size());
}

void put_varint_field(std::string &s, uint32_t number, uint64_t v) {
  put_tag(s, number, kVarint);
  put_varint(s, v);
}

// ---- ONNX field numbers ---------------------------------------------------
// ModelProto
constexpr uint32_t kModelGraph = 7;
// GraphProto
constexpr uint32_t kGraphNode = 1;
constexpr uint32_t kGraphName = 2;
constexpr uint32_t kGraphInitializer = 5;
constexpr uint32_t kGraphInput = 11;
constexpr uint32_t kGraphOutput = 12;
// NodeProto
constexpr uint32_t kNodeInput = 1;
constexpr uint32_t kNodeOutput = 2;
constexpr uint32_t kNodeName = 3;
constexpr uint32_t kNodeOpType = 4;
// TensorProto
constexpr uint32_t kTensorDims = 1;
constexpr uint32_t kTensorDataType = 2;
constexpr uint32_t kTensorName = 8;
// ValueInfoProto
constexpr uint32_t kValueInfoName = 1;
constexpr uint32_t kValueInfoType = 2;

struct Node {
  Field field; // the GraphProto.node field
  std::vector<Field> parts;
  std::vector<std::string_view> inputs;
  std::vector<std::string_view> outputs;
  std::string_view name;
  std::string_view op_type;
};

// A piece of output: either a slice of the mapped input file or owned bytes.
struct Pieces {
  std::deque<std::string> owned;
  std::vector<std::string_view> list;
  size_t total = 0;
  void add_raw(const uint8_t *p, size_t n) {
    list.emplace_back(reinterpret_cast<const char *>(p), n);
    total += n;
  }
  void add_owned(std::string s) {
    owned.push_back(std::move(s));
    list.emplace_back(owned.back());
    total += owned.back().size();
  }
};

struct MappedFile {
  int fd = -1;
  void *data = MAP_FAILED;
  size_t size = 0;
  ~MappedFile() {
    if (data != MAP_FAILED) {
      munmap(data, size);
    }
    if (fd >= 0) {
      close(fd);
    }
  }
};

struct Graph {
  std::vector<Field> fields;
  std::vector<Node> nodes;
  std::unordered_map<std::string_view, size_t> producer;         // tensor -> node
  std::unordered_map<std::string_view, const Field *> initializer; // name -> field
  std::unordered_map<std::string_view, const Field *> input;       // name -> field
  std::vector<std::pair<std::string_view, const Field *>> outputs; // in order
};

std::string_view value_info_name(const Field &f) {
  std::vector<Field> parts;
  if (!parse_fields(f.payload, f.payload_size, parts)) {
    return {};
  }
  for (auto &p : parts) {
    if (p.number == kValueInfoName && p.wire == kLen) {
      return p.str();
    }
  }
  return {};
}

std::string load_graph(const Field &graph_field, Graph &g) {
  if (!parse_fields(graph_field.payload, graph_field.payload_size, g.fields)) {
    return "graph: invalid protobuf";
  }
  for (const auto &f : g.fields) {
    if (f.wire != kLen) {
      continue;
    }
    if (f.number == kGraphNode) {
      Node n;
      n.field = f;
      if (!parse_fields(f.payload, f.payload_size, n.parts)) {
        return "node: invalid protobuf";
      }
      for (auto &p : n.parts) {
        if (p.wire != kLen) {
          continue;
        }
        if (p.number == kNodeInput) {
          n.inputs.push_back(p.str());
        } else if (p.number == kNodeOutput) {
          n.outputs.push_back(p.str());
        } else if (p.number == kNodeName) {
          n.name = p.str();
        } else if (p.number == kNodeOpType) {
          n.op_type = p.str();
        }
      }
      g.nodes.push_back(std::move(n));
    }
  }
  for (size_t i = 0; i < g.nodes.size(); i++) {
    for (auto out : g.nodes[i].outputs) {
      if (!out.empty()) {
        g.producer[out] = i;
      }
    }
  }
  for (const auto &f : g.fields) {
    if (f.wire != kLen) {
      continue;
    }
    if (f.number == kGraphInitializer) {
      std::vector<Field> parts;
      if (!parse_fields(f.payload, f.payload_size, parts)) {
        return "initializer: invalid protobuf";
      }
      for (auto &p : parts) {
        if (p.number == kTensorName && p.wire == kLen) {
          g.initializer[p.str()] = &f;
        }
      }
    } else if (f.number == kGraphInput) {
      g.input[value_info_name(f)] = &f;
    } else if (f.number == kGraphOutput) {
      g.outputs.emplace_back(value_info_name(f), &f);
    }
  }
  return {};
}

// Element type and in-channels of the conv_pre weight
std::string weight_info(const Field &tensor, int &elem_type, int64_t &channels) {
  std::vector<Field> parts;
  if (!parse_fields(tensor.payload, tensor.payload_size, parts)) {
    return "weight: invalid protobuf";
  }
  std::vector<int64_t> dims;
  elem_type = 0;
  for (auto &p : parts) {
    if (p.number == kTensorDataType && p.wire == kVarint) {
      elem_type = static_cast<int>(p.value);
    } else if (p.number == kTensorDims && p.wire == kVarint) {
      dims.push_back(static_cast<int64_t>(p.value));
    } else if (p.number == kTensorDims && p.wire == kLen) { // packed
      const uint8_t *q = p.payload;
      const uint8_t *e = p.payload + p.payload_size;
      while (q < e) {
        uint64_t v = 0;
        if (!read_varint(q, e, v)) {
          return "weight dims: invalid varint";
        }
        dims.push_back(static_cast<int64_t>(v));
      }
    }
  }
  if (elem_type == 0 || dims.size() < 2) {
    return "conv_pre weight has no type or shape";
  }
  channels = dims[1];
  return {};
}

// ValueInfoProto for the latent: tensor(elem_type)[1, channels, frames]
std::string latent_value_info(int elem_type, int64_t channels) {
  std::string dim1, dim2, dim3, shape, tensor, type, vi;
  put_varint_field(dim1, 1, 1);
  put_varint_field(dim2, 1, static_cast<uint64_t>(channels));
  put_len_field(dim3, 2, "z_frames");
  put_len_field(shape, 1, dim1);
  put_len_field(shape, 1, dim2);
  put_len_field(shape, 1, dim3);
  put_varint_field(tensor, 1, static_cast<uint64_t>(elem_type));
  put_len_field(tensor, 2, shape);
  put_len_field(type, 1, tensor); // TypeProto.tensor_type
  put_len_field(vi, kValueInfoName, "z");
  put_len_field(vi, kValueInfoType, type);
  return vi;
}

// ValueInfoProto with only a name (ONNX Runtime infers the type)
std::string named_value_info(std::string_view name) {
  std::string vi;
  put_len_field(vi, kValueInfoName, name);
  return vi;
}

// The phoneme durations (frames per phoneme id): the output of the single Ceil
// node of the duration predictor ("/Ceil_output_0", "w_ceil" in PyTorch 1.11
// exports). Empty when the model has none or more than one.
std::string_view duration_tensor(const Graph &g) {
  std::string_view found;
  int count = 0;
  for (const auto &n : g.nodes) {
    if (n.op_type == "Ceil" && !n.outputs.empty()) {
      found = n.outputs[0];
      count++;
    }
  }
  return count == 1 ? found : std::string_view{};
}

// Node with every occurrence of `from` replaced by "z" in inputs/outputs
std::string renamed_node(const Node &n, std::string_view from) {
  std::string body;
  for (auto &p : n.parts) {
    if ((p.number == kNodeInput || p.number == kNodeOutput) && p.wire == kLen &&
        p.str() == from) {
      put_len_field(body, p.number, "z");
    } else {
      body.append(reinterpret_cast<const char *>(p.begin), p.size);
    }
  }
  std::string field;
  put_len_field(field, kGraphNode, body);
  return field;
}

// Builds one part: nodes needed for `outputs`, stopping at `stops`.
std::string build_part(const Graph &g, const std::vector<std::string_view> &want,
                       const std::unordered_set<std::string_view> &stops,
                       std::string_view latent, const std::string &latent_vi,
                       bool latent_is_input, const std::string &name,
                       Pieces &out) {
  std::vector<char> keep(g.nodes.size(), 0);
  std::unordered_set<std::string_view> used_inits;
  std::unordered_set<std::string_view> used_inputs;
  std::unordered_set<std::string_view> seen;
  std::vector<std::string_view> stack(want.begin(), want.end());
  while (!stack.empty()) {
    auto t = stack.back();
    stack.pop_back();
    if (t.empty() || !seen.insert(t).second) {
      continue;
    }
    if (stops.count(t) != 0U) {
      used_inputs.insert(t);
      continue;
    }
    if (g.initializer.count(t) != 0U) {
      used_inits.insert(t);
      continue;
    }
    auto it = g.producer.find(t);
    if (it == g.producer.end()) {
      return "tensor '" + std::string(t) + "' is not reachable from the part inputs";
    }
    if (keep[it->second] == 0) {
      keep[it->second] = 1;
      for (auto in : g.nodes[it->second].inputs) {
        stack.push_back(in);
      }
    }
  }

  std::string name_field;
  put_len_field(name_field, kGraphName, name);
  out.add_owned(std::move(name_field));

  for (size_t i = 0; i < g.nodes.size(); i++) {
    if (keep[i] == 0) {
      continue;
    }
    const auto &n = g.nodes[i];
    bool touches = false;
    for (auto s : n.inputs) {
      touches = touches || s == latent;
    }
    for (auto s : n.outputs) {
      touches = touches || s == latent;
    }
    if (touches) {
      out.add_owned(renamed_node(n, latent));
    } else {
      out.add_raw(n.field.begin, n.field.size);
    }
  }
  for (const auto &f : g.fields) { // initializers in original order
    if (f.number != kGraphInitializer || f.wire != kLen) {
      continue;
    }
    for (const auto &kv : g.initializer) {
      if (kv.second == &f && used_inits.count(kv.first) != 0U) {
        out.add_raw(f.begin, f.size);
        break;
      }
    }
  }
  // inputs: original order, then the latent
  for (const auto &f : g.fields) {
    if (f.number == kGraphInput && f.wire == kLen &&
        used_inputs.count(value_info_name(f)) != 0U) {
      out.add_raw(f.begin, f.size);
    }
  }
  if (latent_is_input) {
    std::string field;
    put_len_field(field, kGraphInput, latent_vi);
    out.add_owned(std::move(field));
  }
  // outputs: the latent first (encoder), then the wanted original outputs
  for (auto w : want) {
    if (w == latent) {
      std::string field;
      put_len_field(field, kGraphOutput, latent_vi);
      out.add_owned(std::move(field));
      continue;
    }
    bool is_output = false;
    for (const auto &o : g.outputs) {
      if (o.first == w) {
        out.add_raw(o.second->begin, o.second->size);
        is_output = true;
      }
    }
    if (!is_output) { // an inner tensor made an output (phoneme durations)
      std::string field;
      put_len_field(field, kGraphOutput, named_value_info(w));
      out.add_owned(std::move(field));
    }
  }
  return {};
}

// Maps and parses an ONNX model file
std::string open_model(const std::string &path, MappedFile &mf,
                       std::vector<Field> &model_fields, const Field *&graph_field) {
  mf.fd = open(path.c_str(), O_RDONLY | O_CLOEXEC);
  if (mf.fd < 0) {
    return "cannot open " + path;
  }
  struct stat st {};
  if (fstat(mf.fd, &st) != 0 || st.st_size <= 0) {
    return "cannot stat " + path;
  }
  mf.size = static_cast<size_t>(st.st_size);
  mf.data = mmap(nullptr, mf.size, PROT_READ, MAP_PRIVATE, mf.fd, 0);
  if (mf.data == MAP_FAILED) {
    return "cannot map " + path;
  }
  if (!parse_fields(static_cast<const uint8_t *>(mf.data), mf.size, model_fields)) {
    return "not an ONNX model (invalid protobuf)";
  }
  graph_field = nullptr;
  for (const auto &f : model_fields) {
    if (f.number == kModelGraph && f.wire == kLen) {
      graph_field = &f;
    }
  }
  return graph_field == nullptr ? "ONNX model has no graph" : "";
}

std::string write_model(const std::string &path, const std::vector<Field> &model_fields,
                        const Pieces &graph) {
  const std::string tmp = path + ".tmp";
  FILE *fp = std::fopen(tmp.c_str(), "wb");
  if (fp == nullptr) {
    return "cannot write " + tmp;
  }
  std::vector<char> buf(1 << 20);
  std::setvbuf(fp, buf.data(), _IOFBF, buf.size());
  bool ok = true;
  for (const auto &f : model_fields) {
    if (f.number == kModelGraph && f.wire == kLen) {
      std::string head;
      put_tag(head, kModelGraph, kLen);
      put_varint(head, graph.total);
      ok = ok && std::fwrite(head.data(), 1, head.size(), fp) == head.size();
      for (auto piece : graph.list) {
        ok = ok && std::fwrite(piece.data(), 1, piece.size(), fp) == piece.size();
      }
    } else {
      ok = ok && std::fwrite(f.begin, 1, f.size, fp) == f.size;
    }
  }
  ok = (std::fflush(fp) == 0) && ok;
  ok = (fsync(fileno(fp)) == 0) && ok;
  ok = (std::fclose(fp) == 0) && ok;
  if (!ok || std::rename(tmp.c_str(), path.c_str()) != 0) {
    std::remove(tmp.c_str());
    return "write failed: " + path;
  }
  return {};
}

} // namespace

std::string split_voice_model(const std::string &model_path,
                              const std::string &encoder_path,
                              const std::string &decoder_path) {
  MappedFile mf;
  std::vector<Field> model_fields;
  const Field *graph_field = nullptr;
  auto err = open_model(model_path, mf, model_fields, graph_field);
  if (!err.empty()) {
    return err;
  }
  Graph g;
  err = load_graph(*graph_field, g);
  if (!err.empty()) {
    return err;
  }

  // Latent = first input of the decoder's conv_pre Conv. Newer exports name the
  // node "/dec/conv_pre/Conv"; older ones (PyTorch 1.11) only number nodes
  // ("Conv_1234"), so the weight initializer "dec.conv_pre.weight" also counts.
  const Node *conv_pre = nullptr;
  for (const auto &n : g.nodes) {
    if (n.op_type != "Conv" || n.inputs.size() < 2) {
      continue;
    }
    const bool dec_name = n.name.substr(0, 5) == "/dec/" &&
                          n.name.find("conv_pre") != std::string_view::npos;
    const bool dec_weight = n.inputs[1] == "dec.conv_pre.weight";
    if (dec_name || dec_weight) {
      conv_pre = &n;
      break;
    }
  }
  if (conv_pre == nullptr) {
    return "decoder input (dec.conv_pre) not found";
  }
  const std::string_view latent = conv_pre->inputs[0];
  auto wit = g.initializer.find(conv_pre->inputs[1]);
  if (wit == g.initializer.end()) {
    return "conv_pre weight is not an initializer";
  }
  int elem_type = 0;
  int64_t channels = 0;
  err = weight_info(*wit->second, elem_type, channels);
  if (!err.empty()) {
    return err;
  }
  const std::string latent_vi = latent_value_info(elem_type, channels);
  if (g.outputs.empty()) {
    return "ONNX model has no outputs";
  }

  // Encoder: all graph inputs -> latent + extra outputs
  std::unordered_set<std::string_view> enc_stops;
  for (const auto &kv : g.input) {
    enc_stops.insert(kv.first);
  }
  std::vector<std::string_view> enc_want{latent};
  for (size_t i = 1; i < g.outputs.size(); i++) {
    enc_want.push_back(g.outputs[i].first);
  }
  // Catalog voices have one output: add the phoneme durations, libpiper reads a
  // second encoder output as alignments (word highlight)
  if (g.outputs.size() == 1) {
    const auto dur = duration_tensor(g);
    if (!dur.empty()) {
      enc_want.push_back(dur);
    }
  }
  Pieces enc;
  err = build_part(g, enc_want, enc_stops, latent, latent_vi, false,
                   "calliope_encoder", enc);
  if (!err.empty()) {
    return "encoder: " + err;
  }

  // Decoder: latent (+ sid) -> audio
  std::unordered_set<std::string_view> dec_stops{latent};
  if (g.input.count("sid") != 0U) {
    dec_stops.insert("sid");
  }
  Pieces dec;
  err = build_part(g, {g.outputs[0].first}, dec_stops, latent, latent_vi, true,
                   "calliope_decoder", dec);
  if (!err.empty()) {
    return "decoder: " + err;
  }

  err = write_model(encoder_path, model_fields, enc);
  if (!err.empty()) {
    return err;
  }
  err = write_model(decoder_path, model_fields, dec);
  if (!err.empty()) {
    std::remove(encoder_path.c_str());
    return err;
  }
  return {};
}

std::string add_alignment_output(const std::string &encoder_path) {
  MappedFile mf;
  std::vector<Field> model_fields;
  const Field *graph_field = nullptr;
  auto err = open_model(encoder_path, mf, model_fields, graph_field);
  if (!err.empty()) {
    return err;
  }
  Graph g;
  err = load_graph(*graph_field, g);
  if (!err.empty()) {
    return err;
  }
  if (g.outputs.size() >= 2) {
    return {}; // already has alignments
  }
  const auto dur = duration_tensor(g);
  if (dur.empty()) {
    return "no single duration (Ceil) tensor";
  }
  Pieces graph;
  for (const auto &f : g.fields) {
    graph.add_raw(f.begin, f.size);
  }
  std::string field;
  put_len_field(field, kGraphOutput, named_value_info(dur));
  graph.add_owned(std::move(field));
  return write_model(encoder_path, model_fields, graph);
}

} // namespace calliope
