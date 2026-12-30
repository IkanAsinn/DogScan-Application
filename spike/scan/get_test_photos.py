"""Fetch 29 full-size photos of SmartDoc2015-OCR (CC BY 4.0). usage: get_test_photos.py PHOTOS_DIR

Reads only 10 of the 28 row groups of the 1.86 GB file, about 700 MB of traffic.
"""
import concurrent.futures as cf
import json
import os
import sys

import fsspec
import pyarrow.parquet as pq

URL = "https://huggingface.co/datasets/dronefreak/SmartDoc2015-OCR/resolve/main/full/sample-00000.parquet"


def group(k, tries=4):
    for left in range(tries)[::-1]:
        try:
            rows = pq.ParquetFile(fsspec.open(URL, block_size=2 ** 23).open()).read_row_group(k).to_pylist()
            return [rows[i] for i in (2, 9, 16) if i < len(rows)]
        except Exception:  # long transfers get cut off now and then
            if not left:
                raise


if __name__ == "__main__":
    out = sys.argv[1]
    os.makedirs(out, exist_ok=True)
    meta = []
    with cf.ThreadPoolExecutor(2) as ex:
        for rows in ex.map(group, range(0, 28, 3)):
            for r in rows:
                open(f"{out}/{r['id']}.jpg", "wb").write(r["image"]["bytes"])
                meta.append(dict(id=r["id"], document=r["document"], text=r["text"]))
    json.dump(meta, open(f"{out}/meta.json", "w"))
