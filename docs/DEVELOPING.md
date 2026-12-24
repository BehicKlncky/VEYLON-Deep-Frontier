# Developing VEYLON: Deep Frontier

Practical guide for working on the codebase. Read
[ARCHITECTURE.md](ARCHITECTURE.md) first if you need the control flow; this
document is about getting things done.

Setup requirements (JDK 25, OpenGL 3.3, the proxy workaround) are in
[README.md](../README.md#requirements).

---

## Running

```bash
./gradlew run            # play the game, as players get it
./gradlew runQa          # the same game with the QA scenes, tours and
                         # frontend routes (see "QA and capture runs")
./gradlew test           # the deterministic headless suite, in parallel workers
./gradlew performanceTest # the wall-clock benchmarks + the per-system tick
                          # profile, after the rain and city profiles;
                          # reference PC only
./gradlew cityPerformanceTest # the dense-city profile alone (performanceTest
                          # runs it first, in its own worker)
./gradlew build          # compile + test + Javadoc/doclint, QA code included
./gradlew fatJar         # self-contained JAR in build/libs/
```

On Windows use `.\gradlew.bat`. Tests need no display or GPU — they construct
`Game` directly and never enter the render loop.

### Running a single test

```bash
./gradlew test --tests "com.veylon.GameLoopIntegrationTest"
./gradlew test --tests "*.newWorldClears*"
```

### Test workers, isolation and CI

- `test` splits the classes between parallel worker JVMs with a 1 GiB heap
  each. The default is two thirds of the logical processors, eight on a
  12-thread host, measured in 0.9.1 milestone 02. `-PveylonTestForks=N` sets
  the number; `1` runs every class in one JVM, for example to rule out an
  interaction between classes.
- Each worker has its own data directory, `build/test-data/<task>/worker-<id>`,
  where `<id>` is Gradle's `org.gradle.test.worker`. `WorkerDataDirectory` sets
  it before any test runs, so no two workers share a save slot or a settings
  file; `SaveSlotIsolationTest` pins it. The task's directory is emptied when
  the task starts.
- Do not rely on another class having run first or on files it wrote: classes
  are dealt to the workers, so their order and company change between runs.
- `@TempDir` directories are deleted with bounded, logged retries before
  JUnit's own cleanup runs (`TempDirCleanup`, 0.9.1 defect B02). On Windows an
  antivirus can briefly put a copy of a file a test deletes beside it. A retry
  prints `[temp-dir cleanup]` to the test's standard error. JUnit still fails a
  test whose directory cannot be deleted.
- The calibrated `performanceTest`, `rainPerformanceTest` and
  `cityPerformanceTest` stay in one worker each.
- `.github/workflows/verify.yml` runs `build` on Windows x64 for every push and
  pull request. It runs on macOS arm64 for pull requests to `main`, for a push
  that holds a `chore(release): prepare v…` commit, once a week and on demand. It
  uploads the test reports when a run fails. Release packages still come from
  `release-build.yml`, which a tag starts on all three platforms at once, so wait
  for the verify run of the release preparation before you push the tag.
  A later push to the same branch cancels a run still going, and builds on macOS only
  if it holds such a commit itself. If anything follows the preparation, start the
  workflow by hand on the commit you will tag, and tag only a commit whose macOS job
  succeeded. GitHub cancels a macOS job when no runner is free for 15 minutes; the
  job then has no steps and says nothing about the code, so run it again.

### QA and capture runs

The game reads `VEYLON_*` environment variables for reproducible, unattended
runs. All are inert when unset. Two Gradle tasks start it:

- `run` starts the game players get, built from `src/main` alone. It knows the
  variables of the first table below, and so does a packaged game.
- `runQa` starts the same game with the `qa` source set (`src/qa/java`) on its
  class path: the scenes, tours and frontend routes. It knows both tables.

**Every `VEYLON_SCENE` and `VEYLON_FRONTEND` in this document needs `runQa`.** With
one of the QA-only variables set, `run` stops and names `runQa` instead of opening
an ordinary session. A packaged game ignores them, prints one line that names the
ones it found, and goes on as if they were unset. Records of runs made before 0.9.2
say `run`, which played the scenes then; repeat those commands with `runQa`.

Variables of the shipped game, for `run`, `runQa` and packages:

| Variable | Effect |
|---|---|
| `VEYLON_SEED` | Fixed seed of the worlds automated runs, scenes and staged screens build, and the seed NEW FRONTIER offers at every opening, its rerolls (`R`) drawn from a generator seeded by it; a seed typed on NEW FRONTIER still makes that world. Read as NEW FRONTIER reads a typed seed (`world.WorldSeed`): trimmed, a whole number in the range of a `long` is the seed itself and any other text is hashed with `String.hashCode`. Without it NEW FRONTIER offers a new seed every time and automated worlds get a random one |
| `VEYLON_GAME_MODE=survival\|creative` | Initial mode for automated world runs only; absent means Survival. Invalid values fail explicitly. Ignored for normal title sessions and frontend-only captures. |
| `VEYLON_GENERATOR=wilderness\|urban-dev` | This session's new world, which NEW FRONTIER opens on, staged `VEYLON_FRONTEND` worlds use and automated worlds build. Absent is the ordinary default, the abandoned city (`WorldKind.DEFAULT`). `wilderness` is the legacy world NEW FRONTIER also offers (`WorldKind.WILDERNESS`). `urban-dev` is an alias of the city, kept because recorded QA commands name it, and needs an isolated data directory (see below). A scene made for the wilderness keeps it without a selector, so a new command needs `urban-dev` only to play such a scene in the city, as `day_curve` can. Any other value fails. The city tours' headless tests play the city. |
| `VEYLON_SMOKE=<seconds>` | Release smoke gate on this session's world (the city unless `VEYLON_GENERATOR=wilderness`): a world edit and an equip, an isolated save and load, fire and storm, then a pass/fail report; in the wilderness also a generated-fortress approach. Throws on failure |
| `VEYLON_AUDIO_QA=1` | Load the audio device during the smoke: every second 24 footsteps, an explosion, three gunshots and a scheduled thunder, without gameplay effects, and a check that weather audio of the old world does not survive the load |
| `VEYLON_MIN_FPS` | Stricter FPS gate layered over the mandatory 60 |
| `VEYLON_SHOT="5,10"` | Capture screenshots at those elapsed seconds |
| `VEYLON_CAPTURE_TAG` | Filename prefix for captures |
| `VEYLON_RESOLUTION=1920x1080` | Framebuffer override |
| `VEYLON_UI_SCALE`, `VEYLON_VSYNC`, `VEYLON_FULLSCREEN`, `VEYLON_SHADOWS` | Settings overrides |
| `VEYLON_AO=0` | Draw chunks without the vertex ambient occlusion baked into their meshes, for before-and-after captures |
| `VEYLON_GL_DIAGNOSTICS=0` | Turn GL diagnostics off: the driver's debug messages (KHR) and the `glGetError` check of every frame, both on by default. The GL and KHR error counts of captures and of the smoke then stay 0 and prove nothing |
| `VEYLON_NO_EFX=1` | Force the documented dry audio fallback for device QA |
| `VEYLON_AUTOSAVE=on\|off` | Whether the session may autosave (0.9.1 milestone 05). Absent, a player's session may and every automated one (any scene, capture, frontend screen or route, or the smoke) may not, so no automation writes an autosave into a slot unasked. `on` lets an automated run autosave under the player's settings; `off` stops a player's session from it. Any other value fails |
| `VEYLON_JOURNAL=on\|off` | Whether the session writes the playtest journal (0.9.2 milestone 07). Absent, a player's session follows the player's choice, off by default, and an automated one writes none. `on` turns it on whatever was chosen, in an automated run too; `off` forbids it. Any other value fails. Only a world that is started in a save slot or opened from one is recorded, and most QA scenes' worlds are neither (see "Playtest journal and report" below) |

QA-only variables, for `runQa`:

| Variable | Effect |
|---|---|
| `VEYLON_SCENE=<name>` | Stage a deterministic benchmark scene (`day`, `pinefog`, `nightfire`, `ruin`, `toxic`, `ao_shadow`, `phase4`, `ashwolf`, `silhouette30`, `vfx_blood`, `vfx_mining`, `vfx_beacon`, `death_ragdoll_showcase`, `death_ragdoll_sequence`, `dismember_showcase`, `dismember_wall`, `dismember_bomb` (a real scrap bomb thrown into a group of six, one outside the lethal radius; it goes off at 2.4 s), `dismember_player` (the Survival player's own scrap bomb goes off at their feet at 1 s, then the game's own death card over their remains; see "Defect sweep QA" below), `fort_captive` (with `VEYLON_GAME_MODE=creative`: a generated fort's caged captive seen through a window of broken bars and set alight at 2 s; the same section), `day_curve` (the air the debug overlay reads at noon and at 03:00 of the next day, on the `day` scene's meadow site or, with `VEYLON_GENERATOR=urban-dev`, at the city's industrial yards; see "Day temperature QA" below), `dismember_species`, `dismember_species_wall` and `dismember_species_close` (every species, a guard and the player's remains blown apart at 1 s; open meadow, a step and a wall, and a close view of the small bodies), `molotov_ground`, `molotov_tree` and `molotov_rain` (a real fire bomb thrown at 0.5 s onto a dry clearing at dusk, beside a round tree that catches, or with rain from 3 s that puts the pool out; shots `0.7,1.2,3,7,11`, `1,4,10,20` and `2,3.5,5`), the burning-body scenes `body_fire_row`, `body_fire_row_night`, `body_fire_close`, `body_fire_out`, `body_fire_blast`, `body_fire_panic`, `body_fire_bird`, `body_fire_rain`, `body_fire_ragdoll` and `body_fire_player` (see "Burning bodies QA" below), `movement`, `inventory`, `ui_cycle`, `held_*`, `creative_flight` with `VEYLON_GAME_MODE=creative`, which flies east at Shift speed and prints a `[flight]` streaming report at 29 s, and the urban scenes `urban_streets`, `urban_intersection`, `urban_seam_walk`, `urban_fixtures`, `urban_fixtures_night`, `urban_apartments`, `urban_apartments_night`, `urban_apartments_lit_night`, `urban_apartments_manual`, `urban_apartments_manual_night`, `urban_loot`, the playable-slice route `urban_slice`, the catalogue walk `urban_catalogue`, the district tour `urban_districts`, the route tour `urban_underground`, the ecology tour `urban_ecology`, the survivor tour `urban_survivors`, the stronghold tour `urban_strongholds`, the refuge tour `urban_refuge`, the utility tour `urban_utilities`, the mission tour `urban_missions`, the onboarding tour `urban_onboarding`, the atmosphere tour `urban_atmosphere`, the performance tour `urban_performance` and the autosave tour `urban_autosave` (which also needs `VEYLON_AUTOSAVE=on`; see "Autosave QA" below) on the default city (see "Urban planning QA" below), and the save audit `save_audit` on any save placed in an isolated slot (see the same table)). A city scene (`urban_*`) and `save_audit` play this session's world and refuse to start without an isolated data directory; every other scene was made for the wilderness and builds it unless `VEYLON_GENERATOR` names a world |
| `VEYLON_FRONTEND=<name>` | Pin a front-end screen (`options`, `audio`, `autosave`, `controls`, `loading`, `death`, `victory`, `glyphs`, `newworld`). `slots` and `slots-new` open the slot picker on the data directory's slots as they are, to load and to start a new world, and change no file. `route` and then `route-load` play the default new-world path natively from the title over two launches, `route-refusal` plays slot 2 holding another version's save, and `route-slots` plays every state of the slot picker with a restore and both confirmations (see "Default-path acceptance" below); `route-session` and then `route-session-relaunch` play the seed, the way back to the title and the mouse settings (see "Session QA" below); `route-release`, then `route-release-relaunch` and, in a copy of the directory, `route-release-restore` play the release's acceptance scenario (see "Release acceptance QA" below). Staged worlds are this session's world, the city unless `VEYLON_GENERATOR=wilderness`. `pause` and `gamemode` stage a Survival world with the pause menu or the mode confirmation open; `pause-creative`, `gamemode-creative` and `victory-creative` stage a Creative world; `catalog`, `catalog-tools`, `catalog-search` (query "iron") and `catalog-inventory` open the Creative catalog; `worldcontrols` and `worldcontrols-held` open the Creative world controls, the second with dusk, a frozen clock, a locked storm and paused spawning already applied |
| `VEYLON_QA_SET_OPTIONS="fov=85,bloom=false"` | Mutate and save the graphics settings through the real APPLY path, to prove persistence across relaunch (the mouse settings' relaunch is `route-session-relaunch`'s) |

`AutomatedRunDriver` reads the variables that choose a session and finds the QA
tools; `ReleaseSmoke`, `SettingsOverrides`, `Renderer`, `Window` and `AudioManager`
read the rest of the first table. How the two halves meet is in
[ARCHITECTURE.md](ARCHITECTURE.md#source-sets-and-the-qa-seam).

Example:

```bash
VEYLON_SEED=20260716 VEYLON_SCENE=day VEYLON_SHOT=6 ./gradlew runQa
```

#### Isolated QA data

Saves, settings and captures live in the data directory, which on Windows is the
working directory — the checkout itself when you run from Gradle. The three save
slots and their backups are `saves/slot-N.sav`, `saves/slot-N.backup-1.sav` and
`saves/slot-N.backup-2.sav` inside it. Keep QA away from the real slots:

- Tests always run with `-Dveylon.dataDir=build/test-data/<task>`, set by
  `build.gradle` for every `Test` task, and each worker JVM moves to its own
  `worker-<id>` directory inside it (see "Test workers, isolation and CI"
  above). `SaveSlotIsolationTest` checks both, and that every slot, backup and
  set-aside file resolves inside it.
- `-PveylonDataDir=build/qa/<name>` gives a session started with `run` or `runQa`
  a data directory of its own. The game then reads and writes only there,
  including F5 saves.
- `runQa` without it uses `build/qa/session`, never the player's data. That
  directory is kept between runs, so name a new one for a route that needs empty
  slots and for evidence you want to keep. `run` without it plays on the player's
  data.
- `VEYLON_GENERATOR=urban-dev`, every city scene (`urban_*`), `save_audit` and the
  frontend routes (`route`, `route-load`, `route-refusal`, `route-slots`,
  `route-session`, `route-session-relaunch` and the three `route-release`
  launches) refuse to start unless the data directory is set and differs from the
  player's own (`AppPaths.isolatedFromPlayerData`): each of them can press F5 into a slot.
  Automated sessions start on slot 1, and none of them autosaves unless
  `VEYLON_AUTOSAVE=on` asks.
- The autosave settings, `veylon_autosave.properties`, and the mouse settings,
  `veylon_controls.properties`, sit in the data directory beside the graphics
  and audio settings; `SaveSlotIsolationTest` checks that too. Both are read
  once when the game starts, so a headless `Game` never reads a player's file.
  The playtest journal's switch, `veylon_journal.properties`, is a third of the
  same kind, and its folder, `playtest`, is in the data directory as well. A run
  from the checkout without `-PveylonDataDir` leaves both at the repository
  root, where Git ignores them.
- The release smoke runs without an isolated directory, so it saves and loads
  through a folder of slots of its own, `build/qa/smoke-slots` inside the data
  directory, and never touches the player's.

```powershell
$env:VEYLON_SEED='20260731'
.\gradlew.bat runQa -PveylonDataDir=build/qa/urban
```

#### Default-path acceptance (urban package 26)

Since package 26 the abandoned city is the ordinary new world. NEW FRONTIER opens
on it, with the wilderness one key away (`W`) and labelled as the legacy world;
Survival and Creative are chosen as before (`S`/`C`). The native default-path route
plays it from the title with ordinary keys over two launches that share one
isolated directory, as a player quits and comes back:

```powershell
$env:VEYLON_SEED='20260731'; $env:VEYLON_CAPTURE_TAG='route-survival'
$env:VEYLON_FRONTEND='route'
.\gradlew.bat runQa -PveylonDataDir=build/qa/route-survival
$env:VEYLON_FRONTEND='route-load'; $env:VEYLON_CAPTURE_TAG='route-survival-load'
.\gradlew.bat runQa -PveylonDataDir=build/qa/route-survival
```

The first launch needs an empty slot 1. It captures the title, NEW FRONTIER on
the city and on the wilderness, the slot picker on slot 1 (0.9.1 milestone 04),
the loading card and the refuge, and checks that the new city was written into
slot 1 at once; searches a ground-floor cupboard of the refuge with the use
button from an empty hand (its pose staged beside it) and takes one stack through
the screen's transfer command; walks, opens the map and presses F5. In Survival
it then dies through the player damage gate, captures the city's death card,
wakes at the refuge with what it carried and loads the slot over the live world
with F9; with `VEYLON_GAME_MODE=creative` it chooses Creative with `C` and flies
instead. Then the pause menu, which names the slot, its graphics and audio
screens, and `Q`. The second launch opens the slot picker with `L` on the slot
saved last, loads it with Enter and must hold exactly what the first saved
(`SaveAuditQaScene.durable`), then visits the pause screens and quits. Each
launch prints `[frontend-route] ... pass=true` with the keys it pressed; the route
has no headless twin because its screens draw only with GL, and
`DefaultCityAcceptanceTest` drives the same controller through its seams.

`route-refusal` (0.9.1 milestones 03 and 04) plays what a player meets when a
slot holds a save of another version. When slot 2 is empty and the 0.9.0 build's
`route` launch has left `saves/veylon.sav` in the same isolated directory, it
copies that file into slot 2 first, reading the old file only. It hashes slot 2
and `veylon.sav`, presses `L` and captures the picker with slot 2 as another
version and the old file's note, chooses slot 2 with `2` and Enter and captures
the reason under the cards, then starts a new city in the empty slot 1 with `Esc`,
`N`, Enter and Enter, checks that both hashes are unchanged, visits the pause
screens and quits. It never presses F5, and prints the hashes before its pass
line. `SaveRefusalRoutingTest` drives the same paths headlessly; F9 on a slot of
another version is covered there.

`route-slots` (0.9.1 milestone 04) needs an empty isolated directory and plays
every state of the slot picker in one launch: the picker with every slot empty;
a new city in slot 1, F5 (its first save becomes the newest backup) and the pause
menu naming slot 1; a Creative wilderness in slot 2 and F5. Each world is left
through the pause menu's `R` and `N` (0.9.1 milestone 06), and staged between the
title visits slot 1's save is damaged on the
disk and slot 3 is given a save of another version: `veylon.sav` when it is
there, else slot 2's save under a later epoch. `L` then shows a damaged slot with
its backup, a ready slot and another version; Enter on slot 3 says why it does
not open; `R` asks to restore slot 1 and `Y` restores it, which must load the
world of its first save and set the damaged file aside unchanged as
`slot-1.damaged.sav`. NEW FRONTIER's picker then asks before replacing slot 2
and before deleting it, and `N` keeps it both times. Captures `01-title` to
`10-delete-confirm`; prints `[frontend-route] slots …` and its pass line.
`SlotPickerRoutingTest` drives the same paths headlessly.

```powershell
$env:VEYLON_SEED='20261120'; $env:VEYLON_CAPTURE_TAG='slots-720p'
$env:VEYLON_FRONTEND='route-slots'; $env:VEYLON_RESOLUTION='1280x720'
.\gradlew.bat runQa -PveylonDataDir=build/qa/slots-720p
```

The release smoke ships with the game, so `run` and a packaged build play it. It
runs on the city by default; the wilderness smoke, with its fortress approach,
needs `VEYLON_GENERATOR=wilderness`. Wilderness benchmark and capture scenes,
played with `runQa`, keep the wilderness without a selector. With
`VEYLON_GAME_MODE=creative` the smoke also flies east from 5.2 to 6.8 s and must
cross a loaded chunk; in a city that flight starts two blocks above the highest
roof on its way (printed as staged), since a flight from inside the refuge met its
walls and, on some seeds, crossed nothing (0.9.1 B18).

#### Autosave QA (0.9.1 milestone 05)

`VEYLON_SCENE=urban_autosave` plays every autosave trigger in the default city
into slot 1 of an isolated directory, and refuses to start without one or
without `VEYLON_AUTOSAVE=on`. It saves the new city into slot 1 as NEW FRONTIER
does, then with ordinary keys: walks into the abandoned flat beside the starter
refuge and claims it at its bed with crouch and F; sleeps in that bed at night
(the clock staged forward) until morning; lets a staged timer run out; and in
Survival keeps a staged infected hunting the player while the next timer runs
out, which must hold that autosave for four seconds until the body is taken
away. Each autosave must show SAVING... before it is written and log
"Autosaved to slot 1."; each is captured twice (`01-claim-saving`,
`01-claim-autosaved`, `02-asleep`, `03-wake-…`, `04-timer-…`,
`05-hunted-no-autosave`, `06-after-the-pursuit-…`). F9 then opens the slot,
which must hold exactly what the last autosave wrote
(`SaveAuditQaScene.durable`), and slot 1 must have kept two backups. It prints
each autosave's milliseconds on its pass line, and the game prints
`[autosave] slot=… trigger=… ok=… ms=…` for every autosave and
`[autosave] … waits: <reason>` whenever one waits. `AutosaveQaSceneTest` plays
the same tour headlessly in both modes. `VEYLON_FRONTEND=autosave` pins the
options screen.

```powershell
$env:VEYLON_SEED='20261120'; $env:VEYLON_AUTOSAVE='on'
$env:VEYLON_SCENE='urban_autosave'; $env:VEYLON_CAPTURE_TAG='autosave-survival'
.\gradlew.bat runQa -PveylonDataDir=build/qa/autosave-survival
```

#### Session QA (0.9.1 milestone 06)

`VEYLON_FRONTEND=route-session` needs an empty isolated directory and plays, with ordinary
keys, what milestone 06 added: NEW FRONTIER with the seed it offers, the seed typed as words
(`E`, the words, `Enter`) and rolled again (`R`); the words typed once more and a city of
their seed started in slot 1; the pause menu naming the city and its seed; `C` and the
CONTROLS screen, set to 170% and invert-Y with the arrow keys and `Enter`, then applied with
F5, which must write `veylon_controls.properties`; `R` and the question on the way back to the
title, cancelled with `Esc`, then answered with `Enter`, which must save slot 1 and return; `L`
and the slot's world again; `R` and `N`, which must leave slot 1 byte for byte; and NEW
FRONTIER once more, with nothing typed carried over. `route-session-relaunch`, run next with the
same directory, must find 170% and invert-Y read at launch and shows them on the title's
CONTROLS screen. Captures `01-title` to `10-title-returned` and `01-controls-persisted`; each
launch prints `[frontend-route] session …` and its pass line. `NewFrontierSeedTest`,
`ReturnToTitleRoutingTest`, `ReturnToTitleTest` and `ControlsOptionsRoutingTest` drive the
same paths headlessly. Mouse look is off in every automated session, so the turn itself is
`MouseLookTest`'s. `VEYLON_FRONTEND=controls` pins the CONTROLS screen.

```powershell
$env:VEYLON_SEED='20261120'; $env:VEYLON_CAPTURE_TAG='session-720'
$env:VEYLON_FRONTEND='route-session'; $env:VEYLON_RESOLUTION='1280x720'
.\gradlew.bat runQa -PveylonDataDir=build/qa/session-720
$env:VEYLON_FRONTEND='route-session-relaunch'; $env:VEYLON_CAPTURE_TAG='session-720-relaunch'
.\gradlew.bat runQa -PveylonDataDir=build/qa/session-720
```

#### Defect sweep QA (0.9.1 milestone 07)

Two scenes show defects milestone 07 closed, before and after, in the wilderness.
`VEYLON_SCENE=fort_captive` needs `VEYLON_GAME_MODE=creative` (it refuses a Survival
player, whom the garrison would fight): it finds the nearest generated hostile settlement
with a caged captive, lets the settlement's own slow tick bring its people to life, breaks
the two bars of the cage's side that has room and puts the camera outside them, looking
in, then sets the captive alight at 2 s. The console prints `[captive]` lines with the
captive's feet and head against the cage floor and roof, whether its body overlaps a block
and how far it moved, ending in `fort_captive pass=true` or `pass=false`; a captive set
alight runs out through the broken bars. `VEYLON_SCENE=dismember_player` sets off a scrap
bomb's blast at the Survival player's feet at 1 s and lets the game's own death transition
run: the death card, its view of the remains and the remains falling behind it, then
waking at the crash site when the card ends at about 4 s; it prints the card's camera
against the eye and when the pieces came to rest, and refuses a Creative player.
`CaptiveQaSceneTest` and `DismemberPlayerSceneTest` stage both headlessly. The death and
victory cards themselves are the default-path route's `11-death` and the mission tour's
`12-the-city-answers`.

```bash
VEYLON_SEED=20261126 VEYLON_SCENE=fort_captive VEYLON_GAME_MODE=creative VEYLON_SHOT=1,2.4,3,6 \
  ./gradlew.bat runQa -PveylonDataDir=build/qa/captive
VEYLON_SEED=20261126 VEYLON_SCENE=dismember_player VEYLON_SHOT=0.9,1.3,2,3.5 \
  ./gradlew.bat runQa -PveylonDataDir=build/qa/player-blast
```

#### Day temperature QA (0.9.1 milestone 08)

`VEYLON_SCENE=day_curve` reads the day's temperature off the debug overlay (F3, which the
scene shows) where the swing is plainest. In the wilderness it stands on the `day` scene's
meadow site; with `VEYLON_GENERATOR=urban-dev` it plays the city and stands at the industrial
yards' district-tour stop, the gateway of a fenced yard in the warmest district, under the
sky. It holds clear weather and no world event, sets the clock to noon of the first day and
at 2.5 s moves it on to 03:00 of the second, both in the Mild Season: capture at 2 and 4 s.
The console prints `[day-curve]` lines with the clock and the air at each reading, ending in
`pass=true` when noon is the warmer (on the inverted curve before milestone 08 it printed
`pass=false`). `DayCurveQaSceneTest` plays both headlessly, and `DayTemperatureCurveTest`
holds every district and biome to the curve.

```bash
VEYLON_SEED=20260731 VEYLON_SCENE=day_curve VEYLON_SHOT=2,4 \
  ./gradlew.bat runQa -PveylonDataDir=build/qa/day-curve-meadow
VEYLON_SEED=20260731 VEYLON_SCENE=day_curve VEYLON_GENERATOR=urban-dev VEYLON_SHOT=2,4 \
  ./gradlew.bat runQa -PveylonDataDir=build/qa/day-curve-yards
```

#### Release acceptance QA (0.9.1 milestone 09)

`VEYLON_FRONTEND=route-release` plays the 0.9.1 acceptance scenario from the title in the
session's world kind (the city, or the wilderness with `VEYLON_GENERATOR=wilderness`) and mode
(`VEYLON_GAME_MODE`). It needs `VEYLON_AUTOSAVE=on`, empty slots and a save of VEYLON 0.9.0 as
`saves/veylon.sav` in its isolated directory: copy one in that the 0.9.0 build wrote, its
`route` launch's `saves/veylon.sav` or its smoke's `build/qa/smoke-save.dat`. With ordinary
keys it starts a world of the typed seed "safe saves" in slot 1; in a city it searches a refuge
cupboard; at a staged night (the clock forward to 23:15, clear weather) it sleeps in a bed with
`F`, the refuge's nearest in a city and in the wilderness a bedroll staged on the ground beside
the survivor, and the waking's autosave must show SAVING... before it writes slot 1; `R` and `N`
leave the world. A second world, of the offered seed, starts in slot 2, walks, opens the map and
saves with F5; `R` and `Enter` save it again on the way to the title, so F5's save must be slot
2's newest backup. LOAD FRONTIER then opens slot 1 and slot 2, and each must hold exactly what was
saved into it: the same `SaveAuditQaScene.durable` digest, kept in the frame the save was written
and compared in the frame the load begins to play (a later slow tick may register a site the save
did not hold), the slot's file unchanged since, and the clock and play time of its summary.
0.9.0's save is copied into slot 3, which the picker must show as another version and refuse with
both files unchanged; then the title's CONTROLS are set to 170% and invert-Y and applied.
`route-release-relaunch`, run next in the same directory, must find the mouse settings read at
launch and opens both slots again; `route-release-restore`, run in a copy of the directory,
damages slot 2's save on the disk, restores it from its newest backup with `R` and `Y`, and the
world must be the one F5 saved, the damaged save set aside unchanged. Each launch prints
`[frontend-route] release …` with the slots' hashes and its pass line; the captures run from
`01-title` to `21-controls-changed` (20 without a city's search), then four and three.

```bash
mkdir -p build/qa/release-city/saves
cp <0.9.0 save> build/qa/release-city/saves/veylon.sav
VEYLON_SEED=20261127 VEYLON_AUTOSAVE=on VEYLON_FRONTEND=route-release \
  ./gradlew.bat runQa -PveylonDataDir=build/qa/release-city
VEYLON_SEED=20261127 VEYLON_FRONTEND=route-release-relaunch \
  ./gradlew.bat runQa -PveylonDataDir=build/qa/release-city
cp -r build/qa/release-city build/qa/release-city-restore
VEYLON_SEED=20261127 VEYLON_FRONTEND=route-release-restore \
  ./gradlew.bat runQa -PveylonDataDir=build/qa/release-city-restore
```

#### Urban planning QA

The urban scenes play the default city without a selector and need `runQa` and an
isolated data directory; recorded commands that set `VEYLON_GENERATOR=urban-dev` play the
same city. With `VEYLON_GENERATOR=wilderness` the tours and `urban_starter_manual`
fail at once, and the street, fixture, apartment, loot, infected and navigation
scenes print a notice and stay inactive.
In the city each of those scenes prints `[urban-qa] plan ...` diagnostics for the
four regions that meet at the origin (overlaps, parcel rules, routes and seams,
all expected to be 0) and the spawn column.

| Scene | What it shows |
|---|---|
| `urban_streets` | Eye level on a corner sidewalk, looking north up a local street to the avenue on the region edge |
| `urban_intersection` | An elevated view of the avenue crossing where four regions meet at the origin |
| `urban_seam_walk` | Real player movement east along a local street from x −40 to x 40, across the region seam at x 0; at 24 s it prints `[urban-qa] seam-walk ... pass=true` when the walk crossed the seam and at least four chunk borders without a collision, an unloaded column or a change of ground height |
| `urban_fixtures` | Package 04's `FixtureShowcase` house beside the spawn: the facade (0–4 s); at 4 s the front door and a window are opened and the other window shattered through the production commands (facade again to 7 s); the door closed and seen from inside with its HUD prompt (7–10 s); the windows from inside (10–13 s); the stairs from their foot (13–16 s) and from the roof (16–19 s); at 19 s a real walk in through the front door and up the stairs, reporting `[urban-qa] fixtures-walk ... pass=true` at 32 s |
| `urban_fixtures_night` | The same house at 23:00 with lanterns lit inside: facade, windows from inside, stairs, the door from inside (shots at 3, 6, 9 and 12 s) |
| `urban_apartments`, `urban_apartments_night` | Actual generated boundary-spanning multi-storey apartment with B1. Seven scripted camera holds: street, entrance, kitchen, upper floor, basement, exit, stair foot. Capture at `3,7,11,15,19,23,27`. Logs and default filenames explicitly label scripted-camera appearance evidence; these views do not prove navigation. No staged structure, world lights or loot. |
| `urban_apartments_lit_night` | Supplemental 23:00 appearance sequence with the same seven scripted views. Adds exactly four QA portable torches through ordinary recorded block edits in previously empty cells, preserving structure and fixtures. Logs and default filenames identify the portable-light instrumentation; this is readability evidence, not generated utilities or human navigation. |
| `urban_apartments_manual`, `urban_apartments_manual_night` | Start-only positioning outside the same generated apartment, forced Survival, normal mouse look/movement/F interactions afterward. Without `VEYLON_SHOT`, stays open for a human walk. Record the seed, building id, mode, actual route, clipping/stair findings and exit. The scene itself never records a manual success. |
| `urban_loot` | Survival on real generated cupboards: abandoned kitchen search/take at 0–4 s, survivor cupboard search/take at 5–9 s, simulation/noise/ownership gate at 10 s. No structure or loot injection; the normal scheduler must advance searches. Capture `1,4,6,10,14`. Throws if the gate fails or searches have not completed by 13 s. Scripted positioning/commands, not a human walk. |
| `urban_starter_manual` | Fresh Survival city, normal controls and read-only five-second position/inventory evidence. No pose, weather, clock or supply injection. Walk from the bedroom through the courtyard to an apartment/shop, search with F, take supplies and return. Use a fresh isolated directory, capture the spawn, save with F5 and capture the return. |
| `urban_slice` | The package-11 slice gate in either mode on a fresh city, with its own clock, weather and events. The route forces an interior door and searches the nearest multi-floor apartment, which hosts no encounter; the block's threat comes from another. It handles an infected, searches the shop, bars the refuge's street door, eats, drinks, crafts the reinforced spear, quick-saves with F5 and quick-loads with F9 over the live world. It then revisits in reverse order. Prints `[urban-slice] pass=true`, three `memory` checkpoints and a timeline, writes 16 labelled captures and closes itself. |
| `urban_districts` | The package-13 district tour in either mode: a walked district transition, then a stop in each of the six districts by day and four of them again at night and in fog, wading into a flooded street. Poses between stops, the clock, the weather and a spear are staged and printed as staged. Prints `[urban-districts] pass=true`, writes 16 labelled captures and closes itself; it refuses the wilderness. |
| `urban_underground` | The package-14 route tour in either mode: street → basement → service passage → the neighbour's basement → street; a loose panel slid aside with F into the hidden cellar; stairs → bulkhead → roof → bridge or connector; a fire escape climbed and the stairs back down; the spawn station at night, lit with two placed torches, and its tunnel; a flooded tunnel waded. Poses between legs, the clock, the weather and a kit of a spear and torches are staged and printed as staged. Prints `[urban-underground] pass=true`, writes 16 labelled captures and closes itself; it refuses the wilderness. |
| `urban_ecology` | The package-15 ecology tour in either mode: by day the nearest growth site, crouched onto its membrane without waking the Veilmaw, then (Survival) one step back that wakes it, its telegraph and the lunge the backing player escapes, or (Creative) the unseen player beside it; a torch beside the node that burns it, the withered Veilmaw's membrane sacs cut with F, and F5/F9 keeping it dead; at night the second site's glow and a torch set inside its ground that the Veilmaw creeps to and smothers; a park's animals bolting inside the park and a roof flock; a Breacher blind to a crouched observer. Bodies are admitted through the production gate from a staged observer pose; that admission, poses between legs, the clock, the weather, the fire seed and a kit of a spear and torches are staged and printed as staged. Prints `[urban-ecology] pass=true`, writes 16 labelled captures and closes itself; it refuses the wilderness. |
| `urban_survivors` | The package-16 survivor tour in either mode: by day the camp nearest the spawn, entered by its rear door, a trade with its trader, food and water until the camp counts the player a friend, and its shared storage; the hidden refuge nearest the spawn, from its street door to the basement hall where its people are heard before anything is found, the loose panel slid aside with F, supplies until the civilians trust the player, and word of the camp, which they agree to move to; F5 and F9 with every person, need, debt and plan compared; a street far from both until both go dormant; the camp at night with everyone at their beds and the post, one sleeper seen by a torch placed with a right click; the next morning the civilians in the spare beds upstairs; and the empty refuge, whose shelf is left to the player. Every frame every survivor on screen must stand clear of solid blocks and inside its home. Conversation choices use the conversation screen's command and the shelf item the storage screen's transfer command; poses between legs, the forward-only clock, the weather and a kit of a spear, food, water, trade goods and torches are staged and printed as staged. Prints `[urban-survivors] pass=true`, writes 16 labelled captures and closes itself; it refuses the wilderness. |
| `urban_strongholds` | The package-17 stronghold tour in either mode: by day the guarded stronghold nearest the spawn, its sign and gate, the gatekeeper's rules, leave to come in as a visitor, the gate opened and shut and locked behind the player, the yard, a trade with its trader and the clinic's medic; a barracks door off the yard where a guard warns the visitor out (in Creative nobody perceives the player), and back to the yard with the pass kept; one staged infected met and put down at the gate by the gatekeeper while the player only watches; the raider yard nearest the spawn, entered through its back way's street door and crept down crouched to the unlocked rear door, unnoticed; F5 and F9 with every compound's memories, people and stores compared; a street far from both until both go dormant; and the stronghold at night, its people back once each with the watch at the gate and a stranger's knock answered through the shut gate (unheard in Creative). Every frame every compound person on screen must stand clear of solid blocks and inside their compound or its porch, or a guard within its leash. Conversation choices use the conversation screen's command; poses between legs, the forward-only clock, the weather, the infected and a kit of a spear, trade goods, food and water are staged and printed as staged. Prints `[urban-strongholds] pass=true`, writes 16 labelled captures and closes itself; it refuses the wilderness. |
| `urban_refuge` | The package-18 refuge tour in either mode: by day into the abandoned apartment beside the starter refuge and up to its first-floor flat, claimed at its bed with crouch and F as the second of three refuges and home; food and water put into its searched cupboard, now the refuge's storage; the flat's furniture taken apart crouched until salvage has given the planks and scrap for a door brace and three plank barricades, made by hand through the crafting screen's command (Creative salvage takes nothing, so there the materials are staged); the street door braced on one leaf and barred on the other and the rear door barred, the bed reading shut tight; one staged Breacher hammering the braced leaf until the brace splinters and the door breaks, put down at the breach (unheard in Creative), and the broken doorway boarded up; a barricade put up in the hall and taken down with no tool; one staged Veilbound kept out; at night a shut-tight sleep with the Veilbound outside and a quiet waking; F5 and F9 with the refuge compared, the staged bodies still about taken out first; and by day the nearest camp's bed refused. Poses between legs, the forward-only clock, the weather, the two infected and a kit of a spear, food and water are staged and printed as staged. Prints `[urban-refuge] pass=true`, writes 17 labelled captures and closes itself; it refuses the wilderness. |
| `urban_utilities` | The package-19 utility tour in either mode, in the starter refuge: by day a generator rebuilt at the kitchen bench through the crafting screen's command and put down in the kitchen's far corner, two work lamps and a water purifier built and put down with the use button and the lamps switched on with F, all dark; the nearest wreck that did not burn, its tank taken apart crouched with the pry tool for a fuel can (staged in Creative, where salvage takes nothing); two waterskins of stale water from the kitchen tap; at night the can poured in and the generator started, the lamps lit; the purifier found with its filter spent, packed with fibre, the stale water poured in and treated while its pump draws more of the building's, and a clean waterskin filled; one staged Veilbound in the courtyard hearing the generator through the wall (heard by nobody in Creative) and taken away; the generator switched off; started again and run until its tank is dry; its wear rebuilt with a spare part; F5 and F9 with every device, the pipes and the skins compared. Poses between legs, the forward-only clock, the weather, the infected and a kit are staged and printed as staged. Prints `[urban-utilities] pass=true`, writes 13 labelled captures and closes itself; it refuses the wilderness. |
| `urban_missions` | The package-20 mission tour in either mode: by day the camp nearest the spawn, its lookout asked about the old radio relay (the rumour: a district and a compass direction) and for help three times (medicine from a named clinic, the people hiding below the street and the relay mast); the hidden refuge that mission names, its loose panel slid aside with F and its people given food through the conversation's command, which readies the mission; the stronghold nearest the spawn, its gatekeeper given food until the ward counts the player a friend, then asked for the relay's codes and its transmitter module; the module taken through the storage screen from the Wardens' restricted stores ("Stronghold stores: shared with you as a friend") and reported at the gate; power cells and antenna cable from the nearest warehouse tool chest and office utility locker; the relay's roof, its cabinet reading "Relay mast: needs antenna cable and power cells" until both are fitted with the use button; a generator and a radio workstation built at the starter refuge's bench through the crafting screen's command and put down where the utility tour put its generator and kitchen lamp, the generator fuelled and started with F, the radio switched on and the call carried on the Wardens' codes for 60 seconds of generator time until the ending card ("THE CITY ANSWERS"), from which Escape carries on; the camp's two reports, each rewarded once; F5 and F9 with the objective and every mission compared. Captures `01-the-rumour`, `02-three-missions`, `03-the-loose-panel`, `04-the-people-below`, `05-the-wardens-codes`, `06-the-wardens-module`, `07-power-cells`, `08-antenna-cable`, `09-the-dead-relay`, `10-relay-repaired`, `11-on-the-air`, `12-the-city-answers`, `13-carrying-on`, `14-missions-reported` and `15-after-reload`. Poses between legs (into the Wardens' stores too, where a friend may walk), the forward-only clock, the weather and a kit of food to share, a pry tool, salvage for the bench and a fuel can are staged and printed as staged; `UrbanMissionRouteTest` gathers all of it in the city instead. Prints `[urban-missions] pass=true` with `before-save` equal to the final `state` line, writes 15 labelled captures and closes itself; it refuses the wilderness, and `UrbanMissionQaSceneTest` plays it headlessly in both modes. |
| `urban_onboarding` | The package-21 onboarding tour in either mode on a fresh city: the HUD as the session begins in the starter refuge (the field panel's "Flats · ground floor · your refuge" and the five first-session lines); M and the city map with home, the first steps and the storey sketch; the neighbour flats' cupboard, its line ("[F] Search the … (noisy, about N s)"), its search in progress on the storage screen and its contents; the HUD's "Flats · floor 1" upstairs and the map's floor sketch there; a pose before the starter district's nearest locked wooden door and its line ("Locked. Hold [LMB] to force it (loud), or go around"); a pose at the camp nearest the spawn, its lookout asked about the old radio relay (a wrapped answer) and for two missions; the map with the camp, the clinic and the two rumours; the HUD and the map at 23:00; the HUD in staged fog; F5 and F9 with the journal and the visits ledger compared. Captures `01-wake-in-the-refuge`, `02-city-map-home`, `03-search-prompt`, `04-search-progress`, `05-searched-contents`, `06-floor-hud`, `07-floor-sketch`, `08-locked-door-prompt`, `09-a-wrapped-answer`, `10-map-journal-rumours`, `11-night-hud`, `12-night-map`, `13-fog-hud` and `14-after-load-map`. A spear in Survival, the two poses, the forward-only clock and the fog are staged and printed as staged. Prints `[urban-onboarding] pass=true` with `before-save` equal to the final `state` line, writes 14 labelled captures and closes itself; run it with `VEYLON_RESOLUTION` and `VEYLON_UI_SCALE` for the HUD matrix. It refuses the wilderness, and `UrbanOnboardingQaSceneTest` plays it headlessly in both modes. |
| `urban_atmosphere` | The package-22 atmosphere tour in either mode, held still so captures taken at any revision frame the same views: by day a street in each of the six districts (`01` to `06`), a walk-up's entrance, kitchen, upper floor, stairs and basement (`07` to `11`), the hidden cellar of the refuge nearest the spawn with its people (`12`), the nearest stronghold's gate (`13`) and the first alien growth (`14`); at 23:00 the residential street, the kitchen, the cellar, the gate, the growth and the flooded street (`15` to `20`); in fog the quarantine and residential streets (`21`, `22`); in rain the upper floor and the commercial street (`23`, `24`); and at 15:00 the chalk mark beside that refuge's street door (`25`). Each view prints the acoustic zone, shelter, depth below the street, the light at the eye, the ambient mix, the weather's reach, the city's sounds so far and the interaction line. Poses, the clock and the weather are staged and printed as staged; no block, item or person is (standing in the cellar finds it, as walking in would). Prints `[urban-atmosphere] pass=true`, writes 25 labelled captures and closes itself; it refuses the wilderness, and `UrbanAtmosphereQaSceneTest` plays it headlessly in both modes. Run it again with `VEYLON_NO_EFX=1` for the dry audio route, whose log reads `EFX unavailable; dry playback enabled`. |
| `urban_economy` | The package-23 extended-play tour in either mode, in real time: the refuge's ground-floor stores searched with F, the first trip to the starter block's quiet apartment (its inner door forced by holding the left button, its utility locker, kitchen and bathroom searched), the reinforced spear at the refuge's bench through the crafting screen's command, a meal and a drink with the use button, the corner shop's shelf, a skin filled at the rain collector and another at the refuge's tap, the courtyard fire fuelled with planks and the tap water boiled, the day out indoors, the night slept in the refuge's bed with F; on day two the morning meal, a quiet flat in the next block searched floor by floor (a container behind a locked door is passed by), home, water and a second night; on day three F5 and F9, with the container ledger and the food and water in hand compared before and after. Captures `01-day1-refuge-morning`, `02-forced-door`, `03-first-trip`, `04-first-upgrade`, `05-corner-shop`, `06-water`, `07-afternoon`, `08-day2-morning`, `09-next-block`, `10-day3-morning` and `11-after-load`. The clock is never staged: days pass in real time (about 18 minutes in all) and nights by sleeping; the only staged pose is the next block's street door, printed as staged; infected that come near are fought by the route with the held weapon. Each morning and evening prints a `ledger` line (day, time, health, hunger, thirst, food, clean water, searches, meals, drinks, nights, threats). Prints `[urban-economy] pass=true` and closes itself; it refuses the wilderness, and `UrbanEconomyQaSceneTest` plays it headlessly in both modes. |
| `urban_performance` | The package-24 performance tour in either mode: measured legs, each after a 2 s settle, through a local street walked at walking pace across the region seam (28 s), the kitchen, upper floor and basement of the atmosphere tour's walk-up and the nearest transit platform and tunnel, each looked around for 10 s, the nearest stronghold's yard and the first quarantine growth site (15 s each, their people and threats about), a storm over the kitchen with 40 cells of the building set alight (15 s), five minutes of fast travel east above the roofs at 21.6 blocks a second, reported minute by minute and then with the heap collected, and F5, F5 again and F9 on the street. Each leg prints `[urban-performance] leg=…` with frames, average FPS, frame-time mean and p50/p95/p99/max, the CPU milliseconds of the control and simulation step, chunk generation, mesh rebuilds and world rendering, chunks generated and meshed, draw calls, triangles, chunks drawn, retained chunks, resident chunk meshes, heap and populations; the last prints the three frames of the keys, the first F5 apart from the second because the first save of a process also loads the code that writes it. Poses, the pace along a leg (the player is carried, never falling), full health during a leg and the fire are staged and printed as staged. Prints `[urban-performance] pass=true` and closes itself; it refuses the wilderness, and `UrbanPerformanceQaSceneTest` plays it headlessly with a short journey. Run it with `VEYLON_VSYNC=0` and no concurrent build. |
| `save_audit` | The package-25 save audit on a save of either world, the city or the wilderness, Survival or Creative: it needs no `VEYLON_GENERATOR`, but it reads and writes the save slot, so it refuses to run without an isolated data directory or without a save already in its slot (`<data directory>/saves/slot-1.sav`, the slot automated sessions start on). The automated world is replaced by that save exactly as F9 loads one, and a `[save-audit] loaded …` digest prints what a save must hold (blocks, containers and their contents, mode and Creative controls, and the city's or the wilderness's records). Then, with ordinary controls: a walk with W and mouse look to the nearest stored container at least two blocks off (F at doors on the way), its screen opened with the use button (F would serve a carcass or a person within reach first), or with no container within 24 blocks a short walk with W that must travel a block; the pack (or in Creative the catalog) with E and the map with M, each closed with its own key; then F5 and F9, after which the digest must be exactly what F5 wrote. Captures `01-loaded`, `02-container`, `03-pack`, `04-map` and `05-after-f9`; prints `[save-audit] pass=true` and closes itself. `SaveAuditQaSceneTest` plays it headlessly on the integrated city and on wilderness saves in both modes. To run it, put a save of this build into slot 1 first, for example one F5 wrote in another isolated session; a save of another version is refused as F9 refuses it, and the tour does not start. |
| `urban_catalogue` | The package-12 catalogue walk in either mode. It visits the nearest building of each commercial and civic family: a damaged grocer, a clinic and a security post that keep their locks, a school and an office block with upper floors, and a warehouse. Moving between buildings is a staged pose at each street door, and the run starts with a staged spear and pry tool; both are printed as staged. Inside it plays through the production input seam: the sign, a shop floor, the clinic's locked staff door, the street door, the dispensary forced by holding the left button and its stock searched with F, a treatment room, ground and upper classrooms and offices, the armoury lock, the squad room, a rack aisle and the workbench. Prints `[urban-catalogue] pass=true`, writes 16 labelled captures and closes itself. |

```powershell
$env:VEYLON_SEED='20260731'
$env:VEYLON_SCENE='urban_seam_walk'; $env:VEYLON_SHOT='3,9,14,25'
.\gradlew.bat runQa -PveylonDataDir=build/qa/seam-walk
```

Keep a shot at or after 25 s for the walk, because the run closes after its last
shot (33 s for `urban_fixtures`). There is one city, and every urban scene plays it:
furnished buildings with directional half-height stair treads, the starter refuge
and its finite supplies, commercial and civic buildings whose frontage signs read
through the interaction prompt, six districts with their overlays and climates,
and basements, service passages, a hidden cellar per residential region, transit
tunnels and stations under boundary avenues, and rooftop rails, bulkheads, fire
escapes and connectors. The HUD names the district, building, floor or route
underfoot and the player's refuge.

For infected acceptance, run `urban_infected_street` and
`urban_infected_apartment` separately with seed `20260731`, Survival, shots
`0.7,3,4.1,8,14,17`, distinct capture tags and fresh isolated data directories. The scenes use production anchor admission and unchanged generated
geometry. Scripted observer poses expose normal-scheduler pursuit/strike, an
unarmed player pain hit at 4 s, instrumented direct ignition at 6 s and a
head-height projectile at 10 s. These inputs supply no scavenging or ammunition
progression evidence. At 12 s a real save/load must preserve the defeated id
and non-harvestable humanoid remains; `[urban-infected] pass=true` is required
before 16 s. Wall-clock updates without simulation must fail. Inspect the tilted
head/braced shoulder, readable windup/pain/fire poses and settled body, plus
GL/KHR/native-audio diagnostics. Human playtesting/listening is deferred until after 22 (D-80).

For indoor navigation QA, run `VEYLON_SCENE=urban_navigation` with seed
`20260731`, Survival, resolution `1280x720`, shots
`2,12,20,21,24,54,84` and an isolated directory such as
`-PveylonDataDir=build/qa/m10-navigation-verified`. A fixture Veilbound starts at a
generated apartment entrance; scripted player poses and positioned gunshot
events supply evidence upstairs. The ordinary scheduler must move it through
doors and two floors. The target then relocates to an occluded basement pose;
the infected must retain its old evidence and give up. Require
`[urban-navigation] pass=true` before 85 s and zero GL/KHR/native-audio errors.
This is scripted pursuit/occlusion/expiry evidence, not a human escape walk.
No structure edits, path injection, supplied loot or save publication are used.
The runtime snapshot reports path queries/expansions/deferred/failures and
unsupported entries; the hard per-tick allowance is four queries / 2,800 nodes.

For contextual scavenging QA, use seed `20260731` and
`VEYLON_GAME_MODE=survival`. Set `VEYLON_SCENE=urban_loot`,
`VEYLON_SHOT=1,4,6,10,14`, a distinct `VEYLON_CAPTURE_TAG`, and run
`.\gradlew.bat runQa -PveylonDataDir=build/qa/urban-loot --console=plain`.
Keep the last shot at 14 s so an interrupted search cannot evade the deadline.
Unset frontend/smoke variables. Inspect hidden contents and progress during each
search, ownership warnings, readable instructions and the remaining supplies.
The log must report kitchen/owned noise, no abandoned theft, owned reputation
loss and `loot pass=true` with advancing clock and hunger. This scene teleports
between two real interaction targets; navigation evidence stays separate.
Closing with F/Esc keeps search progress. Left click transfers a stack; right
click transfers one. Full destinations and interruptions are covered through
production transaction/save tests rather than inferred from screenshots.

For a fresh starter route through normal controls:

```powershell
$env:VEYLON_SEED='20260731'
$env:VEYLON_GAME_MODE='survival'; $env:VEYLON_SCENE='urban_starter_manual'
$env:VEYLON_SHOT='5,1200'; $env:VEYLON_CAPTURE_TAG='urban-starter-normal-controls'
.\gradlew.bat runQa -PveylonDataDir=build/qa/urban-starter-fresh --console=plain
```

Use a new directory for each fresh route. The scene forces Survival but does not
drive movement, reset conditions or grant supplies. Follow room hints, open doors
with F, search cupboards, click supplies, return and save with F5. Its five-second
log records position, camera, screen, searched rows, food, water and first upgrade.
The final timed shot closes the session; close earlier after capturing the return.
Treat OS-scripted normal controls and human playtests as distinct evidence.

For the playable-slice gate (package 11), run each mode in a fresh directory:

```powershell
$env:VEYLON_SEED='20260731'
$env:VEYLON_GAME_MODE='survival'; $env:VEYLON_SCENE='urban_slice'
$env:VEYLON_RESOLUTION='1280x720'; $env:VEYLON_CAPTURE_TAG='m11-slice-survival'
Remove-Item Env:VEYLON_SHOT -ErrorAction SilentlyContinue
.\gradlew.bat runQa -PveylonDataDir=build/qa/m11-slice-survival --console=plain
```

Repeat with `creative` in the mode, tag and directory for the twin. The runner
plays through the production input seam. It holds W, Ctrl, F, C, 1–9, F5, F9
and the left and right mouse buttons, and turns the camera as mouse look would.
Container and crafting clicks use the commands those screens call. Nothing is
staged: no item, pose, block, body, clock or weather. The frozen capture list,
written as `<tag>_<label>.png` under the data directory's `screenshots/`, is:

`01-refuge-start`, `02-courtyard`, `03-apartment-entry`, `04-forced-door`,
`05-search-hidden`, `06-search-revealed`, `07-upper-floor`, `08-threat`,
`09-defeated`, `10-shop`, `11-barred-door`, `12-craft`, `13-after-load`,
`14-revisit-shop`, `15-revisit-locker` and `16-end`.

Require `[urban-slice] pass=true` and zero GL, KHR and native-audio errors.
Record the host, the three `[urban-slice] memory` lines and the route
observations (engaged and defeated ids, damage, harm events, minimum body
temperature, events, walked blocks and game minutes). The memory lines give
retained chunks and a post-GC best-effort heap sample; they are host
measurements, not budgets. `UrbanSliceRouteTest` plays the same scene headlessly
in `Game.run` order on the frozen slice seeds, in both modes. This scripted route
is not the human playtest deferred by D-80.

For the commercial and civic catalogue (package 12), run each mode in a fresh
directory:

```powershell
$env:VEYLON_SEED='20260731'
$env:VEYLON_GAME_MODE='survival'; $env:VEYLON_SCENE='urban_catalogue'
$env:VEYLON_RESOLUTION='1280x720'; $env:VEYLON_CAPTURE_TAG='m12-catalogue-survival'
Remove-Item Env:VEYLON_SHOT -ErrorAction SilentlyContinue
.\gradlew.bat runQa -PveylonDataDir=build/qa/m12-catalogue-survival --console=plain
```

Repeat with `creative` for the twin; a Creative break removes the dispensary door
instead of forcing it. The log names each chosen building (template, family,
variant, parcel, sign) and every staged pose. The frozen capture list is:

`01-grocery-sign`, `02-grocery-shelves`, `03-clinic-staff-door-locked`,
`04-clinic-lobby`, `05-clinic-dispensary-forced`, `06-clinic-dispensary-stock`,
`07-clinic-treatment`, `08-school-classroom`, `09-school-upper-floor`,
`10-office-desks`, `11-office-upper-floor`, `12-security-armoury-lock`,
`13-security-squad-room`, `14-warehouse-racks`, `15-warehouse-workshop` and
`16-end`.

Require `[urban-catalogue] pass=true` (forced dispensary, searched stock, highest
floor, two refused locked entries) and zero GL, KHR and native-audio errors.
`UrbanCatalogueQaSceneTest` plays the same walk headlessly in both modes. For a
failing template, `BuildingPlanDiagnostics.catalogue(seed, rx, rz)` and
`familyMatrix` name it (template, family, variant, parcel id, frontage, size and
storeys) instead of requiring a walk through the city.

For the six districts (package 13), run each mode in a fresh directory:

```powershell
$env:VEYLON_SEED='20260731'
$env:VEYLON_GAME_MODE='survival'; $env:VEYLON_SCENE='urban_districts'
$env:VEYLON_RESOLUTION='1280x720'; $env:VEYLON_CAPTURE_TAG='m13-districts-survival'
Remove-Item Env:VEYLON_SHOT -ErrorAction SilentlyContinue
.\gradlew.bat runQa -PveylonDataDir=build/qa/m13-districts-survival --console=plain
```

Repeat with `creative` for the twin. The tour reads its stops from the frozen
plans and prints each one. It first walks the nearest district boundary with W and
mouse look, from forty blocks inside one district across the avenue to forty
blocks inside the next, and requires the HUD's district and the `Entering …`
arrival line to change. It then visits one stop per district by day: overgrown
courtyard lawn, a plaza, a fenced yard's gateway, a duckboard over a flooded
street, a fenced civic square and a quarantine cordon checkpoint. At the flooded
stop it wades into the water, requires `inWater` and logs the wetness. It visits the
flooded, quarantine, industrial and civic stops again at night and the flooded,
quarantine, commercial and residential stops in fog. The poses between stops, the
clock, the weather and a spear are staged and printed as staged; no block is
changed. The frozen capture list is:

`01-transition-<from>`, `02-transition-<to>`, `03-day-residential`,
`04-day-commercial`, `05-day-industrial`, `06-day-flooded`, `07-day-civic`,
`08-day-quarantine`, `09-night-flooded`, `10-night-quarantine`,
`11-night-industrial`, `12-night-civic`, `13-fog-flooded`, `14-fog-quarantine`,
`15-fog-commercial` and `16-fog-residential` (seed `20260731` crosses from
`residential` to `commercial`).

Require `[urban-districts] pass=true` and zero GL, KHR and native-audio errors.
The `views` line pairs each capture with the HUD's district line and its climate
biome. `UrbanDistrictQaSceneTest` plays the same tour headlessly in both modes. For
a failing region, `CityPlanDiagnostics` reports overlay placement, cordon
checkpoints and routes around solid overlays, and `BuildingPlanDiagnostics.catalogue`
reports its buildings.

For basements, transit and rooftop routes (package 14), run each mode in a fresh
directory:

```powershell
$env:VEYLON_SEED='20260731'
$env:VEYLON_GAME_MODE='survival'; $env:VEYLON_SCENE='urban_underground'
$env:VEYLON_RESOLUTION='1280x720'; $env:VEYLON_CAPTURE_TAG='m14-underground-survival'
Remove-Item Env:VEYLON_SHOT -ErrorAction SilentlyContinue
.\gradlew.bat runQa -PveylonDataDir=build/qa/m14-underground-survival --console=plain
```

Repeat with `creative` for the twin. The tour reads its legs from the pure plans
of the spawn region (unheld buildings only) and prints them as one `plan` line.
Each leg starts from a staged pose and is then played with W, F, right click and
mouse look. The panel leg presses F until the panel opens and requires the
cellar to be recorded as found. The fire-escape leg holds W against the wall
until the body stands on the roof; the controller has no ladder descent, so the
tour returns by the stairs. The station leg runs at 23:00, places one torch on
the platform and one on the track with a right click, and requires the station
to be recorded as found. The flood leg stands in the nearest flooded district's
tunnel and requires `inWater`. Every view checks the place the HUD names. The
frozen capture list is:

`01-street-before-the-basement`, `02-basement-service-door`,
`03-service-passage`, `04-back-on-the-street`, `05-loose-panel-and-drag-marks`,
`06-hidden-cellar`, `07-roof-by-the-stairs`, `08-roof-bridge` (or
`08-roof-connector`), `09-fire-escape-climb`, `10-fire-escape-roof`,
`11-down-by-the-stairs`, `12-station-stair-at-night`, `13-dark-platform`,
`14-torchlit-platform`, `15-torchlit-tunnel` and `16-flooded-tunnel`.

Require `[urban-underground] pass=true` and zero GL, KHR and native-audio errors.
The `views` line pairs each capture with the HUD location line.
`UrbanUndergroundQaSceneTest` plays the same tour headlessly in both modes. For a
failing station or route, `TransitValidator` and `RouteProof` report the
unreached cells and fall traps.

For alien ecology and city wildlife (package 15), run each mode in a fresh
directory:

```powershell
$env:VEYLON_SEED='20260731'
$env:VEYLON_GAME_MODE='survival'; $env:VEYLON_SCENE='urban_ecology'
$env:VEYLON_RESOLUTION='1280x720'; $env:VEYLON_CAPTURE_TAG='m15-ecology-survival'
Remove-Item Env:VEYLON_SHOT -ErrorAction SilentlyContinue
.\gradlew.bat runQa -PveylonDataDir=build/qa/m15-ecology-survival --console=plain
```

Repeat with `creative` for the twin. The tour reads its legs from the pure
plans of the regions within three of the spawn (the two growth sites, a park
and a roof flock nearest it, and the nearest Breacher with a street to stand
on) and prints them as one `plan` line. Each body is admitted through the
director's production gate from a staged observer 24 blocks away facing away,
then the leg's pose is staged. The approach to the first Veilmaw is crouched on
a route that keeps 2.6 blocks from its fold cell; in Survival one step back,
uncrouched, wakes it, and the leg fails if its lunge strikes the backing
player. A torch placed with a right click beside the node must set it alight,
the Veilmaw must wither with its node, F must cut both sacs from its remains,
and after F5 and F9 the node must still be ash and its record a tombstone the
gate refuses. The night leg places a torch from just beyond the second
territory and requires the smother line. The park leg creeps up on the nearest hare
crouched and stands (Survival) and requires every animal to stay inside its
habitat. The frozen capture list
is:

`01-growth-site-by-day`, `02-crouched-on-the-membrane`, `03-telegraph` and
`04-after-the-telegraph` (Creative: `03-unseen-beside-it` and
`04-still-folded`), `05-node-alight`, `06-growth-burning`, `07-withered`,
`08-membrane-sacs`, `09-after-reload`, `10-growth-at-night`,
`11-lured-to-the-torch`, `12-torch-smothered`, `13-park-wildlife`,
`14-hares-bolt-inside-the-park` (Creative: `14-unseen-among-the-hares`),
`15-roof-flock` and `16-breacher-blind-to-a-crouch`.

Require `[urban-ecology] pass=true` and zero GL, KHR and native-audio errors.
The `views` line pairs each capture with the HUD location line and the body's
state and distance. `UrbanEcologyQaSceneTest` plays the same tour headlessly in
both modes.

For survivor camps and hidden civilians (package 16), run each mode in a fresh
directory:

```powershell
$env:VEYLON_SEED='20260731'
$env:VEYLON_GAME_MODE='survival'; $env:VEYLON_SCENE='urban_survivors'
$env:VEYLON_RESOLUTION='1280x720'; $env:VEYLON_CAPTURE_TAG='m16-survivors-survival'
Remove-Item Env:VEYLON_SHOT -ErrorAction SilentlyContinue
.\gradlew.bat runQa -PveylonDataDir=build/qa/m16-survivors-survival --console=plain
```

Repeat with `creative` for the twin. The tour reads its legs from the pure
plans of the regions within two of the spawn (the nearest camp and refuge, and a
sidewalk corner at least 170 blocks from both) and prints them as one `plan`
line. The camp is entered by its rear door, since a held walk-up's street door is
locked. The trader's two offers are read from the conversation and the first in
stock is traded. Food and water are given until the camp counts the player a
friend (at most six gifts), and its first stash container must then say "Camp
storage: shared with you as a friend". In the refuge's basement hall the tour
waits at most 30 seconds for "Somewhere behind the wall, someone is trying very
hard to be quiet." and fails if the refuge was found before its panel moved. The
civilians are told of the camp and given supplies while they answer that they do
not know the player well enough; they must agree to move. After F5 and F9 every
site's trust, fear, plans, debts and stash count and every person's health,
hunger and thirst must equal the values before the save. Far away, the tour waits
until neither site has a body on screen and the civilians are on the road, then
stages 23:00; at the camp every living member must be at their bed or the post
before it walks to the nearest sleeper and places a torch. It then stages 09:00,
visits the civilians in the spare beds (they must be the refuge's planned people,
standing in the camp) and ends in the empty cellar, taking one item from the
shelf they left with no theft line and no change of trust. The frozen capture
list is:

`01-camp-rear-door`, `02-inside-the-camp`, `03-trader-conversation`,
`04-a-fair-trade`, `05-the-camp-counts-you-a-friend`, `06-shared-camp-storage`,
`07-a-sound-behind-the-wall`, `08-panel-slid-aside`, `09-hidden-civilians`,
`10-a-civilian-speaks`, `11-they-agree-to-move`, `12-after-reload`,
`13-the-camp-at-night`, `14-civilians-in-the-spare-beds`, `15-the-empty-refuge`
and `16-left-to-you`.

Require `[urban-survivors] pass=true` with `wallFrames=0 strayFrames=0` and zero
GL, KHR and native-audio errors. The `views` line pairs captures with the HUD
location line or the storage owner line; the `before-save`, `after` and `deeds`
lines record each site's people, standing and plans and every answer.
`UrbanSurvivorQaSceneTest` plays the same tour headlessly in both modes.

For guarded strongholds and raider yards (package 17), run each mode in a fresh
directory:

```powershell
$env:VEYLON_SEED='20260731'
$env:VEYLON_GAME_MODE='survival'; $env:VEYLON_SCENE='urban_strongholds'
$env:VEYLON_RESOLUTION='1280x720'; $env:VEYLON_CAPTURE_TAG='m17-strongholds-survival'
Remove-Item Env:VEYLON_SHOT -ErrorAction SilentlyContinue
.\gradlew.bat runQa -PveylonDataDir=build/qa/m17-strongholds-survival --console=plain
```

Repeat with `creative` for the twin. The tour reads its legs from the pure
plans of the regions within three of the spawn (the nearest stronghold and
raider yard, the stronghold's clinic door and the barracks door nearest a
patrol waypoint, the raider yard's back way, and a sidewalk corner far enough
from both for dormancy) and prints them as one `plan` line; it waits up to 30
seconds for a compound's people to wake, since they activate on the ten-second
slow tick. At 10:00 it reads the sign over the stronghold's gate, asks the
gatekeeper about the rules and to be let in, and walks through the gate the
gatekeeper opens; inside, the gate must be shut and locked behind the visitor
within 15 seconds. Walks inside the compound keep to the cells a visitor may
use. F is pressed only while the prompt names the person the tour means to
talk to, since F works an aimed door or window first and greets the nearest
person in reach; otherwise the tour steps round to a free cell beside them,
at most six times, and records each step in `deeds`. The survivor tour shares
this talking step. The tour trades with the trader (the first offer in stock),
talks to the medic on the clinic's ground floor, then steps just inside the
barracks door: in Survival it waits at most 90 seconds for "Visitors keep to
the yard and the clinic. Out of there." and walks back out; in Creative it
waits for a guard to pass within three blocks in plain sight and requires that
nobody warns the player. Back in the yard the pass must be kept, nobody may
want the player gone and trust must be unchanged. From a staged pose on the
porch it stages one Veilbound on the street, never strikes it, and requires a
guard to meet it, put it down within 60 seconds and return to the porch, with
the gate shut and locked throughout. At the raider yard it walks in through
the back way's street door standing (a crouched F bars a door) and crouches
for the last 10 blocks to the rear door, which must be an unlocked way into
the yard, with no raider provoked or hunting and no damage taken. After F5 and
F9 every compound's trust, fear, pass, wanted and last-sighting minutes, hunt
cooldown, missing stores, capture, reward and stash count and every person's
health, hunger and thirst must equal the values before the save. Far away it
waits for both compounds to go dormant, stages 23:15 and returns to the gate:
every living person must be back once (nobody twice, nobody dead come back)
with the watch at the inner post and the gate shut and locked; a knock with
F must be answered through the gate in Survival and go unheard in Creative,
the gate staying shut. The frozen capture list is:

`01-the-stronghold-gate`, `02-the-gatekeeper-explains`, `03-let-in-as-a-visitor`,
`04-inside-the-stronghold`, `05-the-stronghold-trader`, `06-a-fair-trade`,
`07-the-clinic-medic`, `08-a-visitor-in-the-barracks`, `09-back-in-the-yard`,
`10-the-gatekeeper-meets-it`, `11-the-street-held`, `12-the-raiders-back-way`,
`13-the-back-door-into-the-yard`, `14-after-reload`, `15-the-gate-at-night` and
`16-knocking-at-night`.

Require `[urban-strongholds] pass=true` with `wallFrames=0 strayFrames=0` and zero
GL, KHR and native-audio errors. The `views` line pairs captures with the sign,
the HUD location line or the door prompt; the `before-save`, `after` and `deeds`
lines record each compound's memories, people and stores and every answer.
`UrbanStrongholdQaSceneTest` plays the same tour headlessly in both modes and
refuses the wilderness.

For safehouses, salvage and fortification (package 18), run each mode in a fresh
directory:

```powershell
$env:VEYLON_SEED='20260731'
$env:VEYLON_GAME_MODE='survival'; $env:VEYLON_SCENE='urban_refuge'
$env:VEYLON_RESOLUTION='1280x720'; $env:VEYLON_CAPTURE_TAG='m18-refuge-survival'
Remove-Item Env:VEYLON_SHOT -ErrorAction SilentlyContinue
.\gradlew.bat runQa -PveylonDataDir=build/qa/m18-refuge-survival --console=plain
```

Repeat with `creative` for the twin. The tour reads its legs from pure plans
and prints them as one `plan` line: the abandoned apartment beside the starter
refuge nearest the refuge's bed, its first-floor bed and the cupboard nearest
it, the first-floor furniture nearest the bed whose salvage, after its wear,
covers a door brace and three plank barricades, the street door's two leaves
and the rear door's, two hall cells behind the braced leaf and a street cell
three steps out, and the camp nearest the spawn with the bed nearest its way
in. At 10:00 it walks in and up to the flat. Crouched, the bed must read
"[F] Rest here  (crouch: claim these rooms as a refuge, 2 of 3)", followed by
the bed's own salvage hint; F must log "You claim the first-floor flat as a
refuge (2 of 3)", make the flat home and name the place "Your refuge". The
cupboard's screen must read "Your refuge's storage"; four dried berries and a
waterskin go in through the screen's transfer command. Each piece is taken
apart crouched with the attack button held: in Survival exactly what the
salvage table says it gives (storage also spills what it still held), in
Creative no materials, and every piece must be gone as a recorded edit. The
crafting screen, opened with C, makes a door brace and three barricades
through its command. From the hall the brace goes on the first street leaf
with the use button ("You bar the door and brace it from this side.", 90/90,
used up in Survival and kept in Creative); crouch and F bars the second leaf
and both rear leaves (a Creative crouch locks them), and the bed must read
"[F] Sleep in your refuge  (shut tight; crouch: give it up)". Walks inside the
shut refuge never chase a threat outside it.

Pacing the hall, the tour stages one Breacher on the street. In Survival the
brace must take the first blow and splinter before the door breaks, nothing
else may give, the refuge must then count a way in open, and the Breacher must
be put down within 150 seconds; two barricades then board the broken
doorway's two cells and the refuge must be shut tight again. In Creative
nothing may hunt the builder for 20 seconds and the braced leaf must stand. A
barricade put up on the hall floor must come down crouched with no tool for
two planks (nothing in Creative). One staged Veilbound must hear the hall in
Survival (nobody hears a Creative builder), never get into the building, leave
every defence as it was and lose the trail once the hall is quiet. At 23:15 F
on the bed must log "Your refuge is shut tight." with the Veilbound neither
keeping the sleeper awake nor drawn, and the waking must be a quiet "You wake
after …". Before F5 the staged bodies still about are taken out and printed
(`unstaged-infected`), since a save refuses a body that is no encounter
record; after F9 the claims, home, storage, salvaged furniture, barricades,
braces and bars must equal the `before-save` line. At 09:00 at the camp,
crouch and F on their bed must be refused with "These rooms are the camp's:
claiming them would be taking what is theirs." and nothing claimed. The frozen
capture list is:

`01-a-flat-claimed`, `02-supplies-stored`, `03-taking-it-apart`,
`04-what-salvage-gave`, `05-crafted`, `06-the-street-door-braced`,
`07-shut-tight`, `08-a-breacher-at-the-brace` (Creative
`08-a-breacher-outside`), `09-the-breacher-put-down`
(`09-after-the-breacher`), `10-the-breach-boarded-up`
(`10-the-street-door-after`), `11-a-barricade-in-the-way`, `12-taken-down`,
`13-a-veilbound-kept-out` (`13-a-veilbound-outside`), `14-asleep-in-the-refuge`,
`15-morning-in-the-refuge`, `16-after-reload` and `17-their-rooms-refused`.

Require `[urban-refuge] pass=true` and zero GL, KHR and native-audio errors. The
`views` line pairs captures with the bed, storage and door prompts and the HUD
location line; the `before-save`, `refuge` and `deeds` lines record the
refuge's claims, storage, salvage and defences and what each threat did.
`UrbanRefugeQaSceneTest` plays the same tour headlessly in both modes and
refuses the wilderness.

For the generated apartment appearance sequence use an isolated directory and a
tag such as `m06_scripted_camera_day`. Change the scene to
`urban_apartments_night` and use a separate night directory/tag for night evidence.
The night scene equips a handheld torch; the held model does not light terrain.
Native lighting/readability must therefore be assessed from actual captures.
Capture `urban_apartments_lit_night` separately to inspect interiors with portable
lights. Retain the raw night views; the supplemental scene does not establish
that abandoned buildings have power or that the player walked the route.

For the required human route, start with:

```powershell
$env:JAVA_HOME = (Resolve-Path build/tools/jdk25/jdk-25.0.4.1+1).Path # or another JDK 25
$env:VEYLON_SEED = '20260731'
$env:VEYLON_SCENE = 'urban_apartments_manual'
Remove-Item Env:VEYLON_SHOT -ErrorAction SilentlyContinue
Remove-Item Env:VEYLON_FRONTEND -ErrorAction SilentlyContinue
Remove-Item Env:VEYLON_SMOKE -ErrorAction SilentlyContinue
.\gradlew.bat runQa -PveylonDataDir=build/qa/m06-manual --console=plain
```

Walk from the street through the front door (F), find the kitchen, climb to an
upper room, descend to B1, then return outside. WASD/mouse and normal Survival
auto-step apply; no flight, teleport or scripted movement is used by this scene.
Headless `UrbanApartmentQaSceneTest` walks a continuous generated route through
production movement and door commands with swept-clearance routing;
`GeneratedApartmentTraversalTest` covers all four frontages and both modes.
These are automated physical checks, distinct from the human native gate.

For gameplay HUD work, use `runQa` and `VEYLON_SCENE=hud_showcase` with
`VEYLON_SHOT=3,7,11,16` for bow draw, reload, thrown weapon and mining states.
`hud_showcase_night` and `hud_showcase_fog` reuse the same fixed HUD fixture over
dark and foggy stages. Both Survival and Creative are supported. See
[HUD validation](graphics/HUD_VALIDATION.md) for the capture matrix, scale policy
and headless layout checks.

---

#### Headless building-plan diagnostics

After `./gradlew qaClasses`, run the read-only diagnostic command with JDK 25 (on macOS the
class path separator is `:`):

```powershell
java -cp "build/classes/java/main;build/classes/java/qa" com.veylon.world.urban.BuildingPlanDiagnostics
```

`BuildingPlanDiagnostics` and `CityPlanDiagnostics`, the city plan checks the urban
scenes print, are developer tools in `src/qa/java/com/veylon/world/urban` and do not
ship. The command plans the city's starter refuge and first commercial parcel for
three seeds and prints ground-floor diagrams, room functions, stable identities/fingerprints,
bounded accessibility counters and an intentionally invalid stair with its finite
repair. It creates no world, save, GL or OpenAL resources. `BuildingPlanTraversalTest`
stages proposal voxels only in headless worlds and drives real player movement up
and down all four stair orientations in Survival and Creative without jumping.
These are planning checks; `GeneratedApartmentTraversalTest` walks generated,
furnished buildings. Examples recorded in milestones 05 and 12 are in
[BUILDING_PLANS.md](urban-survival/BUILDING_PLANS.md).

#### Playtest journal and report

The playtest journal (0.9.2 milestone 07) records a tester's world in
`playtest/journal.txt` of the data directory. [PLAYTESTING.md](PLAYTESTING.md) is what
testers follow; how it is built is in
[ARCHITECTURE.md](ARCHITECTURE.md#the-playtest-journal-092-milestone-07). `playtestReport`
sums up the journals that testers send. Name files or folders; it also looks in the folders
inside a folder, and relative paths start at the project:

```powershell
.\gradlew.bat playtestReport --args="build/qa/testers"
```

- **Keep each tester's files in a folder of their own.** `journal.txt`, `journal-1.txt` and
  `journal-2.txt` in one folder are read as one journal, oldest first. A file with any other
  name counts as another tester's.
- It prints ASCII to the console in the order of the questions of
  [the urban DESIGN §16.5](urban-survival/DESIGN.md#165-what-tests-guarantee-and-what-only-a-person-can-judge):
  the worlds, food and water each morning, buildings and containers a day by kind and area,
  harm and deaths by source and area, the band scan, and the time to each relay stage in time
  played, game days and real days. The wilderness has a section of its own, with the beacon
  and the requests.
- Creative stretches and play that a load took back are in no other figure than their own.
  The head of the report also names sessions without an end, crashes, play while the journal
  was off, and lines it could not use.

To record a journal of your own without touching the player's data:

```powershell
$env:VEYLON_JOURNAL='on'
.\gradlew.bat run -PveylonDataDir=build/qa/journal
.\gradlew.bat playtestReport --args="build/qa/journal/playtest"
```

Every file starts with `# VEYLON playtest journal, format 1`; if that line was lost, it
stands again further down. Then each event is one line,
`<event> day=2 time=06:00 play=912 key=value ...`, where `play` is whole real seconds of play
in this world over all its sessions:

```text
start day=1 time=08:00 play=0 version=0.9.2 format=1 session=20261224T101530Z-1 utc=2026-12-24T10:15:30Z from=new world=city seed=20260731 mode=survival marked=false slot=1 area=residential at=12,41,30 relay=none
damage day=1 time=09:36 play=60 source=people by=scavenger amount=4.0 area=residential
end day=1 time=10:40 play=100 session=20261224T101530Z-1 utc=2026-12-24T10:17:10Z reason=title unsaved=100
```

`PlaytestFormat` documents every event, key and value. Three things matter when reading a
file by hand or in code:

- After a rotation the new file begins with the session's `start` line again, with
  `from=rotation`. It is not another session.
- A load takes the world back. Lines before it with a later `play` than its `start` line tell
  of play that no longer exists in the world, though the tester lived it.
- A killed game leaves no `end` line, and a power cut or a full disk can leave a line cut off.

## How to add…

### A block

1. Append a constant to `BlockType` — **never insert or reorder**, ordinals are
   the save format. Set hardness, `requiresTool`, `preferredTool`, `drop`,
   `dropCount`.
2. Give it a material in `MaterialRegistry` (texture, tint, light emission).
3. If it is not a full cube, handle its shape in `ChunkMesher`.
4. If breaking it should have side effects, add a case to the right helper in
   `PlayerBlockActions`: `spillContainerContents` for stored contents,
   `awardDrops` for yields, `applyVandalismConsequences` for reputation.
5. If it is interactable, add a prompt case in `InteractPromptBuilder` and a
   handler case in `WorldInteractions.rightClick` /
   `WorldInteractions.interactWithTargetBlock`.
6. Append its name to `SerializedEnumOrderTest.BLOCK_TYPE_ORDER`, and give it an
   item form (an appended `ItemType` with `places`) or a written reason in
   `CreativePalette.EXCLUDED` — `CreativePaletteTest` requires exactly one.
   `UrbanMaterialsTest` builds the whole material registry headlessly
   (`MaterialRegistry.census()`) and fails on a missing texture or material or on
   more than `MAX_LAYERS` layers; a weathered or damaged look is a material
   variant, not a new id.
7. Urban blocks (appended after `CAGE_BARS`) follow package 04's salvage rule in
   `FixtureActions`: a break yields at most the one item that places the block,
   and is refused when that item, or a container's contents, would not fit. A new
   door or window kind goes into `Fixtures.Kind` with its closed, open and broken
   ids; lock and bar state then comes for free from `World.fixtures`.

### An item

1. Append to `ItemType` (same ordinal rule) and fill in `ItemProps`.
2. Add an icon in `IconAtlas` — the smoke gate fails if any item lacks one.
   A placeable item gets a block projection for free from `MaterialRegistry`.
3. Add a `Recipe` in `CraftingSystem` and pick its `Station`.
4. Equipment also needs an `EquipSlot`; food needs a `FoodGroup`.
5. **Give it a Creative catalog category.** `CreativeCatalog.classify` decides
   membership in one place and `CreativeCatalogTest` fails if any item lands in
   none or in two. A Creative-only block form also belongs in `CreativePalette`,
   whose test fails if a `BlockType` is neither buildable nor given a written
   exclusion reason.

### A new way to hurt the player

Route it through `Player.hurt`, `Player.hurtPhysical` or `Player.addAffliction`
rather than writing `health` directly. Those three are where Creative
invulnerability is enforced, and a direct subtraction bypasses it silently.
`tickNeeds` is the exception that proves the rule: it subtracted health in
several helpers and each one needed its own gate.

Name what does the harm with a `HarmSource`; the playtest journal reports damage and
deaths by it. `Player.hurtPhysical`, `Player.hurt(float, HarmSource)` and
`Player.killBy(boolean, HarmSource)` require one, a person's blow passes the attacker's
role as well, and harm over time in the needs tick goes through `Player.drain`. Each
adds to `Player.harm` just before the health goes. The inherited
`hurt(float, boolean)` still compiles and counts as `UNKNOWN`: it is for tests, QA
staging and the smoke, never for new damage. Reuse a constant only when a tester
would call the harm the same thing. A new one gets a lower-case id that never changes
and a case in `HarmSourceCallersTest`, which reaches every source through its real
caller.

### A playtest journal event

1. Decide where the fact is known. If one or two places know it, give
   `PlaytestJournal` a method and call it there with what the system already holds.
   If many places write it, compare it in `PlaytestJournal.frame` with what was last
   written, and set the first value in `start`, so that a load does not report its past.
2. Add the event and its keys to `PlaytestFormat.Event`, new keys to
   `PlaytestFormat.Key`, both with a comment. Only ever add: the report also gets
   journals of other versions, and it counts and skips what it does not know. A changed
   meaning raises `PlaytestFormat.VERSION`.
3. Keep the journal's rules: no random number, no `Game.log`, no
   `World.settlementAt`, `World.settlementForRegion` or `UrbanSiteDirector.site`, which
   register what they return, no city plan the game has not just asked for, and no
   chunk. No path, name, typed text or exception message in a value; the seed, which may
   be a number the player typed, is the only exception. A frame with nothing to write
   allocates nothing, so build the line inside `write`'s supplier.
4. Pin the line's exact text in `PlaytestJournalTest`. Add the event to `ScriptedPlay`:
   `PlaytestSessionTest` plays it with the journal on and off, which must give the same
   saves, random streams, chunks and settlements, and checks that every event was written.
5. Say in `PlaytestReportInput.NEEDED` which keys the report cannot do without (it does
   not compile until you do), give the event a place in `PlaytestReport`, and add it to
   [PLAYTESTING.md](PLAYTESTING.md) if the file now holds something its table does not
   name.

### A projectile kind

1. Append to `ProjectileSystem.Kind` and give it a case in `fire`, `step`,
   `onBlockHit` and `onEntityHit`.
2. **Give it a row in the torso-wound table, or say it has none.**
   `ProjectileLethality.torsoWounds` and `torsoHealthFraction` switch over
   `Kind` with no default on purpose, so a new kind does not compile until it
   either states what a torso hit of it costs a person or joins the kinds that
   deal no impact damage and throw. A kind that deals impact damage to an `Npc`
   must also be classified in `ProjectileSystem.step`, which is where
   `HitZone.classify` is called with the entry point of the hit.
3. Decide whether it is a *bomb* for `ExplosionSystem`: a blast that passes
   `lethalToLiving` kills and dismembers every living body inside
   `power × LETHAL_RADIUS_FACTOR`, a Creative player excepted. The fire bomb
   deliberately is not one.

### A new way for AI to notice the player

Ask `Player.isPerceivableByAi()` before the detection, and gate the player-sourced
`WorldNoise.emit` or scent write the same way. It is the single predicate behind
R11, so a new sight cone, hearing check or targeting pass that skips it will make
a Creative player visible again. Consequences that do not depend on someone
noticing — reputation, ownership, theft, vandalism, bounty — stay ungated.

A brain that chases, stalks or searches for the player in a new state must also
be known to `ai.Pursuit` (0.9.1 milestone 05), which reads the existing states to
tell whether anything is going for the player, so an autosave waits, and clear
that state in `PlayerAwareness.forgetPlayer`.

### A new way to consume an item

Decide which side of D4 it is on. Using an item up *for its own effect* (placing,
firing, throwing, eating, drinking, treating, wearing out) checks
`PlayerAbilities.unlimitedItems()` at the call site and skips the `shrink`,
`remove` or `consumeDurability`. *Transforming, trading or moving* it (crafting,
cooking, fuelling, drying, smelting, trade, gifts, quest delivery, crate
transfers, equipping) keeps the Survival rule in both modes and needs no gate.

### A creature

1. Append to `Creature.CreatureType` (health, damage, speed, `predator`,
   `flying`, drops).
2. Build its model in `CreatureModels`.
3. Map its bones in `BodySkeleton.buildCreature` so a dead one ragdolls instead
   of dropping as a single rigid block. An entry names real `ModelPart` names,
   its parent joint, its pivot **in that parent's frame**, its rest vector,
   collision radius and hinge/cone limits — all readable from the model builder.
   Root joint pivots use the model frame. See
   [joint authoring](engineering/RAGDOLL_JOINTS.md) for the complete format.
   A type with no entry falls through to
   `BodySkeleton.rigid` and tumbles as one piece, which is a legitimate choice
   for something tiny rather than an oversight. All rest directions, including
   the skitterwing's sideways wings, are supported.
4. Describe how it comes apart in `FragmentAnatomy`: append a `BodyFamily`
   constant (the build fails until `BodyFamily.of` and the table switch cover the
   new type), list the model's joints parent first with the builder's own pivots
   and boxes, including any part the living animation moves, and declare the
   pieces core first. `AnatomyModels.validate` and `FragmentAnatomyModelTest`
   hold the table to the model and put the pieces back together; a split half
   shorter than `BodyFragmentConstants.MIN_SEPARATE_PIECE` must stay with its
   parent piece. Drawing the pieces needs nothing more: `FragmentModels`
   derives wound depths and culling bounds from the table and the model, and
   `SpeciesFragmentDrawTest` covers every `BodyFamily`. Add the type to the
   row in `SpeciesDismemberQaScene` (`src/qa/java/com/veylon`) and capture it (see
   the lethal combat QA section below). The family's ordinal and its pieces' ids are what
   `world.remains` saves, so append the family, pin it and its piece names in
   `SerializedEnumOrderTest`, and only ever append pieces afterwards. A save
   stores each pose joint by joint and refuses a joint table it does not have,
   so the new family, and any later change to a family's joints, moves
   `SaveEpochGuardTest`'s inputs (see "Saves and the save epoch" below).
5. Add spawn rules to `EntityManager` (biome, time of day, density cap).
6. Only touch `CreatureAI` if it needs behaviour the existing states don't
   cover, and put any new decision after the `FirePanic` call at the top of
   `CreatureAI.update`.

Fire needs nothing more: `FlameAnchors` places the new species' flames on the
boxes of its anatomy table, `CombustionSystem` burns any `Creature` at the
creature rates, and `FirePanic` makes it flee (a `flying` type by
`flightReach`, climbing). `AllLivingEndToEndTest`, `BodyCombustionTest` and
`FirePanicTest` build their cases from `CreatureType.values()`, so the new
species is thrown at, blown apart, set alight, made to panic and killed through
the production commands as soon as it exists — a missing anatomy table, flame
anchor or death payment fails there.

### An NPC role

1. Append to `NpcArchetype` (loadout, job, dialogue).
2. Add its daily schedule to `SettledNpcAI`. `FirePanic` runs before the whole
   settlement brain, so a burning resident of the new role flees rather than
   working, fighting or sleeping; nothing is needed for that.
3. Add visual distinction in `NpcModels`. Kit it wears is a box of the humanoid
   model, so its flames, char and blast pieces follow automatically.
4. If it should be placed by settlement generation, update
   `SettlementBuilder`'s resident roster.

`AllLivingEndToEndTest` stands every archetype in a settlement on the side its
kind takes (headhunters, scavengers and captives hostile; settlers friendly or
neutral) and blows it apart and burns it to death through the player's
commands, checking that its death is paid for exactly once.

### A biome

1. Append to `Biome` with surface/subsurface blocks and display name.
2. Add selection to `WorldGenerator` (temperature/moisture thresholds).
3. Add its vegetation pass and creature spawn table.
4. Check `SettlementBuilder` adapts — layouts are biome-aware.
5. The wilderness changes: follow "What a world generates" below.

### A settlement type

1. Append to `SettlementType`.
2. Add placement rules to `SettlementPlanner` (`plan(seed, gen, rx, rz)` must
   stay a pure function of its arguments — see the invariant below).
3. Add a layout to `SettlementBuilder`.
4. Add its resident roster and defensive behaviour to `SettlementManager`.
5. The wilderness changes: follow "What a world generates" below.

### An affliction

1. Append to `Affliction` with display name.
2. Add its damage rate to `PlayerConstants` and a case in
   `Player.tickAfflictions`.
3. Add a cure path in `PlayerTreatmentSystem` and the item that applies it.

### A world event

1. Append to `EventSystem.EventType`.
2. Add a roll bound and a duration to `EventConstants`. The bounds are
   cumulative and tested in ascending order, so inserting one means shifting
   every bound after it — only the gaps between them are meaningful.
3. Add an `EventDefinition` to `EventSystem.DEFINITIONS`, in bound order. Keep
   eligibility in its side-effect-free precondition and mutations in its effect;
   a rejected definition deliberately hands the same roll to the next rung.
4. Update the hand-maintained rung table in `EventSystem.slowTick`'s JavaDoc and
   extend `EventRollLadderTest`'s characterization/invariant coverage.
5. Add whatever modifier query other systems need (`growthMul`, `thirstMul`,
   `wolfCapBonus`, …) rather than having them check `isActive` directly.

### A flame that sets bodies alight

Only a real, exposed flame qualifies: light, warmth, an enclosed flame (a
lantern, a furnace), a glowing block or a held item never does (the list and
its reasons are in the
[combat and fire contract](engineering/ALL_LIVING_COMBAT_FIRE_CONTRACT.md) §4).

1. Give the flame a volume in the world: the part of its cell where the flame
   stands, reaching only into open neighbours so it never crosses a wall, a
   floor or the ground (`FireSystem.touchBurningBlock` is the model).
2. Report contacts from the system that owns the flame, in an
   `exposeContacts(Game, Entity, BodySweep)` method called from
   `CombustionSystem.sampleFlames`. Test the swept box with
   `BodySweep.touches` so a body crossing the flame between two fast ticks still
   touches it, and report with `CombustionSystem.expose(e, kind, intensity,
   byPlayer, sourceId, contactX/Y/Z)`. Look only at the cells under the swept
   box or at the flame's own bounded list; never load a chunk, never allocate.
3. Decide its weather: a flame the rain puts out asks
   `FireSystem.isRainedOn` and touches nobody while it is rained on or still
   wet; a sheltered one (a torch, a campfire) has no rule and the rain on the
   body's head puts the body out instead.
4. Pick its `CombustionSource` kind. The declaration order is the dominance
   order when several flames touch a body in one tick; each kind sets the heat
   gain (infinite lights on first contact), the afterburn it grants (at most
   `CombustionConstants.MAX_FUEL_SECONDS`) and its intensity. The enum is not
   saved, so a new kind may go wherever its dominance belongs.
5. Attribute it: `byPlayer` and the bottle's id for a flame the player's
   bottle started (so the player's attack is counted once per bottle),
   environmental with a stable per-cell id otherwise.
6. If people and animals should not walk into it, treat it the way torches and
   campfires are treated (`Entity.keepsOutOfFlames` in `VoxelPhysics`,
   `Pathfinder.passable`, `Steering.moveToward`'s sidestep).
7. Add its cases to `FlameSourceIgnitionTest` (catches the way it should, not
   through a wall or floor, not when out or rained on, overlapping flames burn
   as one), keep `CombustionAllocationTest` at zero, and add its row to the
   contract's §4.1 source table.

### A simulation system

1. Add a class in `simulation/`, with a `reset()` and a constants class beside it.
2. Implement `FastTickSystem`, `MediumTickSystem` or `SlowTickSystem` — pick the
   *slowest* cadence that still feels responsive. A stateful system without a
   scheduler bucket implements the base `SimulationSystem`.
3. Call its tick from the matching `Game` bucket and its `reset()` from
   `Game.newWorld`. Add it to `SimulationSystemContractTest`, including a
   behavior-level assertion for every per-world cache or counter it clears.
4. If it holds a `Random`, keep it on an instance reachable from `Game`, give
   that owner a seed hook and seed it from `WorldBootstrap` with a salt no other
   stream uses. Never put outcome randomness in a static field.
5. If it holds state that must survive a save, give it a stable-id section in
   `ExtensionSections` rather than growing the core body, and follow "Saves and
   the save epoch" below.

### A plan built ahead of the traveller

`world.LookAhead` builds pure plans before chunks and ticks need them; how it works and
what it costs is under "Dense-city streaming and chunk retention" in
[ARCHITECTURE.md](ARCHITECTURE.md). To add a kind of plan:

1. Make the plan a function of the seed and a `long` key, reached through one accessor
   that builds it on a miss and keeps it in a bounded cache. Anything whose order is state
   (a chunk, a registered site, a wilderness settlement) must not be planned ahead.
2. If `UrbanWorldState` keeps it in a `BoundedPlanCache`, add the cache to `takePlans`,
   `forgetPlans` and `planned` (`PlanCounts`), and its size and cap to
   `RuntimeBudgetSnapshot` and `RuntimeBoundsTest`. The cap has to exceed what the widest
   view and the way ahead hold at once, or planning ahead evicts what is needed next.
3. Implement `LookAhead.Kind`. `ready(key)` says whether the whole plan is cached and
   plans nothing; if a plan is built in parts, all of them count. `plan(key)` calls the
   accessor and returns true only when that lets a source name more work. A unit is never
   cut short, so split a plan of several milliseconds into several units where you can.
4. Offer the keys in a `LookAhead.Source` with two numbers: how soon the ground is needed,
   as `TravelWindow.steps` measures it, and the unit's turn among those of the same steps.
   The queue takes the lowest steps of all sources first and the lowest order within them,
   so a source needs no other source's numbers. For the city that is a `CityLookAhead.Unit`
   in the order one row of chunks wants it, whose ordinal is its order; another subsystem
   adds its source to the list in `ChunkStreaming.lookAhead`.
5. Never ask outside the source whether a plan is cached. `LookAheadJourneyTest` compares
   journeys with and without the queue and counts what ticks and chunks still plan;
   extend it.

### A city save section

1. Give the state one owner per world, normally a ledger on `UrbanWorldState`,
   which every new world replaces, and decide what is transient. A transient field
   on a longer-lived system gets its `reset()` from `WorldBootstrap` and an
   assertion in `GameLoopIntegrationTest`.
2. Write its codec in `save/` with a stable `urban.*` id and an int version, read
   every count with `readCount` against the same cap the live ledger enforces, and
   read only the version the writer writes. Either write the section for every
   world its predicate names and fail the load in `finishLoad` without it, or
   write it only when it holds something and let absence mean exactly "nothing".
   A city section applies to every city: ask `g.world.urban != null`.
3. Let the writer parse its own bytes with the reader's checks before returning
   them (a ledger of thousands of rows may pass each live record through the
   reader's row check instead, as containers and population do). Ask `PlanFacts`
   what the planners say of a place, and add its cell, building or site to
   `UrbanLoadOrder` through the section's `names`. Hold the read in
   `ExtensionSections.read` until the sections it cross-checks are in, so the
   order sections appear in never matters.
4. Add the fact to the integrated fixture (`IntegratedCityFixture.build` and
   `describe`) and the section to `UrbanSaveCorruptionTest.COUNT_AT` with the
   offset of its first count. Every round trip, revisit order, live-world load and
   corruption case of urban package 25 then covers it.
5. A new section changes the city's sample save, so re-record
   `SaveEpochGuardTest` as below.

### What a world generates

There is one city and one wilderness (`world.WorldKind`), and a change to what one of
them generates changes that world itself: terrain, caves, plans, routes, loot tables,
encounters, sites and settlements alike. There is no generator number, layout, template,
catalogue or content revision to put the new output behind, and none may be added.

1. Change the code. Give a new roll its own salt (`UrbanSalts` in the city), so the
   rolls that exist keep their values, and keep plans pure functions of the seed and the
   region: no result may depend on what was generated or planned before it. The numbers in
   `UrbanDomains` are fixed hash inputs, not revisions; changing one regenerates every city.
2. Run `WorldGeneratorFingerprintTest`. It names each pin that moved, with its new value.
   Every one should be a pin the change means to move; a refactor or an optimization moves
   none. Record the new values.
3. Run `SaveEpochGuardTest`, which digests the same output and what containers hold. While
   no release has shipped the current epoch, record the inputs it prints. Once one has, raise
   `SaveHeader.EPOCH` by one and record the new epoch's inputs: a save keeps only what
   changed, so an older one would open into another world and must not open at all.
4. Say in `CHANGELOG.md` that the world changed and, with a new epoch, that older saves do
   not open.

A third world would be a new `WorldKind` with a stored id that no save has used (never 1, 2
or 4–19, which named the generators 0.9.2 retired), its own branch in
`WorldGenerator.generate` and its own pins.

### A QA scene

QA code lives in `src/qa/java/com/veylon`, in the package `com.veylon`, so it reaches
the game's package-private state without anything becoming public. It never ships.

1. Write the scene as a package-private class there, with a `stage(...)` that places it
   and an `update(double elapsed)` that plays it. Return at once from `update` while the
   scene is not staged: every scene is updated every frame. Name it as the others are named
   (`...QaScene`, `...TourPlan`, `...Showcase`): `ShippedSourcesTest` knows QA classes by
   their names, and `build` fails on one in `src/qa/java` that it does not recognise and on
   one that is in `src/main/java`.
2. A scene outside the city gets a field, a case in `QaHarness.applyBenchmarkScene` and
   an `update` call in `QaHarness.updateShowcases`. A city scene is named `urban_*` and
   goes into `UrbanQaScenes` in the same three places, with its name in the harness's
   list of urban scenes. A tour played with ordinary keys extends `UrbanRouteScene`; one
   that talks to people extends `UrbanPeopleScene`.
3. Drive the game as a player does: press keys through `Input`, call the commands the
   screens call, and print what is staged. End with a line that says `pass=true` or
   `pass=false`, and ask for captures with `requestCapture` and the end of the run with
   `finishScriptedRun`, both on `AutomatedRunDriver`.
4. Do not call the scene from `src/main`: it does not compile. A scene that needs
   something the game does not offer gets a package-private seam on the production
   class. `QaTools` grows only when a scene must run at a new point of the frame.
5. Add a headless test that stages the scene and steps `update`, so that `build` notices
   when a change breaks it, and a row in the scene tables above with its command.

### Saves and the save epoch

A build opens only saves of its own format and save epoch
(`save.SaveHeader`; the owner's policy and decisions D-01 and D-16 to D-18 of
[the 0.9.1 design](roadmap/v0.9.1/DESIGN.md)). Nothing reads an older save:
there are no migrations, legacy readers, absence defaults for sections every
save holds, or historical fixtures, and none may be added.

- **What a change to saved state needs.** Change the writer and the reader
  together, keep the reader strict (bounded counts, validated ordinals and ids,
  exact lengths) and add round-trip and corruption cases. A refusal test builds
  foreign headers in code (`ForeignSaves`), never from a fixture.
- **The checksum and the summary** (0.9.1 D-22). Every save carries a CRC-32C of
  the whole file after its header, and then the summary the slot picker reads.
  A test that edits save bytes and means the reader's own check to refuse them
  reseals them first (`SaveSeal.resealed`, which `SaveEnvelope` and
  `CreativeSaveSections` already do); an unsealed edit is refused by the
  checksum, which a load checks last. Two saves of one state differ in their
  summaries (when, by which build, where), so compare them with
  `SaveSeal.withoutSummary`. The summary describes a save; only its play time is
  state, and its mode, mark and clock must match the body.
- **Slots.** The game's own saves go through `SaveSlots` (three slots, two
  rotating backups each); `SaveSystem.save(Game, Path)` writes a single file for
  tests and tools. A test that reaches the title, F5 or F9 gives its game a folder
  of slots of its own (`game.saves.useSlots(new SaveSlots(dir))`), since classes
  share a worker's data directory.
- **Autosave** (0.9.1 D-28 to D-32). An autosave is an ordinary save through
  `SaveSession.saveActive`. A moment that should be kept asks for one with
  `game.saves.autosave().request(...)` from the system that owns it, as
  `SleepSystem` does on waking and `RefugeSystem` on a claim; it never saves
  itself. `Autosave.frame`, at the end of `Game.playStep`, writes it once
  `Autosave.blocker` finds the moment safe. A new state that would make a save
  regrettable (a timed action, a new kind of danger) belongs in `blocker`, and
  a new way for AI to go for the player belongs in `ai.Pursuit`. A game nobody
  ran never autosaves: a test that wants it calls `autosave().permit(true)`
  and gives the game its own slots.
- **The guard.** `SaveEpochGuardTest` digests the layout (a sample save of each
  world kind), the enum tables a save stores, both world kinds' generation and,
  as an input of its own, the stored ids of the worlds a load accepts (`loadable`).
  The city sample holds the sections as a new city writes them, so most city
  sections reach it with no rows: when a section's rows change, raise that
  section's version, which the sample does carry.
  When it fails while the epoch is unreleased, check that the change was meant
  to alter saves, then paste the new values it prints into `RECORDED`. When it
  fails under a released epoch (`RELEASED` names it), raise `SaveHeader.EPOCH`
  by one and record the new epoch's inputs; never edit a released entry.
  Epoch 1 shipped with 0.9.1, and epoch 2, which 0.9.2 opened for its retirement
  of generators ([0.9.2 D-11](roadmap/v0.9.2/DESIGN.md)), with 0.9.2. Both are in
  `RELEASED`, so the next change to an input needs epoch 3.
- **Generation** is part of the contract, because a save keeps only what changed and
  the rest is made again from its seed and its world's kind. An intended change
  follows "What a world generates" above.

---

## Common pitfalls

**Reordering an enum breaks every save.** `BlockType`, `ItemType`, `Affliction`,
`Biome`, `SettlementType`, `NpcArchetype`, `CreatureType`, `BodyFamily` and the
creature/NPC state enums are persisted by ordinal, and so is each body family's
fragment piece list. Append only, so ordinals stay stable while an epoch is
developed; `SerializedEnumOrderTest` pins the orders, and `SaveEpochGuardTest`
counts any change, an appended constant included, as one that needs a new epoch
once the current one is released.

**Bulk block edits with `notify = true` are quadratic.** Each notified
`setBlock` triggers listener work. For anything larger than a few blocks, pass
`notify = false` and fix up heightmaps and lights once at the end.

**Settlement planning must stay order-independent.**
`SettlementPlanner.plan(seed, generator, rx, rz)` must return the same result
regardless of which regions were planned before it. Caching intermediate state
across calls will make worlds diverge depending on the player's walking route.

**Never start a thread.** The renderer, world and entity state have no
synchronization and the GL context is bound to the main thread. Budget the work
across frames instead — see `ensureChunks(..., budget)`.

**Case-insensitive text needs `Locale.ROOT`.** The host may run a Turkish default
locale, where `"IRON".toLowerCase()` is `"ıron"` and the Creative catalog stops
finding iron. Every `toLowerCase`/`toUpperCase` in comparison code passes
`Locale.ROOT`; `CreativeCatalogTest` sets a Turkish default and restores it.

**`World.getBlock` returns `AIR` for unloaded chunks.** That is not "there is
nothing there", it is "nobody has generated it yet". Anything that moves or
places by block lookup — Creative flight in particular — must check that the
chunk column is loaded first, or it will happily fly into ungenerated space.

**Tests must not touch GL.** `Game` is constructible headless, but `renderer`,
`ui` and `audio` methods that allocate GPU or OpenAL resources will fail without
a context. Drive gameplay through the tick methods and the command seams
(`updateBowCommand`, `performPlayerAttack`, `completePlayerBlockBreak`,
`interactWithBlockAt`, …), which exist precisely so tests don't have to
synthesize GLFW input.

**Any new `Random` must be seeded from the world seed.**
`WorldBootstrap` seeds every simulation and AI stream with a distinct salt so
their streams stay independent. Add yours there.
`WorldSeedDeterminismTest` reflects over every `Random` reachable from `Game`
and fails with your field's name if you forget — that test exists because ten
generators were previously missed, which made a settlement test intermittently
fail depending on what ran before it. Presentation-only randomness
(`AudioManager`, `NpcScreen`) is exempt and listed in that test.

**Adding transient player state?** Decide explicitly whether it survives a save.
Reload progress and bow draw deliberately do not.

**A straight split limb draws as one box, so hiding its tip hides nothing.**
`ModelPart.split` halves a box, and while the chain is straight the parent
draws the original whole cuboid — which is what keeps living models
pixel-identical. Hide a forearm and the upper arm still draws the whole arm.
Set `forceSplitDraw` on the parent (as `Animator.isolatePart` does for a piece
of a dismembered body) to make it draw only its own half; `resetPose` clears
it, so nothing leaks into the next thing posed from the shared model.

**A part built at an angle says so with `ModelPart.rest`.** Every pose starts
from `resetPose`, which returns each part to its rest angle; an angle written
straight into `rotX`, `rotY` or `rotZ` when a model is built is lost on the first
reset, which is how the quiver, the slung bow and gun and a held bow's tips were
drawn straight until 0.9.1 (B04). A pose still writes its own angles over the rest.

**Shelter from the rain needs headroom.** `FireSystem.isRainedOn` samples the
sky light of the cell *above* the one being tested, and the top of a column is
always fully lit, so a roof resting directly on a block does not shelter it —
leave a block of air between. This catches out test fixtures more than
gameplay: a tree's own canopy shelters the trunk beneath it because there is
air between the logs and the leaves.

**Wounds and blast records die with the `Npc` that carries them.** Torso wound
counts, the shot id that last wounded a torso and the blast record that marks a
body to be blown apart are transient fields on `Npc`, never saved. A person who
leaves the world and comes back — through a save, a load, or a settlement going
dormant and reactivating — returns at their stored health with no wounds. That
is deliberate, but it means anything you attach to an `Npc` instance is lost at
those three points.

---

## Testing conventions

- The default `test` suite is deterministic and headless; a fixed seed goes in
  the test.
- Wall-clock budgets are tagged `performance`, run only through
  `performanceTest`, and are calibrated for the machine recorded in
  `docs/PERFORMANCE_BENCHMARKS.md`. Do not add them to portable release
  packaging or re-baseline them on an arbitrary CI runner. Heavy profiles run in
  their own worker so their JIT profiles cannot move the calibrated figures:
  `rainPerformanceTest` (tag `rain-performance`) and `cityPerformanceTest` (tag
  `city-performance`, urban milestone 24: `UrbanCityPerformanceTest`, the dense
  city's startup, per-chunk planning, generation, lights and CPU meshing, streaming at
  walking and flight pace, the simulation of the dense scenes, a long journey's
  retained chunks, heap and save growth, the slow ticks and planning of five journeys
  through unseen regions, and saves and loads of a city as more of it is explored, under
  the launcher's 2 GiB heap). `performanceTest` depends on both.
- Pin the cost of planning as a count rather than a time where you can:
  `UrbanWorldState.planned()` says how many plans of each kind were built, whatever the
  host, and `HeadlessCityFrame` plays a frame of travel with its streaming and planning.
- Build an isolated arena rather than relying on generated terrain when the test
  is about mechanics — see `CombatSystemsTest.setUp`, which flattens four chunks
  to stone at y=40.
- Drive production entry points, not reimplementations of them. If a test needs
  a seam that doesn't exist, add the seam to the production class rather than
  making the test reach into private state.
- Name the test after the behaviour it pins, not the method it calls.
- Assertion messages should say what invariant broke.
- A Creative behaviour is pinned twice: the Creative case and its Survival twin
  from the same fixture. `SurvivalCreativeParityTest` and the `Creative*Test`
  classes are built in pairs for exactly that reason — a gate that accidentally
  fires in Survival is the failure mode worth catching.
- Tests see both source sets, `main` and `qa`, so a scene has a headless twin and an
  ordinary test may use a QA class as a fixture (`SaveAuditQaScene.durable`,
  `FixtureShowcase`). The tests of QA classes are in `src/test/java` like all others and
  run in `build`. A headless `Game` has no QA tools of its own: a test constructs
  the harness or the scene it plays.
- The suite is 2697 tests across 369 classes at 0.9.2.

---

## Known rough edges

Tracked honestly so nobody rediscovers them:

- **The event probability table is documented twice.** `EventSystem.DEFINITIONS`
  is executable authority, while the `slowTick` JavaDoc table is maintained by
  hand for readers. `EventRollLadderTest` protects the executable ordering and
  distribution, but cannot prove that the prose table was updated.

- **Performance budgets are single-machine.** `performanceTest` catches large
  simulation/save regressions on the recorded reference PC, not portable timing
  differences. Rendering still requires the fixed-seed OpenGL smoke gate.

- **Cadence interfaces are contracts, not dependency injection.** Systems still
  receive `Game` for cross-system coordination. Introducing a service locator
  or one facade per system would add indirection without narrowing that
  dependency and remains intentionally out of scope.

Audio preferences use `veylon_audio.properties` in the same AppPaths directory as graphics preferences. Use V from the title or pause menu, or the title AUDIO button. With `runQa`, `VEYLON_FRONTEND=audio` with `VEYLON_SHOT=2` captures the audio editor without a world; Apply saves and Back cancels live edits.

## Physical rain QA and contributor rules (0.7.1)

Use `runQa` with `VEYLON_SCENE=physical_rain`, `VEYLON_GAME_MODE=creative`, `VEYLON_SEED=711`
and `VEYLON_SHOT=4,9,14,19,24,29,34,39,44,49,54,59` for the 60-second native
sequence. Five-second phases cover ordinary rain, storm, shelter entrance,
elevated roof view, uneven terrain/foliage/water, moving at running speed, rapid
turning, 25% density, full density, clear-to-rain, stopping rain and snow. Captures
are wall-clock scheduled, so particle pixels vary with frame cadence; the stage,
seed and phase inputs are repeatable. Headless tests use fixed time steps.

Run `gradlew test --tests '*PhysicalRainTest'` and the reference-machine
`gradlew rainPerformanceTest` during development.
Keep new environmental physics in the packed particle arrays, use world-aware
updates in gameplay/QA, and keep all hot-loop scratch bounded. An impact must
come from loaded voxel traversal, never a predicted heightmap splash. Keep
cosmetic randomness out of simulation RNG, reserve shared particle space, and
update instance-packing tests whenever GPU attributes change. Cached columns
must follow World lifetime rules; never cache voxel contents across edits.

For a close inspection of one causal impact, use `VEYLON_SCENE=rain_impact` with
`VEYLON_SHOT=1,3,5,7`. It recreates the same seeded drop and freezes four physics
snapshots: falling, contact, ballistic scatter, expired. This scene deliberately
uses fixed simulation steps each frame so the short spray can be inspected in
native captures; the ordinary rain sequence exercises live continuous updates.

## Death ragdoll QA and contributor rules (0.7.2)

Use `runQa` with `VEYLON_SCENE=death_ragdoll_showcase`, `VEYLON_SEED=20260918` and
`VEYLON_SHOT=1,2,3,5,8` for the staged meadow: four animals and one settler
killed from known directions on one frame. Shots 1, 2, 3 and 5 freeze the
solver at 0.25, 0.8, 2.0 and 5.0 seconds; shot 8 repeats the last snapshot.
`death_ragdoll_sequence` does the same to a single wolf, side-on and close, for
reading one body frame by frame. Both keep the simulation paused and advance the
solver in fixed steps tied to elapsed wall-clock seconds, the way `rain_impact`
does, because a two-second tumble is too short to inspect at live frame cadence
and a wall-clock screenshot would otherwise land somewhere different every run.

0.7.4 adds close fixtures for the joints, with the same seed and shots:
`death_ragdoll_human` (a close human fall), `death_ragdoll_ledge` (a human at a
one-block shelf), `death_ragdoll_drape` (a fall across the shelf edge onto a
contrasting lower floor) and `death_ragdoll_quadruped` (the sequence wolf from
the side). `ragdoll_living` and `ragdoll_living_species` pin idle, walk and
attack poses at shots 1, 3 and 5, for one settler and a wolf or for every species.
Compare them before and after any model change: a straight split limb must still
draw the original cuboid. [Joint authoring](engineering/RAGDOLL_JOINTS.md)
documents the skeleton format and tuning, and the
[validation record](engineering/RAGDOLL_VALIDATION.md) holds the 0.7.4
before/after captures.

Run `gradlew test --tests '*Ragdoll*' --tests '*DeathRagdoll*' --tests
'*OverloadedDeadFlag*' --tests '*BloodBurst*' --tests '*BodiesSection*' --tests
'*CreativeBody*'` while working on this. On the reference machine,
`gradlew performanceTest --tests '*RagdollAllocationTest'` times a full field of
twelve bodies against its 1 ms budget.

Contributor rules this feature adds:

- **Gate anything that happens on death on `health <= 0`, never on
  `Entity.dead`.** The flag also means "remove me from the world" at seven sites
  where health is untouched — expired traders, fading raiders, stood-down war
  parties, routed survivors. `EntityManager.reallyDied` is the predicate;
  `OverloadedDeadFlagTest` drives the real AI paths that set the flag and fails
  if a despawn starts leaving a body.
- **Consequences fire on the tick of death; only the object left behind waits.**
  Reputation, loot, mission failure and resident bookkeeping that lagged a second
  behind the kill would read as a bug.
- **A body is positioned by its torso and drawn through its own `BodyPose`.**
  Orientation belongs on the draw transform, not the model root, or a roll
  becomes a rotation about world Z instead of the body's spine. Models stay
  shared singletons — never clone one per body.
- **Anything that poses the humanoid must run `Animator.applyAppearance`.**
  `resetPose` makes all 22 archetype accessories visible again, so a body posed
  without it wears a trader's pack, a raider's hood and a leader's mantle at once.
- **Keep the per-frame solver allocation-free.** `RagdollAllocationTest` holds
  the airborne and sustained ground-contact paths at zero with a 4 KB allowance,
  in the default suite rather than the performance one, because what it pins is a
  property of the code.
- **Limits and contacts decide the landing; nothing steers it (0.7.4).** There
  is no rest-pose spring and no roll or pitch target; the only assist is the
  one-time minimum toppling speed at launch. A body that lands wrongly needs a
  better limit, radius or torso box, not a pull toward a preferred pose.
- **A joint needs a real model part.** Split an existing box with
  `ModelPart.split` instead of adding a separate cuboid, list the joint
  parent-first in `BodySkeleton`, and keep
  `DeathRagdollTest.renderedParentChainsReachTheSolvedHandlesForEverySpeciesAndHumans`
  passing so the drawn limb sits where the solver put it.
- **Bump the body section when the joint layout changes, and read only the new
  version.** A load refuses any other version of the section, which
  `BodiesSectionTest` pins; the change also moves `SaveEpochGuardTest`'s inputs
  (see "Saves and the save epoch" above).

## Lethal combat and molotov QA and contributor rules (0.8.0)

Use `runQa` with `VEYLON_SEED=20260919` for every scene below; each one keeps the simulation
paused and advances the systems it is about in fixed steps tied to elapsed
wall-clock seconds, the way `rain_impact` does, so a shot requested at 1.2 s
shows the same moment on every run.

- `dismember_showcase` and `dismember_wall` (`VEYLON_SHOT=1,3,8`) blow four
  people apart at one second, the second with a stone wall three blocks behind
  them. `dismember_bomb` (`VEYLON_SHOT=2.2,4,9`) throws a real scrap bomb into
  a group of six, one of them outside the lethal radius; it goes off at 2.4 s.
- `dismember_species`, `dismember_species_wall` and `dismember_species_close`
  (`VEYLON_SHOT=0.5,1,3,8`, plus `1.3` in a second run with its own
  `VEYLON_CAPTURE_TAG` for pieces in flight) stand a hare, a bird in flight, a
  gloomstalker, the player's remains, a guard, a wolf, a deer and a thornhorn
  in a row, each in its own pose and heading, and blow them all apart at one
  second. The second scene adds a stone step and a wall behind the row, the
  third views the small end of the row from close by. The living clock is
  pinned, so the 0.5 s and 1 s shots must show the same bodies — the second
  with blood and, where the player's remains appear, nothing else changed.
- `molotov_ground`, `molotov_tree` and `molotov_rain`
  (`VEYLON_SHOT=0.7,1.2,3,7,11`, `1,4,10,20` and `2,3.5,5`) throw a real fire
  bomb onto a dry clearing at dusk, beside a tree that catches, and with rain
  from 3 s that puts the pool out.

Captures are wall-clock scheduled, so a slow first frame can push a shot past
the moment it was aimed at — rerun it, and use `VEYLON_CAPTURE_TAG` when two
shots in one run would round to the same filename (`VEYLON_SHOT` names files by
whole seconds, so 1.2 and 1.6 overwrite each other).

Run `gradlew test --tests '*ProjectileHitZone*' --tests '*BlastLethality*'
--tests '*BodyFragment*' --tests '*Fragment*' --tests '*Dismember*' --tests
'*Molotov*' --tests '*FireWeather*' --tests '*LiquidFire*' --tests
'*CombatFireIntegration*'` while working on any of this.

Contributor rules this feature adds:

- **Give a new projectile kind a row in the torso-wound table**, as "How to
  add…" describes. The table is the only place a person's wound cost lives.
- **Kill bodies through the damage path, never by writing `dead`.**
  `Entity.killBy` hurts for more than the remaining health, so `health <= 0`,
  `lastHitByPlayer` and `EntityManager.reallyDied` all agree and the death
  pipeline treats a head shot or a blast exactly like any other kill.
- **What kills a body decides how it falls.** `dismemberOnDeath` is set only by
  a lethal blast, through `Entity.recordBlastDeath`, and only on a body that
  blast killed; everything else ragdolls. Nothing may set it on a living body,
  and a second blast never overwrites the first one's record.
- **Light fires through `FireSystem.ignite`.** It is what holds every block
  fire — from bottles, blasts, lightning and spread alike — under one
  `MAX_ACTIVE_FIRES`, and what refuses a cell that is already burning.
- **Ask `FireSystem.isRainedOn` before anything catches.** It is the one rain
  predicate, shared by burning blocks, campfires and pools of burning liquid;
  do not write another sky-light test. A body asks the same question of its
  head's cell through `FireSystem.isPrecipitationReaching`.
- **Keep the fragment step allocation-free.** `BodyFragmentAllocationTest` holds
  the airborne and ground-contact paths at zero with a 4 KB allowance, and
  `RuntimeBoundsTest` measures the same step over real blast trajectories with
  the fire and liquid systems at full load.
- **Cap every new pile of debris and prove it.** Pieces and pools each have a
  hard cap with a `RuntimeBoundsTest` case that reaches it exactly and cannot
  pass it, and `RuntimeBudgetSnapshot` reports them (with ragdolls, burning and
  panicking bodies and remains' fires) on the F3 overlay and in the smoke
  report. (0.8.0's remembered (NPC, spill) pairs are gone: each body now
  remembers its last four bottles in a fixed array.)
- **Draw a piece only through `Animator.poseFragment` and the
  `FragmentModels` frames.** `poseFragment` picks the piece's own body's shared
  model, resets whatever the last body left on it, puts on a person's look and
  applies the pose the body died in; `rootFrame`, `pieceFrame` and `cutFrame`
  place it, its wounds and a thin piece's ground contact. Posing a shared model
  any other way leaves a missing leg or a raider's hood on the next body drawn
  from it. `SpeciesFragmentDrawTest` checks a piece's first frame against the
  living body and a live body drawn after a piece against one drawn alone.

## Living bodies in combat and fire: contributor rules

Every living body — each species, every kind of person and the Survival player —
comes apart in a lethal blast, catches fire from real flames and (people and
animals) panics. The rules, numbers and APIs are in the
[combat and fire contract](engineering/ALL_LIVING_COMBAT_FIRE_CONTRACT.md); the
[engineering record](engineering/ALL_LIVING_COMBAT_FIRE.md) summarises them with
the validation. What a change must respect:

- **Burn a body only through `CombustionSystem`.** Flames report contacts
  (`expose`); a bottle breaking on a body lights it (`ignite`). One fire per
  body, the strongest contact of a tick wins, a later contact refreshes it up to
  a cap; never add a second timer, damage a body for standing near a flame, or
  treat light or warmth as a flame.
- **Panic comes first.** `FirePanic.update` is the first decision of
  `NpcAI.update`, `SettledNpcAI.update` and `CreatureAI.update`, after the dead
  guard; a new AI branch goes after it. Panic draws only from
  `EntityManager.nextPanicFloat`, reads neither the player nor the camera, and
  resets a body's plans when it ends. The player never panics: nothing a fire
  does may move the player, change speed or sprint, or turn the camera.
- **A death is paid for once, then becomes one body.** Credit, quests, trust,
  reputation and loot run in `EntityManager`'s death routing before the body is
  chosen; the body is pieces if the death carries a blast record and a ragdoll
  otherwise. Pieces and ragdolls never pay anything; an animal's harvest record
  is the one carcass tied to its torso piece.
- **Leave the world through `EntityManager.depart`.** A body that leaves without
  dying (dormancy, a rescue, a party retired or gone abstract, a trader moving
  on, a despawn) goes through `removeNpc`, `removeNpcs` or the entity tick's
  administrative path, which forget its fire, panic, targets and conversation.
  Never take a body out of `npcs` or `creatures` directly.
- **Fire, panic and remains' flames are transient.** They are not saved; a load,
  a new world, respawn and Creative start without them. A new field on
  `BodyCombustion`, `PanicIntent` or `BurnResidue` must be cleared where they
  are (`clear`, `depart`, the recovery, `WorldBootstrap`) and must stay
  primitive: nothing may hold an entity past a tick.
- **Enumerate, do not list.** Tests that must cover every body build their
  cases from `CreatureType.values()`, `NpcArchetype.values()`,
  `Settlement.Alignment.values()` and `Npc.PartyKind.values()`, as
  `AllLivingEndToEndTest` does.

Run `gradlew test --tests 'com.veylon.AllLivingEndToEndTest' --tests
'*AllLivingBlastDeath*' --tests '*Combustion*' --tests '*FlameSource*'
--tests '*FirePanic*' --tests '*Remains*' --tests '*RuntimeBounds*'` after any
change to them, and `gradlew performanceTest --tests
'com.veylon.AllLivingFullLoadBenchmarkTest'` for their frame cost at full load.

## Burning bodies QA and contributor rules

Use `runQa` with `VEYLON_SEED=20260919`. Every scene sets bodies alight through
`CombustionSystem.ignite` (a fire bomb breaking low on each body's near side)
and steps in fixed 1/60 s steps tied to elapsed seconds; `VEYLON_SHOT` names
files by whole seconds, so pick shots with different whole parts.

- *Held* scenes keep the bodies where they were put (only the fire, remains,
  particles and ambience run; health is raised so nobody dies in the capture):
  `body_fire_row` and `body_fire_row_night` (five NPC families in front, every
  species behind, a bird hovering; alight at 1 s, burnt out at about 7 s;
  shots `0.5,1.3,3,6,8,10`), `body_fire_close` (a guard, a wolf, a deer and a
  bird close to the camera; `1.4,3,6,8`), `body_fire_out` (rain from 2.5 s on
  four bodies in the open, a roof over three, one with its feet in water;
  `2,3.3,4.3,5.5,8`) and `body_fire_blast` (a burning row blown apart at 2 s;
  `1.5,2.3,3.5,5.5,9`).
- *Live* scenes run the whole world step: `body_fire_panic` (a walled yard seen
  from a pillar; `0.5,1.5,2.5,4,6,9`), `body_fire_rain` (the same crowd, a roof
  over half the yard, rain from 1.5 s; `1.2,2.2,3.2,5,8`), `body_fire_ragdoll`
  (the yard's crowd too weak to outlive its fire; `1.3,2.1,3,4.5,7,10`),
  `body_fire_bird` (three birds alight in flight; `0.4,1.2,2.2,3.1,4.1`) and
  `body_fire_player` (the Survival player alight with an axe in hand, a burning
  guard ahead, rain from 5 s; `0.5,1.3,3,5.6,6.8,8`).
- Each prints `[scene] <name> t=…` lines once a second and whenever the number
  of bodies alight changes: bodies alight, residues, ragdolls, pieces,
  particles, what body fire gave off last pass, bodies heard, flames drawn and
  the rain and burnout tallies.

Run `gradlew test --tests '*FlameAnchors*' --tests '*BodyFire*' --tests
'*BodyFlames*' --tests '*Combustion*' --tests '*RuntimeBounds*'` while working
on any of it.

Contributor rules this feature adds:

- **Pose a body only through `BodyPosing`.** The renderer, the attached flames
  and the emitters all pose through it, which is what keeps flames on the pose
  that is drawn; a second posing path would put them on another.
- **Presentation reads the fire; it never writes it.** Anything a look needs
  that the simulation does not keep belongs on `BodyCombustion` or
  `BurnResidue` as a read-only value the simulation maintains (as the out
  memory, flicker number and touch offset are), never as presentation state
  holding entities past a pass.
- **Share the frame, do not queue for it.** `BodyFlames.begin` shares its cap
  over every burning body in range, a piece by its `burnShare`; draw the
  living first. New per-frame or per-pass work goes in fixed arrays, and
  `BodyFlamesTest`, `BodyFireEffectsTest` and `FlameAnchorsTest` hold the
  paths at zero allocation.
- **Nothing inside the camera.** The player's own fire is shown at the edges
  of the view (`post_final.frag`) and round a held item's grip; never emit
  world particles at the player's body.
