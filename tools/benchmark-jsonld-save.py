#!/usr/bin/env python3
"""Run the manual JSON-LD save benchmark in separate, bounded JVMs.

First run the JSON-LD tests to compile the worker and generate its test classpath.
Input data, profiles and save outputs are deliberately kept outside the repository.
"""
import argparse
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import time
import xml.etree.ElementTree as ET


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("input", type=Path)
    parser.add_argument("output_dir", type=Path)
    parser.add_argument("--java-home", type=Path, required=True)
    parser.add_argument("--mode", choices=["default", "stages", "stages-all-entities", "turtle", "stock", "expanded"], default="default")
    parser.add_argument("--runs", type=int, default=3)
    parser.add_argument("--timeout", type=int, default=180)
    parser.add_argument("--heap", default="4g")
    snapshots = parser.add_mutually_exclusive_group()
    snapshots.add_argument("--classes", type=Path, help="Optional snapshot of current compiled classes")
    snapshots.add_argument("--baseline-classes", type=Path,
                           help="Older compiled classes for whole-save comparisons (not stage profiling)")
    parser.add_argument("--settings", type=Path, help="Optional properties file: preset plus individual preference overrides")
    args = parser.parse_args()
    if args.baseline_classes and args.mode.startswith("stages"):
        parser.error("Stage profiling describes the current pipeline; use --mode default for older baseline classes")
    root = Path(__file__).resolve().parents[1]
    report = root / "protege-editor-owl/target/surefire-reports/TEST-org.protege.editor.owl.model.io.jsonld.JsonLdPostProcessorTest.xml"
    properties = ET.parse(report).findall(".//property")
    cp = next(p.get("value") for p in properties if p.get("name") == "java.class.path")
    class_directory = args.classes or args.baseline_classes
    if class_directory:
        cp = str(class_directory.resolve()) + os.pathsep + cp
    args.output_dir.mkdir(parents=True, exist_ok=True)
    results = []
    for index in range(1, args.runs + 1):
        run = args.output_dir.resolve() / (args.mode + "-" + str(index))
        temporary = tempfile.TemporaryDirectory(prefix=run.name + "-tmp-", dir=args.output_dir.resolve())
        output_suffix = ".ttl" if args.mode == "turtle" else ".jsonld"
        command = [str(args.java_home / "bin/java"), "-Xmx" + args.heap, "-XX:ActiveProcessorCount=2",
                   "-Djava.io.tmpdir=" + temporary.name,
                   "-XX:StartFlightRecording=filename=" + str(run.with_suffix(".jfr")) + ",settings=profile,dumponexit=true",
                   "-Xlog:gc:file=" + str(run.with_suffix(".gc.log")), "-cp", cp,
                   "org.protege.editor.owl.model.io.jsonld.JsonLdSaveBenchmark", args.mode,
                   str(args.input.resolve()), str(run.with_suffix(output_suffix))]
        if args.settings:
            command.append(str(args.settings.resolve()))
        start = time.monotonic()
        log_path = run.with_suffix(".log")
        with temporary, log_path.open("w") as log:
            process = subprocess.Popen(command, stdout=log, stderr=subprocess.STDOUT)
            try:
                status = process.wait(timeout=args.timeout)
            except subprocess.TimeoutExpired:
                process.terminate()
                try:
                    process.wait(timeout=10)
                except subprocess.TimeoutExpired:
                    process.kill()
                    process.wait()
                status = "timeout"
        output = log_path.read_text()
        stages = dict((name, float(seconds)) for name, seconds in re.findall(r"STAGE (\S+) ([\d.]+)", output))
        peak = re.search(r"SAMPLED_SAVE_PEAK_HEAP (\d+)", output)
        result = dict(status=status, wall_seconds=time.monotonic() - start, stages=stages,
                      sampled_save_peak_heap_bytes=int(peak[1]) if peak else None, command=command)
        results.append(result)
        run.with_suffix(".result.json").write_text(json.dumps(result, indent=2) + "\n")
        print(json.dumps({key: value for key, value in result.items() if key != "command"}), flush=True)
    return 0 if all(result["status"] == 0 for result in results) else 1


if __name__ == "__main__":
    sys.exit(main())
