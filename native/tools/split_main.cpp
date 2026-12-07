// Host tool: split a voice model like the app does (for verification).
#include "../../engine/src/main/cpp/onnx_split.h"
#include <cstdio>
#include <string>
int main(int argc, char **argv) {
  if (argc != 4) { std::fprintf(stderr, "usage: %s model.onnx enc.onnx dec.onnx\n", argv[0]); return 2; }
  auto err = calliope::split_voice_model(argv[1], argv[2], argv[3]);
  if (!err.empty()) { std::fprintf(stderr, "error: %s\n", err.c_str()); return 1; }
  std::puts("ok");
  return 0;
}
