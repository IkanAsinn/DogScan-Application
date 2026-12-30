#!/bin/sh
# Downloads the models (not stored in git) and checks them. usage: get_models.sh MODELS_DIR
set -e
mkdir -p "$1"; cd "$1"; H=https://huggingface.co
get() { curl -fsSL -o "$1" "$2"; echo "$3  $1" | sha256sum -c -; }
get docaligner-lcnet100.onnx $H/kittypdf/DocAligner-ONNX/resolve/main/docaligner-lcnet100.onnx f4117b786e3a18470f3865c93f3c2bd69d9b998edd60f385574a5c665e79594e
get doc_ori.onnx $H/PaddlePaddle/PP-LCNet_x1_0_doc_ori_onnx/resolve/main/inference.onnx af9a0a4f317ff0709ce752067807f819cb15d883f8ecad89f28df1c6ee2d9c92
get UVDoc.onnx $H/EasyImageSharp/EasyImageSharp-models/resolve/main/UVDoc.onnx 7e54e917ad9ca8f6cffe606c7c311aad3b6eee457d4d9776f99f175d0ca86835
