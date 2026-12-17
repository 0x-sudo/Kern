# Android Kotlin vs shared Rust typing replay

This is a developer benchmark for the **Replay Android against the Rust decoder** research item. It does not change the keyboard or APK.

## First result

**Keep Kotlin for now.** Both engines passed the English quality thresholds. Rust changed fewer correct words and used less process memory, but ran slower on this host, made 638 more noisy-tap word errors, and missed two more separators.

First run on Apple M3, macOS 15.7.8, with Kotlin 2.1.20, OpenJDK 27.0.1.1, and Rust 1.99.1:

| Decoder | Noisy WER | Error reduction | Correct words changed | Missed spaces restored | Critical cases | Noisy p50/p95 | Clean p50/p95 | Peak RSS |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| Android Kotlin | 582/13,870 (4.20%) | 87.59% | 48 (0.35%) | 12/12 | 2/2 | 0.432/0.795 ms | 0.457/0.859 ms | 218.2 MiB |
| Shared Rust H1 | 1,220/13,870 (8.80%) | 73.98% | 5 (0.04%) | 10/12 | 2/2 | 0.795/1.538 ms | 0.851/1.594 ms | 13.9 MiB |

The raw taps had 4,689 word errors. On the noisy alignment, Rust recovered 136 reference words that Kotlin missed and lost 736 that Kotlin got right. Rust left `canstay` and `thedoor` joined. The Kotlin noisy and clean error counts match the existing Android gate figures.

The repeat run produced the same quality counts. All 4,014 Kotlin case outputs matched the uninstrumented `Replay.java` gate. Timing varied: noisy p50/p95 was 0.706/5.646 ms for Kotlin and 1.317/20.362 ms for Rust on the repeat. Peak RSS was 345.9 and 14.0 MiB, respectively. Use the host timing as a directional result.

## Run

From the repository root, with Python 3.9+, a JDK on `PATH`, a standalone Kotlin/JVM compiler, and the repo's Rust toolchain:

```sh
python3 android/benchmark/typing/shared-decoder/replay.py \
  --kotlinc /path/to/kotlinc --output /path/to/scratch/typing-comparison.json
```

Use the app's Kotlin compiler version (2.1.20 at the reference revision). The runner builds the dependency-free Rust crate in a temporary copy, offline, in release mode. It compiles the decoder sources in the current checkout and the existing `Replay.java` quality gate for the host JVM. The gate source is copied to scratch to add timing; its decoding logic stays the same. The local Android and JSON stubs make device-only code unavailable. No Android SDK, Gradle, device, data import or system dictionary is used.

The optional JSON report includes toolchain versions, source and input fingerprints, raw and decoded error counts, gate failures, per-case results and timings. The runner checks that identical input produces identical output during warmup and measurement. It exits successfully when the comparison completes, even when a decoder fails a quality threshold.

## Scope and measures

- Both arms use the shipped Android English HXTM v3 model and the same 2,000 public held-out synthetic noisy tap rows, including Shift and x/y coordinates. The clean replay types those same 2,000 references on key centers. The decoders receive only the typed keys and tap coordinates. The public fixture has no typing logs or personal data; see the [held-out inputs and attribution](../README.md#held-out-inputs-and-attribution).
- "Correct words changed" is a missing exact word on the minimum-edit alignment of the clean replay. Spelling is scored case-insensitively, matching the [quality gate](../quality-gate.py). Apply the existing [thresholds](../thresholds.json): at least 70% fewer errors than raw, at most 0.5% correct words changed, and all English critical cases pass. Accent restoration is skipped for English.
- "Missed spaces restored" counts exact case-insensitive sentence matches on [12 authored cases](missed-spaces.tsv) with one omitted separator each. It has no gate threshold and is separate from the held-out WER.
- Kotlin uses the gate's normal filter, literal and letter-odds handling. Rust uses the shared CLI's H1 policy, its own explicit-vs-synthesized tap rules, and the sidecars it supports. For instance, Rust does not apply Android's `en.spellings` mapping and its never-suggest handling differs. Neither uses personal calibration or a neural or personal model. This is a comparison of the two available decoder paths, so differences are not isolated to Rust vs Kotlin as languages.
- Timings are p50/p95 per sentence after two warmup passes in the same process, with two measured passes. Kotlin sums time inside the gate's key-processing timers. Rust times `decode_sentence` in its CLI (the next-word probe list is empty). Both exclude model load, input-file parsing and result scoring. The timed Rust call includes sentence tokenization; the timed Kotlin events include its in-memory editor updates. Neither is keyboard end-to-end latency.
- On macOS or Linux with `/usr/bin/time`, peak RSS covers the whole host process, including memory maps and, for Kotlin, the JVM heap, runtime and JIT. These figures are not model-only memory, Android ART or handset measurements. No JNI, APK size, device performance, other languages, or editor/strip/swipe behavior is measured.

## Licensing

The standalone [`hex-typing` crate](../../../../crates/hex-typing/Cargo.toml) declares MIT. The [repository license](../../../../LICENSE) permits local use, modification and redistribution, and requires preserving its copyright and permission notice in copies or substantial portions. The scratch source copy includes that notice. The shipped model, sidecars and held-out sentences have their own [source notices](../README.md#held-out-inputs-and-attribution) and [asset license credits](../../../app/src/main/assets/licenses/credits.txt).
