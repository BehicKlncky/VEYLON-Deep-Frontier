# Performance benchmarks

Baselines for `PerformanceBenchmarkTest`, which fails its dedicated
`performanceTest` task when a measured figure exceeds its budget. This document
and the `BASELINE_*` constants in that test are a pair: change one without the
other and the numbers stop meaning anything.

Wall-clock budgets are calibrated for one reference machine, so they are tagged
`performance` and deliberately excluded from the portable `test`, `build` and
`releaseArtifacts` paths. Run them explicitly on the reference PC:

```powershell
.\gradlew.bat performanceTest
```

## What is measured

These are **tick** budgets, not frame budgets. Rendering needs a GL context the
test JVM does not have, so what is timed is the simulation half of a frame —
the fast/medium/slow tick buckets, settlement work and save serialization. A
rendering regression will not show up here; `VEYLON_SMOKE` and the graphics
captures cover that side. The smoke ships with the game and runs with `run`; every
`VEYLON_SCENE` named below, the performance tour included, needs `runQa` since 0.9.2
([Developing](DEVELOPING.md#qa-and-capture-runs)).

Each figure is the **fastest of 7 runs after 3 discarded warm-up runs**. The
minimum is used deliberately: it is the run least disturbed by GC and OS
scheduling, which makes it far more repeatable than a mean without hiding a real
slowdown, because a genuine regression raises the floor too.

The settlement fixture is a fixed-step exception worth making explicit. Before
every timed sample its accumulator is primed to 50 seconds; the production
10-second slow tick must therefore execute exactly one 60-second dormant
resident step, and the test asserts that it did. The minimum can never select an
empty accumulator pass.

## Reference machine

| | |
| --- | --- |
| CPU | 13th Gen Intel Core i7-13850HX |
| OS | Windows 10 Enterprise LTSC 2021 (19044) |
| JDK | 25.0.1+8-LTS-27 |
| Measured | 2026-07-31, v0.5.0 release candidate |

## Baselines

| Benchmark | Scenario | Baseline | Budget | Observed range |
| --- | --- | ---: | ---: | --- |
| `chunk tick` | one fast + medium + slow cycle, 100 chunks loaded | 0.42 ms | 0.92 ms | 0.359–0.404 |
| `entity tick` | one fast + medium + slow cycle, 40 entities alive | 0.45 ms | 0.95 ms | 0.279–0.625 |
| `settlement tick` | one real fixed step, 20 dormant residents | 0.02 ms | 0.52 ms | 0.013 |
| `save` | durable, atomically published `SaveSystem.save` of a typical world | 1.70 ms | 2.20 ms | 1.481–1.603 |
| `load` | `SaveSystem.load` of the same file | 200 ms | 240 ms | 183–201 |

The "typical world" for the save/load pair is 60 loaded chunks, 20 entities, 400
player block edits and a 10-resident settlement, producing an ~11.7 KB file.

Ranges are over five consecutive runs of the task, each of which is itself the
fastest of seven samples. `entity tick` is the noisiest by a distance — a 2.2x
spread with identical code — which is exactly what the additive noise floor
below exists for.

### What moved in v0.5.0, and why these were lowered

| | v0.4.1 | v0.5.0 | |
| --- | ---: | ---: | --- |
| `chunk tick` | 0.50 | 0.42 | chunk lookup cache |
| `entity tick` | 0.55 | 0.45 | chunk lookup cache |
| `settlement tick` | 0.05 | 0.02 | chunk lookup cache |
| `save` | 0.60 | 1.70 | flush-to-device + atomic replacement |
| `load` | 300 | 200 | generator column memo |

Lowering a baseline after an improvement is the point of having one. Left at
300 ms, `load` would have accepted a regression all the way back to the v0.4.1
figure without complaint; at 200 ms, the 240 ms budget catches it.

The save row is the deliberate exception: v0.4.1/v0.5.0 originally timed a
buffered write directly into the destination. The release review made save
publication failure-atomic: serialization now finishes in a sibling temporary
file, flushes it to the device, and only then atomically replaces the last good
save. The extra ~1.1 ms buys a different durability guarantee, so retaining the
old 0.60 ms baseline would compare unlike operations rather than catch a
regression.

The two changes are documented in
[`v0.5.0-technical-baseline-audit.md`](engineering/v0.5.0-technical-baseline-audit.md).
Both were verified bit-identical by `WorldGeneratorFingerprintTest` before the
figures were accepted — a "faster" generator that quietly reshapes terrain is
not an optimization, it is a broken save format.

## How the budgets are derived

    budget = max(baseline × 1.20, baseline + 0.5 ms)

The 20% allowance is the stated regression threshold. The additive floor exists
because 20% of a sub-millisecond figure is smaller than the measurement noise:
repeated runs of `entity tick` moved by 27% and `settlement tick` by 100% on the
reference machine with identical code. Without the floor those two would fail at
random. With it, the small benchmarks still catch a doubling, and `load` — the
only figure large enough for the percentage to bind — is governed by the 20% rule
as intended.

## Reading the numbers

**`save` is over 100× cheaper than `load`, and that is expected.** A save writes a
delta: player state, entities, settlements and the player's block edits, which is
why a played-in world is only kilobytes. A load has to regenerate the terrain
from the world seed before replaying that delta, so it pays full worldgen cost.
Any work to make loading faster belongs in `WorldGenerator`, not `SaveSystem`.

**The tick benchmarks are dominated by fixed costs, not by scale.** At 100 chunks
and 40 entities the whole cycle is under half a millisecond, comfortably inside a
16.7 ms frame. The value of these entries is not the absolute number but the
shape: if adding a system pushes `entity tick` past a millisecond, that system is
doing per-entity work it should not be doing every tick.

## The per-system profile

`TickProfileTest`, also under `performanceTest`, answers a different question:
not "is a tick fast enough" but "what is it spending the time on". That is the
one you need *before* optimizing anything.

It earned its place. The v0.5.0 work opened by picking two hot spots from
reading the code — a 1,331-cell environmental scan and a duplicated loop in the
medium tick — and both measured inside the noise here. The profile found the
real one in a single run: every block query in the engine was boxing a `Long` to
hash a chunk key, which is invisible from these five figures and was over half
the slow tick once traced.

**Its numbers are not comparable with the table above and must never be copied
into it.** Each system there is warmed 200 times and sampled 40; the benchmarks
above take 3 warmups and 7 samples of a whole cycle. The profile measures
fully-JIT-warmed steady state, which is smaller than a realistic frame — read
its shares, not its milliseconds. Its budgets are five times the recorded figure
rather than 20%, because its job is to name a subsystem that got an order of
magnitude slower, not to police drift.

## Re-baselining

Update the table and the test constants together when:

- A deliberate change moves a figure and the new cost is understood and accepted.
  Record what changed and why in the commit, not just the number.
- The reference hardware, JDK or benchmark fixture deliberately changes. Do not
  re-baseline from an arbitrary developer or CI machine; portable jobs do not run
  this task precisely because their timings are not comparable.

Do not re-baseline to make a red build green without first establishing which
change made it slower.

## Audio startup (introduced in v0.5.2)

`AudioPerformanceTest` is tagged performance and measures the full emitted
catalog through production conditioning and signed-16 conversion, without a
sound device. Three warmups, fastest of seven. Startup budget is 1,500 ms;
PCM payload budget is 64 MiB, chosen before adding the longer beds and banks.
These do not alter any simulation/save budget above.

| Stage | Raw synthesis observation | PCM bytes | Warmed conditioning + conversion |
| --- | ---: | ---: | ---: |
| v0.5.0 / 22.05 kHz, 48 buffers | 62.148 ms | 1,858,142 | not measured |
| v0.5.2 / 44.1 kHz, 48 buffers | 62.879 ms | 3,716,306 | 51.066 ms |

Raw observations include Java arrays, exclude native upload, and are not paired
warm benchmark samples. Equivalent float payload doubles from 3,716,284 to
7,432,612 bytes; runtime streams arrays to OpenAL and does not retain a full
float catalog. Driver allocation and Java/native overhead are additional.
Native initialization logs its complete synthesis/upload duration separately.

## Audio occlusion (v0.5.6)

`AudioOcclusionPerformanceTest` measures the full four-ray, 256-probe allowance
against real `World.getBlock` calls across fifteen loaded chunks. Fixture setup
is outside timing; three warmups and fastest of seven batches of 10,000 frames.
Measured 0.002127 ms/frame against 0.10 ms. No gameplay benchmark budget changes.
Initial playback and later reevaluations share the same frame allowance.
Long paths coarsen sampling; this bounded approximation can miss thin distant
walls. Native filter submission is measured separately by the device smoke.

At v0.5.6, VEYLON_AUDIO_QA=1 made the 30-second smoke emit three presentation-only reports
per second, without gameplay noise, damage or world edits. It observed 3/4 peak
rays, 128/256 peak probes, 0.004023 ms mean audio update and 0.398700 ms maximum,
with zero native errors. A focused test/doclint task ran during part of that
smoke, so its 841.8 FPS is an execution check rather than a controlled comparison.
The final release smokes below ran without concurrent build work.

## Final audio catalog and music (0.6.0)

A fresh-process comparison uses the same `CatalogMeasure` harness and seed 60600
for the untouched W1 extraction (`debe250`) and final recipes, JDK 25, 512 MiB heap.
It times pure synthesis into a map, excluding conditioning, conversion, upload and
JVM launch; warm results are fastest of seven after three discarded iterations.
The original measurement before editing was 62.148 ms and remains recorded above.

| Same-harness measurement | Original | 0.6.0 |
| --- | ---: | ---: |
| Cold pure synthesis | 70.054 ms | 571.508 ms |
| Warm pure synthesis | 20.136 ms | 392.042 ms |
| Mono signed-16 PCM payload | 1,858,142 bytes | 40,824,424 bytes |
| Equivalent complete float catalog | 3,716,284 bytes | 81,648,848 bytes |
| Buffers | 48 | 122 |

The rate-only W2 change approximately doubled PCM; most final growth comes from
17-37-second decorrelated beds, 54 additional variant takes and six 12-second
phrases. Float totals describe the test catalog, not retained runtime memory.
Driver storage, mixer state, direct buffers and Java overhead are additional;
this is a payload measurement, not a process RSS claim.

`MusicPerformanceTest` bounds the allocation-free director at 0.02 ms per frame,
using three warmups and the fastest of seven 100,000-frame batches. W11 measured
0.000004 ms. Music uses one source, no streaming thread or runtime synthesis;
its six precomputed phrases cost 6,350,400 PCM bytes. The 10,000-second policy
test remains over 90% silent. Full final benchmark and native update figures are
recorded in [v0.6.0-validation.md](engineering/v0.6.0-validation.md).

Current VEYLON_AUDIO_QA pressure emits 24 footsteps, one explosion, three reports
and a scheduled thunder per second without adding gameplay noise/damage. It also
queues distant thunder before isolated load to verify cancellation. Native update
time includes all audio processing and driver calls; the separate ray/director
benchmarks isolate CPU policy work. Final smoke runs have no concurrent build.

## Final release measurements (2026-09-11)

Measured against release-preparation commit `5fa21eb`, after the complete build
and two consecutive portable test reruns. The performance task passed in 10s.
All original gameplay budgets and the audio budgets introduced during this
release remain unchanged.

| Benchmark | Measured | Unchanged budget | Result |
| --- | ---: | ---: | --- |
| Chunk tick | 0.376 ms | 0.92 ms | PASS |
| Entity tick | 0.340 ms | 0.95 ms | PASS |
| Settlement tick | 0.015 ms | 0.52 ms | PASS |
| Save | 1.657 ms | 2.20 ms | PASS |
| Load | 194.840 ms | 240.00 ms | PASS |
| Full audio synthesis, conditioning and encoding | 469.098 ms | 1,500 ms | PASS |
| Mono signed-16 PCM payload | 40,824,424 bytes | 67,108,864 bytes | PASS |
| Audio occlusion, four rays / 256 probes | 0.002006 ms/frame | 0.10 ms/frame | PASS |
| Music director | 0.000008 ms/frame | 0.02 ms/frame | PASS |

The initial chunk/entity/settlement/save/load observations were 0.404 / 0.339 /
0.013 / 1.469 / 198.662 ms. Final observations meet every existing regression
budget; they do not establish that every operation became faster. All 19 parts
of the unchanged TickProfileTest also pass; the full measured/budget table is in
[the validation record](engineering/v0.6.0-validation.md#every-performance-gate).

Native 30-second audio pressure runs, seed 20260910, 1280x720, VSYNC off:

| Native audio mode | avg FPS | p95 / p99 ms | Synthesis + upload ms | Mean / max audio update ms |
| --- | ---: | ---: | ---: | ---: |
| EFX enabled | 849.4 | 1.58 / 1.84 | 655.974 | 0.007531 / 0.814100 |
| Forced dry | 858.7 | 1.53 / 1.74 | 651.579 | 0.006625 / 0.363000 |

Both pass all graphics/gameplay hard limits with zero OpenAL/GL/KHR errors,
including isolated save/load and old-world thunder cancellation. EFX reaches the
four-ray / 256-probe cap. Native timings include all audio and driver submissions;
these observations have no separate real-time deadline assertion. Pure ray and
director policy work has the explicit measured budgets above. Neither smoke
overlapped another build or performance task. Cold native startup is distinct
from the warmed synthesis/conditioning benchmark and the raw before/after table.

## v0.7.0 rerun (Creative mode)

**Every budget is unchanged.** Creative adds boolean reads to hot paths and one
early return each to `Game.advanceClock`, `WeatherSystem.mediumTick` and
`EntityManager.slowTick`; it adds no allocation per frame, no thread and no
outcome-affecting RNG. The catalog recomputes its filtered view only when the
query or the category changes.

These figures come from a **second machine**, not the reference machine above:
an NVIDIA GeForce RTX 3060 Ti / OpenGL 3.3.0 / driver 580.173.02 Linux host,
because `build.gradle` refuses to configure for linux and the release host was
unavailable. They therefore show that every budget passes with margin; they are
**not** comparable with the v0.5.0 baselines or the v0.6.0 row, and they do not
re-baseline anything.

| Benchmark | Observed | Budget | Result |
| --- | ---: | ---: | --- |
| `chunk tick` | 0.526 ms | 0.92 ms | PASS |
| `entity tick` | 0.460 ms | 0.95 ms | PASS |
| `settlement tick` | 0.048 ms | 0.52 ms | PASS |
| `save` | 1.132 ms | 2.20 ms | PASS |
| `load` | 194.183 ms | 240 ms | PASS |
| Full audio synthesis, conditioning and encoding | 387.474 ms | 1,500 ms | PASS |
| Mono signed-16 PCM payload | 40,824,424 bytes | 67,108,864 bytes | PASS |
| Audio occlusion, four rays / 256 probes | 0.002237 ms/frame | 0.10 ms/frame | PASS |
| Music director | 0.000004 ms/frame | 0.02 ms/frame | PASS |

`TickProfileTest` passes unchanged; the whole cycle measured 0.0995 ms against
its 0.1027 ms allowance. Native 30-second smokes on the same host, seed
20260910, 1280x720, VSync off, minimum 60 FPS: Creative 1260.3 FPS (p95 0.91 ms,
p99 1.03 ms) and Survival 1267.2 FPS (p95 0.92 ms, p99 1.04 ms), both with zero
GL, KHR-debug and OpenAL errors. The Creative smoke additionally flew 2,009
scripted frames across two chunk columns without entering an unloaded one, and
recorded 37,812 body samples with no damage and no death.

## v0.7.4 rerun (articulated ragdolls)

0.7.4 adds one wall-clock budget. `RagdollAllocationTest.fullLiveBudgetTickProfile`
keeps twelve wolves live over loaded terrain, warms 3,000 fixed steps and reports
the fastest of five 6,000-step samples against **1.0 ms per fixed tick**. The
class's two allocation checks, airborne and sustained ground contact, stay in the
default suite with the existing 4 KiB allowance. No existing baseline or budget
changed.

These figures also come from a **second machine**, not the reference machine
above: AMD Ryzen 5 5600X, Windows x64, Temurin 25.0.4.1. They do not re-baseline
anything. "Before" is the instrumented baseline `9c97a1b`; "after" is `7b6ec92`.

| Benchmark | Before | After | Budget | Result |
| --- | ---: | ---: | ---: | --- |
| Ragdoll, 12 live bodies | 0.016588 ms | 0.372215 ms | 1.00 ms | PASS |
| `chunk tick` | 0.547 ms | 0.475 ms | 0.92 ms | PASS |
| `entity tick` | 0.466 ms | 0.414 ms | 0.95 ms | PASS |
| `settlement tick` | 0.016 ms | 0.017 ms | 0.52 ms | PASS |
| `save` | 6.114 ms | 5.750 ms | 2.20 ms | **FAIL before and after** |

Articulation adds 0.356 ms to a full-population tick, about 2.2% of a 16.67 ms
frame. The audio, music and `TickProfileTest` budgets and both rain benchmarks
pass. The `save` failure predates the ragdoll change: this host exceeds the
budget with and without it. The assertion stops that test before its load
timing, so `load` was not measured. The save gate has not been re-run on the
reference machine and should be investigated there. Measurement details are in
the [ragdoll validation record](engineering/RAGDOLL_VALIDATION.md#performance).

## v0.8.0 rerun (lethal combat and molotov fire)

0.8.0 adds no wall-clock budget. Body fragments reuse the ragdoll solver's fixed
step and are covered by the existing ragdoll gate; liquid fire runs in the medium
bucket `TickProfileTest` already measures. No existing baseline or budget changed.

These figures come from the same **second machine** as the 0.7.4 rerun above, not
the reference machine, and do not re-baseline anything. Eight of the nine
`performanceTest` gates pass.

| Benchmark | Measured | Budget | Result |
| --- | ---: | ---: | --- |
| Ragdoll, 12 live bodies | 0.382 ms | 1.00 ms | PASS |
| Whole simulation cycle (`TickProfileTest`) | 0.149 ms | coarse multiple of recorded | PASS |
| Medium bucket, fire included | 0.020 ms | coarse multiple of recorded | PASS |
| `save` | 5.977 ms | 2.20 ms | **FAIL, as before this change** |

The `save` failure is the same pre-existing gap recorded for 0.7.4 on this host:
it exceeds the budget with and without this branch, and its assertion stops the
test before the load timing. It still needs investigating on the reference
machine.

Allocation is checked in the default suite rather than here. At the worst case
the caps allow — twelve people blown apart into 120 pieces, seven burning liquid
pools and 220 block fires stepped together at 60 fps for twelve seconds — the
fragment step allocated 24 bytes per frame against the 4 KiB allowance
`RagdollAllocationTest` uses, and every hard limit held on every frame.

## All-living combat and fire (v0.8.1 development, 2026-09-28)

The all-living work adds one tagged benchmark, `AllLivingFullLoadBenchmarkTest`,
which splits the cost of its full load — forty people and 35 animals burning and
panicking, 220 block fires, 160 burning liquid cells, 120 pieces in flight, a
storm — by part. Its gates are the targets the implementation contract set for
the reference machine (combustion tick 0.2 ms, body-fire presentation 0.5 ms a
frame) and the 1 ms fixed-tick budget the ragdoll gate uses for the piece step;
the entity tick, one emitter pass, one frame's flames and the whole world step
are reported. Like every figure in this section it was measured on the **second
machine** (Ryzen 5 5600X), at `1e65484` plus the milestone 11 changes, and
re-baselines nothing. No existing baseline or budget changed. The all-living rows
come from a rerun of that class alone on its final fixture (the full-load fixture
was enlarged past the piece and ragdoll caps after the first run, which measured
within 0.02 ms of these); the other rows from the full `performanceTest` run.

| Benchmark | Measured | Budget | Result |
| --- | ---: | ---: | --- |
| All-living combat tick (contact queries) | 0.093 ms | 0.20 ms | PASS |
| All-living piece step, 120 in flight | 0.029 ms | 1.00 ms | PASS |
| All-living presentation a frame | 0.092 ms | 0.50 ms | PASS |
| All-living entity tick, all panicking | 0.029 ms | reported | — |
| All-living world step, one frame | 0.520 ms | reported | — |
| Ragdoll, 12 live bodies | 0.410 ms | 1.00 ms | PASS |
| `chunk tick` / `entity tick` / `settlement tick` | 0.642 / 0.533 / 0.026 ms | 0.92 / 0.95 / 0.52 ms | PASS |
| `save` | 5.327 ms | 2.20 ms | **FAIL, as before this work** |

`TickProfileTest`, the audio and music budgets and both rain benchmarks pass. The
tick profile has no row of its own for the combustion step, which runs inside
the fast tick; the benchmark above measures it at full load instead. The `save`
failure is the host gap recorded for 0.7.4 and 0.8.0. Details and the native
frame times are in the
[engineering record](engineering/ALL_LIVING_COMBAT_FIRE.md#performance).

## Dense city (urban milestone 24, 2026-11-05)

Urban milestone 24 adds no calibrated budget and changes none. It adds a city
profile and a native tour, and records what the dense city costs before and
after the package's changes on the **second machine**: AMD Ryzen 5 5600X (6
cores, 12 threads), 31.9 GB, Windows 11 Pro 10.0.26200, NVIDIA GeForce RTX 3060
Ti with OpenGL 3.3.0 NVIDIA 621.01 (Windows driver 32.0.16.2101), Temurin
25.0.4.1+1, launcher `-Xmx2G`. Nothing here re-baselines anything. "Before" is
`3438751` (the instruments on the unoptimized engine), "after" is `0dd758c`.

### City profile (`cityPerformanceTest`)

`UrbanCityPerformanceTest` on the economy city (generator 20, seed 20260731,
render distance 6) in its own worker under a 2 GiB heap. Figures are single
runs, read as shapes; its targets are DESIGN §17.4's, from the 60 fps frame.

| Measure | Before | After |
| --- | ---: | ---: |
| City chunk generation, plans warm, 1,536 chunks, p50 / p95 / p99 | 0.057 / 0.229 / 0.434 ms | 0.053 / 0.214 / 0.409 ms |
| City chunk CPU meshing, 1,176 chunks, mean / p95 / p99 | 1.70 / 2.95 / 4.32 ms | 1.71 / 2.90 / 3.85 ms |
| Meshes built per generated chunk, walk / sprint / flight | 2.82 / 2.75 / 2.59 | 1.15 / 1.07 / 0.93 |
| Streaming CPU frame p99, walk / sprint / flight (target 8.3 ms) | 9.24 / 9.39 / 10.80 ms | 6.47 / 6.57 / 7.64 ms |
| Meshing share of that frame p99, walk / flight | 7.35 / 8.88 ms | 4.97 / 5.19 ms |
| Slow tick, street / stronghold yard (max of two) | 18.5 / 8.5 ms | 5.6 / 0.4 ms |
| 8 km of fast flight: retained chunks at 1, 4, 8 km | 975, 3,419, 6,664 | 1,155, 1,916, 1,803 |
| 8 km: heap after collection at 1, 4, 8 km | 50.8, 114.9, 199.4 MiB | 55.0, 75.5, 72.6 MiB |
| 8 km: both chunk selections a frame, at 1 and 8 km (mean) | 0.020, 0.153 ms | 0.002, 0.002 ms |
| 8 km: save at 1 and 8 km (12.4 and 43.7 KB) | 21.9, 128.5 ms | 21.2, 109.8 ms |
| 8 km: load at 1 and 8 km | 140.8, 459.2 ms | 124.6, 401.5 ms |

A cold `newWorld` took 441 ms before and 522 ms after in one sample each (121
chunks; the first world of the worker); three warm ones took 138–157 and 121–142
ms. Each streaming run's world start carries one 69–77 ms frame in both: the first
medium tick, which plans 23–31 buildings to place the relay. (Until 0.9.2 this
record blamed the first slow tick.) Region plans cost 1.4–4.7 ms, a region's
buildings 88–180 ms (1.1–2.5 ms each). One retained city chunk costs about 27 KB
of heap in steady state.

### Native tour (`VEYLON_SCENE=urban_performance`)

Survival, 1280 × 720, VSync off, render distance 6, shadows 1, bloom and FXAA
on, seed 20260731, no concurrent build. Each leg measures after a 2 s settle.
Both runs: `pass=true`, 0 `glGetError`, 0 KHR errors, 0 OpenAL errors.

| Leg | Before avg FPS, p99 / max ms | After avg FPS, p99 / max ms |
| --- | ---: | ---: |
| Street walk, 28 s | 1,094, 1.44 / 28.5 | 1,126, 1.29 / 23.3 |
| Apartment kitchen / upper floor / basement | 1,073 / 1,046 / 1,123, ≤ 1.38 / ≤ 11.3 | 1,021 / 1,017 / 1,059, ≤ 1.39 / ≤ 14.0 |
| Transit platform / tunnel | 1,087 / 1,088, ≤ 1.39 / ≤ 10.6 | 1,077 / 1,066, ≤ 1.29 / ≤ 10.3 |
| Stronghold yard | 1,074, 1.30 / 16.6 | 1,081, 1.33 / 21.8 |
| Quarantine growth | 1,130, 1.23 / 22.9 | 1,096, 1.27 / 18.9 |
| Storm with a building fire | 1,011, 1.51 / 24.7 | 961, 1.56 / 26.7 |
| Fast travel, five minutes | 778–881, 8.36–10.11 / 27.9–66.7 | 889–1,082, 1.85–3.40 / 24.7–33.8 |
| Fast travel: retained chunks, heap after collection | 6,113, 188.0 MiB | 1,977, 81.4 MiB |
| F5 / F9 frame after the journey | 120.2 / 736.9 ms | 104.4 / 546.4 ms |

The world's CPU submission takes 0.16–0.24 ms a frame in every leg; the frame is
GPU-bound near a millisecond. During travel meshing fell from 6.7–8.4 ms to
0.01–1.6 ms at p99 (1,053 chunks generated and 2,703–2,732 meshes built a minute
before, 1,215 and 1,053–1,083 after). The remaining maxima are the simulation
step's slow ticks (23–30 ms in travel, 15–18 ms arriving at a stronghold or a
growth site) planning new regions' sites and anchors (DESIGN §17.5).

### Calibrated gates on this host

`performanceTest` on `0dd758c`: the city and rain profiles pass; chunk tick
0.634, entity tick 0.605, settlement tick 0.016 ms; all-living contact 0.079,
fragment step 0.032, presentation 0.095 ms; ragdoll 0.455 ms a fixed tick;
audio occlusion 0.0019 ms, synthesis 441.5 ms and 43,443,964 PCM bytes, music
0.000004 ms; `TickProfileTest`'s whole cycle 0.105 ms. The durable `save` gate
fails at 5.879 ms against 2.20, the host gap recorded since 0.7.4 (5.217 ms on
`3438751` the same afternoon), so `load` was not timed.

The whole-task chunk and entity ticks also read 0.410 and 0.433 ms on
`3438751` against 0.642 and 0.644 ms on `0dd758c` with the profiles excluded,
but `PerformanceBenchmarkTest` run alone twice on each tree gives 0.640/0.647 and
0.613/0.629 ms (chunk) and 0.700/0.705 and 0.711/0.719 ms (entity): the same.
The difference is class order: the new test classes moved the benchmark to run
first, on a colder JVM, instead of after the other benchmark classes had warmed
the shared world code. These two figures depend on what ran before them in the
worker.

The release smoke (`VEYLON_SMOKE=30`, seed 20260910, a legacy world, 1280 ×
720, VSync off) on `0dd758c` passes: 1,495 FPS, p99 0.88 ms, max 16.2 ms,
fortress approach 1,580 FPS, save and load, every hard limit, 0 GL and KHR
errors; a legacy world dropped no chunk (`chunks={retained=600,unloaded=0}`).

## Default urban rollout (urban milestone 26, 2026-11-06)

The abandoned city is now the default new world, so the release smoke runs in the
city unless `VEYLON_GENERATOR=wilderness` is set. Measured on the second machine
(AMD Ryzen 5 5600X, NVIDIA GeForce RTX 3060 Ti, OpenGL 3.3.0 NVIDIA 621.01), 1280 ×
720, VSync off, seed 20260910, each with its own isolated data directory and no
concurrent build work, on `011cdc3`'s code with the NEW FRONTIER layout fix:

| Smoke | Average FPS | p95 / p99 / max ms | Notes |
| --- | --- | --- | --- |
| City, Survival (the default) | 1,036.9 | 1.07 / 1.11 / 9.44 | 225 chunks loaded, 362 meshes built, none dropped; 4 residents and 2 infected awake; no fortress approach (none exists in a city) |
| City, Creative | 1,057.0 | 1.07 / 1.11 / 9.04 | 240 chunks after the flight leg |
| Wilderness, Survival | 1,491.3 | 0.83 / 0.89 / 16.33 | fortress approach 1,574.5 FPS (p99 0.89 ms) toward the fortress 2,218 blocks away; 600 chunks |

Every run: save and load, every hard limit, 139 of 139 item icons, 0 `glGetError`
and 0 KHR errors. The wilderness figures match package 24's run on `0dd758c`
(1,495 FPS, fortress 1,580). The city smoke streams no long approach, so a city's
streaming cost is still measured by `VEYLON_SCENE=urban_performance` with `runQa` (above); the
reference machine has not run either.

### Release run (v0.9.0, 2026-11-06)

`performanceTest` on the release tree, same host: the city profile (5 tests) and the
rain gates (2) pass, and nine of ten benchmarks pass: chunk tick 0.635 ms (budget
0.92), entity tick 0.675 ms (0.95), settlement tick 0.017 ms (0.52), all-living
presentation 0.095 ms per frame (0.50). The durable `save` gate fails at 5.295 ms
against 2.20, the host gap recorded since 0.7.4, so `load` was not timed. A cold city
`newWorld` takes 487.1 ms (warm 149.5 ms mean). The release fat JAR's and packaged
launcher's city smokes ran at 1,026.1 and 1,015.5 FPS. No budget changed.

## Autosave cost (0.9.1 milestone 05, 2026-11-20)

Autosave adds no calibrated budget and changes none. An autosave is an ordinary save
through the slot path (`SaveSession.saveActive`): the writer with its read-back, then a
copy of the save it replaces and the backup rotation. It runs on the main thread, so its
time is a stall of the frame it falls on; the HUD shows SAVING... for 0.35 s before it
(decision D-31). Measured on the second machine (AMD Ryzen 5 5600X, NVIDIA GeForce RTX
3060 Ti, OpenGL 3.3.0 NVIDIA 621.01, Temurin 25.0.4.1+1), with no other build running.

**The large, well-explored fixture** is `cityPerformanceTest`'s 8 km journey (economy
city, generator 20, seed 20260731, one building's containers searched every kilometre,
2 GiB heap). Since this milestone its checkpoints save through a slot, as F5 and an
autosave do, and load from that slot's file. The first save after each kilometre is the
one an autosave makes: the writers re-plan the places the bounded plan caches dropped on
the way. Two runs:

| Checkpoint | Save size | Save through the slot, run 1 / run 2 | Load |
| --- | ---: | ---: | ---: |
| 1 km | 12.5 KB | 28.4 / 26.9 ms | 117.0 / 135.0 ms |
| 4 km | 36.1 KB | 57.1 / 61.4 ms | 263.6 / 306.9 ms |
| 8 km | 43.7 KB | 113.7 / 127.3 ms | 379.1 / 442.8 ms |

A save made straight after another one finds the caches warm: in a first version of the
profile that timed the slot save after a plain save, it took 7.9 ms at 1 km and 27.1 ms
at 8 km while the plain save before it took 29.8 and 100.3 ms. Only the first figure is
an autosave's, so the profile now times only that. The copy and the rotation add little:
the plain save of urban milestone 24 took 21.2 ms at 1 km and 109.8 ms at 8 km.

**A fresh city**, natively: `VEYLON_SCENE=urban_autosave` (seed 20261120, the default city
near the starter refuge) printed every autosave's time. Over four runs (Survival at 1280 ×
720, 1920 × 1080 and 1920 × 1080 at 0.75, Creative at 1280 × 720) the claim's autosave took
16.3–16.5 ms, the waking's 12.5–14.1 ms and the timer's 13.1–15.0 ms. The headless
wilderness autosaves of `AutosaveTest` took 9.3–15.4 ms.

So a city autosave costs about one frame at 60 fps when the city is new and up to eight
by 8 km of exploration; the stall is announced, not hidden. Since 0.9.2 it costs one frame
in either ([below](#planning-ahead-and-faster-saves-092-milestone-06-2026-12-24)).

## Release run (v0.9.1, 2026-11-27)

0.9.1 changes saving, the frontend and a set of defects, not the frame's or the tick's
hot paths, and no budget or baseline changed. Measured on the second machine (AMD Ryzen 5
5600X, NVIDIA GeForce RTX 3060 Ti, driver 621.01, OpenGL 3.3.0, Windows 11 Pro, Temurin
25.0.4.1+1) on the release tree, with no build running beside the timed runs. To tell a
change from the host's own drift, the tagged 0.9.0 build was measured again on the same
afternoon in a worktree.

**`performanceTest`** (with its `rainPerformanceTest` and `cityPerformanceTest`):

| Measure | 0.9.1 | Budget | 0.9.0 (2026-11-06) |
| --- | ---: | ---: | ---: |
| Chunk tick | 0.608 ms | 0.92 | 0.635 ms |
| Entity tick | 0.698 ms | 0.95 | 0.675 ms |
| Settlement tick | 0.019 ms | 0.52 | 0.017 ms |
| All-living presentation, per frame | 0.0969 ms | 0.50 | 0.095 ms |
| Durable `save` | **5.255 ms, fails** | 2.20 | 5.295 ms, failed |
| Rain storm / full budget, per frame | 0.040 / 0.140 ms | gates pass | gates passed |
| City `newWorld`, cold / warm mean | 470.6 / 141.1 ms | — | 487.1 / 149.5 ms |

Nine of ten benchmarks pass; the durable `save` gate fails by this host's known gap, as at
every release since 0.7.4, so `load` is not timed. The rain gates pass (2 tests). The city
profile passed 5 of 5 in two of its three runs. In the first, `streamingAtWalkingAndFlightPace`
failed: the flight leg's CPU frame p99 was 8.366 ms against the half-frame gate of 8.33 ms.
Run again it read 8.102 and 7.591 ms alone and 8.091 ms inside `performanceTest`, while
0.9.0's tree read 7.891 and 7.800 ms; the walking leg's p99 was 6.73–6.98 ms against
0.9.0's 6.60–6.72. The gate sits at the edge of this host for both releases, so the miss is
recorded, not a regression, and the gate is unchanged. The 8 km journey's slot saves took
28.1–29.8 ms at 1 km, 65.2–66.9 ms at 4 km and 123.4–126.3 ms at 8 km (loads 139–141, 327–330
and 458–471 ms), as milestone 05 measured.

**The release smoke** (`VEYLON_SMOKE=30`, 1280 × 720, VSync off, seed 20260910 as in 0.9.0's
table above, each in its own isolated data directory):

| Smoke | 0.9.1 | 0.9.0, same afternoon | 0.9.0 (2026-11-06) |
| --- | ---: | ---: | ---: |
| City, Survival | 995.1 FPS (p95 1.35, p99 1.64, max 9.97 ms) | 988.8 | 1,036.9 |
| City, Creative | 1,012.7 FPS (p95 1.34, p99 1.58, max 8.63 ms) | 1,005.8 | 1,057.0 |
| Wilderness, Survival | 1,419.1 FPS (p95 1.05, p99 1.31, max 16.12 ms) | 1,417.2 | 1,491.3 |
| Its fortress approach | 1,493.8 FPS | 1,490.7 | 1,574.5 |

Every run saved and loaded through its slots, kept every hard limit, drew 139 of 139 item
icons and ended with 0 `glGetError` and 0 KHR errors. 0.9.1 and 0.9.0 measured the same on the
same afternoon; both are 4–5 % below 0.9.0's own record of three weeks earlier, which is the
host's drift. With seed 20261127 the city smoke read 975.0 FPS and the wilderness 1,456.5
(fortress 1,418.3).

The Creative city row was measured before the smoke's flight was fixed (B18). The Creative
smoke flies east for 1.6 s and must cross a loaded chunk, but in a city it starts in the
refuge, whose walls stop it: with seed 20261127 it crossed none and failed its gate, in 0.9.0 as
in 0.9.1, and the seeds that passed crossed one. In a city the flight now starts above the
roofs on its way, and crosses two chunks on all three seeds; the rest of that smoke then looks
on from wherever the flight ended rather than from inside the refuge, so its figures are not
comparable with the row above: 1,038.8 FPS (p99 1.57 ms) with seed 20260910, 952.9 with
20261127 and 964.4 with 20261120. The Creative wilderness smoke, whose flight starts in the open
and is unchanged, read 1,369.6 FPS with seed 20260910.

The release build's own artifacts, each started with its working directory set to a new
isolated directory: the city smoke (seed 20260910) ran at 1,007.9 FPS from the fat JAR and at
991.2 FPS from the unpacked archive's `Veylon.exe`, against 0.9.0's 1,026.1 and 1,015.5, each
saving and loading through its own folder of slots with zero GL and KHR errors. The commands
are in the [0.9.1 records](roadmap/v0.9.1/PROGRESS.md).

## Planning ahead and faster saves (0.9.2 milestone 06, 2026-12-24)

0.9.2 milestone 06 plans the city ahead of the traveller, a millisecond a frame, and lets a save
check its records without planning the city again
([architecture](ARCHITECTURE.md#dense-city-streaming-and-chunk-retention); urban D-246, D-247 and
D-250). It adds no calibrated budget and changes none. Measured on the second machine (AMD Ryzen 5
5600X, 12 threads; NVIDIA GeForce RTX 3060 Ti, driver 621.01, OpenGL 3.3.0; Windows 11 Pro; Temurin
25.0.4.1+1) with nothing else running. "Before" is `15bbca4`, which has the milestone's instruments,
with its one planner change (`4aa75e9`) taken back, so its planners are 0.9.1's. "After" is
`85ea4d5`. Both sides ran three times in turn on the same afternoon; a range is the spread of the
three runs.

### Targets

They come from the 60 fps frame, and `cityPerformanceTest` asserts them.

| Target | Bound | Measured |
| --- | ---: | ---: |
| Slow ticks over half a frame (8.33 ms) in a journey, each tick at its fastest of three | 0 | 0 |
| The same in any single repetition, since the host may pause once | 1 | 0 |
| Whole buildings planned inside the slow ticks of a journey | 0 | 0 |
| A cold save after 8 km, median of five | one frame, 16.67 ms | 11.6–12.4 ms |
| Its growth from 1 to 8 km | × 1.5 | × 0.86–0.98 |
| A load after 8 km, into a fresh game and with F9, median of three | 250 ms | 124–139 and 143–148 ms |

### City profile (`cityPerformanceTest`)

Seed 20260731, render distance 6, 2 GiB heap. The five journeys enter regions nobody has seen: 2 km
walked and 2 km sprinted, and 6 km straight, 2 km diagonal and 2 km with a turn every 512 blocks
flown at 21.6 blocks a second. Each run travels each journey three times, so a range covers nine.

| Measure | Before | After |
| --- | ---: | ---: |
| Slowest slow tick, by journey | 21.5–31.8 / 19.7–27.3 / 24.9–35.7 / 32.3–40.9 / 22.8–30.2 ms | 1.3 / 0.3–0.4 / 0.5–1.6 / 0.4–0.5 / 0.4–0.5 ms |
| Slow ticks over 8.33 ms in a journey, of 47 / 30 / 27 / 9 / 9 | 6–9 / 7–8 / 12–17 / 5–6 / 5–6 | 0 / 0 / 0 / 0 / 0 |
| Buildings planned inside the slow ticks of a journey | 49 / 49 / 121 / 64 / 47 | 0 / 0 / 0 / 0 / 0 |
| Frames over 8.33 ms in a journey, of 28517 / 18280 / 16607 / 5496 / 5629 | 7–10 / 7–10 / 17–25 / 5–8 / 6–8 | 0–2 / 0–1 / 0–2 / 0–1 / 0–1 |
| Frames over 16.67 ms in a journey | 2–5 / 2–5 / 5–10 / 5 / 2–5 | 0 / 0 / 0 / 0 / 0 |
| Longest frame of a journey's first second | 52.4–90.6 ms | 2.8–10.7 ms |
| Streaming CPU frame with meshing, p99, walk / sprint / flight (target 8.33) | 6.10–6.93 / 6.19–7.08 / 6.95–8.30 ms | 5.67–6.37 / 5.11–5.55 / 5.28–5.63 ms |
| A region's buildings (64–94), first touch | 66–189 ms, 1.0–2.6 ms a building | 29–114 ms, 0.4–1.6 ms a building |
| New city, warm (mean of three) | 114–132 ms | 74–84 ms |
| Cold save at 1 / 2 / 4 / 8 km, median | 25.7–31.4 / 36.6–46.7 / 64.3–77.7 / 136.2–170.2 ms | 11.9–14.4 / 11.9–13.4 / 12.3–14.7 / 11.6–12.4 ms |
| Warm save, the same | 10.5–10.8 / 10.3–11.1 / 10.8–11.0 / 27.7–31.3 ms | 10.2–11.7 / 10.3–12.0 / 10.6–12.3 / 10.6–11.8 ms |
| Load into a fresh game, the same | 97–130 / 126–169 / 256–349 / 376–493 ms | 39–42 / 52 / 80–83 / 124–139 ms |
| F9 over the live city, the same | 196–267 / 257–342 / 508–702 / 753–986 ms | 48–49 / 59–62 / 88–90 / 143–148 ms |
| Growth from 1 to 8 km, cold save / load | 5.31–5.49 / 3.78–3.89 | 0.86–0.98 / 2.99–3.43 |
| Heap after collection at 8 km | 73 MiB | 83 MiB |

"Cold" is a save with no plan in the caches, as an autosave meets a city whose earlier places were
left long ago. A save now costs little more than writing the file, which takes 10–12 ms here. A load
still takes longer the more places a save names, because it checks each of them against the plan the
seed makes (D-250); it plans each region once now, and F9, which reads the file twice, plans for the
first pass only.

Three costs of planning ahead. It builds 10–15 % more plans over a journey than the traveller ends
up needing. The larger caches hold about 10 MiB more. And its longest frames, up to 16 ms, contain a
garbage collection: planning a building allocates about 1.2 MB of short-lived arrays, before as
after.

### Native tour (`VEYLON_SCENE=urban_performance`)

Survival, 1280 × 720, VSync off, render distance 6, shadows 1, bloom and FXAA on, seed 20260731,
once before and twice after, where a range covers both; the second run presses F5 twice. Each:
`pass=true`, 0 `glGetError`, 0 KHR errors.

| Leg | Before | After |
| --- | ---: | ---: |
| Street walk across a region seam, slowest slow tick / longest frame | 17.1 / 26.8 ms | 11.9–12.2 / 21.4–21.5 ms |
| Stronghold yard, the same | 18.0 / 22.8 ms | 4.8–5.0 / 9.3–9.6 ms |
| Quarantine growth, the same | 16.1 / 18.8 ms | 1.8 / 3.8–3.9 ms |
| Fast travel, five minutes: slowest slow tick of each minute | 19.3–26.5 ms | 2.0–6.8 ms |
| The same: slowest generation / planning ahead | 6.1–9.4 ms / — | 1.2–4.6 / 1.8–4.4 ms |
| The same: longest frame of each minute | 20.6–30.7 ms | 11.2–15.9 ms |
| The same: frames a minute over 8.33 / over 16.67 ms | 38–95 / 2–4 | 10–36 / none |
| The same: average FPS / p99 frame | 864–1,066 / 1.85–3.56 ms | 869–1,071 / 2.05–3.25 ms |
| The same: retained chunks, heap after collection | 1,977, 81.4 MiB | 1,977, 92.0 MiB |
| F5 after the journey, the first save of the process | 111.2 ms | 48.6–50.7 ms |
| F5 again | — | 16.0 ms |
| F9 after the journey | 600.0 ms | 147.8–152.3 ms |

The six other legs' longest frames were 3.6–10.7 ms before and 1.8–11.6 ms after, and no leg's frame
rate changed (937–1,088 FPS). In the frames of travel that still take longer than 8.33 ms, no tick,
chunk generation or planning did: a chunk's mesh is built there, in up to 15 ms. The 12 ms slow tick
of the street is the first of its process. It plans nothing and loads 33 classes; the same tick took
0.4 ms in a process that had played before. The first save of a process loads about 100 classes, 40
ms in a headless process whatever the save holds. A new world pays that behind the loading card,
where its first save is written; after LOAD FRONTIER it falls on the first autosave or F5.

### Autosave tour (`VEYLON_SCENE=urban_autosave`)

A new city, whose first save is written before the tour starts: Survival, 1280 × 720, seed 20261120,
three runs a side in turn, each `pass=true` with 0 `glGetError`.

| Autosave | Before | After |
| --- | ---: | ---: |
| After claiming a refuge | 14.7–16.2 ms | 14.9–17.3 ms |
| After waking | 12.1–12.7 ms | 12.3–12.4 ms |
| By the timer, twice in each run | 12.2–13.9 ms | 12.0–13.6 ms |

A new city's save has few places to check and finds their plans in the caches, so nothing changed
here. What the milestone removed is the growth: an autosave after 8 km costs what one in a new city
does.

### Calibrated gates on this host

`performanceTest` on `85ea4d5`: the rain gates and the city profile pass, and nine of ten
benchmarks: chunk tick 0.407 ms (budget 0.92), entity tick 0.426 ms (0.95), settlement tick 0.017 ms
(0.52), all-living contact 0.077 ms (0.20), piece step 0.032 ms (1.00) and presentation 0.095 ms a
frame (0.50), ragdoll 0.451 ms a fixed tick, audio occlusion 0.0020 ms, synthesis 442.8 ms,
`TickProfileTest`'s whole cycle 0.103–0.132 ms. The durable `save` gate fails at 5.431 ms against
2.20, the host gap recorded since 0.7.4 (5.255 ms at 0.9.1), so `load` was not timed. No budget
changed.

## Release run (v0.9.2, 2026-12-24)

What 0.9.2 changed about speed is in the section above. Here is the release tree measured as every
release before it: on the second machine (AMD Ryzen 5 5600X, NVIDIA GeForce RTX 3060 Ti, driver
621.01, OpenGL 3.3.0, Windows 11 Pro, Temurin 25.0.4.1+1), with no build beside the timed runs. For
`performanceTest` and the smoke the tagged 0.9.1 ran in turn with it on the same afternoon. No
budget changed.

**`performanceTest`** (with its `rainPerformanceTest` and `cityPerformanceTest`):

| Measure | 0.9.2 | Budget | 0.9.1, same afternoon |
| --- | ---: | ---: | ---: |
| Chunk tick | 0.461 ms | 0.92 | 0.402 ms |
| Entity tick | 0.417 ms | 0.95 | 0.431 ms |
| Settlement tick | 0.029 ms | 0.52 | 0.037 ms |
| All-living presentation, per frame | 0.096 ms | 0.50 | 0.095 ms |
| Durable `save` | **5.835 ms, fails** | 2.20 | 5.832 ms, failed |
| Rain storm / full budget, per frame | 0.039 / 0.134 ms | gates pass | 0.039 / 0.134 ms |
| City `newWorld`, cold / warm mean | 422.5 / 89.7 ms | — | 526.7 / 148.0 ms |

Nine of ten benchmarks pass. The durable `save` gate fails by this host's known gap, as at every
release since 0.7.4, so `load` is not timed. The rain gates and the city profile pass in both. The
profile now asserts 0.9.2's targets: no slow tick of the five journeys reached half a frame (the
slowest took 1.3 ms), a cold save after 8 km took 12.7 ms, 0.95 of the one after 1 km, and a load of
it 127.3 ms into a fresh game and 144.7 ms with F9.

**The release smoke** (`VEYLON_SMOKE=30`, 1280 × 720, VSync off, seed 20260910, each in its own
isolated data directory):

| Smoke | 0.9.2 | 0.9.1, same afternoon | 0.9.1 (2026-11-27) |
| --- | ---: | ---: | ---: |
| City, Survival | 1,045.6 FPS (p95 1.22, p99 1.25, max 10.22 ms) | 1,025.6 | 995.1 |
| City, Creative | 1,085.5 FPS (p95 1.18, p99 1.22, max 7.12 ms) | 1,073.0 | 1,038.8 |
| Wilderness, Survival | 1,469.4 FPS (p95 0.96, p99 1.01, max 19.09 ms) | 1,463.7 | 1,419.1 |
| Its fortress approach | 1,544.7 FPS | 1,537.7 | 1,493.8 |

Every run saved and loaded through its slots, drew 139 of 139 item icons and ended with 0
`glGetError` and 0 KHR errors. The two releases measured alike.

**The native tour** (`VEYLON_SCENE=urban_performance`, seed 20260731, as in the section above), once
in Survival and once in Creative, both `pass=true` with 0 GL and KHR errors:

| Fast travel over city nobody has seen, by minute | Survival | Creative |
| --- | ---: | ---: |
| Slowest slow tick (target 8.33 ms) | 2.5–6.8 ms | 2.5–6.8 ms |
| Longest frame | 10.4–11.0 ms | 10.9–14.4 ms |
| Frames over 8.33 / over 16.67 ms | 7–18 / none | 10–40 / none |
| Average FPS / p99 frame | 873–1,072 / 2.03–3.11 ms | 872–1,079 / 2.04–3.37 ms |
| F5 after it, the first save of the process, and F5 again | 50.1 and 16.8 ms | 52.4 and 17.3 ms |
| F9 after it | 152.2 ms | 167.2 ms |

Apart from the save and the load, each tour has one frame over 16.67 ms, 22.6 and 21.5 ms: the first
slow tick of its process, on the street walk before the travel, which loads classes and plans
nothing, as in the section above.

The release build's own artifacts, each started with its working directory set to a new isolated
directory: the city smoke ran at 1,032.3 FPS from the fat JAR and at 1,021.3 FPS from the unpacked
archive's `Veylon.exe`, which also ran the wilderness at 1,472.5 and a Creative city at 1,089.4 FPS.
The commands are in the [0.9.2 records](roadmap/v0.9.2/PROGRESS.md).
