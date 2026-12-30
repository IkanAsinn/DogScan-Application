"""Cut UVDoc.onnx so that it returns its coarse grid instead of a low resolution picture.

usage: export_uvdoc_grid.py UVDoc.onnx uvdoc_grid.onnx
"""
import sys

import onnx
import onnx.utils

onnx.utils.extract_model(sys.argv[1], sys.argv[2], ["image"], ["p2o.pd_op.add.41.0"])
