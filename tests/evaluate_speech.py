#!/usr/bin/env python3
"""Evaluate local 16 kHz PCM16 mono fixtures without uploading or storing transcriptions.

Manifest: UTF-8 TSV with a header "file\treference". Paths are relative to the manifest.
Run test.sh first. Only aggregate values and failing fixture numbers are printed.
"""
import argparse
import csv
import json
import os
from pathlib import Path
import re
import subprocess
import unicodedata

def normalized(text):
    return re.findall(r"[^\W_]+", unicodedata.normalize("NFKC", text).casefold().replace("ё", "е"))

def distance(a, b):
    row = list(range(len(b) + 1))
    for i, left in enumerate(a, 1):
        next_row = [i]
        for j, right in enumerate(b, 1):
            next_row.append(min(row[j] + 1, next_row[-1] + 1, row[j - 1] + (left != right)))
        row = next_row
    return row[-1]

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("manifest", type=Path)
    parser.add_argument("--android-jar", default=os.environ.get("ANDROID_JAR"))
    args = parser.parse_args()
    base = Path(__file__).resolve().parent.parent
    jar = args.android_jar or (str(Path(os.environ["ANDROID_HOME"]) / "platforms/android-36/android.jar")
                               if "ANDROID_HOME" in os.environ else None)
    if not jar:
        parser.error("Provide --android-jar or ANDROID_HOME")
    cp = os.pathsep.join(map(str, (base/"build/test", base/"build/speech.jar",base/"deps/kotlinc/lib/kotlin-stdlib.jar",
                                  base/"deps/onnx-jvm.jar",base/"deps/json.jar",Path(jar).resolve())))
    with args.manifest.open(encoding="utf-8", newline="") as stream:
        samples = list(csv.DictReader(stream, delimiter="\t"))
    if not samples:
        parser.error("The manifest must contain at least one fixture")
    edits=words=chars=char_edits=exact=0
    failed=[]
    for i,row in enumerate(samples,1):
        path=(args.manifest.parent/row["file"]).resolve()
        source=normalized(row["reference"])
        if not source or not path.is_file():
            raise ValueError(f"Invalid reference or file in row {i}")
        try:
            run=subprocess.run(["java","-cp",cp,"dev.diktovka27.SpeechTest",str(path)],cwd=base,
                               capture_output=True,text=True,timeout=120)
            lines=[line.split(" • ",2)[2] for line in run.stdout.splitlines()
                   if line.startswith("OK • endpoint ") and line.count(" • ")>=2]
            if run.returncode or len(lines)!=1:
                failed.append(i)
                predicted=[]
            else:
                predicted=normalized(lines[0])
        except subprocess.TimeoutExpired:
            failed.append(i)
            predicted=[]
        edits+=distance(source,predicted)
        words+=len(source)
        src="".join(source); dst="".join(predicted)
        char_edits+=distance(src,dst); chars+=len(src)
        exact+=source==predicted
    print(json.dumps({"fixtures":len(samples),"exact_word_sequences":exact,"failed_rows":failed,
                      "word_error_rate":round(edits/words,4),"character_error_rate":round(char_edits/chars,4)},
                     ensure_ascii=False))
    return 1 if failed else 0

if __name__=="__main__":
    if distance(["a","b"],["a","c"])!=1 or distance([],["x"])!=1:
        raise AssertionError("Distance calculation failed")
    raise SystemExit(main())
