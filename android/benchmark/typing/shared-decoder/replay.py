#!/usr/bin/env python3
"""Compare the Android typing gate and shared Rust decoder on fixed English taps."""

import argparse
import gzip
import hashlib
import json
import math
import os
from pathlib import Path
import platform
import re
import runpy
import shutil
import statistics
import subprocess
import tempfile

HERE = Path(__file__).resolve().parent
GATE = HERE.parent
ROOT = GATE.parents[2]
ASSETS = ROOT / "android/app/src/main/assets/typing"
KOTLIN = ROOT / "android/app/src/main/java/ly/anoma/hex/typing"
QUALITY = runpy.run_path(str(GATE / "quality-gate.py"))
WARMUP_PASSES = 2
MEASURED_PASSES = 2


def run(command, **kwargs):
    try:
        return subprocess.run(command, check=True, encoding="utf-8", **kwargs)
    except subprocess.CalledProcessError as exc:
        if exc.stderr:
            raise RuntimeError(exc.stderr.strip()) from exc
        raise


def timed_run(command, **kwargs):
    """Peak RSS is for the whole process. Darwin reports bytes; GNU time reports KiB."""
    system = platform.system()
    flags = ["-l"] if system == "Darwin" else ["-v"] if system == "Linux" else None
    if flags is None or not Path("/usr/bin/time").exists():
        return run(command, **kwargs), None
    result = run(
        ["/usr/bin/time", *flags, *command], env={**os.environ, "LC_ALL": "C"}, **kwargs
    )
    if system == "Darwin":
        rss = re.search(r"(\d+)\s+maximum resident set size", result.stderr)
        return result, int(rss[1])
    rss = re.search(r"Maximum resident set size \(kbytes\): (\d+)", result.stderr)
    return result, int(rss[1]) * 1024


def build_rust(work):
    # The standalone, dependency-free crate generates its lockfile outside the checkout.
    source = ROOT / "crates/hex-typing"
    crate = work / "hex-typing"
    shutil.copytree(source / "src", crate / "src")
    shutil.copyfile(source / "Cargo.toml", crate / "Cargo.toml")
    shutil.copyfile(ROOT / "LICENSE", crate / "LICENSE")
    target = work / "target"
    run(
        [
            "cargo",
            "build",
            "--manifest-path",
            crate / "Cargo.toml",
            "--target-dir",
            target,
            "--offline",
            "--release",
            "--bin",
            "hex-typing-cli",
        ]
    )
    return target / "release/hex-typing-cli"


def build_kotlin(work, kotlinc):
    jar = work / "typing.jar"
    sources = (
        "AdaptiveTouch AdaptiveTouchLabels AdaptiveTouchModel Capitals ContextWords "
        "EnglishFixes FastTaps HardwareFixes NeverSuggest PersonalWords ShiftedHand "
        "SmartQuotes SpatialDecoder SwipeDecoder TypingModel TypingWord"
    ).split()
    kt = [KOTLIN / (name + ".kt") for name in sources]
    kt.extend(
        path
        for name in ("ExtraWords", "Romanized")
        if (path := KOTLIN / (name + ".kt")).is_file()
    )
    run(
        [
            kotlinc,
            *kt,
            *sorted(HERE.glob("*.kt")),
            "-include-runtime",
            "-d",
            jar,
        ]
    )

    # Add timing only to a scratch copy. Keep geometry, settings and event handling in the gate.
    replay = (GATE / "Replay.java").read_text(encoding="utf-8")
    for old, new in (
        (
            'StringBuilder out=new StringBuilder(); state.reset("");',
            'long decodeNanos=0L; StringBuilder out=new StringBuilder(); state.reset("");',
        ),
        (
            "if(gate) continue;",
            "if(gate) { decodeNanos += System.nanoTime()-start; continue; }",
        ),
        (
            "System.out.println(out.toString().trim());",
            'System.out.println(decodeNanos+"\\t"+out.toString().trim());',
        ),
    ):
        if replay.count(old) != 1:
            raise ValueError(f"Replay.java changed; update the timing anchor: {old}")
        replay = replay.replace(old, new)
    java = work / "Replay.java"
    java.write_text(replay, encoding="utf-8")
    run(["javac", "-encoding", "UTF-8", "-cp", jar, "-d", work, java])
    command = [
        "java",
        "-Dfile.encoding=UTF-8",
        "-Xmx768m",
        "-cp",
        f"{work}{os.pathsep}{jar}",
        "local.hex.bench.Replay",
    ]
    return command, kt


def load_inputs():
    with gzip.open(GATE / "held-out/en.tsv.gz", "rt", encoding="utf-8") as file:
        rows = [line.rstrip("\n").split("\t") for line in file]
    if len(rows) != 2000:
        raise ValueError("Expected the 2,000 English held-out sentences")
    refs = [ref for _, _, ref, _, _ in rows]
    noisy = [(typed, points) for _, _, _, typed, points in rows]
    for typed, points in noisy:
        pairs = [tuple(map(float, point.split(","))) for point in points.split()]
        if (
            not typed.endswith(" ")
            or len(pairs) != len(typed)
            or any(
                len(pair) != 2 or not all(map(math.isfinite, pair)) for pair in pairs
            )
        ):
            raise ValueError("Unaligned English tap fixture")
    critical = QUALITY["config"]("critical-cases.json")["en"]
    missed = [
        line.split("\t")
        for line in (HERE / "missed-spaces.tsv").read_text().splitlines()
    ]
    for typed, ref in missed:
        if len(ref) != len(typed) + 1 or not any(
            c == " " and ref[:i] + ref[i + 1 :] == typed for i, c in enumerate(ref)
        ):
            raise ValueError(f"Expected exactly one missing space: {typed}")
    centre_taps = [
        (text + " ", None)
        for text in refs
        + [typed for _, typed, _ in critical]
        + [typed for typed, _ in missed]
    ]
    # Each pass starts with a fresh field per row; the engine stays loaded across passes.
    batch = noisy + centre_taps
    return refs, noisy, critical, missed, batch


def perf(samples):
    ordered = sorted(samples)
    return dict(
        median_ms=statistics.median(ordered),
        p95_ms=ordered[math.ceil(len(ordered) * 0.95) - 1],
    )


def repeatable(outputs, samples_per_pass):
    warmup_count = samples_per_pass * WARMUP_PASSES
    if len(outputs) != warmup_count + samples_per_pass * MEASURED_PASSES:
        raise ValueError("Decoder returned the wrong number of rows")
    measured = outputs[warmup_count:]
    first = [text for text, _ in measured[:samples_per_pass]]
    for i, (text, ms) in enumerate(measured):
        if text != first[i % samples_per_pass] or not math.isfinite(ms) or ms < 0:
            raise ValueError(
                "Replay output changed between identical passes or has invalid timing"
            )
    if [text for text, _ in outputs[:warmup_count]] != first * WARMUP_PASSES:
        raise ValueError("Replay output changed after warmup")
    return first, [ms for _, ms in measured]


def replay(work, kotlin, rust, batch):
    # Explicit x,y for noisy taps; both engines use the built-in English centers for clean taps.
    rows = batch * (WARMUP_PASSES + MEASURED_PASSES)
    gate_input = work / "replay.tsv"
    gate_input.write_text(
        "".join(
            typed + ("\t" + points if points else "") + "\n" for typed, points in rows
        ),
        encoding="utf-8",
    )
    model = ASSETS / "en.hextm"
    kr, k_rss = timed_run(
        [*kotlin, model, gate_input, "en", "--gate"], capture_output=True
    )
    kotlin_rows = [
        (text, int(ns) / 1e6)
        for ns, text in (line.split("\t", 1) for line in kr.stdout.splitlines())
    ]

    # Only typed keys and tap coordinates go to the decoders. No intended text/attribution fields.
    data = "".join(
        json.dumps(
            dict(id=str(i), typed=typed, **({"points": points} if points else {}))
        )
        + "\n"
        for i, (typed, points) in enumerate(rows)
    )
    rr, r_rss = timed_run(
        [rust, "--model", model, "--policy", "h1"], input=data, capture_output=True
    )
    rust_rows = []
    for i, line in enumerate(rr.stdout.splitlines()):
        row = json.loads(line)
        if row["id"] != str(i):
            raise ValueError("Rust replay returned rows out of order")
        rust_rows.append((row["decoded"], row["latency_ms"]))
    results = {}
    for name, outputs, rss in [
        ("Android Kotlin", kotlin_rows, k_rss),
        ("Shared Rust H1", rust_rows, r_rss),
    ]:
        decoded, ms = repeatable(outputs, len(batch))
        results[name] = (decoded, ms, rss)
    return results


def score(refs, noisy, critical, missed, batch, results):
    refs = [ref.lower().split() for ref in refs]
    n = len(refs)
    total = sum(map(len, refs))
    raw = QUALITY["word_errors"](refs, [typed for typed, _ in noisy])
    limits = QUALITY["config"]("thresholds.json")
    report = dict(
        raw_errors=raw,
        reference_words=total,
        sentences=n,
        raw_wer_percent=100 * raw / total,
        engines={},
    )
    right = {}
    for name, (decoded, ms, rss) in results.items():
        errors = QUALITY["word_errors"](refs, decoded[:n])
        right[name] = QUALITY["right_words"](refs, decoded[:n])
        changed = total - len(QUALITY["right_words"](refs, decoded[n : 2 * n]))
        reduction = 100 * (raw - errors) / raw
        change_rate = 100 * changed / total
        critical_cases = [
            dict(
                name=label,
                expected=want,
                actual=got,
                passed=want.lower().split() == got.lower().split(),
            )
            for (label, _, want), got in zip(critical, decoded[2 * n :])
        ]
        missed_cases = [
            dict(
                typed=typed,
                expected=want,
                actual=got,
                restored=want.lower().split() == got.lower().split(),
            )
            for (typed, want), got in zip(missed, decoded[2 * n + len(critical) :])
        ]
        failed = []
        if reduction < limits["min_error_reduction_percent"]:
            failed.append("error reduction")
        if change_rate > limits["max_correct_changed_percent"]:
            failed.append("correct words changed")
        if limits["require_all_critical_cases"]:
            failed.extend(case["name"] for case in critical_cases if not case["passed"])
        noisy_ms = [t for i, t in enumerate(ms) if i % len(batch) < n]
        clean_ms = [t for i, t in enumerate(ms) if n <= i % len(batch) < 2 * n]
        report["engines"][name] = dict(
            noisy_errors=errors,
            noisy_wer_percent=100 * errors / total,
            error_reduction_percent=reduction,
            correct_changed=changed,
            correct_changed_percent=change_rate,
            critical_cases=critical_cases,
            failed=failed,
            missed_space_cases=missed_cases,
            missed_spaces_restored=sum(case["restored"] for case in missed_cases),
            noisy_latency=perf(noisy_ms),
            clean_latency=perf(clean_ms),
            peak_process_rss_bytes=rss,
        )
    kotlin, rust = right.values()
    kotlin_report, rust_report = report["engines"].values()
    report["rust_vs_kotlin"] = dict(
        noisy_errors_delta=rust_report["noisy_errors"] - kotlin_report["noisy_errors"],
        correct_changed_delta=rust_report["correct_changed"]
        - kotlin_report["correct_changed"],
        reference_words_newly_right=len(rust - kotlin),
        reference_words_newly_wrong=len(kotlin - rust),
    )
    return report


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--kotlinc", default="kotlinc", help="standalone Kotlin JVM compiler"
    )
    parser.add_argument("--output", type=Path, help="also write the report as JSON")
    args = parser.parse_args()
    refs, noisy, critical, missed, batch = load_inputs()
    with tempfile.TemporaryDirectory(prefix="hex-shared-replay-") as tmp:
        work = Path(tmp)
        rust = build_rust(work)
        kotlin, kotlin_sources = build_kotlin(work, args.kotlinc)
        report = score(
            refs, noisy, critical, missed, batch, replay(work, kotlin, rust, batch)
        )
    paths = [
        GATE / "held-out/en.tsv.gz",
        GATE / "critical-cases.json",
        GATE / "thresholds.json",
        HERE / "missed-spaces.tsv",
        *(
            ASSETS / asset
            for asset in (
                "en.hextm",
                "en.valid",
                "en.capitals",
                "en.spellings",
                "never-suggest.tsv",
            )
        ),
    ]
    rust_crate = ROOT / "crates/hex-typing"
    sources = [
        *kotlin_sources,
        *sorted(HERE.glob("*.kt")),
        Path(__file__).resolve(),
        GATE / "Replay.java",
        GATE / "quality-gate.py",
        rust_crate / "Cargo.toml",
        *sorted((rust_crate / "src").rglob("*.rs")),
    ]
    report.update(
        host=f"{platform.system()} {platform.machine()}",
        revision=run(
            ["git", "-C", ROOT, "rev-parse", "HEAD"], capture_output=True
        ).stdout.strip(),
        toolchains={
            exe: run(
                [exe, "-version" if exe != "rustc" else "--version"],
                stderr=subprocess.STDOUT,
                stdout=subprocess.PIPE,
            ).stdout.strip()
            for exe in ("rustc", "java", args.kotlinc)
        },
        input_sha256={
            str(path.relative_to(ROOT)): hashlib.sha256(path.read_bytes()).hexdigest()
            for path in paths
        },
        source_sha256={
            str(path.relative_to(ROOT)): hashlib.sha256(path.read_bytes()).hexdigest()
            for path in sources
        },
        warmup_passes=WARMUP_PASSES,
        measured_passes=MEASURED_PASSES,
        accents="skip (English)",
    )
    print(
        f"Raw WER: {report['raw_errors']}/{report['reference_words']} ({report['raw_wer_percent']:.2f}%)"
    )
    print(
        "| Engine | Noisy WER | Error reduction | Correct words changed | Missed spaces restored | "
        "Critical cases | Noisy ms/sentence p50/p95 | Clean ms/sentence p50/p95 | Peak RSS MiB |"
    )
    print("|---|---:|---:|---:|---:|---:|---:|---:|---:|")
    for name, m in report["engines"].items():
        critical_passed = sum(case["passed"] for case in m["critical_cases"])
        noisy_time, clean_time = m["noisy_latency"], m["clean_latency"]
        rss = m["peak_process_rss_bytes"]
        mem = "—" if rss is None else f"{rss / 2**20:.1f}"
        print(
            f"| {name} | {m['noisy_errors']} ({m['noisy_wer_percent']:.2f}%) | "
            f"{m['error_reduction_percent']:.2f}% | {m['correct_changed']} ({m['correct_changed_percent']:.2f}%) | "
            f"{m['missed_spaces_restored']}/{len(missed)} | {critical_passed}/{len(critical)} | "
            f"{noisy_time['median_ms']:.3f}/{noisy_time['p95_ms']:.3f} | "
            f"{clean_time['median_ms']:.3f}/{clean_time['p95_ms']:.3f} | {mem} |"
        )
    for name, m in report["engines"].items():
        if m["failed"]:
            print(f"{name} failed: {', '.join(m['failed'])}")
    delta = report["rust_vs_kotlin"]
    print(
        f"Rust vs Kotlin: {delta['noisy_errors_delta']:+} noisy errors; "
        f"{delta['correct_changed_delta']:+} correct words changed; "
        f"{delta['reference_words_newly_right']} reference words gained, "
        f"{delta['reference_words_newly_wrong']} lost on the noisy alignment."
    )
    if args.output:
        args.output.write_text(
            json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
        )


if __name__ == "__main__":
    main()
