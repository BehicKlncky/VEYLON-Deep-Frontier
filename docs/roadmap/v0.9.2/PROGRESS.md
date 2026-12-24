# VEYLON 0.9.2 "Clean Slate" — Progress

One section per milestone of the 0.9.2 prompt pack (`build/release-roadmap/v0.9.2-clean-slate/`,
ignored by Git). Decisions, the retirement inventory and its plan are in [DESIGN.md](DESIGN.md).
0.9.2 is complete; its release is the tag `v0.9.2`.

| Milestone | Status | Commits |
| --- | --- | --- |
| 01 Retirement audit and plan | Complete (documentation only) | `6fb68a2` |
| 02 One wilderness generator | Complete | `a0b6244`, `cb81cbb`, `4007e02`, `b77012d`, `5c28eed`, `e1cbfd9`, `cf9629b`, `dddc5c3` |
| 03 One city generator | Complete | `1ffe8d0` to `b3b4444` (66 commits, listed in its section), `14cc31d` |
| 04 World kinds and generation pins | Complete | `a4f41be`, `33935fd`, `3d4e593`, `68b35c2`, `bd91810` |
| 05 QA tooling out of the shipped game | Complete | `d42f4ec` to `c0861e9` (10 commits, listed in its section), `8cfaa9e` |
| 06 Smooth travel and faster saves | Complete | `4aa75e9` to `c5ba083` (39 commits, listed in its section), `d67341e` |
| 07 Playtest kit | Complete | `ec9a321` to `18dd392` (28 commits, listed in its section), `526a263` |
| 08 Integration and release preparation | Complete | `efeb4b8` to `14daf94` (15 commits, listed in its section), the records commit |

## Milestone 01 — Retirement audit and plan

**Status:** complete on 2026-11-27. Documentation only: no production or test code changed.
**Base:** `main` at `2f78150`, clean apart from an untracked `.vscode/`, equal to the remote `main`,
and tagged `v0.9.1`.

### What was done

1. **The 0.9.1 baseline**, verified against the pack's expectations (below). 0.9.1 is complete and
   released.
2. **The retirement inventory** (DESIGN §5): every generator constant and gate, every
   generator-dependent branch, the fourteen city predicates and their 127 call sites outside
   `UrbanWorldState`, every revision and the four parts a revision number plays, the save code that
   names a revision, the `urban-dev` selector, and the tests and fixtures pinned to a generator
   other than 3 or 20, each with an action.
3. **The removal plan** (DESIGN §6), in dependency order, with what proves identity at each step
   (D-12). Measuring those references needed a throwaway probe (below).
4. **The QA inventory for 05** (DESIGN §7): what the smoke needs, what moves, the production seams,
   the package-private access and the tests that use QA classes.
5. **The before-figures for 06** (below; DESIGN §8).
6. **Records:** this file and DESIGN, linked from [the roadmap index](../README.md).
7. **The pack** was revised where it no longer fits (DESIGN §10, D-19); it is ignored by Git.

### The 0.9.1 baseline

| 00 §2 expects | Found on `2f78150` |
| --- | --- |
| The save epoch and a released-epoch registry | `SaveHeader.EPOCH = 1` (`save/SaveHeader.java:39`); `SaveEpochGuardTest.RELEASED` holds epoch 1, digest `6feb385a093f33b59e74590e5844da16fcaf1c323218962c46449f6a6d93d5b8` (`:99-100`) |
| Three slots with backups | `save/SaveSlots.java` (0.9.1 D-21 to D-25) |
| Autosave | `Autosave.java`, owned by `SaveSession` (0.9.1 D-28 to D-32) |
| Per-world seeds, return to title | `NewWorldSeeds`, `ui/ReturnToTitlePrompt` (0.9.1 D-33, D-35) |
| Parallel tests | `build.gradle:140-158`: two thirds of the logical processors, 1 GiB each |
| CI | `.github/workflows/verify.yml`: Windows x64 on every push and pull request, macOS arm64 for pull requests, weekly and on demand. Run 45949574294 (#5, push) on `2f78150` succeeded, 06:04–06:19 UTC; 0.9.1's records end before it |
| 0.9.1 complete | Its milestone 09 is recorded complete. The owner tagged `v0.9.1` on `2f78150` (annotated tag `fac326a`, "VEYLON 0.9.1 - Safe Saves", 10:11 +03:00), and the release workflow's run 45956730162 (#22) succeeded, 07:11–07:38 UTC, publishing the release "VEYLON: Deep Frontier 0.9.1" with the Windows x64, macOS arm64 and macOS x64 archives and `SHA256SUMS.txt` |

What differs from the pack's expectations, each handled in DESIGN:

- The release workflow does not run the smoke; release preparation does, by hand (D-16).
- The epoch guard digests the generators a load accepts, so the retirement changes a released input
  (D-11, Q-01).
- Generator 20 has no pin of its own for ten of its fifteen fingerprint kinds (D-13).
- Most urban tests build an older city through a shared arena (D-14).
- The snapshot counts of 00 §2 were re-measured (DESIGN §5): 103 test files name a generator 4–19
  (00: 104); 50 QA files hold 18,729 lines (00: 45 and about 16,700); `QaHarness` is at 1,425 of
  1,500 lines (00: 1,492).

### Identity references (the probe)

The plan's identity checks (D-12, D-13) need values 0.9.1's own tree gives. A throwaway test,
`save/RetirementIdentityProbeTest` (kept outside the tree as
`build/v092-m01/probe/RetirementIdentityProbeTest.java`, never committed), was copied into
`src/test/java/com/veylon/save/`, run, and deleted before any other measurement:

`./gradlew.bat test --tests "com.veylon.save.RetirementIdentityProbeTest" -PveylonTestForks=1 --console=plain`

BUILD SUCCESSFUL in 1m 28s, one test passed (`build/v092-m01/probe.log`; its printed lines in
`build/v092-m01/probe-output.txt`).

- Its full digests of `SaveEpochGuardTest.cityGeneration()` and `wildernessGeneration()` are the
  recorded `generation.city` (`b6c505f9…`) and `generation.wilderness` (`f1f93ab3…`), so it computes
  what the guard computes.
- Both texts begin with the same line, the generators a load accepts:
  `loadable 1 2 3 4(1/0/3) 5(2/0/3) 6(3/1/3) 7(4/2/3) 8(5/3/3) 9(6/4/3) 10(7/4/3) 11(8/5/3) 12(9/6/3) 13(10/7/3) 14(11/7/3) 15(12/7/3) 16(13/7/3) 17(14/7/3) 18(15/7/3) 19(16/7/3) 20(17/7/4)`
  (SHA-256 of the line with its newline `ed3b3c439cff320564df3c0604bf99c8e331d97f150a95d627c1b7320bd90935`).
- Without that line the city's text digests to
  `6eb9e20cc2c825216b3daede0990e341857f3028599bc99954a5fb34a5338da8` and the wilderness's to
  `0d671ebdb5a76c49210e4e89f1133886612cee2134f138153560d810a7f76eb0`: D-12's targets.
- Every fingerprint kind of `WorldFingerprints` for the seeds 20260731, −4242 and 7, the values
  D-13's pins take:

| Kind | Generator 20 | Pinned today for generator 20 by |
| --- | --- | --- |
| terrain | `0xb9036588174436d2L`, `0x80223cc179da0afbL`, `0x2aba8a39e5c77757L` | the arrays of generator 14 |
| street plans | `0xac689e14183008bcL`, `0x7a13452a8e7ed9f9L`, `0x2f837887b9bbb30cL` | nothing |
| building plans | `0xb80763b64ac57e1eL`, `0x736ab4750d631341L`, `0xfe117dbe676a8e66L` | nothing (equal to generator 13's pin) |
| furnished buildings | `0xe92dd73e70f86936L`, `0x1bb603fbcef21c85L`, `0xdf916de722bfbb8dL` | nothing |
| districts | `0xdb419af656c21f7fL`, `0xe39ff9511602d687L`, `0x9e70a89c1415ac4bL` | nothing |
| routes | `0x1ef3497d881038faL`, `0xe3ff041873124fd6L`, `0x81faa688c0675baeL` | nothing (equal to generator 13's pin) |
| ecology plans | `0xd597caa1a7b79d04L`, `0x1c85c2c0ef3d9a1eL`, `0xf8e5c6fe62b7addeL` | nothing (equal to generator 14's pin) |
| encounter anchors | `0x941fd7236ab1ddf2L`, `0xbd5abadd6a7d9f9cL`, `0xa892bc58c9e374edL` | nothing |
| survivor sites | `0xd3ea364591b8b1adL`, `0xff4a13963b7e3d69L`, `0x68b0910c940f93a8L` | nothing |
| compounds | `0x8bd36bfeca2d66b8L`, `0x215cd4c07258f90aL`, `0x35f0cd95a186be60L` | nothing (equal to generator 16's pin) |
| compound chunks | `0xefccb539249bc24cL`, `0x92dadb31446b4242L`, `0xc444381a488ff68aL` | nothing (equal to generator 16's pin) |
| wrecks | `0x9d00f321b44c234eL`, `0xe04266f32dd7abdbL`, `0xb83f5b8e2f88b2ecL` | the arrays of generator 17 |
| wreck chunks | `0x239a0a97d395c20dL`, `0x8e19509e968a91f3L`, `0x61c8f5407890e29cL` | the arrays of generator 17 |
| relay | `0xa69545d61a0ae1f7L`, `0x900bb3142bc8a524L`, `0x81ca4e455a8f8685L` | the arrays of generator 19 |
| relay chunk | `0x6c583644a421997fL`, `0xf7d3584d05da8759L`, `0xc9142dbd24c3d5c3L` | the arrays of generator 19 |
| column queries | `0xc7e914449117bdd9L`, `0x82273c0c999fcdc6L`, `0xde29e867023f323cL` | nothing (the same noise as the wilderness's) |

Generator 3's terrain (`0xd9696cfbb47f6234L`, `0x677f1e5e437f686eL`, `0xee26b953c30e802dL`) and
column queries (the last row's values) equal its recorded pins. The probe also printed generators
10–19, which show where the city's figures last changed: the encounter anchors move at generators
14, 16 and 20 (catalogue six eases the starter block), the survivor sites at 16 (compounds join
them) and the furnished buildings of seed 7 at 17 (a wreck in a pinned chunk); every other kind of
generator 20 equals generator 19's.

### Before-figures for 06

All on the owner's host (AMD Ryzen 5 5600X, 12 threads; NVIDIA GeForce RTX 3060 Ti, driver 621.01,
OpenGL 3.3.0; Windows 11 Pro 10.0.26200; Temurin 25.0.4.1+1 from `build/tools/jdk25`), on the code
of `2f78150` after the probe was deleted (`git status` clean), with no other build running. In Git
Bash with `JAVA_HOME` set to `build/tools/jdk25/jdk-25.0.4.1+1`:

```sh
./gradlew.bat cityPerformanceTest --console=plain > build/v092-m01/cityperf-1.log 2>&1   # then -2
VEYLON_GENERATOR=urban-dev VEYLON_SEED=20260731 VEYLON_SCENE=urban_performance \
  VEYLON_RESOLUTION=1280x720 VEYLON_VSYNC=0 VEYLON_GAME_MODE=survival \
  ./gradlew.bat run -PveylonDataDir=build/qa/v092-m01-perf-survival --console=plain \
  > build/v092-m01/perf-tour-survival.log 2>&1
```

The two profile runs (20:16:28–20:17:20 +03:00) each passed 5 of 5 tests in 26 and 24 s. The
tour (20:18:06–20:25:45) printed `pass=true`, `glGetError=0`, 0 KHR errors (four shader
recompilation notices) and 0 OpenAL errors.

**First-touch planning** (`cityPerformanceTest`, economy city, seed 20260731; run 1 / run 2):

| District (region) | Region plan | Buildings | Sites and routes |
| --- | --- | --- | --- |
| Residential (0, 0) | 2.78 / 2.83 ms | 94 in 170.6 / 151.8 ms | 0.98 / 1.05 ms |
| Commercial (−1, −1) | 2.28 / 2.30 ms | 72 in 202.4 / 192.8 ms | 0.52 / 0.53 ms |
| Industrial (0, −2) | 1.68 / 2.01 ms | 64 in 100.5 / 98.5 ms | 6.07 / 6.70 ms |
| Flooded (−3, 3) | 3.07 / 2.90 ms | 90 in 128.2 / 129.3 ms | 0.69 / 0.67 ms |
| Civic (1, 2) | 1.92 / 1.54 ms | 82 in 172.5 / 171.8 ms | 5.14 / 5.16 ms |
| Quarantine (−3, −1) | 1.55 / 1.50 ms | 84 in 148.7 / 145.9 ms | 1.73 / 1.59 ms |

A cold `newWorld` took 789.6 and 540.5 ms (121 chunks, one region plan, 51 building plans; 0.9.1's
release run read 470.6 ms), three warm ones 145.4 and 144.9 ms on average.

**Streaming** (60 s at each pace; run 1 / run 2; the simulation's maximum is one frame per run):

| Pace | Chunks generated, meshed | Simulation step p99 / max | CPU frame p99 / max |
| --- | --- | --- | --- |
| Walk, 4.3 blocks/s | 344, 398 | 0.154 / 89.2; 0.158 / 82.8 ms | 7.03 / 97.3; 6.71 / 90.6 ms |
| Sprint, 6.7 blocks/s | 479, 518 | 0.051 / 82.2; 0.041 / 80.5 ms | 7.11 / 89.4; 6.86 / 87.5 ms |
| Flight, 21.6 blocks/s | 1,314, 1,220 | 0.047 / 82.7; 0.048 / 80.8 ms | 8.27 / 89.9; 8.00 / 87.7 ms |

The dense scenes' slow ticks reached at most 6.47 / 6.72 ms (the street) and 4.56 / 4.43 ms (the
apartment basement); every other scene stayed under 2.1 ms.

**The 8 km journey** (fast flight, one building's containers searched every kilometre, a save
through slot 1 and a load from it at each kilometre; run 1 / run 2):

| km | Save size | Save | Load (chunks regenerated) | Step and stream max over the kilometre | Retained chunks, heap (run 1) |
| ---: | ---: | --- | --- | --- | --- |
| 1 | 12,505 B | 102.2 / 27.9 ms | 142.3 / 141.9 ms (130) | 78.3 / 84.6 ms | 1,155, 55.4 MiB |
| 2 | 19,265 B | 33.4 / 34.1 ms | 180.4 / 187.5 ms (138) | 27.6 / 28.4 ms | 1,837, 73.0 MiB |
| 3 | 23,396 B | 43.3 / 43.3 ms | 212.6 / 204.2 ms (143) | 24.3 / 25.0 ms | 2,000, 77.5 MiB |
| 4 | 36,134 B | 64.2 / 74.6 ms | 324.9 / 333.6 ms (150) | 17.1 / 16.9 ms | 1,916, 75.7 MiB |
| 5 | 39,815 B | 85.7 / 87.7 ms | 371.6 / 384.5 ms (158) | 19.8 / 19.9 ms | 1,818, 72.4 MiB |
| 6 | 39,747 B | 108.9 / 108.5 ms | 387.4 / 400.2 ms (164) | 27.9 / 28.8 ms | 1,987, 76.6 MiB |
| 7 | 41,855 B | 104.1 / 107.0 ms | 402.4 / 413.1 ms (168) | 27.7 / 28.4 ms | 1,893, 74.7 MiB |
| 8 | 43,822 B | 122.6 / 129.6 ms | 465.3 / 478.2 ms (180) | 28.0 / 29.7 ms | 1,803, 73.0 MiB |

Run 1's first save, 102.2 ms, stands alone: run 2 read 27.9 ms and 0.9.1 milestone 09 28.1–29.8 ms
for the same save. Otherwise the two runs agree within 5 %, but for the 4 km save (64.2 against
74.6 ms). Save time grows with the explored city, from about 28 to 126 ms, and load time from 142
to 472 ms, as urban D-246 recorded.

**The native tour** (Survival, 1280 × 720, render distance 6, shadows 1, bloom and FXAA on, VSync
off, seed 20260731; 16 legs in 453 s; heap 38.6 MiB after collection at the end):

| Leg | Average FPS | Frame p99 / max | Simulation step max |
| --- | ---: | --- | --- |
| Street walk across the region seam, 28 s | 1,077.7 | 1.48 / 33.2 ms | 15.0 ms |
| Apartment kitchen / upper floor / basement | 966.5 / 956.5 / 1,008.0 | ≤ 1.87 / ≤ 10.9 ms | ≤ 3.5 ms |
| Transit platform / tunnel | 1,024.6 / 1,013.6 | ≤ 1.54 / ≤ 9.2 ms | 8.4 / 4.1 ms |
| Stronghold yard | 1,028.0 | 1.55 / 25.8 ms | 21.5 ms |
| Quarantine growth | 1,045.7 | 1.51 / 22.1 ms | 19.9 ms |
| Storm with a building fire | 934.2 | 1.77 / 10.3 ms | 7.3 ms |
| Fast travel, minutes 1–5 (21.6 blocks/s above the roofs) | 891.2, 949.9, 855.1, 1,009.4, 1,049.8 | 3.85, 3.08, 3.91, 2.52, 2.28 / 30.6, 38.4, 29.8, 34.6, 29.9 ms | 28.1, 32.3, 28.1, 33.7, 28.9 ms |
| After the journey | 1,977 chunks retained, 81.5 MiB after collection | | |
| F5, then F9, on the street | | 189.7 ms, then 821.4 ms | |

The travel's slow ticks are a little above the 23–30 ms urban package 24 recorded on 2026-11-05,
and F5 and F9 slower than its 104.4 and 546.4 ms; since then 0.9.1 added the slot save's copy and
rotation and the checksum (0.9.1 D-21, D-22). The tour reports each minute's maximum, not how many
ticks are slow, so 06 should count the slow ticks above its target as well.

### Changed paths

- New: `docs/roadmap/v0.9.2/DESIGN.md`, `docs/roadmap/v0.9.2/PROGRESS.md`.
- `docs/roadmap/README.md`: the 0.9.2 row links the records.
- Ignored by Git: the pack's prompts (`build/release-roadmap/v0.9.2-clean-slate/`, DESIGN §10); the
  evidence in `build/v092-m01/` (the probe's source, its log and output, both profile logs and the
  tour's log) and the tour's data directory `build/qa/v092-m01-perf-survival/`.

### Validation

- `git status` and `git log` at the start; `git ls-remote origin` returned `2f78150` for `main` and
  for `v0.9.1^{}`. The workflow runs and the release were read from the repository's public API.
- Every relative link and anchor in the three records resolves, and every source and test path
  DESIGN names exists (`module-info.java` is named because there is none), checked by a script
  over the files that a deliberately broken link and anchor made fail; `git diff --check` is clean.
  The new records are LF, like the 0.9.1 records.
- The probe and the measurements above ran the code of `2f78150` unchanged.
- Not run: the portable build, since no build input changed (AGENTS.md: documentation-only changes
  need link, path and diff checks), and `graphify update`, which AGENTS.md skips for
  documentation-only work.

### Commits

| Commit | Subject |
| --- | --- |
| `6fb68a2` | docs(roadmap): record the 0.9.2 retirement audit and plan |

No commit carries a co-author line. At the owner's request it is pushed to `origin/main`.

### Limitations and pending gates

- **Q-01 is open** (DESIGN §11): whether 0.9.1's saves should open in 0.9.2. Until the owner
  answers, 02 raises the epoch (D-11); the choice can be reversed until 08.
- Source line numbers are as of `2f78150`.
- The test decisions are per file, with the methods that differ named. 03 may revise one when a
  retargeted test shows a difference that D-14 does not explain, recording why.
- The before-figures are two headless runs and one native run on one afternoon; 0.9.1 measured the
  host drifting by 4–5 % over three weeks, so 06 measures its own before and after side by side.

### Next: milestone 02

Start with step 1 of DESIGN §6: in `SaveEpochGuardTest`, move the loadable line into its own
`loadable` input and, unless the owner has answered Q-01 otherwise, raise `SaveHeader.EPOCH` to 2,
recording epoch 2's inputs with `generation.*`, `enums` and `layout.*` at D-12's values; move
`SaveEpochRefusalTest:65` and `ui/SlotPickerScreenTest:158-160` with the epoch. Then retarget the
fifteen generator-1 and generator-2 tests of DESIGN §5.9 while both generators still exist.

## Milestone 02 — One wilderness generator

**Status:** complete on 2026-11-27.
**Base:** `main` at `6fb68a2`, equal to the remote `main`, clean apart from an untracked `.vscode/`.
The Verify workflow's run 46043427912 (#6, push) on `6fb68a2` succeeded: Windows x64, 17:38–17:53
UTC.

### What was done

The steps of DESIGN §6 for 02. Each revision was built and tested on its own tree before it was
committed.

1. **Epoch 2** (D-11; `a0b6244`). `SaveHeader.EPOCH` is 2. This build writes and opens epoch 2
   alone: it refuses every save of epoch 1, 0.9.1's included, as written by an older version, before
   it touches the live world and without changing the file. 0.9.1's header check, which this build
   left unchanged but for the constant, refuses an epoch-2 save as newer (read from the code, not
   run). The owner has not answered Q-01, so D-11's default applies; the choice
   stays open until 08. `SaveEpochRefusalTest`'s epoch assertion and the slot picker's "save epoch"
   line moved with the epoch; the refusal tests that derive another epoch from `SaveHeader.EPOCH`
   now refuse epoch 1 as older.
2. **The guard's `loadable` input** (D-12; `cb81cbb`). `SaveEpochGuardTest` digests the generators
   a load accepts as an input of its own, and `generation.*` digest only what the two generators
   make.
3. **Retargets** (`4007e02`), while generators 1 and 2 still existed. The eleven test classes of
   DESIGN §5.9 that used generator 1 or 2 as a convenient world build generator 3: `PathfinderTest`,
   `PlayerMovementSystemTest`, `PlayerTreatmentSystemTest`, `EnvironmentalSimulationTest`,
   `RaycasterTest`, `WorldCoordinateContractTest`, seven tests of `DeepCaveGenTest`,
   `SettlementPlannerTest`, `FortressGameplayIntegrationTest`, `EntityEcologyTest` and
   `UrbanRefugesSectionTest`. The pathfinder and movement arenas generate every chunk before they
   flatten any, so no neighbour's tree reaches into them.
4. **Retirement** (`b77012d`). `GEN_LEGACY` and `GEN_DEEP` are gone and `World.isSupportedGenerator`
   accepts 3 and 4–20: the `World` constructor throws for 1 and 2, and a save whose header names
   either is refused as damaged before any world is built. Their pins went with them (two tests of
   `WorldGeneratorFingerprintTest` with their arrays, `DeepCaveGenTest.legacyWorldsKeepLegacyTerrain`).
   `UrbanGeneratorDispatchTest` and `UrbanRevisionTest` name 1 and 2 only as refused ids,
   `CorruptSaveResilienceTest` proves the refusal with its reason, and `UrbanIndoorEnvironmentTest`'s
   loop over the generators without buildings starts at 3. `loadable` was re-recorded. B19's `World`
   comments were corrected.
5. **Collapse** (D-07; `5c28eed`). `World.hasDeepFrontier` and `hasCaveIdentities` are gone. Where
   they also ran in a city, they became "not a city": `World.settlementForRegion` and
   `isBasaltFumarole`, `EntityManager`'s Gloomstalker depth rule, and the smoke's fortress approach,
   snapshot and search in `QaHarness`. Inside `WorldGenerator` they became true, and `carveCaves`,
   generator 2's depth thresholds with `RESONANT_TOP` and the conditions around the powder ores, the
   settlement clearance, the POI reservations, the relic loot and the underground POIs, cave mouths
   and settlements went. `BASALT_TOP` stays: the sulfur veins form below it. Every surviving branch
   keeps its text (`git diff -w` shows only removed conditions), and the underground POI plan keeps
   generator 3's branch, which draws no random number for a nest's or a shrine's height.
6. **Documents** (`e1cbfd9`, `cf9629b`). ARCHITECTURE (the save policy's status, the guard's inputs,
   the generator list, the gates, the fingerprint pins and two notes on generators 3–6), DEVELOPING
   (the guard and the generation rule), the save skill, and CHANGELOG [Unreleased], which tells
   players that 0.9.1's saves do not open.
7. **Records:** this section, the status table, 01's commit hash, and DESIGN's B19 and Q-01 rows.

**Order.** DESIGN §6 lists the collapse (its step 3) before the removal of the constants (its
step 4); they ran the other way round. With the refusal first, every revision either builds
generators 1 and 2 with their own code or refuses them, whereas the collapse first would have left
a revision in which generator 3's code built a world that named generator 1 or 2. 03's plan
already refuses (its step 3) before it collapses (its step 4).

### Identity (D-12)

The guard's inputs at each revision, by their first eight hex digits (the full values are in
`SaveEpochGuardTest.RECORDED`):

| Input | Epoch 1 (0.9.1) | `a0b6244` | `cb81cbb` | `b77012d` | `5c28eed` |
| --- | --- | --- | --- | --- | --- |
| `enums` | `b2c78dd0` | `b2c78dd0` | `b2c78dd0` | `b2c78dd0` | `b2c78dd0` |
| `generation.city` | `b6c505f9` | `b6c505f9` | `6eb9e20c` | `6eb9e20c` | `6eb9e20c` |
| `generation.wilderness` | `f1f93ab3` | `f1f93ab3` | `0d671ebd` | `0d671ebd` | `0d671ebd` |
| `layout.city` | `d92581c6` | `d92581c6` | `d92581c6` | `d92581c6` | `d92581c6` |
| `layout.wilderness` | `2aa9698e` | `2aa9698e` | `2aa9698e` | `2aa9698e` | `2aa9698e` |
| `loadable` | inside `generation.*` | inside `generation.*` | `ed3b3c43` | `15958036` | `15958036` |
| Digest | `6feb385a`, released | `6feb385a`, epoch 2 | `b07d3d02` | `be60041f` | `be60041f` |

- From `cb81cbb` on, `generation.city` and `generation.wilderness` are D-12's targets, the values
  0.9.1's tree gives for the same texts. `enums` and both layouts never moved. From `b77012d` only
  `loadable` moved, to `loadable 3 4(1/0/3) … 20(17/7/4)`; the collapse moved nothing.
- `WorldGeneratorFingerprintTest`'s generator-3 pins (terrain and column queries) are untouched and
  pass, as do `ChunkMesherFingerprintTest`, `WorldSeedDeterminismTest` and `DeepCaveGenTest`'s
  chunk-order cases, now on generator 3.

### Findings

- **The stalker rule's surface lookup.** `EntityManager.slowTick` looked up the surface under the
  player for every world, although only generators 1 and 2 read it; the collapse removed it. The
  lookup generated the player's chunk when a slow tick found it missing. The frame's streaming step,
  which runs after the simulation and generates the nearest missing chunk first, now generates it
  later in the same frame. `spawnStalkerIfValid` already refuses unloaded columns, and no test or
  native run showed a difference.
- **The smoke's fortress snapshot** no longer prints `generator=legacy`, which only generator 1
  printed; a city still prints `{available=false,generator=urban}`.
- **B19** is fixed in `World` (`b77012d`); its `UrbanWorldState` part stays with 03.
- **The fifteen files of DESIGN §5.9.** Eleven were retargeted. The other four changed with the
  retirement, because their subject was generators 1 and 2 themselves: `WorldGeneratorFingerprintTest`,
  `UrbanGeneratorDispatchTest`, `UrbanRevisionTest` and `UrbanIndoorEnvironmentTest`. DESIGN put the
  last one's historical test in 03; its loop had to start at 3 here because the constant went, and
  03 still removes its generators 4–6. Three tests were deleted with their subject;
  `legacyWorldsKeepLegacyTerrain`'s "never plans settlements" check stays proven for the city by
  `UrbanGeneratorDispatchTest.noWildernessFeatureReachesAnUrbanWorld`.
- **The README** describes 0.9.1, which wrote epoch 1, and stays true for that release; 08 writes
  0.9.2's paragraph and its known limitation.

### Native evidence

`build/v092-m02-native.sh <checkout> <phase>` runs the wilderness release smoke from a checkout
(`VEYLON_GENERATOR=wilderness VEYLON_SMOKE=30`, with its fortress approach), with a capture at 1 s,
before the smoke changes anything. Seed 20261127, 1280 × 720, Survival and Creative, each run in its
own data directory `build/qa/v092-m02-<phase>-wild-<mode>`. The 0.9.1 side ran from a detached
worktree of `v0.9.1` (`build/v092-m02-v091`, at `2f78150`), this side from `5c28eed`. VSync was on,
so frame rates sit at the monitor's 144 Hz. The first two 0.9.1 runs overlapped the portable build
of `5c28eed`, which lowered their frame rate; they were repeated on an idle machine.

| Run | Survival approach | Creative approach |
| --- | --- | --- |
| 0.9.1, during the build | 1,660 frames, 138.3 FPS | 1,489 frames, 124.1 FPS |
| 0.9.1, idle | 1,727 frames, 143.8 FPS | 1,729 frames, 144.0 FPS |
| `5c28eed` | 1,728 frames, 143.9 FPS | 1,727 frames, 143.8 FPS |
| `5c28eed` again (control) | 1,728 frames, 143.9 FPS | 1,729 frames, 144.0 FPS |

All eight runs exited 0 (the smoke throws on any failed gate), saved and loaded through their
isolated slot, completed the fortress approach, and reported no GL, KHR or `glGetError` errors.
Every run planned the same fortress: id −25769803771, region −6,5, centre −2134,2022, 2,940 blocks
from the spawn, registered.

The spawn captures, compared pixel by pixel (921,600 pixels; those differing by more than 8 of 255
in a channel):

| Pair | Survival | Creative |
| --- | --- | --- |
| 0.9.1 (idle) against `5c28eed` | 496 (0.054 %) | 3,444 (0.374 %) |
| `5c28eed` against itself (control) | 633 (0.069 %) | 1,768 (0.192 %) |
| 0.9.1 (during the build) against `5c28eed` | 3,566 (0.387 %) | 3,187 (0.346 %) |

The differences are swaying plants and an even, pixel-wide speckle over textured faces (masks in
`build/v092-m02/`), the same as between two runs of one build; no block differs. The binding proof
of identical generation is the guard and the pins above.

### Changed paths

- Production: `save/SaveHeader.java`, `world/World.java`, `world/WorldGenerator.java`,
  `entity/EntityManager.java`, `QaHarness.java`.
- Tests: `save/SaveEpochGuardTest`, `save/SaveEpochRefusalTest`, `save/CorruptSaveResilienceTest`,
  `save/UrbanRefugesSectionTest`, `ui/SlotPickerScreenTest`, `world/WorldGeneratorFingerprintTest`,
  `world/DeepCaveGenTest`, `world/UrbanGeneratorDispatchTest`, `world/RaycasterTest`,
  `world/WorldCoordinateContractTest`, `world/urban/UrbanRevisionTest`, `ai/PathfinderTest`,
  `entity/PlayerMovementSystemTest`, `entity/PlayerTreatmentSystemTest`, `entity/EntityEcologyTest`,
  `settlement/SettlementPlannerTest`, `settlement/FortressGameplayIntegrationTest`,
  `simulation/EnvironmentalSimulationTest`, `UrbanIndoorEnvironmentTest`.
- Documents: `docs/ARCHITECTURE.md`, `docs/DEVELOPING.md`,
  `.agents/skills/veylon-save-compatibility/SKILL.md`, `CHANGELOG.md`, this file and DESIGN.
- Ignored by Git: the logs, comparison masks and counting script in `build/v092-m02/`, the native
  script `build/v092-m02-native.sh`, the worktree `build/v092-m02-v091`, the data directories
  `build/qa/v092-m02-*` and the pack's status line for 02.

### Validation

In Git Bash with `JAVA_HOME` set to `build/tools/jdk25/jdk-25.0.4.1+1`:

| Revision | Check | Result |
| --- | --- | --- |
| `a0b6244` | `./gradlew.bat test --tests "com.veylon.save.*" --tests "com.veylon.ui.SlotPickerScreenTest" --tests "com.veylon.SlotPickerRoutingTest" --tests "com.veylon.SaveRefusalRoutingTest" --console=plain` | 181 tests in 40 classes passed |
| `cb81cbb` | `SaveEpochGuardTest` | 4 tests passed |
| `4007e02` | the eleven retargeted classes | 80 tests passed |
| `b77012d` | `./gradlew.bat build --console=plain` | BUILD SUCCESSFUL in 5m 44s: 2,523 tests in 345 classes passed, 2 skipped (both need symbolic links, which this host refuses); Javadoc and doclint passed |
| `5c28eed` | the D-12 checks and the wilderness suites: `WorldGeneratorFingerprintTest`, `WorldSeedDeterminismTest`, `ChunkMesherFingerprintTest`, `SaveEpochGuardTest`, `DeepCaveGenTest`, `CaveIdentityGenerationTest`, `CaveToolsGameplayIntegrationTest`, `SettlementPlannerTest`, `FortressGameplayIntegrationTest`, `EntityEcologyTest`, `UrbanGeneratorDispatchTest`, `BeaconEndgameIntegrationTest` | 68 tests passed; the guard's digest unchanged |
| `5c28eed` | `./gradlew.bat build --console=plain` | BUILD SUCCESSFUL in 5m 39s: 2,523 tests in 345 classes passed, 2 skipped as above |
| `e1cbfd9`, `cf9629b` | a link checker over the changed documents; `git diff --cached --check` | every relative link and anchor resolves; clean |

2,523 tests are 0.9.1's 2,526 less the three deleted ones. After the code, `graphify update .
--no-cluster` rebuilt the graph: 13,084 nodes, 55,164 edges. Not run: the performance tasks (nothing
on a measured path changed but removed conditions and one lookup) and the packaged builds (08).

### Commits

| Commit | Subject |
| --- | --- |
| `a0b6244` | feat(save): open only saves of epoch 2 |
| `cb81cbb` | test(save): digest the generators a load accepts as an input of their own |
| `4007e02` | test(world): build the tests that used generators 1 and 2 on the wilderness |
| `b77012d` | refactor(world): retire generators 1 and 2 |
| `5c28eed` | refactor(world): collapse the deep-frontier gates only the wilderness passed |
| `e1cbfd9` | docs(save): describe save epoch 2 and the guard's loadable input |
| `cf9629b` | docs(world): describe the wilderness as the only generator before the cities |
| `dddc5c3` | docs(roadmap): record milestone 02 of 0.9.2 |

No commit carries a co-author line. At the owner's request they are pushed to `origin/main`.

### Limitations and pending gates

- **Q-01 is open** (DESIGN §11). Under D-11's default a build of `main` refuses 0.9.1's saves. If the
  owner keeps epoch 1, 08 reverts the epoch, adds the guard's subset rule (D-11) and opens a 0.9.1
  save natively.
- The Verify workflow's run on the pushed commits had not finished when this was written.
- DESIGN's source line numbers are as of `2f78150`; `World`, `WorldGenerator`, `EntityManager` and
  `QaHarness` changed in 02.

### Next: milestone 03

03 must record this records commit's hash in the table above. Then step 1 of DESIGN §6 for 03: add
the direct generator-20 pins of D-13, with the values in milestone 01's section, in a commit of
their own; then move the test arenas to the city newest first (D-14). Through 03 the guard's
`generation.*`, `enums` and `layout.*` keep the values above; only `loadable` may move.

## Milestone 03 — One city generator

**Status:** complete on 2026-12-24. **Base:** `main` at `dddc5c3`, milestone 02's records commit,
equal to the remote `main`. The work was done on 2026-11-28 (the pins and the tests, pushed up to
`b24a1ba`), 2026-12-07 (the collapse) and 2026-12-24 (the constants, the leftovers, the texts and
this record).

### What was done

The steps of DESIGN §6 for 03, in its order.

1. **Pins first** (D-13; `1ffe8d0`). One test checks all sixteen fingerprint kinds of generator 20
   for the three pinned seeds against the values milestone 01 measured on 0.9.1.
2. **The tests play the city** (D-14; `7ebb2af` to `21a5613`). The nine arenas moved newest first,
   one commit each; then the QA scene tests, the save tests, the generation tests and the gameplay
   tests. An expectation the city's later layers change was re-derived from the city and is named in
   its commit; a test whose subject was an older generator, or the difference between two, was
   deleted. `b24a1ba` retires the pins of generators 4–19, which nothing builds any more.
3. **One city** (`2accaaa`). `World` accepts generator 20 alone among the cities and refuses 4–19
   like any unknown number, so `loadable` moved to `loadable 3 20(17/7/4)`.
4. **The predicates** (D-07; `3141472`). The fourteen `UrbanWorldState.hasX()` and their 127 call
   sites are gone: the city keeps its branch and the wilderness its own.
5. **The revisions** (D-08 to D-10; `3753661`, `ce3fdfe`, `1f39825`, `2c7b1ce`). Loot, containers
   and the starter roll content 4 only; buildings come from `BuildingPlanner.planRoutes` and regions
   from `CityPlanner.planDistricts` only; encounters come from one catalogue. The numbers that are
   hash inputs are the named constants of `UrbanDomains`; the template numbers 1–5 and 7 remain as
   plan data and layout 17, content 4, codec 2, catalogue 6 and `urban.refuges` version 2 as save
   bytes.
6. **The constants** (`c323d26`). `GEN_URBAN` to `GEN_URBAN_MISSIONS`, `DEVELOPMENT_GENERATOR` and
   `UrbanPlaceholderTerrain` are gone, and `urban-dev` is an alias of the city (D-15).
7. **The texts** (`72b4b0f` to `555d4f5`). Refusals and diagnostics name the city where they named a
   layout or a generator number (fourteen message strings), the comments of 149 source files
   describe one city, and 65 test files lost the old generators' names from their tests and
   messages. ARCHITECTURE and DEVELOPING describe one city, and the urban records and HUD_VALIDATION
   open with a note that the retired generators and revisions in them are history.
8. **What the retirement left dead** (`3c909c7` to `341b841`). An audit of the finished collapse
   listed 29 items: members nobody calls, conditions with one answer, parameters with one value and
   rolls whose result was always overwritten. Twenty-six went, those already dead in 0.9.1 in
   commits of their own that say so, and the other three needed nothing. A second pass over the
   result took what those removals had orphaned in turn. The crafting screen reads one recipe list
   instead of five, the starter block is planned in one step, and the city's sections are written
   without being asked for.
9. **Checks the retarget had lost** (`a8ec371`, `ddfaa7f`). See the findings.

### Where this differs from the plan

- **The content lifecycle stays**, against DESIGN §5.6, which said that it guards nothing.
  `3753661` first removed it and 31 save and load tests failed: until `urban.meta` is read,
  `contentRevisionResolved` keeps the container ledger from claiming the blocks a load restores and
  the encounter and site directors from acting on a half-read city. §5.6 now says so.
- **Three hash uses went**, against §5.6's table, which listed them as inputs to keep. Their rolls
  never reached a city block: `EncounterAnchors.selected` stood beside a rule that already answers
  for the starter's neighbours, and `planDistrict`'s variant and basement rolls were overwritten.
  The numbers themselves stay with their other users.
- **`DistrictPlan.layoutRevision`** is gone; §5.6 allowed that once nothing read it.

### Identity (D-12)

The guard's inputs, by their first eight hex digits; every full value is in
`SaveEpochGuardTest.RECORDED`:

| Input | After 02 | `2accaaa` and every revision after it |
| --- | --- | --- |
| `enums` | `b2c78dd0` | `b2c78dd0` |
| `generation.city` | `6eb9e20c` | `6eb9e20c` |
| `generation.wilderness` | `0d671ebd` | `0d671ebd` |
| `layout.city` | `d92581c6` | `d92581c6` |
| `layout.wilderness` | `2aa9698e` | `2aa9698e` |
| `loadable` | `15958036` | `45da348e` |

`generation.*`, `enums` and `layout.*` are D-12's values throughout, so a new city, a new wilderness
and their saves are byte for byte 0.9.1's; only the list of generators a load accepts moved. The
sixteen direct pins of the city and the two of the wilderness (`WorldGeneratorFingerprintTest`), the
mesher's fingerprints and the determinism tests pass unchanged on every built revision.

**A wider comparison** than the pins ran 0.9.1's classes (`2f78150`) beside this milestone's last
code revision, `341b841`, with one program (`build/v092-m03c/diff/GeneratedWorlds.java`) that
digests what each generates. For the seeds 20260731, −4242, 7 and 991 it covered the 49 regions
round the spawn: 15,968 buildings with every fixture, the first roll of each of their 319,197
containers, 3,011 encounter anchors, 282 survivor sites with their compounds, 769 wrecks, the growth
sites, routes and district surfaces, and 1,808 generated chunks a seed (blocks, heights and
moisture); then 1,280 chunks of the wilderness for each seed. Every digest is equal.

### Native evidence

Seed 20260731, 1280 × 720, on the owner's host; each run in its own data directory
`build/qa/v092-m03-<phase>-<part>` (`build/v092-m03c/native.sh`; summary in
`build/v092-m03c/native-summary.txt`). The 0.9.1 side ran from the `v0.9.1` worktree
(`build/v092-m02-v091`, `2f78150`), this side from a revision with the tree of `c323d26`,
before the leftovers and the texts. `route` is the default-path frontend route in two launches
(`VEYLON_FRONTEND=route`, then `route-load`), `missions` the urban mission tour
(`VEYLON_SCENE=urban_missions`, Survival).

| Run | 0.9.1 | This side | This side again (control) | 0.9.1 again |
| --- | --- | --- | --- | --- |
| Route, Survival | 33 + 15 s | 23 + 13 s | 24 + 12 s | 23 + 12 s |
| Route, Creative | 22 + 11 s | 23 + 14 s | 22 + 11 s | — |
| Mission tour | 132 s | 134 s | 136 s | 138 s |

Every run exited 0, printed `pass=true` and `glGetError=0`, and wrote its captures (15 and 7 for the
route's launches, 15 for the tour). The tour's planned line, which names every place, person and
part of the relay's missions, is the same text on both revisions.

The captures, compared pixel by pixel (pixels that differ by more than 8 of 255 in a channel): the
title, NEW FRONTIER with the city and with the wilderness, the slot picker and the loading card are
identical. The captures of a world in play differ by timing, and as much between two runs of 0.9.1
as between 0.9.1 and this side:

| Capture | 0.9.1 against itself | This side against the nearer 0.9.1 run |
| --- | ---: | ---: |
| Route: the refuge / the search | 1.7 % / 0.02 % | 0.4 % / 0.06 % |
| Route: the map / after the save | 1.6 % / 11.8 % | 0.3 % / 1.7 % |
| Route: the death card (falling camera) | 50.7 % | 6.8 % |
| Tour: the people below / the warden's codes | 23.9 % / 18.7 % | 4.8 % / 1.3 % |
| Tour: the other thirteen captures | 0.0–1.6 % | 0.0–1.3 % |

What moves is animation and the camera of a walk timed by frames: weather, breathing people, swaying
plants and a step more or less. The binding proof of identical generation is the guard, the pins and
the comparison above.

**The last code revision, `341b841`,** ran the routes and the tour again after steps 7 to 9, and
with them the scenes whose staging those steps changed (`build/v092-m03c/native-final.sh`; data
directories `build/qa/v092-m03-final-<part>`, summary in `build/v092-m03c/native-final.txt`). Every
launch exited 0 with `pass=true`, `glGetError=0` and no KHR_debug error:

| Run | Time | What it shows |
| --- | --- | --- |
| Route, Survival / Creative | 21 + 10 s / 19 + 10 s | 15 and 7 captures each: title, new city, refuge, save, death and F9, then a load in a second launch |
| Mission tour | 127 s | 15 captures; its planned line is 0.9.1's |
| `urban_loot` | 17 s | 5 captures; a kitchen is searched, and taking from an owned cupboard costs reputation |
| `urban_infected_street`, `urban_infected_apartment` | 20 s each | 6 captures each; the dead stay dead over a save |
| `urban_navigation` | 87 s | 7 captures; the pursuer reaches both floors and gives up when it loses its target |
| `urban_slice` | 177 s | 16 captures; six searches, one fight, a barred door, a craft, a load and three revisits in 278 game minutes |

The title, NEW FRONTIER with both worlds, the slot picker and the loading card of a new world are
again identical to 0.9.1's, pixel by pixel. The captures of a world in play stay within what two
runs of one revision differ by: the death card 48.8 %, a flying camera 25.6 % (23.0 % between two
runs of this side), every other capture of the routes and, against the nearer run, of the tour at
most 7.8 %.

### Findings

- **B20, a QA scene that could not pass on the city** (DESIGN §9; `f946ca7`). `urban_loot`,
  documented as a scene of the default city, took one item from slot 0 of the first cupboard; the
  city's content leaves some cupboards empty and slot 0 free. Moving the tests' loot fixture showed
  it.
- **B21, a diagnostic that allowed too much** (DESIGN §9; `3748bf1`). `CityPlanDiagnostics` accepted
  two open superblocks in every region where three districts plan one.
- **The retarget lost checks.** The suites before and after it were compared by assertion and by
  coverage, and nine rules of the city that only a pinned digest or nothing still covered came back
  as tests: where a survivor without a usable home wakes, the walkable street network round the
  spawn, the solid fill below the streets, the guards of clinics and security posts, a flat's
  furnishing bounds, the pry tools of the starter block, what a conversation refuses, and what the
  wilderness answers when city furniture stands in it or the HUD asks for a mission. The last two
  had been proven only by worlds of the retired generators.
- **Racks in the floor drawing.** `BuildingPlanDiagnostics` drew a warehouse's racks as empty floor
  between `ce3fdfe` and `80c52ed`, because it asked for template 5, which no finished building
  carries. The drawing is a diagnostic; no player sees it.
- **Printed texts that changed:** the refusals and diagnostics of step 7, and the plan report, which
  no longer prints `layout=9`. No player reads any of them in play; a refused save names the city
  now.

### Changed paths

- Production (186 files, +1,432 −2,507): 67 files of `world/urban`, then the save sections (16),
  `settlement` (11), `ui` and `ai` (8 each), `entity` (7), `world` (5) and the root package's
  systems and QA scenes. New: `world/urban/UrbanDomains.java`; deleted:
  `world/urban/UrbanPlaceholderTerrain.java`. Production went from 107,300 lines at 02 to 106,225.
- Tests (144 files, +1,591 −2,703). New: `WildernessFurnitureTest`; deleted:
  `save/UrbanCivicSaveTest`. The number of `@Test` methods went from 1,706 to 1,657.
- `build.gradle` (the performance task's comment).
- Documents: `docs/ARCHITECTURE.md`, `docs/DEVELOPING.md`, `docs/graphics/HUD_VALIDATION.md`, the
  urban records' `BUILDING_PLANS`, `DECISIONS` and `DESIGN`, the save skill, this file and the 0.9.2
  DESIGN.
- Ignored by Git: the evidence and scripts in `build/v092-m03/`, `build/v092-m03b/`,
  `build/v092-m03c/` and `build/v092-tools/`, the data directories `build/qa/v092-m03-*`, the
  worktrees named `build/v092-m0*` and the pack's status line for 03.

### Validation

In Git Bash with `JAVA_HOME` set to `build/tools/jdk25/jdk-25.0.4.1+1`; every row ran on the
revision it names. "Focused" is `build/v092-tools/jtest.sh`, which compiles a checkout with javac
and runs the named classes with JUnit; each commit's message names its own checks.

| Revision | Check | Result |
| --- | --- | --- |
| `7ebb2af` to `b24a1ba` | the classes each commit moves, and after the last retarget `./gradlew.bat build --console=plain` | passed as each message says; BUILD SUCCESSFUL in 4m 31s |
| `2accaaa` | `./gradlew.bat build --console=plain` | BUILD SUCCESSFUL in 5m 34s |
| `3141472` | the same build | BUILD SUCCESSFUL in 5m 37s |
| `3753661` | the same build | BUILD SUCCESSFUL in 5m 7s: 2,467 tests in 344 classes, 2 skipped (both need symbolic links, which this host refuses) |
| `ce3fdfe`, `1f39825`, `2c7b1ce`, `c323d26` | the same build on each | BUILD SUCCESSFUL in 6m 6s, 5m 13s, 4m 46s and 5m 34s: 2,463 tests in 344 classes, 2 skipped as above |
| the texts (`72b4b0f` to `555d4f5`) | a comparison of the Java tokens before and after: the 149 files of `57de4e9` differ in comments only, the 65 test files in names, messages and labels only; focused on 7 and 70 classes (the save package, every QA scene test, the planners, the guard and the pins) | 25 and 285 tests passed |
| the leftovers and the restored tests (`3c909c7` to `341b841`) | focused on each commit, always with `SaveEpochGuardTest`, `WorldGeneratorFingerprintTest`, `ChunkMesherFingerprintTest` and `WorldSeedDeterminismTest`; the first eighteen compiled one by one again in a second pass that read every diff | passed; the numbers are in the messages |
| `341b841` | `./gradlew.bat build --console=plain` | BUILD SUCCESSFUL in 5m 45s: 2,474 tests in 345 classes, 2 skipped as above; Javadoc and doclint passed |
| `341b841` | `build/v092-m03c/diff/compare.sh`, the comparison with 0.9.1 above | 8 worlds equal |
| `b3b4444` | every relative link and anchor of the repository's Markdown files; `git diff --check` | 256 checked, 0 broken; clean |

Between 02 and this revision 138 test methods went by name (the tests of the retired generators and
of their differences, and renames) and 89 came. A first full build before the last code revision
failed one test: a restored check called a mission event in the wilderness that another commit had
just freed of a guard no caller needs; the call went from the test. After the code, `graphify update
. --no-cluster` and `graphify cluster-only . --no-viz --no-label` rebuilt the graph: 13,001 nodes,
54,501 edges. Not run: the performance tasks, which 06 measures on both sides, and the packaged
builds (05 and 08).

### Commits

| Commit | Subject |
| --- | --- |
| `1ffe8d0` | test(world): pin every fingerprint of the city directly |
| `7ebb2af` | test(urban): build the utility arena on the city |
| `77b8be3` | test(urban): build the refuge arena on the city |
| `def2992` | test(urban): build the compound arena on the city |
| `05d31a6` | test(urban): build the survivor arena on the city |
| `016ff63` | test(urban): build the ecology arena on the city |
| `cdc86f7` | test(urban): build the encounter arena and the slice run on the city |
| `f946ca7` | fix(qa): take loot from what the city's cupboards really hold |
| `2d20898` | test(urban): build the loot fixture on the city |
| `943aa7f` | test(urban): build the fixture arena on the city |
| `26d1df7` | test(qa): play the city's scenes on the city and refuse the wilderness |
| `468eb78` | test(save): prove the city's sections on the city alone |
| `849b7e4` | test(world): generate the city in the generation tests |
| `21a5613` | test(urban): play the gameplay tests in the city |
| `b24a1ba` | test(world): retire the fingerprint pins of generators 4-19 |
| `2accaaa` | refactor(world): build generator 20 as the only city |
| `3141472` | refactor(urban): collapse the city's layout predicates |
| `3753661` | refactor(urban): roll only the city's content revision |
| `ce3fdfe` | refactor(urban): plan buildings and regions only as the city does |
| `1f39825` | refactor(urban): plan encounters only by the city's catalogue |
| `2c7b1ce` | refactor(urban): name the city's hash inputs as fixed domains |
| `c323d26` | refactor(world): remove the retired city generators |
| `72b4b0f` | refactor(urban): name the city in refusals and diagnostics |
| `57de4e9` | docs(urban): describe one city in the source comments |
| `ae47e52` | test(urban): name the tests after the city they play |
| `ff9dcd7` | docs(architecture): describe the one city |
| `637fa0d` | docs(developing): drop the retired generators from the guides |
| `555d4f5` | docs(urban): mark the retired generators as history |
| `3c909c7` | refactor(urban): drop constants and a field nothing reads |
| `cbeeb0b` | refactor(urban): plan the starter block in one step |
| `5a6fc07` | refactor(urban): plan routes and budgets only with compound claims |
| `80c52ed` | refactor(urban): record the city's one template, content and catalogue |
| `fee542c` | refactor(urban): let the street lattice name its own hash domain |
| `e80349f` | refactor(urban): decide a planned surface's block in one place |
| `4a5fe26` | refactor(urban): remove city code that was dead before 0.9.2 |
| `df24ae3` | refactor(urban): name two city conditions for what they mean now |
| `3748bf1` | fix(urban): check each district's own limit of open superblocks |
| `48c37b3` | refactor(ui): remove city texts and markers that cannot show |
| `45494ea` | refactor(save): write the city's sections without asking for each |
| `1ec11fb` | refactor(crafting): keep one recipe list for the city |
| `cf1097a` | test(urban): drop generator arguments that are always the city |
| `48dd270` | refactor(entity): remove members that were already unused before 0.9.2 |
| `25d0702` | refactor(urban): name the city spawn for the refuge it uses |
| `624356a` | refactor(qa): refuse the wilderness once for the apartment scenes |
| `c867256` | docs(urban): set two stranded comments right |
| `2500b78` | docs(save): describe what today's readers do with a save |
| `a8ec371` | test(urban): restore the city checks the retarget dropped |
| `ddfaa7f` | test(world): cover what the wilderness answers for city things |
| `7cb2412` | refactor: drop imports nothing uses |
| `fede658` | fix(urban): skip the starter threat search for the shop and refuge |
| `d05467d` | refactor(urban): drop city checks where the city is certain |
| `14bc5a6` | refactor(urban): ask about the starter block only where it can occur |
| `f5c4e88` | refactor(urban): remove two parameters no code reads |
| `0dab8f6` | refactor(urban): lay a canal's lower water once |
| `d1d7131` | docs(urban): name the passes that replace a surface's block |
| `8a726b1` | docs(urban): say that a load only checks the content revision |
| `a48f38c` | refactor(save): write discoveries and visits without asking |
| `3a88f63` | test(save): name the withered Veilmaw's tombstone for what it is |
| `4e527e7` | refactor(qa): pick the slice's apartment by one question |
| `b686c10` | refactor(qa): stop asking three staged scenes for the city |
| `becaf93` | refactor(urban): drop city tests where a city is proven |
| `9aca689` | refactor(ai): plan a Breacher's route without asking for a city |
| `2631a07` | test(world): drop two leftovers of the generator loops |
| `f50d2c9` | test(urban): start city sessions through the arena's short form |
| `341b841` | refactor(urban): remove unread leftovers older than 0.9.2 |
| `b3b4444` | docs(urban): state the slice's apartment and the census bounds as they are |
| `14cc31d` | docs(roadmap): record milestone 03 of 0.9.2 |

No commit carries a co-author line. At the owner's request they are pushed to `origin/main`.

### Limitations and pending gates

- **Q-01 is still open** (DESIGN §11): a build of `main` refuses 0.9.1's saves.
- The side-by-side runs with 0.9.1 were made before steps 7 to 9. The last code revision ran the
  same routes and tour again and passed the comparison of what the two versions generate.
- DESIGN's inventory keeps its source line numbers of `2f78150`; the code they name is gone or
  moved.
- About seventy unread members outside the city code, older than 0.9.2, were seen and left alone:
  removing them is not part of the retirement.

### Next: milestone 04

04 gives the two worlds a kind instead of a generator number and turns the pins into current-version
regression pins (DESIGN §6). 04 must record this records commit's hash in the table above.
`generation.*`, `enums` and `layout.*` stay at the values above; only `loadable` may move.

## Milestone 04 — World kinds and generation pins

**Status:** complete on 2026-12-24. **Base:** `main` at `14cc31d`, milestone 03's records commit,
equal to the remote `main`.

### What was done

1. **Two kinds instead of numbers** (`a4f41be`). `world/WorldKind.java` names the two worlds, `CITY`
   and `WILDERNESS`, and is the one place that maps them to the ids a save's header keeps, 20 and 3,
   and back (`storedId`, `ofStoredId`). Callers make a world of a kind (`new World(seed, kind)`,
   `Game.newWorld(seed, fresh, kind, mode)`) and ask `World.kind` or `World.isUrban()` which one it
   is. The five generator constants, `isUrbanGenerator`, `isSupportedGenerator` and
   `World.generatorVersion` are gone, and `UrbanWorldState`, which is the city's own, takes only the
   seed.
2. **The frontend carries the kind.** NEW FRONTIER's tabs, the slot picker and the pause menu's
   world line take a `WorldKind`; `FrontendController.generatorFor`, which translated between a flag
   and a generator number, is gone. No text a player reads changed.
3. **Refusals.** A save that names any other id is refused before the live world is touched, as
   before; the diagnostic says "no world has the stored id 12" where it said "unsupported world
   generator version 12". The player still reads the same line about a damaged save. A missing kind
   is refused before the reset.
4. **QA output.** Runs print `world=city` or `world=wilderness` where they printed `generator=20` or
   `generator=3`. `VEYLON_GENERATOR` and its values stay (D-15).
5. **The pins are the current version's** (`33935fd`). `WorldGeneratorFingerprintTest` holds one
   table for each world, sixteen kinds for the city and two for the wilderness, and both fail with
   one message: a change that was not meant to alter the output is a bug; one that was re-records
   the pins and, once a release has shipped the current epoch, raises it, which `SaveEpochGuardTest`
   demands. No recorded value changed.
6. **Budgets** (`3d4e593`). `OrchestratorSizeTest` holds `World` for the first time (920 lines; 863
   now) and `WorldGenerator` (1,200; 1,135) and `SaveSystem` (1,300; 1,227) near the size the
   retirement left them.
7. **Documents** (`68b35c2`). ARCHITECTURE names the kinds in world creation, the header, the guard
   and the extension points; DEVELOPING gains [What a world
   generates](../../DEVELOPING.md#what-a-world-generates), the steps for changing what a world
   makes; the save skill and the changelog follow.

### Where this differs from the plan

- **`loadable` was recorded again**, as D-12 allows: it digests "3 wilderness 20 city(17/7/4)" now,
  the ids with the kinds they name, instead of the ids alone.
- **`UrbanGeneratorDispatchTest` became `WorldKindTest`**: which numbers dispatch where is no longer
  a question; that the two ids are 20 and 3, that every other id names no world and that each kind
  makes its own world still is.
- The city's constant layout number (17) stays in `UrbanWorldState.layoutRevision()`, which
  `urban.meta` writes and checks; it is a save byte (D-10), not a way to ask for a world.

### Identity (D-12)

`enums`, `generation.city`, `generation.wilderness`, `layout.city` and `layout.wilderness` keep the
values of milestone 03's table on every commit; `loadable` went from `45da348e` to `3058e7fa`. All
eighteen pins pass unchanged. The comparison of milestone 03 (`build/v092-m03c/diff/compare.sh`) ran
on this milestone's code beside 0.9.1's: four cities and four wildernesses, every digest equal.

### Native evidence

Seed 20261127, 1280 × 720, on `3d4e593`'s tree, each case in its own data directory
`build/qa/v092-m04-<case>` that also held a genuine 0.9.0 save as `saves/veylon.sav`
(`build/v092-m04/native.sh`; summary in `build/v092-m04-native/summary.txt`). The route is 0.9.1's
release scenario played with real keys: a world from NEW FRONTIER on a typed seed in slot 1, an
autosave, a second world on an offered seed in slot 2 saved with F5, both loaded, the older save
refused; then a second launch that loads both slots, and a third in a copy that damages slot 2 and
restores its backup.

| Case | Route / relaunch / restore | Captures |
| --- | --- | --- |
| City, Survival | 39 / 11 / 9 s | 21 + 4 + 3 |
| City, Creative | 35 / 11 / 9 s | 21 + 4 + 3 |
| Wilderness, Survival | 31 / 11 / 9 s | 20 + 4 + 3 |
| Wilderness, Creative | 30 / 11 / 8 s | 20 + 4 + 3 |

All twelve launches exited 0 with `pass=true`, `glGetError=0` and `khrErrors=0`, and
`saves/veylon.sav` kept its bytes in every directory. The routes check `World.kind`, the mode, the
seed and the slot themselves; the captures of the slot picker and the pause menu name the world as
before.

### Changed paths

- Production: 34 files, +231 −229. New: `world/WorldKind.java`. `World` went from 909 lines to 863.
- Tests: 229 files, +992 −960, nearly all of them `World.GEN_CAVE_IDENTITIES` and
  `World.GEN_URBAN_ECONOMY` becoming a `WorldKind`. New: `WorldKindTest`, from
  `UrbanGeneratorDispatchTest`.
- Documents: `docs/ARCHITECTURE.md`, `docs/DEVELOPING.md`, the save skill, `CHANGELOG.md`, this
  file.
- Ignored by Git: the evidence and scripts in `build/v092-m04/` and `build/v092-m04-native/`, the
  data directories `build/qa/v092-m04-*` and the pack's status line for 04.

### Validation

| Revision | Check | Result |
| --- | --- | --- |
| `a4f41be` | `./gradlew.bat build --console=plain` | BUILD SUCCESSFUL in 5m 44s: 2,475 tests in 345 classes, 2 skipped (both need symbolic links, which this host refuses); Javadoc and doclint passed |
| `33935fd` | `SaveEpochGuardTest`, `WorldGeneratorFingerprintTest`, `ChunkMesherFingerprintTest`, `WorldSeedDeterminismTest`, `RoofOpeningFallbackTest`, `WorldKindTest` | 22 tests passed |
| `3d4e593` | `OrchestratorSizeTest`, `SaveEpochGuardTest`, `WorldGeneratorFingerprintTest`, `WorldKindTest` | 15 tests passed |
| `3d4e593` | `build/v092-m03c/diff/compare.sh`, the comparison with 0.9.1 above | 8 worlds equal |
| `68b35c2` | `./gradlew.bat build --console=plain` | BUILD SUCCESSFUL in 6m 5s: 2,474 tests in 345 classes, 2 skipped as above; the pins' three test methods became two |
| `68b35c2` | every relative link and anchor of the repository's Markdown files; `git diff --check` | 258 checked, 0 broken; clean |

### Commits

| Commit | Subject |
| --- | --- |
| `a4f41be` | refactor(world): name the two worlds instead of numbering their generators |
| `33935fd` | test(world): say what to do when a generation pin moves |
| `3d4e593` | test(qa): hold the world classes and SaveSystem near their new size |
| `68b35c2` | docs(world): describe the two world kinds and how to change what one makes |
| `bd91810` | docs(roadmap): record milestone 04 of 0.9.2 |

No commit carries a co-author line. At the owner's request they are pushed to `origin/main`.

### Limitations and pending gates

- **Q-01 is still open** (DESIGN §11): a build of `main` refuses 0.9.1's saves.
- The urban records and the plans before 0.9.2 name the retired constants; they are history and say
  so.

### Next: milestone 05

05 moves the QA tooling out of the shipped classes (DESIGN §7). It must record this records commit's
hash in the table above. Generation, the save layout and the guard's six inputs stay as they are.

## Milestone 05 — QA tooling out of the shipped game

**Status:** complete on 2026-12-24. **Base:** `main` at `896c456`: milestone 04's records commit
`bd91810`, the first six commits of milestone 06 (which only measure and speed up the planners) and
the owner's answer to Q-01.

### What was done

1. **The smoke has its own classes** (`d42f4ec`). `ReleaseSmoke` holds the release smoke's phases,
   gates, statistics, audio probe, fortress approach and report, and `SmokeFlight` its Creative
   flight. They were part of `QaHarness`, `CreativeQaScenes` and `AutomatedRunDriver`. The smoke is
   constructed only when `VEYLON_SMOKE` is set.
2. **One contact** (`8b63d0f`). `Game` talks to `AutomatedRunDriver` alone, which owns the order of
   every call inside a frame. `SettingsOverrides` applies the settings variables any run reads, and
   `FrontendCaptures` opens the pinned screens.
3. **The QA source set** (`fc583ed`). `src/qa/java` holds the scenes, tours, tour plans and frontend
   routes, in the package `com.veylon` as before (D-17): 47 classes moved unchanged, and `QaHarness`
   and `CreativeQaScenes` moved without the parts the smoke needs. The game knows one
   package-private interface, `QaTools`, whose provider `QaToolkit` is found through `ServiceLoader`
   once, when a session is configured; the shipped game has none and runs with `QaTools.NONE`.
   `gradlew runQa` starts the game with the QA classes and an isolated data directory
   (`build/qa/session` unless `-PveylonDataDir` names one). `run` starts what players get, and stops
   with a pointer to `runQa` when a QA-only variable is set.
4. **The plan diagnostics moved too** (`a68090c`): `CityPlanDiagnostics` and
   `BuildingPlanDiagnostics` are developer commands no player runs.
5. **Checks.** `checkShippedJars`, part of `releaseArtifacts`, fails when a JAR holds any file of
   the QA source set, and `qaJavadoc`, part of `check`, applies doclint to it. `QaToolsTest` and
   `ShippedSourcesTest` (`41a684f`) prove that the provider is found on the tests' class path, that
   a game without it drops a scene or screen before anything is decided from them, and that no class
   of `src/main` is named like a QA class. `QaToolsTest` also holds the variables `run` refuses to
   the ones the game ignores (`6d6a59e`).
6. **Documents.** DEVELOPING separates the variables the shipped game reads from the QA-only ones
   and describes `runQa`, how to add a scene and the diagnostics' commands; ARCHITECTURE has a
   section on the source sets and the seam; README, AGENTS, HUD_VALIDATION, the performance record
   and two skills name `runQa` where they named `run`.
7. **A repair found on the way** (`27b6a23`). Seventeen scene names (`phase4`, `verticalslice`,
   `held_cycle`, `ui_cycle`, `screens` and the twelve `held_*`) had ended with an exception while
   they were staged since the Veilmaw joined the species, because their lineup had poses for six.
   The lineup names its six species now, and `ShowcaseQaSceneTest` stages all seventeen (DESIGN B22).
8. **Q-01 is answered.** On 2026-12-24 the owner decided that 0.9.1's saves need not open, so epoch
   2 stays (DESIGN D-11 and §11).

### Where this differs from the plan

- **`VEYLON_AUDIO_QA` stays in the shipped smoke**, against DESIGN §7, which counted it among the QA
  variables: it is a few lines of the smoke's own schedule that a packaged build can prove, and
  moving it would have given the seam hooks for nothing else.
- **A QA variable is ignored, not refused, in the shipped game.** It prints one line that names the
  variables and `runQa`. The Gradle task `run` refuses them instead, because a recorded command
  would otherwise open an ordinary session on the checkout's own saves.
- **`VEYLON_SMOKE` together with `VEYLON_SCENE=creative_flight`** counted two flights in one place;
  the smoke and the scene have a flight each now. No documented run combines them.

### What ships

| | Before (`15bbca4`) | After (`c0861e9`) |
| --- | ---: | ---: |
| Classes in `veylon-0.9.1.jar` | 996, of them 268 QA | 734, of them no QA class |
| Thin JAR | 3,199,878 bytes | 2,468,830 bytes |
| Fat JAR | 9,552,419 bytes | 8,821,371 bytes |
| Windows app ZIP | 56,907,786 bytes | 56,205,043 bytes |
| Lines in `src/main/java` | 106,490 in 437 files | 88,099 in 390 files |
| `Game` | 992 lines | 986 |
| `AutomatedRunDriver` | 393 lines | 337 |
| `QaHarness` | 1,425 lines, shipped | 1,049, in `src/qa/java` |
| `ReleaseSmoke` and `SmokeFlight` | in the two above | 447 and 162 |

### Native evidence

Fourteen launches ran before the move (`15bbca4`, task `run`) and again after it (`c0861e9`, task
`runQa`), on seed 20260731 at 1280×720, each in its own directory under `build/qa/`. They reach the
QA classes that no headless test stages. Every launch exited 0 with `glGetError=0` and
`khrErrors=0`, wrote the same captures on both sides and printed the same report lines, apart from
times, positions in motion and paths.

| Launches | What they play | Captures, pixels that differ by more than 8 of 255 |
| --- | --- | --- |
| `route`, `route-load` and `route` in Creative | The default path from the title over two launches: title, NEW FRONTIER, the slot picker, the refuge, a search, F5, death, F9, the pause menu, a relaunch and LOAD (`pass=true` three times) | Title, NEW FRONTIER with each world and mode, and the loading card: none. The world in play: see below |
| `options`, `loading`, `catalog-search`, `worldcontrols-held` | The pinned screens | None; 130 pixels; 32 pixels; none |
| `urban_navigation` | A pursuer on two floors and in the basement (`pass=true`) | 0.01–0.02 % at 24, 54 and 84 s; at 2 and 12 s the camera is turning |
| `day`, `vfx_mining`, `molotov_tree`, `death_ragdoll_sequence` | Wilderness scenes | 0.5 %; 1.8 %; 0.3–6.2 % (flames); 0.1–0.2 % |
| `creative_flight` | 28 s of Creative flight | In motion; no unloaded chunk entered, 9 frames with a hole ahead on both sides |

The first runs before the move shared the machine with a full build, so `route`, `options` and
`urban_navigation` ran once more on both sides. The repeated old run and the new ones differ
by about one per cent at most in every capture of the route but the death card (up to 20) and in all
of `urban_navigation` but its turning camera (up to 6), while two runs of the same old build differ
by up to 16 per cent in the route, 54 on the death card and 39 in the turn. The `options` captures are
equal; in the first one the mouse pointer lay on another row.

Six of the seventeen repaired scenes were played too (`phase4`, `verticalslice`, `held_cycle`,
`ui_cycle`, `screens`, `held_musket`): 12 captures with the lineup in place, 0 GL and 0 KHR errors.
Before the repair they ended before the first frame.

The Windows archive, unpacked:

| Launch | Result |
| --- | --- |
| Smoke, fat JAR, city | Passed: save and load, 882.2 FPS, 0 GL and 0 KHR errors |
| Smoke, `Veylon.exe`, city | Passed, 899.7 FPS |
| Smoke, `Veylon.exe`, wilderness with its fortress approach | Passed, 961.0 FPS |
| Smoke, `Veylon.exe`, with `VEYLON_SCENE`, `VEYLON_FRONTEND` and `VEYLON_QA_SET_OPTIONS` set | Passed, 783.2 FPS; one line named the three as ignored |
| `Veylon.exe` with `VEYLON_SCENE=pinefog` and `VEYLON_SHOT=3` | The line, then an ordinary new city, captured as `shot_3s` |

The frame rates were taken beside other builds and native runs; they show only that the gate passed.

### Changed paths

- Production (`src/main/java`): 437 files became 390. New: `QaTools`, `ReleaseSmoke`, `SmokeFlight`,
  `SettingsOverrides`. Changed: `Game`, `AutomatedRunDriver`, `FrontendController`, and a comment in
  `DistrictOverlays`.
- QA (`src/qa`): 53 classes with 18,778 lines and the service file. New: `QaToolkit` and
  `FrontendCaptures`; the other 51 came from `src/main/java`.
- Tests: 11 files, +377 −46. New: `QaToolsTest`, `ShippedSourcesTest`, `ShowcaseQaSceneTest`. No
  test method was removed or renamed.
- Build: `build.gradle` (the source set, `runQa`, `qaJavadoc`, `checkShippedJars`, the refusal of
  `run`).
- Documents: README, CHANGELOG, AGENTS, `docs/ARCHITECTURE.md`, `docs/DEVELOPING.md`,
  `docs/PERFORMANCE_BENCHMARKS.md`, `docs/graphics/HUD_VALIDATION.md`, four pages of
  `docs/engineering/`, two of `docs/urban-survival/`, the performance and release skills, DESIGN (§7
  and B22) and this file.
- Ignored by Git: the evidence in `build/v092-m05/` and `build/v092-m05-after-package/`, the data
  directories `build/qa/v092-m05-*`, the refreshed `graphify-out/` and the pack's status line for
  05.

### Validation

| Revision | Check | Result |
| --- | --- | --- |
| `d42f4ec` | every `*Qa*Test` and `*Creative*Test`, `OrchestratorSizeTest`, `GameModeModelTest`, `SpeciesRestTest` | 224 tests in 43 classes passed |
| `8b63d0f` | the same with the routing, settings, seed and selector tests | 294 tests in 59 classes passed |
| `fc583ed` | the same with `SaveEpochGuardTest`; `javadoc`, `qaJavadoc`, `checkShippedJars`; `run` with `VEYLON_SCENE=day` | 273 tests in 54 classes passed; the tasks passed; `run` stopped with its message |
| `a68090c` | every test that uses the plan diagnostics; `BuildingPlanDiagnostics` from the command line | 57 tests in 15 classes passed; it printed its plans |
| `27b6a23` | `ShowcaseQaSceneTest`, `SpeciesRestTest`, `OrchestratorSizeTest`, `ShippedSourcesTest`, every `*Qa*Test` | 93 tests in 30 classes passed; the two new tests failed before the fix |
| `c0861e9` | `./gradlew.bat releaseArtifacts --rerun-tasks --console=plain` | BUILD SUCCESSFUL in 5m 53s: 2,495 tests in 350 classes, 2 skipped (both need symbolic links, which this host refuses); Javadoc and doclint of both source sets passed; neither JAR holds one of the 271 QA files |
| `c0861e9` | the Windows archive, checked as the release workflow checks it | the executable, the bundled runtime 25.0.4.1, the Windows natives and the launcher's options are there; its JAR is the one checked above |
| `41a684f` | an independent review: the start and frame order, bytecode and headless differential runs of the shipped game, of every scene name (158 sessions), whole tours and routes before and after the move | no difference but the one named above and the 17 repaired scenes |
| the records commit | every relative link and anchor of the repository's Markdown files; `git diff --check` | 267 checked, 0 broken; clean |

### Commits

| Commit | Subject |
| --- | --- |
| `d42f4ec` | refactor(smoke): give the release smoke its own classes |
| `8b63d0f` | refactor(automation): let Game reach its automated sessions through the driver |
| `fc583ed` | feat(qa): move the QA scenes and routes out of the shipped game |
| `a68090c` | refactor(urban): move the plan diagnostics to the QA source set |
| `41a684f` | test(qa): pin what the shipped game does without its QA tools |
| `27b6a23` | fix(qa): stage the model lineup again since the Veilmaw |
| `6d6a59e` | test(build): hold the variables run refuses to the ones the game ignores |
| `d7125ec` | docs(qa): describe the QA source set and its launcher |
| `c102535` | docs(agents): point native QA to runQa and the QA source set |
| `c0861e9` | docs(engineering): say how to repeat two recorded QA scenes |
| `8cfaa9e` | docs(roadmap): record milestone 05 of 0.9.2 |

No commit carries a co-author line. At the owner's request they are pushed to `origin/main`.

### Limitations and pending gates

- The macOS packages are built and checked by the release workflow only; `checkShippedJars` runs
  there too, inside `releaseArtifacts`.
- Commands in the records of past milestones and releases still say `run`; `run` now answers them
  with a pointer to `runQa`.

### Next: milestone 06

06 removes the planning spikes of travel and the growth of saves (its first six commits are on
`main` already). Nothing a new world generates and no byte of a save may change.

## Milestone 06 — Smooth travel and faster saves

**Status:** complete on 2026-12-24. **Base:** the instruments and one planner change (`4aa75e9` to
`15bbca4`) on milestone 04's records commit `bd91810`, everything else on milestone 05's, `8cfaa9e`.

### What was done

1. **Instruments first** (`b9f0ef8`, `ec93dd2`, `06ac70a`, `281ab13`, `15bbca4`, `85ea4d5`,
   `d4bfcc3`). A city counts the plans it builds, the scheduler counts and times its medium and slow
   ticks, the native performance tour and `cityPerformanceTest` report both, and
   `CityJourneyOutcomeTest` records who appears when on five journeys, so that a change of outcome
   fails.
2. **Cheaper answers** (`4aa75e9`, `29ce190`, `0bfd87d`, `6af1fa6`, `85d4f2d`). A building's moves
   are read from its cells' parts. A column's district, a region's threat budget and the relay's
   roof come from what the region's map and route catalogue already know: the relay takes one or two
   buildings where it took 23 to 31, and it is planned as the world is made, not in the first second
   of play.
3. **Only what is near** (`1b237f6`, `9dea5e1`, `9458963`). The slow tick asked nine regions for
   their survivor sites and measured the distance afterwards; it measures first now, and so does the
   encounter scan. Entering a region had planned those up to 256 blocks away, which was the recorded
   23–34 ms tick.
4. **Planning ahead** (`1baf75e`, `d98d4a3`, `e86a33e`, `04579bd`). `LookAhead` is a small queue
   that knows no city: a source looks at the travel window, the streamed square plus four rows of
   chunks ahead, and offers units of planning work. Each frame ends by doing some of them for one
   millisecond, the first whatever the time, unless the frame was already long. `CityLookAhead` is
   the first source; 0.9.3's kinds of plan join as further kinds or sources without a change to the
   queue. 256 units wait at most, 1,024 are started for one window, and the queue is in
   `RuntimeBudgetSnapshot`.
5. **Saves that plan nothing** (`cff97e8`, `273bd42`, `4e09aa0`). A city save checks every record
   that names a place against the plans before it replaces the last good save (urban D-250). It
   still does, but the few numbers it compares with are kept after the plans are gone (`PlanFacts`):
   only a planner's answer is ever kept, never a record's, so a record that went wrong afterwards
   still refuses the save.
6. **Loads that plan once** (`759a1a2`, `6738819`, `dc6b875`). F9 reads a save twice, first into a
   throwaway game; the second pass takes over the first one's plans. The places a save names are
   planned region by region, so that no plan is dropped and built again.
7. **What four reviews found**, fixed before the merge (`3df43e3` to `49efeaa`). A crafted save
   could make the load plan places its reader would refuse; a kind of plan larger than its cache
   could keep the queue busy for ever; at wide render distances the queue held back while the view
   itself lacked plans; and four rules had no test that failed without them. Each has one now.

### Why nothing else changed

A plan is a function of the seed and its key. The queue asks for it through the accessor its later
user calls, draws no random number, generates no chunk and writes no ledger, and no game code may
ask whether a plan is there. So the clock decides when a plan is built and never what it is. The
guard's six inputs, the eighteen generation pins and the outcome record of `15bbca4` are unchanged.
One review compared this code with `15bbca4` over 12 seeds and 65 regions each, 45 played journeys,
16,200 slow ticks and 2,780 damaged saves and records: every block, person, random stream, refusal
and save byte was equal.

### Targets

The targets come from the 60 fps frame. `cityPerformanceTest` asserts them.

| Target | Bound | Measured |
| --- | ---: | ---: |
| Slow ticks over half a frame (8.33 ms) in a journey, each tick at its fastest of three | 0 | 0 |
| The same in any single repetition, since the host may pause once | 1 | 0 |
| Whole buildings planned inside the slow ticks of a journey | 0 | 0 |
| A cold save after 8 km, median of five | one frame, 16.67 ms | 11.6–12.4 ms |
| Its growth from 1 to 8 km | × 1.5 | × 0.86–0.98 |
| A load after 8 km, into a fresh game and with F9, median of three | 250 ms | 124–139 and 143–148 ms |

### Before and after

On the owner's host with nothing else running, three runs a side in turn, on seed 20260731. "Before"
is `15bbca4` with `4aa75e9` taken back, which leaves 0.9.1's planners and the milestone's
instruments. A range is the spread of the runs; every figure and the method are in the [performance
record](../../PERFORMANCE_BENCHMARKS.md#planning-ahead-and-faster-saves-092-milestone-06-2026-12-24).

| Measure | Before | After |
| --- | ---: | ---: |
| Slowest slow tick walking and sprinting 2 km into unseen regions | 19.7–31.8 ms | 0.3–1.3 ms |
| Slowest slow tick flying 6 km straight, 2 km diagonally or 2 km with turns | 22.8–40.9 ms | 0.4–1.6 ms |
| Slow ticks over 8.33 ms in one journey | 5–17 | none in 45 journeys |
| Longest frame of a new city's first second | 52–91 ms | 2.8–10.7 ms |
| Making a new city, warm | 114–132 ms | 74–84 ms |
| Save after 8 km, its places left long ago | 136–170 ms | 11.6–12.4 ms |
| Load after 8 km / F9 there | 376–493 / 753–986 ms | 124–139 / 143–148 ms |
| Native, five minutes of fast travel: slowest slow tick / longest frame | 26.5 / 30.7 ms | 6.8 / 15.9 ms |
| Native F5 after that journey, the first of the process / again | 111 ms / — | 49–51 / 16 ms |
| Native F9 there | 600 ms | 148–152 ms |

```bash
./gradlew.bat cityPerformanceTest --rerun --console=plain
VEYLON_GENERATOR=urban-dev VEYLON_SEED=20260731 VEYLON_SCENE=urban_performance VEYLON_RESOLUTION=1280x720 \
  VEYLON_VSYNC=0 VEYLON_GAME_MODE=survival ./gradlew.bat runQa -PveylonDataDir=build/qa/v092-m06-perf-after
./gradlew.bat performanceTest --rerun --console=plain
```

### Where this differs from the plan

- **Loading still takes longer the more places a save names.** The plan wanted both to stop growing.
  A save does; a load, which starts without plans, still regenerates every place it names and checks
  it, because that check is what refuses a damaged or foreign save (D-250). It plans each region
  once now: after 8 km a load takes 124–139 ms where it took 376–493, and F9 143–148 ms where it
  took 753–986, but after 1 km a load takes 39–42, so it still grows about threefold.
  `cityPerformanceTest` therefore bounds a load by a quarter of a second and not by its growth.
- **The plan caches grew**, from 16 to 24 regions and from 256 to 512 buildings, about 8 MiB in all,
  because the window ahead holds about 300 buildings at render distance 10. Urban D-47 and D-247 say
  so.
- **Side rows and turns** are planned too, which builds 10–15 % more plans over a journey than the
  traveller ends up needing.

### Changed paths

- Production (`src/main/java`), 36 files. New: `world/LookAhead`, `world/TravelWindow`,
  `world/urban/CityLookAhead`, `world/urban/MoveGraph`, `world/urban/PlanCounts`,
  `world/urban/PlanFacts`, `save/UrbanLoadOrder`. Changed: `ChunkStreaming`, `Game`, `SaveSession`,
  the two bootstraps, `SimulationScheduler`, the encounter and site directors,
  `RuntimeBudgetSnapshot`, `WorldGenerator` (the cave mouths it keeps), eleven classes of
  `world/urban` and eight of `save`.
- QA: `UrbanPerformanceQaScene`.
- Tests: 25 classes and one record. New: `CityJourneyOutcomeTest` with `city-journey-outcomes.txt`,
  `LookAheadTest`, `TravelWindowTest`, `LookAheadJourneyTest`, `CityLookAheadTest`, `MoveGraphTest`,
  `EncounterAnchorsTest`, `UrbanSiteReachTest`, `PlanFactsTest`, `PlanFactsSaveTest`,
  `UrbanPlanHandOverTest`, `UrbanLoadOrderTest` and the helper `HeadlessCityFrame`.
- Documents: README, CHANGELOG, `docs/ARCHITECTURE.md`, `docs/DEVELOPING.md`,
  `docs/PERFORMANCE_BENCHMARKS.md`, DESIGN and DECISIONS of `docs/urban-survival/`, DESIGN (§8) and
  this file.
- Ignored by Git: the measurements and their scripts in `build/v092-m06/`, the data directories
  `build/qa/v092-m06-*`, the refreshed `graphify-out/` and the pack's status line for 06.

### Validation

| Revision | Check | Result |
| --- | --- | --- |
| each commit | the tests its message names; the epoch guard, the generation pins and the outcome record with every change to a planner, the queue or a save | passed |
| the tree of `91b250b` | four independent reviews: outcomes against `15bbca4`, saves and loads under damage, the queue at its limits, the documents | 17 findings, none a changed outcome; 15 fixed, one was a message's wording, one is the garbage named below |
| `2656078` | `./gradlew.bat build checkShippedJars --console=plain` | BUILD SUCCESSFUL in 3m 55s: 2,547 tests in 360 classes, 2 skipped (both need symbolic links, which this host refuses); no QA class in either JAR |
| `85ea4d5` | `cityPerformanceTest`, three times, and three times before the milestone | 7 of 7 tests passed each time |
| `2656078` | `cityPerformanceTest --rerun` with the targets asserted | 7 of 7 tests passed in 34 s |
| `85ea4d5` | `performanceTest` | nine of ten benchmarks, the rain gates and the city profile pass; the durable `save` gate fails at 5.431 ms against 2.20, this host's gap since 0.7.4 (5.255 at 0.9.1) |
| `85ea4d5`, `d4bfcc3` | the native tour, once before and twice after; `urban_autosave`, three times a side | `pass=true`, 0 GL and 0 KHR errors |
| the records commit | every relative link and anchor of the repository's Markdown files; `git diff --check` | 272 checked, 0 broken; clean |

### Commits

| Commit | Subject |
| --- | --- |
| `4aa75e9` | perf(urban): read a building's moves from its cells' parts |
| `b9f0ef8` | feat(urban): count the plans a city builds |
| `ec93dd2` | feat(simulation): count and time the medium and slow ticks |
| `06ac70a` | feat(qa): count slow ticks and long frames in the performance tour |
| `281ab13` | test(performance): measure slow ticks in travel and saves of an explored city |
| `15bbca4` | test(urban): record who appears when on five city journeys |
| `29ce190` | perf(urban): answer a column's district without planning its region |
| `9458963` | perf(urban): keep the starter site once it is planned |
| `1b237f6` | perf(settlement): ask only regions within reach for their sites |
| `0bfd87d` | perf(urban): choose a region's threat budget from its route catalogue |
| `6af1fa6` | perf(urban): plan one or two buildings for the relay, before play |
| `9dea5e1` | perf(entity): measure an encounter's distance before planning it |
| `85d4f2d` | perf(world): keep the cave mouths of the nearest regions |
| `e86a33e` | perf(urban): keep 512 building plans and 24 regions' plans |
| `1baf75e` | feat(world): add a queue that plans ahead of a traveller |
| `d98d4a3` | feat(streaming): plan the city ahead of the traveller |
| `e080841` | docs(architecture): describe planning ahead and the larger plan caches |
| `cff97e8` | perf(urban): plan a region's survivor site when it is asked for |
| `759a1a2` | perf(save): plan a city once when a load replaces a live world |
| `273bd42` | perf(save): keep what the planners say about the places a save names |
| `6738819` | perf(save): scan a loaded city's lights once |
| `4e09aa0` | perf(urban): choose the starter block's threat once a world |
| `dc6b875` | perf(save): plan a loaded city region by region |
| `8cea6af` | docs(save): record what each city section checks before a save |
| `04579bd` | perf(urban): plan a camp's building as a unit of its own |
| `0923e3a` | test(performance): time a region's survivor sites, not only the list |
| `91b250b` | docs(architecture): describe how plans, planning ahead and saves meet |
| `3df43e3` | fix(save): plan nothing for a section its reader refuses |
| `b46a865` | fix(world): stop the look-ahead when one window plans for ever |
| `a73455d` | refactor(world): let the look-ahead queue rank units by row, then order |
| `6fadae6` | refactor(urban): make a look-ahead unit without its plan fail to compile |
| `ec7c678` | perf(streaming): keep planning while the view itself lacks a plan |
| `0baa91f` | test(streaming): hold one look-ahead unit to one building |
| `e02f5a5` | test(performance): time the look-ahead in the city frame gate |
| `49efeaa` | docs(urban): record the planner and the larger plan caches |
| `85ea4d5` | feat(qa): time the look-ahead in the performance tour |
| `d4bfcc3` | feat(qa): press F5 twice at the end of the performance tour |
| `2656078` | test(performance): hold the city profile to its targets |
| `c5ba083` | docs(performance): record planning ahead and the faster saves |
| `d67341e` | docs(roadmap): record milestone 06 of 0.9.2 |

No commit carries a co-author line. At the owner's request they are pushed to `origin/main`.

### Limitations and pending gates

- The first second of a world still builds a few plans on demand, as chunks fill the view before the
  queue has run: 6 buildings on the test seed, 39–51 before.
- At render distance 10 generation plans 3–13 buildings on demand while the first wide view fills,
  at most two in a frame; with every frame long, 13–76.
- Planning allocates about 1.2 MB of short-lived arrays a building. The look-ahead's longest frames
  contain a collection, not a long plan.
- The reference machine has not run these measurements; they are the owner's host's.

### Next: milestone 07

07 adds the playtest journal, its report and the tester's guide. Journaling must not change the
simulation: the same seeded run with and without it ends identically.

## Milestone 07 — Playtest kit

**Status:** complete on 2026-12-24. **Base:** milestone 06's records commit `d67341e`.

### What was done

1. **A journal the player switches on** (`87c6905`, `4b348bd`, `e76825c`). `PlaytestJournal` writes
   what happens in a tester's world to `playtest/journal.txt` in the data directory, one plain-text
   line an event: where a session began and ended, the needs and the pack each morning, health lost
   by source and district, deaths, containers by kind, building and district, sleeps, refuges,
   missions, every relay stage, the wilderness's beacon and requests, saves, and a change of mode. A
   file is full at 1 MiB, and three are kept.
2. **Off until chosen** (`ec9a321`, `b0afbd8`). The switch is the third row of the AUTOSAVE options,
   on the title and over a paused world. While it is off there is neither file nor folder. An
   automated run writes one only with `VEYLON_JOURNAL=on`.
3. **Harm has a name** (`9b2177d`, `a482708`). `Player.hurtPhysical` and its neighbours take a
   `HarmSource`, so new damage has to say what it is. The sums are kept with the journal on and off,
   and nothing in the simulation reads them.
4. **The report** (`e890348`). `gradlew playtestReport --args="file-or-folder ..."` sums up one or
   more journals in the order of the questions of urban DESIGN §16.5. It belongs to the QA source
   set and does not ship.
5. **The guide** (`95cc3b4`). [docs/PLAYTESTING.md](../../PLAYTESTING.md) tells a player who is no
   developer how to switch the journal on, what it holds and does not hold, where the files are,
   what to send and which questions to answer. The Windows archive contains it.
6. **Two defects found on the way** (DESIGN B23 and B24). Somebody who died in a city where every
   ground-floor cell around the refuge was built over stayed dead, and the death card came back
   every three seconds (`6b3393b`). And after an autosave that had failed, the question on the way
   to the title named less unsaved play than there was (`18dd392`).
7. **What four reviews found**, fixed before the merge: seventeen findings, none refuted. The most
   important: the report counted play the journal never saw when a load went back into it, the guide
   promised that nothing typed is in the file although a number typed as a seed is the seed, an Off
   that could not be stored was forgotten at the next launch, and the test that compares a session
   with the journal on and off looked at neither the random streams nor the chunks. It compares both
   now, and five deliberately broken journals fail it.

### Why the journal changes nothing

It reads what the systems already hold, draws no random number, writes nothing to the event log
(whose tail is saved), generates no chunk and never asks for a settlement or site in a way that
registers one. `PlaytestSessionTest` plays one seeded session of each world with the journal on and
off: save bytes, a per-frame trace, every random stream, the chunks and the settlements are equal.
One review went further and drove 19 seeded sessions of 250 random acts, about 290,000 frames and
200 deaths, on the code before the milestone and with the journal off, on, toggled, rotating and
unwritable: all alike. An idle frame allocates nothing.

### Native evidence

All with `runQa` at 1280 × 720 on the owner's host. Every run ended with 0 GL and 0 KHR errors; logs
and summaries are in `build/v092-m07/native/` and `build/v092-m07-release-native/`.

| Run | Journal | Result |
| --- | --- | --- |
| `VEYLON_FRONTEND=autosave`, one capture | the player's choice, none made | The third row reads "Playtest journal", "Off", with its note "Notes deaths, searches and food in a text file on this computer. Nothing is sent." |
| `route`, then `route-load`, seed 20261126 | `VEYLON_JOURNAL=on` | `pass=true` twice; three sessions in one file: the start, a wardrobe searched, F5, the staged death and the respawn, the load back, the quit and the relaunch |
| `route` again | not set | `pass=true`; neither a file nor a folder |
| `route-release`, its relaunch and its restore, in both worlds and both modes, seed 20261127, twelve launches | `VEYLON_JOURNAL=on` | `pass=true` each; the genuine 0.9.0 save beside the slots stayed as it was; four journals of 17 to 18 lines |

The first session of the Survival city, as it is in the file
(`build/qa/v092-m07-release-city-survival/playtest/journal.txt`):

```text
start day=1 time=08:00 play=0 version=development format=1 session=20261224T124127Z-1 utc=2026-12-24T12:41:27Z from=new world=city seed=1788257347 mode=survival marked=false slot=1 area=residential at=66,41,85 relay=none
container day=1 time=08:11 play=7 how=searched kind=wardrobe block=cabinet building=apartment owner=abandoned result=found area=residential at=67,41,84
sleep day=1 time=23:16 play=8 bed=true quality=0.85 refuge=exposed area=residential
wake day=2 time=01:17 play=9 reason=rested minutes=121 fatigue=0
save day=2 time=01:18 play=9 trigger=wake ok=true ms=15
end day=2 time=01:19 play=10 session=20261224T124127Z-1 utc=2026-12-24T12:41:38Z reason=title unsaved=0
```

`./gradlew.bat playtestReport --args="…"` over the five folders read every line: 5 journals, 27
sessions, 9 worlds, 14 loads whose play it counts apart. Two of its sections:

```text
2. Is one building a day the right rhythm?
  buildings searched 2, 2.7 a day, 1.0 containers in each
  containers 2, 2.7 a day, most 1 (world 1, day 1); 100% held something
  kind      residential  all  a day
  wardrobe            2    2    2.7
  sleeps 1: 1 in a camp bed, 0 in a refuge shut tight, quality 0.85; woken: rested 1

3. Is the threat fair, at the start and after it?
  before the first morning (3 worlds): 0 deaths, health lost a world: none
  worlds without a death 3 of 3; longest life 0.7 days
```

These are scripted minutes, not play: they show that the chain works, and say nothing about the
balance.

### Where this differs from the plan

- **A death reads the source that took the last health**, not the last thing that hit: several
  drains can share a tick.
- **The journal's switch lives on the AUTOSAVE screen**, not on one of its own: both concern what
  the game writes by itself.
- **A frame compares the facts that have many writers** (the area, the mode, the morning, the relay,
  the missions, the beacon, the request) instead of observing each writer. The event log could not
  serve: it is worded for the player, and its tail is saved.
- **A wilderness container is noted each time it is opened**, since the wilderness knows no search.

### Changed paths

- Production (`src/main/java`), 34 files. New: `PlaytestJournal`, `PlaytestFormat`,
  `PlaytestJournalFile`, `entity/HarmSource`, `entity/HarmTally`, `save/PlaytestSettings`. Changed:
  the session and the frame (`SaveSession`, `Game`, `AutomatedRunDriver`, `Main`, `HotkeyRouter`,
  `WorldBootstrap`, `SmokeFlight`), the options and the way to the title (`FrontendController`,
  `ui/AutosaveOptionsScreen`, `Autosave`), what does harm (`entity/Player`,
  `entity/CombustionSystem`, `combat/ExplosionSystem`, `combat/ProjectileSystem` and eight classes
  of `ai`), what the journal hears of (`CrateTransactionSystem`, `SleepSystem`, `RefugeSystem`,
  `PlayerBlockActions`, `PlayerLifeCycle`) and the respawn (`UrbanBootstrap`).
- QA: `qa/PlaytestReport` and `qa/PlaytestReportInput`, both new.
- Tests: 24 files. New classes: `PlaytestFormatTest`, `PlaytestJournalFileTest`,
  `PlaytestJournalTest`, `PlaytestSessionTest`, `HarmSourceCallersTest`, `UrbanBlockedRespawnTest`,
  `entity/HarmTallyTest`, `qa/PlaytestReportTest`, `save/PlaytestSettingsTest`; new helpers:
  `PlaytestSample`, `ScriptedPlay`, `SimulationStreams`, `save/SessionSave`.
- Build: `build.gradle` (the `playtestReport` task and the guide in the Windows archive) and
  `.gitignore` (the journal's folder and its settings file).
- Documents: `docs/PLAYTESTING.md` (new), README, CHANGELOG, AGENTS.md, `docs/ARCHITECTURE.md`,
  `docs/DEVELOPING.md`, `docs/urban-survival/DESIGN.md`, DESIGN (§9) and this file.
- Ignored by Git: `build/v092-m07/` (the scripts, logs and journals named above), the data
  directories `build/qa/v092-m07-*`, the refreshed `graphify-out/` and the pack's status line for
  07.

### Validation

| Revision | Check | Result |
| --- | --- | --- |
| each commit | the tests its message names, on the tree before 06 was finished; the whole series again below | passed |
| the tree of `7d93db8` | four independent reviews: does the journal change a run, is the report right, is the promise about private data kept, can a player follow the guide | 17 findings, none refuted; all fixed or answered in `f6f5240` to `bb21923` and in the six commits after the report |
| `18dd392` | `./gradlew.bat build checkShippedJars appImageZip --console=plain` | BUILD SUCCESSFUL in 4m 17s: 2,695 tests in 369 classes, 0 failed, 2 skipped (both need symbolic links); no QA class in either JAR; the archive holds `Veylon/docs/PLAYTESTING.md`, equal to the source |
| `18dd392` | `ReturnToTitleRoutingTest` on the old counter | failed as it must: "under a minute" instead of "10 min" |
| `18dd392` | the native runs above | 16 launches: every route `pass=true`, 0 GL and 0 KHR errors |
| the records commit | every relative link and anchor of the repository's Markdown files; `git diff --check` | 285 checked, 0 broken; clean |

### Commits

| Commit | Subject |
| --- | --- |
| `ec9a321` | feat(save): keep the player's choice about the playtest journal |
| `87c6905` | feat(playtest): define the journal's lines and its file |
| `9b2177d` | feat(playtest): add the sums of health lost by source |
| `4b348bd` | feat(playtest): add the journal that turns play into lines |
| `a482708` | refactor(entity): name what takes the player's health where it is taken |
| `e76825c` | feat(playtest): write the journal from play |
| `b0afbd8` | feat(ui): turn the playtest journal on from the autosave options |
| `6b3393b` | fix(urban): wake the survivor when the whole ground floor is blocked |
| `c92a1c1` | docs(urban): record that a respawn in the city never fails |
| `e890348` | feat(qa): add the report on playtest journals |
| `db44555` | fix(qa): count no unwritten play when a load goes back into it |
| `8cc9903` | fix(qa): end the report's first evening where the journal skips it |
| `172bb27` | fix(qa): report claimed refuges when nobody slept |
| `3a437a8` | fix(qa): name the files the playtest report could not use |
| `ad0ec91` | fix(qa): leave out real days when a tester's clock went back |
| `8cd5ed9` | fix(qa): take a journal's UTC stamp only as the game writes it |
| `95cc3b4` | docs(playtest): add the guide for playtesters |
| `6e4d90f` | build(release): put the playtest guide in the Windows archive |
| `7d93db8` | docs(playtest): describe the journal and its report for developers |
| `f6f5240` | fix(playtest): count unsaved play from the last save that was written |
| `5965743` | fix(playtest): write a lost format line again and read it anywhere |
| `19002e8` | fix(ui): say when the choice about the playtest journal was not stored |
| `fdb1dbe` | test(playtest): compare streams, chunks and settlements with the journal off |
| `646a273` | docs(playtest): say that a seed typed as a number is in the journal |
| `7af3cd0` | docs(playtest): correct the relay question and the list of what is written |
| `a2615d3` | docs(playtest): say which file to download and how to open it on a Mac |
| `bb21923` | docs(playtest): describe the lost format line and a choice not stored |
| `18dd392` | fix(ui): name all the unsaved play before returning to the title |
| `526a263` | docs(roadmap): record milestone 07 of 0.9.2 |

No commit carries a co-author line. At the owner's request they are pushed to `origin/main`.

### Limitations and pending gates

- No person has tested with it yet: the guide's steps on a Mac come from macOS's general behaviour
  and were not followed on one, and whether testers understand the questions is for the first of
  them to show (urban D-80).
- The other options files (graphics, audio, controls, autosave) still say nothing when they cannot
  be written; only the journal's choice does.

### Next: milestone 08

08 audits the release as a whole, finishes the documents and prepares the version.

## Milestone 08 — Integration and release preparation

**Status:** complete on 2026-12-24. Every gate of this milestone is met and 0.9.2 is prepared for
release. **Base:** `main` at `526a263`, the records commit of 07.

### What was done

1. **The audit** of the acceptance contract (00 §4), below: every item is met. Eight readings of
   everything since `v0.9.1` looked for changed behaviour in the worlds, in play and in saves, for
   leftovers, for QA code in the game, for what would go differently on a Mac, and for wrong
   statements in the documents and the release texts; three more tried to refute what they found. Of
   19 findings 16 stood. None was a regression, and none held the release back. Two are defects
   older than 0.9.2, fixed here and in the ledger: B25, the order in which the victims of a blast
   are logged (`4392fb9`), and B26, the timers of a wilderness camp that outlived their world
   (`ca463c6`). Two are leftovers, of which one is gone and one stays (see the limitations). One is
   a gap in the release procedure, now described (`1d0c951`). The other eleven were statements in
   the documents and the release notes, all corrected.
2. **Leftovers.** The names, messages and comments that still spoke of "save v3", 0.8's format, are
   gone (`efeb4b8`): `V3ExtensionSections` is `ExtensionSections`. A request to recover supplies no
   longer accepts the settlement-wide target that only older saves named (`baa3eaf`). The numbers
   that stay are hash inputs, plan data and save bytes (D-08 to D-10).
3. **The final acceptance scenario**, natively, in both worlds and both modes, with the playtest
   journal on and a genuine 0.9.1 save beside the slots, and each release given the other's save.
4. **The same worlds and the same play as 0.9.1**, compared by digest, by played traces and by
   native captures.
5. **Epoch 2 released:** `SaveEpochGuardTest`'s `RELEASED` holds epoch 2 and its digest
   `64219ef6d743cb9580ea47c07e67e449f429450838ebb01bedbf8e0046144c85` (`1743e30`).
6. **The release smoke**, from the source tree, the fat JAR and the unpacked `Veylon.exe`, and the
   performance tasks.
7. **macOS before the tag.** The verify workflow now builds on macOS arm64 too when a push holds a
   release's preparation (`888fa86`). A tag builds and publishes on all three platforms at once, so
   a failure that only macOS shows would otherwise appear after the tag.
8. **Documents, version and notes:** the README's 0.9.2 paragraph, its save statements and artifact
   names; ARCHITECTURE, DEVELOPING and the save skill on the released epoch; a closing note at the
   head of the urban PROGRESS and VALIDATION; the release figures in PERFORMANCE_BENCHMARKS;
   `build.gradle` and `ReleaseVersionTest` at 0.9.2; CHANGELOG's `[0.9.2] - 2026-12-24`; and
   `docs/releases/v0.9.2.md`, which says first that saves of 0.9.1 do not open, why, and what to do.

### The acceptance contract

"The release tree" here and below is the tree of `14daf94`. After its build and its runs only
`docs/PERFORMANCE_BENCHMARKS.md`, the release notes and this file were written.

| Item (00 §4) | Evidence | Status |
| --- | --- | --- |
| 1. New worlds generate what 0.9.1 generated for the same seed and play the same; their saves round-trip | The guard's four generation and layout inputs are those recorded for epoch 2 in 02, and `generation.*` are 0.9.1's own (D-12). Eight worlds equal 0.9.1's in every digest, and 16 played sessions equal 0.9.1's line by line once B25 and B26 are fixed there too (below). `CityJourneyOutcomeTest` holds who appears when; every slot of the final scenario loaded as it was saved | Met |
| 2. Only generators 3 and 20; no revision selects anything; no code only for an old generator | `WorldKind` names the two; the audit's search found no code that serves only an old generator. What it found of old saves is gone, or harmless and named in the limitations | Met |
| 3. No tour or capture scene in the shipped JAR and app image; the smoke works on packages; tours run from a documented launcher | `checkShippedJars` in the release build, the archive's listing, the smokes of the JAR and the `Veylon.exe`, and every scene, tour and route of the release tree here through `runQa` | Met |
| 4. No slow tick above the target in fast travel, and the save of a long-explored city within its target, on the owner's host | `cityPerformanceTest` asserts both (06): on the release tree no slow tick of its five journeys reached 8.33 ms (the slowest took 1.3 ms), and a cold save after 8 km took 12.7 ms, against 16.67. In the native tour the slowest slow tick of ten minutes of fast travel, half of them in Creative, took 6.8 ms and no frame reached 16.67 ms | Met |
| 5. The journal records a session locally and gives a readable report | The four sessions below and `playtestReport` | Met |

### The final scenario, natively

On the owner's host (AMD Ryzen 5 5600X, NVIDIA GeForce RTX 3060 Ti, driver 621.01, OpenGL 3.3.0),
1280 × 720, seed 20261127, by `build/v092-m08/native08.sh` with `VEYLON_JOURNAL=on`, each in its own
new directory `build/qa/v092-m08-final-<tag>/`. Beside the slots lies the save the matching 0.9.1
run wrote in 0.9.1's milestone 09 (format 4, epoch 1), as `saves/veylon.sav`, which the route also
copies into slot 3; its checks still call it 0.9.0's. Logs and summary:
`build/v092-m08-final-native/`.

| World and mode | `route-release` | Its relaunch | Its restore | 0.9.1's save |
| --- | --- | --- | --- | --- |
| City, Survival | `pass=true`, 35 s, 21 captures | `pass=true`, 11 s, 4 captures | `pass=true`, 9 s, 3 captures | unchanged |
| City, Creative | `pass=true`, 34 s, 21 captures | `pass=true`, 11 s, 4 captures | `pass=true`, 9 s, 3 captures | unchanged |
| Wilderness, Survival | `pass=true`, 30 s, 20 captures | `pass=true`, 11 s, 4 captures | `pass=true`, 8 s, 3 captures | unchanged |
| Wilderness, Creative | `pass=true`, 30 s, 20 captures | `pass=true`, 11 s, 4 captures | `pass=true`, 9 s, 3 captures | unchanged |

- Every launch ended with 0 `glGetError` and 0 KHR errors.
- Each first launch typed "safe saves" (seed 1788257347) and began that world in slot 1; in the city
  it searched a wardrobe of the refuge and took a stack from it. It slept two hours, and the
  autosave of the waking wrote slot 1 in 15.5 to 16.8 ms. It began a second world in slot 2, saved
  it with F5, went back to the title both ways, and loaded both slots exactly as they were saved.
  0.9.1's save in slot 3 was shown as another version and refused, and both files stayed as they
  were. Each relaunch loaded both slots again; each restore got a damaged slot 2 back from its
  backup.
- **The journal** recorded each session: 156 lines in eight files, four of them the copies the
  restores ran in. The report over the four first directories (`gradlew playtestReport`,
  `build/v092-m08/playtest-report.txt`) read every line: 4 journals, 24 sessions, 8 worlds, and 11
  loads whose taken-back play it counts apart.
- **Each release given the other's save** (`build/v092-m08/refusal08.sh`): 0.9.2 refused slot 1 of
  0.9.1's Survival city from slot 2 (`route-refusal`, `pass=true`). The tagged 0.9.1 refused the new
  one, "This save was written by a newer version of VEYLON. Update the game.", offered the empty
  slot and began a new city there. Neither file changed by a byte. 0.9.1's own route calls that run
  `pass=false`, since it waits for the words about an older save; every other check of it passed.

### The same worlds and the same play as 0.9.1

**By digest.** Milestone 03's comparison (`build/v092-m03c/diff/compare.sh`) on the release tree:
four cities and four wildernesses, seeds 20260731, −4242, 7 and 991, equal 0.9.1's in every block,
plan, first container roll, encounter anchor and survivor site it covers.

**Wider, by the audit,** on the code of `888fa86`, from which the release differs only by the
audit's own fixes. Programs compiled against both versions' classes compared every field of the
city's plans and every block in 298 regions of eight seeds, among them the smallest and the largest
a `long` holds, negative coordinates and the edges of the plannable range; the buildings of 600
regions up to 100,000 regions out; the starter regions of 120 seeds; the relays of 160; and 45
places of the wilderness in nine seeds. All are equal. So are the bytes of seven states saved by
both versions, but for the epoch, the checksum and the summary; and of 2,818 damaged saves each was
accepted or refused alike.

**By playing.** A headless player (`build/v092-m08/audit/play-audit/src/PlayProbe.java`) gives two
builds the same seed and the same inputs. It writes every log line and prompt, and once a second the
player, the HUD, the map, the weather, every person and creature to the last bit, the containers,
the block edits and the settlements. It walks, teleports, searches, talks, crafts, bars doors,
throws bombs, sleeps, dies, changes the mode, saves and loads. In 16 sessions of 5.9 simulated hours
together, 13 in the city and 3 in the wilderness, in Survival and Creative, the 153,291 lines of
0.9.2 are those of 0.9.1 with the two fixes B25 and B26 added and nothing else
(`build/v092-m08/replay/`). Against 0.9.1 as released, in the 15 sessions the audit had played on
it, only what those two defects did differs: the order of two log lines in one city, and the camps
of the wilderness after their first load.

**On screen.** `build/v092-m08/native-gen.sh` captured 42 views from 0.9.1 and from the release tree
at the same places and moments (1280 × 720, seeds 20260731 and −4242): five of the wilderness,
twelve of the city's streets, fixtures and flats, and the 25 of `urban_atmosphere`. In a view 0 to
1.32 % of the pixels differ by more than 8 of 255, 0.17 % in the median; between two runs of 0.9.1
itself it is 0 to 1.54 % and 0.20 %. What differs moves by the wall clock: rain, leaves, clouds,
people. Every run ended with 0 GL and 0 KHR errors.

### Release smoke and performance

By `build/v092-m08/measure08.sh`, the release tree and the tagged 0.9.1 in turn, and by
`native-perf08.sh`, the release tree alone, one after the other with nothing else running. The
figures are in
[PERFORMANCE_BENCHMARKS](../../PERFORMANCE_BENCHMARKS.md#release-run-v092-2026-12-24), the logs in
`build/v092-m08/measure/` and `build/v092-m08/tour/`.

- `performanceTest`: the rain gates, the city profile with 06's targets and nine of ten benchmarks
  pass. The durable `save` gate fails at 5.835 ms against 2.20, this host's gap since 0.7.4; the
  tagged 0.9.1 fails it at 5.832 ms.
- The 30-second smoke from the source tree: the city 1,045.6 FPS (0.9.1: 1,025.6), the Creative city
  1,085.5 (1,073.0), the wilderness 1,469.4 (1,463.7) and its fortress approach 1,544.7 (1,537.7),
  all with their gates passed and 0 GL and KHR errors.
- The native tour, in Survival and in Creative: `pass=true` twice. F5 after the journey took 50.1
  and 52.4 ms as the first save of its process, and 16.8 and 17.3 ms again; F9 152.2 and 167.2 ms.

### The release artifacts

`gradlew.bat releaseArtifacts --rerun-tasks --no-daemon --console=plain` on the release tree
(Windows 11 Pro x64, Temurin 25.0.4.1+1; log `build/v092-m08/release-build.log`): BUILD SUCCESSFUL
in 4m 34s, 2,697 tests in 369 classes, no failures or errors, two skipped (both need a symbolic
link), with Javadoc/doclint for the game and the QA code. `checkShippedJars` found none of the 284
QA files in the 815 entries of `veylon-0.9.2.jar` or the 3,653 of `veylon-0.9.2-all.jar`.

`build/v092-tools/package-check.sh` then checked the archive as `release-build.yml` checks it
(summary `build/v092-m08-package-summary.txt`): `veylon-0.9.2-windows-x64.zip`, 56,289,647 bytes
against 0.9.1's 56,921,039, with `Veylon.exe`, the bundled runtime (25.0.4.1), the Windows natives,
`--enable-native-access=ALL-UNNAMED` and `docs/PLAYTESTING.md`. The one class of its JAR in a
package named `qa`, `RuntimeBudgetSnapshot`, is the smoke's. Each started with its working directory
set to an empty one of its own, 30 seconds, seed 20260910, VSync off:

| Smoke | Result |
| --- | --- |
| Fat JAR, city | 1,032.3 FPS, p99 1.27 ms, longest frame 9.94 ms |
| `Veylon.exe`, city | 1,021.3 FPS, p99 1.27 ms, 9.68 ms |
| `Veylon.exe`, wilderness | 1,472.5 FPS, p99 1.01 ms, 14.80 ms |
| `Veylon.exe`, Creative city | 1,089.4 FPS, p99 1.21 ms, 6.54 ms |
| `Veylon.exe`, city, with `VEYLON_SCENE=day`, `VEYLON_FRONTEND=route` and `VEYLON_QA_SET_OPTIONS=1` | 1,030.8 FPS; it printed "[qa] ignored: VEYLON_SCENE, VEYLON_FRONTEND, VEYLON_QA_SET_OPTIONS (the shipped game has no QA tools; run them from the source tree with gradlew runQa)" and played the smoke |

Every one saved and loaded through its own folder of slots, drew 139 of 139 item icons and ended
with 0 `glGetError` and 0 KHR errors. macOS packages come from the tag workflow alone.

### Changed paths

- Production (`src/main/java`), 11 files: the two fixes in `combat/ExplosionSystem` (B25),
  `ai/FactionSystem` and `WorldBootstrap` (B26); `save/V3ExtensionSections`, now
  `save/ExtensionSections`; and names, messages and comments in `save/SaveSystem`,
  `save/BodiesSection`, `save/UrbanLoadOrder`, `entity/Npc`, `item/ItemStack`,
  `settlement/Settlement` and `world/World`.
- Tests (`src/test/java`), 11 files: `SaveEpochGuardTest` (epoch 2), `BlastLethalityTest` (B25),
  `WorldSeedDeterminismTest` (B26), `ReleaseVersionTest`, and seven that name the extension's
  sections: `SaveEnvelope`, `SerializedEnumOrderTest`, `ActiveExplosivePersistenceTest`,
  `CorruptSaveResilienceTest`, `CreativeSaveSections`, `QuestTargetPersistenceTest` and
  `UrbanMetaSectionTest`.
- Build and CI: `build.gradle` (the version) and `.github/workflows/verify.yml`.
- Skills: `veylon-performance`, `veylon-release` and `veylon-save-compatibility`.
- Documents: README, CHANGELOG, `docs/releases/v0.9.2.md` (new), `docs/ARCHITECTURE.md`,
  `docs/DEVELOPING.md`, `docs/PERFORMANCE_BENCHMARKS.md`, the urban PROGRESS and VALIDATION, DESIGN
  and this file.
- Ignored by Git: `build/v092-m08/` (the scripts, the logs, the audit's findings and programs),
  `build/v092-m08-final-native/`, `build/v092-m08-package*`, the data directories
  `build/qa/v092-m08-*`, the refreshed `graphify-out/` and the pack's status line for 08.

### Validation

| Revision | Check | Result |
| --- | --- | --- |
| each commit | the tests its message names | passed |
| the code of `888fa86` | the audit: eight readings, three readers who tried to refute their findings, and the audit's own comparisons with 0.9.1 (`build/v092-m08/audit/`) | 19 findings, 16 stood, none a regression; all fixed or named below |
| the last three commits | three more readers held the release notes, the records, every figure and the commit series against the logs | ten corrections to the texts, all made; nothing against the commits or the tag's workflow |
| the release tree | `gradlew.bat releaseArtifacts --rerun-tasks --no-daemon --console=plain` | BUILD SUCCESSFUL in 4m 34s: 2,697 tests in 369 classes, 0 failed, 2 skipped (both need a symbolic link); no QA class in either JAR |
| the release tree | the Verify workflow, run 51600806668 (#21) | Windows x64 and macOS arm64 passed (14m 17s and 11m 17s). On `888fa86` and `1d0c951` Windows had passed and no macOS runner was free, so the tree went to a temporary branch, `check/v0.9.2-macos`, which is deleted |
| the release tree | `compare.sh`, `replay08.sh`, `native-gen.sh` against 0.9.1 | 8 worlds and 16 played sessions equal; 42 views alike |
| the release tree | `native08.sh`, `refusal08.sh`, `playtestReport` | 12 launches and the refusal in both directions as above; every line of the four first journals read |
| the release tree | `package-check.sh` on the release build's artifacts | the archive's checks and five smokes passed |
| the release tree and `v0.9.1` | `measure08.sh`, and `native-perf08.sh` on the release tree | as above; no budget changed |
| the records commit | every relative link and anchor of the repository's Markdown files; `git diff --check` | 292 checked, 0 broken; clean |

### Commits

| Commit | Subject |
| --- | --- |
| `efeb4b8` | refactor(save): drop the old format number from the extension's names |
| `888fa86` | build(ci): build a release's preparation on macOS too |
| `1743e30` | test(save): record epoch 2 as released with 0.9.2 |
| `c59f2c6` | docs(save): record epoch 2 as released |
| `e1ff3e8` | docs(urban): say in the records that generators 4 to 19 are gone |
| `4392fb9` | fix(combat): report the people a blast hit in the order it reached them |
| `ca463c6` | fix(world): reset the camp's timers with the rest of the world |
| `baa3eaf` | refactor(faction): drop the settlement-wide target of a recovery request |
| `1dbbd3c` | docs(roadmap): record the two defects the release audit found |
| `631d41e` | docs(performance): name what performanceTest runs and the rain task |
| `c095ad1` | docs(architecture): correct the building plan cache's bound |
| `1212f65` | docs(architecture): say that every pause menu screen pauses the world |
| `1d0c951` | docs(developing): say when a release preparation needs another macOS run |
| `5144568` | docs(performance): record the 0.9.2 release measurements |
| `14daf94` | chore(release): prepare v0.9.2 |
| the records commit | docs(roadmap): record milestone 08 of 0.9.2 |

No commit carries a co-author line. At the owner's request they were pushed to `origin/main` and
released.

### The release

Written after the tag, on the same day, so the tagged revision does not hold this section.

1. **Before the tag.** The Verify run of the records commit, `264c883` (51607766699, #22), passed on
   Windows x64 and still shows as failed: no macOS arm64 runner was free within the 15 minutes
   GitHub waits for one. The code had passed on macOS arm64 in run 51600806668. The two trees differ
   only in three documents, which neither the build nor a test reads.
2. **The tag.** `v0.9.2` ("VEYLON 0.9.2 - Clean Slate", annotated) is on `264c883`. Its own run
   (51610652191, #23) shows as failed for the same reason: Windows x64 and macOS x64 passed, macOS
   arm64 got no runner, so nothing was published. The branch `release-recovery/v0.9.2`, pushed at
   the same commit, rebuilt the tag the way README.md describes (run 51613898308, #24): Windows x64,
   macOS arm64 and macOS x64 passed in 14m 06s, 12m 02s and 20m 05s, and the release was published
   at 15:53 UTC. The branch is deleted, and the tag never moved.
3. **What was published** was downloaded and checked (`build/v092-m08/published-check.txt`). The
   text is the tagged release note and the three archives match `SHA256SUMS.txt`. In each of them
   all 793 files of the program JAR equal those of the JAR tested here, line ends in text files
   aside, and none is a QA class. The macOS archives hold the right architecture, runtime, natives
   and launcher options; nobody has run them. The archives carry Java 25.0.5.1, where the local
   build had 25.0.4.1, so the 30-second smoke ran again from the published `Veylon.exe`: the city,
   the wilderness and a Creative city passed (1,032.8, 1,472.7 and 1,088.0 FPS; save and load, zero
   GL and KHR errors).

### Limitations and pending gates

- macOS packages, and anything on macOS x64, are first built by the tag workflow. Nobody has played
  this release on a Mac.
- The reference machine of the performance budgets has not run this release, and the durable-save
  gate still fails on this host.
- The headless player that compared the two releases records neither sounds nor anything drawn, and
  did not finish a broadcast.
- Two harmless leftovers wait for a later milestone. `UrbanContainers.touch` still keeps an
  inventory that has no entry, which the game no longer makes. And the save reader takes a city
  without `urban.discovery` or `urban.visits` as one where nothing was found or visited (0.9.1
  D-18), although every city writes both.
- No person has tested with the playtest journal yet (07).

### Next

0.9.3, the next milestone pack of the roadmap.
