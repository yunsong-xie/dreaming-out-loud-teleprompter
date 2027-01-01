#!/usr/bin/env bash
# Downloads the speech library and model that a build needs and that are too big for git (about 210 MB), and checks them.
# Files that are already there and right are kept, so it is safe to run again.
set -euo pipefail
cd "$(dirname "$0")"
hf=https://huggingface.co
model=$hf/lorneluo/sherpa-onnx-x-asr-480ms-streaming-zipformer-transducer-zh-en-punct-int8-2026-06-05/resolve/4b86b17a5b96dcf6026a73e2239271faa9d6f5df

get() { # file, address, sha256
  if [ -f "$1" ] && echo "$3  $1" | sha256sum --check --status; then echo "$1: already there"; return; fi
  mkdir -p "$(dirname "$1")"
  curl -fL --retry 3 --no-progress-meter -o "$1.part" "$2"
  echo "$3  $1.part" | sha256sum --check --status || { rm -f "$1.part"; echo "$1: the download isn't the expected file" >&2; exit 1; }
  mv "$1.part" "$1"; echo "$1: done"
}

get app/libs/sherpa-onnx-1.12.21.aar $hf/csukuangfj/sherpa-onnx-libs/resolve/main/android/aar/sherpa-onnx-1.12.21.aar 4ce353cda9ab9e4c2e398dfd45aeb43cca1b5f97279051d354ebcdbd043e74ef
get app/src/release/assets/model/encoder.int8.onnx $model/encoder.int8.onnx 908596dcc137a73b95be908ca55e88caa1b3dbbe8027c171615f4b0609c5eb1e
get app/src/release/assets/model/decoder.onnx $model/decoder.onnx a1cbc9eac2d5e3fb6617a218c67ad6daaa7f4e0fd225f08b2c22ab0413c8c257
get app/src/release/assets/model/joiner.int8.onnx $model/joiner.int8.onnx aedb7fa697b2ab43f20499826fff7c997eea7d67db77be97769aeeeb726e63b3
get app/src/release/assets/model/tokens.txt $model/tokens.txt b818a60878b9aae978cbb8ad594acbd403d76d1af2e31ef4197c84e2dbdba27c
