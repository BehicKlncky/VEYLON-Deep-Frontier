# Architecture

How VEYLON: Deep Frontier is wired together — initialization, the per-frame
flow, how data moves through save/load and world edits, and where new features
plug in.

The **package layout**, **tick rates** and **save format contents** are in
[README.md](../README.md#architecture); this document covers control flow and
the contracts between systems rather than repeating that inventory.

---

## 1. System overview

`Game` is the composition root. It owns one instance of every subsystem and
passes *itself* to each of them. Runtime systems used across packages remain
public; UI screens and debug toggles that never leave `com.veylon` are
package-private:

```
Main.main
  └── new Game().run()
        ├── engine     Window, Input, Camera, Renderer, UiRenderer, AudioManager, ParticleSystem
        ├── world      World (+ Chunk, WorldGenerator), and Game as its BlockListener
        ├── entity     Player, EntityManager, PlayerMovementSystem, PlayerTreatmentSystem,
        │              RagdollSystem, BodyFragmentSystem
        ├── combat     ProjectileSystem, ExplosionSystem, WorldNoise
        ├── simulation SimulationScheduler + cadence interfaces +
        │              Time/Weather/Temperature/Water/Fire/LiquidFire/Plant/
        │              Event definitions/Season/ItemCondition
        ├── settlement SettlementManager (+ dormant simulation, planner, builder,
        │              counterattack director, urban site director)
        ├── ai         FactionSystem
        ├── ui         Hud + one instance per screen, EventLog
        └── collaborators split out of Game (all in com.veylon)
              AutomatedRunDriver     VEYLON_* sessions, captures, the release smoke
                                     (ReleaseSmoke) and the QA tools when present (QaTools)
              WorldBootstrap         reset, reseed, construct, spawn, camp, release
              FrontendController     title / options / slots / loading, and transitions
              SaveSession            save slots, the active slot, play time, autosave,
                                     the playtest journal
              HotkeyRouter           global keys, screens, quick save/load
              PlayerEnvironmentSystem shelter, smoke, vents, discovery, stations
              PlayerCombatSystem     melee, bow, firearm, thrown, reload, durability
              PlayerBlockActions     hold-to-mine, break outcomes, placement
              WorldInteractions      F/RMB routing, NPCs, stations, beacon endgame
              PlayerConsumables      eat, drink, treat, equip
              PlayerLifeCycle        death transition, remains and respawn
              CrateTransactionSystem timed searches, crate transfers and theft attribution
              InteractPromptBuilder  read-only HUD interaction hint
              AmbienceSystem         ambient particles and audio mix, and (BodyFireEffects)
                                     what burning bodies give off and how they sound
              AudioSceneState        bounded read-only environment/music observations
              FireAudioLocator       nearest loaded audible fire
              SleepSystem            sleep eligibility, quality, night effects
```

Most systems take `Game g` as their first method parameter rather than holding a
reference. This is a deliberate trade: it keeps every system constructible with
a no-arg constructor (so tests can build one in isolation), at the cost of
giving each system reach over the whole object graph. The collaborators above
hold a `Game` field instead, because they are extractions *from* `Game` and
share its lifetime exactly.

Each of those keeps its public commands on `Game` as one-line delegates. That
is not ceremony: native input, the HUD, `EntityManager`, `CrateScreen` and the
gameplay tests all reach these through the `Game` instance, so moving the rules
out without moving the entry points keeps every existing caller working.

### Dependency direction

```
                    ┌─────────┐
                    │  Game   │  orchestrator; knows everything
                    └────┬────┘
       ┌─────────────────┼─────────────────┐
       ▼                 ▼                 ▼
   simulation         entity           settlement
       │                 │                 │
       └────────┬────────┴────────┬────────┘
                ▼                 ▼
              world             item
                │                 │
                └────────┬────────┘
                         ▼
                       util
```

`util` depends on nothing. `world` and `item` are leaf domains. `engine` and
`gfx` sit beside this tree and depend only on LWJGL plus `world`/`entity` for
the data they draw. Nothing below `Game` should import `Game` *for state* — the
`Game g` parameter is for calling back out (`g.log`, `g.audio`, cross-system
notifications), not for reaching sideways into an unrelated subsystem.

### Source sets and the QA seam

| Source set | Holds | Class path |
|---|---|---|
| `main` (`src/main`) | the game players get, the release smoke included | `run`, the JARs, the distributions and the app image |
| `qa` (`src/qa`) | scenes, tours, tour plans, frontend routes and the plan diagnostics (`world.urban.CityPlanDiagnostics`, `BuildingPlanDiagnostics`) | `main` and `qa`: `runQa` and every test task |
| `test` (`src/test`) | the headless tests, those of QA classes included | `main`, `qa` and `test` |

**`main` never refers to a QA class.** The compiler holds that, since `main` is compiled
without `qa`, and `checkShippedJars`, part of `releaseArtifacts`, fails when a shipped JAR
contains a file of the QA source set. Neither notices a QA class written in `src/main/java`;
`ShippedSourcesTest` does, by its name. QA classes keep the package of what they drive,
`com.veylon` almost always, so they reach package-private state and nothing has to become
public for them.

The two meet in one package-private interface, `QaTools`, whose methods all do nothing by
default. `AutomatedRunDriver.configure` looks for a provider with `ServiceLoader`, once in a
launch and never in a constructor, so a headless `Game` has none. The provider is
`QaToolkit`, registered in `src/qa/resources/META-INF/services/com.veylon.QaTools`; it is
public only because `ServiceLoader` asks for that. The toolkit creates `QaHarness` (the
scenes), `FrontendCaptures` (the pinned screens) and `FrontendRouteQa` (the routes).
Without a provider the driver keeps `QaTools.NONE`, prints one line that names the QA-only
variables that are set (`VEYLON_SCENE`, `VEYLON_FRONTEND`, `VEYLON_QA_SET_OPTIONS`) and
drops the scene and the screen before it decides whether the session is automated: a
packaged game with only `VEYLON_SCENE` set opens the title for an ordinary player.

What stays in `main` is what a packaged game needs: `ReleaseSmoke` and `SmokeFlight`, built
only when `VEYLON_SMOKE` is set, `SettingsOverrides`, the seed, mode and world selectors, and
the capture queue, which scenes and `VEYLON_SHOT` share.

---

## 2. Initialization flow

`Game.run()`, in order:

1. `SettingsOverrides.apply(renderer.settings)` — reads `VEYLON_RESOLUTION`, `VEYLON_UI_SCALE`,
   `VEYLON_VSYNC`, `VEYLON_FULLSCREEN`, `VEYLON_SHADOWS`. No-ops when unset.
2. `window.setInitialWindowedSize(...)` then `window.create(...)` — creates the
   GLFW window and the OpenGL 3.3 core context.
3. `renderer.init()` — compiles shaders, builds procedural textures and the
   material/icon atlases. **Requires a live GL context.**
4. `window.setVsync(...)` / `setFullscreen(...)`, `ui.init()`, `audio.init()`.
5. `sessionSeed = automation.configuredSeed()` — the seed of automated worlds and staged screens:
   `VEYLON_SEED`'s, which NEW FRONTIER then offers at every opening, else random (see
   "Seeds of new worlds" below). The player's mouse settings are read here too
   (`controls`, from `veylon_controls.properties`).
6. `automation.configure()` finds the QA tools, if there are any (see "Source sets and the
   QA seam" above), and branches on the environment:
   - **Automated** (`VEYLON_SMOKE` or `VEYLON_SHOT` set, or `VEYLON_SCENE` with the QA
     tools): `newWorld(seed, true, kind, mode)` with the session's world (the city
     unless `VEYLON_GENERATOR` says otherwise; a wilderness scene keeps the
     wilderness), then the QA tools stage the scene, then straight into
     `PLAYING` with the cursor captured.
   - **Normal**: `appState = TITLE`; the world is not created until the player
     picks New Game or Load. NEW FRONTIER chooses the world (the abandoned city,
     or the wilderness labelled as the legacy world) and the mode. With the QA tools,
     `VEYLON_FRONTEND` pins a screen here or, as `route`, drives this path natively from
     the title.
7. Enter the main loop until `window.shouldClose()`.
8. On exit: `renderer.delete()`, `ui.delete()`, `audio.shutdown()`,
   `window.destroy()`. A smoke run throws if any release gate failed.

### World creation

`newWorld(seed, fresh, kind, mode)` is the single path that produces a
playable world, used by New Game, by save loading and by the QA harness. The
rules live in `WorldBootstrap`; `Game.newWorld` is the entry point every caller
uses, always naming the kind of world it builds. There are two (`world.WorldKind`):
`CITY`, the abandoned city, which an ordinary new world has been since urban
package 26 (`WorldKind.DEFAULT`), and `WILDERNESS`, which NEW FRONTIER offers
beside it. A load passes the kind its save's header names. A missing kind is
refused before anything is reset. It **resets before it constructs**, in this
order:

1. Release GPU meshes of the outgoing world (`releaseWorldMeshes`), and the renderer's
   camera shake and the chunks it last selected to draw or rebuild (`Renderer.releaseWorld`).
2. Reset every cross-world system: scheduler, audio, time, weather, temperature, fire,
   liquid fire, water, events, plants, item conditions, noise, projectiles, explosions,
   settlements, ragdolls, body fragments, body combustion (its tallies; each body's fire
   lives on the body and goes with it) and burn residues (the flames remains died with).
3. `reseedSimulation(seed)` — seeds every simulation and player-outcome
   generator, eighteen of them, each with a distinct salt so their streams stay
   independent (the entity manager's AI call seeds four decision streams:
   creatures, camp NPCs, settled NPCs and the fire panic). Without this, a second
   world in the same process inherits RNG state from the first, which is what
   made a settlement test intermittently fail. Presentation-only randomness
   (`AudioManager`, `NpcScreen`) is deliberately excluded.
4. Construct `World`, bind it to audio occlusion, then construct `Player`; register `Game` as `world.listener`.
   A fresh urban world records its content revision here, before any chunk generates.
5. Clear entities and the event log; reset faction standing, the camp position and the clock.
6. Clear player action state: UI mode, mining, bow draw, reload, sleep, theft
   event bookkeeping.
7. Generate chunks around spawn synchronously, find dry land, place the camp. The
   city instead (`UrbanBootstrap`) generates around its planned spawn column, the
   courtyard walk in front of the starter refuge's door, stands the player beside a
   bed on the refuge's ground floor and raises no crash camp.

`GameLoopIntegrationTest.newWorldClearsSimulationQueuesAndPlayerActionState`
pins steps 2–6. If you add a system with cross-world state, add its `reset()`
here **and** an assertion there.

### Returning to the title (0.9.1 milestone 06)

`FrontendController.returnToTitle`, which the death card's Escape and the pause menu's
question take, calls `WorldBootstrap.releaseWorld`: steps 1, 2, 5 and 6 above, without the
reseed and without a new world, then it drops `world` and `player`. The title therefore
holds what it holds after a fresh launch: no burning block or pool, no shot or body piece,
no log, no shake, no play time and no slot (`SaveSession.bound` is false). A load that
fails after building part of a world releases it the same way. `ReturnToTitleTest` dirties
every kind of per-world state, returns, and checks that a world started or loaded afterwards
equals a fresh launch's in its durable state, its first save and a few simulated seconds.

### Seeds of new worlds (0.9.1 milestone 06)

NEW FRONTIER builds the seed it shows. `FrontendController.seeds` (`NewWorldSeeds`) offers
a new seed at every opening and every reroll (`R`), drawn from an unseeded generator: it
chooses which world is built, not anything in one, so `WorldBootstrap` does not reseed it.
A session with `VEYLON_SEED` offers that seed at every opening and draws its rerolls from a
generator seeded by it, so automated runs stay deterministic. A seed the player types (`E`)
replaces the offered one for that world; `world.WorldSeed` reads it, a whole number as
itself and other text by `String.hashCode` after trimming, which is also how
`AutomatedRunDriver.configuredSeed` reads `VEYLON_SEED`. `Game.sessionSeed` remains the seed
of automated worlds and staged screens only.

---

## 3. Runtime flow (per frame)

```
while (!window.shouldClose())
  ├─ dt = min(0.1, now - last)          frame delta is clamped
  ├─ frameProfiler.record(rawDt)
  ├─ automation.beforePoll(...)         the smoke's fortress approach; inert outside it
  ├─ window.poll()                      GLFW events -> Input edge state
  ├─ automation.beforeFrame(now)        a QA scene's step; inert without the QA tools
  ├─ frame(dt)                          ← everything below
  ├─ automation.afterFrame(now)         smoke render statistics, then a due capture
  ├─ F2 screenshot if asked for
  ├─ window.swap(); input.endFrame()    endFrame clears per-frame edges
  ├─ load or build a world, once the loading card has been shown
  ├─ FPS accounting
  └─ automation.endFrame(now)           a QA route's step, then the smoke's phases
```

`frame(dt)`:

1. **Frontend short-circuit** — in the title states and `LOADING` (`FrontendController.owns`), call
   `FrontendController.frame(dt)` and return. No world exists in these states.
2. **State machine** — `DEATH`/`VICTORY` handle Esc/Enter; otherwise
   `HotkeyRouter.update()` (inventory, crafting, map, pause, debug overlays). When F
   closes a crate or NPC screen the press is consumed, so the same frame cannot
   reopen what the player faces. Steps 3–7 are `Game.playStep`, which headless
   routes such as `UrbanSliceRouteTest` run in the same order.
3. `simulate = simulates()`: `appState == PLAYING`, no pausing screen (`UiMode.pausesSimulation`:
   the pause menu and the options, audio, game-mode and world-controls screens opened from it)
   and not `simPaused`. The inventory, crafting, map, crate, catalog and NPC screens do not pause.
4. Animation timers decay; sleep advances if sleeping.
5. **Player input** — when no screen is open and `simulate`: `updateMouseLook`,
   `updateMovement`, `updateActions`. `updateActions` raycasts the target,
   refreshes the prompt, and routes to `PlayerInteractionSystem`, which calls
   back through `interactionCommands` into combat/mining/interact.
6. **Simulation** — when `simulate`, `advanceWorld(dt)`: `time.advance`, then
   `scheduler.update(dt, this)` which drives the three tick buckets, then
   per-frame systems (particles, projectiles, ragdolls, body fragments, burn residues,
   explosion fuses, noise decay, ambient emitters). Nothing else advances the world, so a
   paused frame burns, panics and settles nothing. The one exception is the death card after
   a lethal blast (0.9.1 B13): `PlayerLifeCycle.settleRemains` lets the particles, ragdolls and
   body pieces go on falling behind it, while the ticks, the clock and every other system wait.
7. **Camera and audio** follow the player eye (`PlayerLifeCycle.placeCamera`), except on that
   card, where the camera watches the remains from a clear point chosen at the death; set the
   listener before `audio.update(dt)`.
8. **Streaming** — `ChunkStreaming.frame()`: `world.ensureChunks(...)` out to one
   ring beyond the render radius (two chunks a frame), a generated city's
   `ChunkRetention` pass once it holds too many chunks, then
   `renderer.buildDirtyMeshes(...)` (three a frame, only chunks whose eight
   neighbours exist); each part is timed for the city QA tour.
9. **Render** — `renderer.render(...)`, then the UI pass: HUD, the active
   screen, debug overlays, death/victory overlay, `ui.end()`.

### Tick buckets

`SimulationScheduler` owns three accumulators and drains them in order:

| Bucket | Period | Drives |
|---|---|---|
| fast | 1/20 s | player needs, living bodies on fire, entity AI and movement, settlement fast tick |
| medium | 1/2 s | weather, temperature, water, fire, liquid fire, shelter, smoke, ambience |
| slow | 10 s | plants, events, faction, spawning, item spoilage, settlements, world detritus (carcasses, corpses, body fragments) |

Stateful systems implement `SimulationSystem`; scheduled systems additionally
declare `FastTickSystem`, `MediumTickSystem` or `SlowTickSystem`. These interfaces
pin cadence and the cross-world `reset()` contract. They do not hide the existing
`Game` coordination parameter.

Two invariants, both pinned by `GameLoopIntegrationTest`:

- **Fast drains first.** Coarse ticks never run before a fast tick has advanced
  state in the same update, so weather and spoilage always read current needs.
- **Stalls clamp, they don't spiral.** `frameDt` is clamped to 0.25 s and fast
  catch-up is capped at 10 iterations. A 30-second stall (GC, window drag,
  breakpoint) advances the world 0.25 s — below the medium threshold — rather
  than replaying 600 ticks or teleporting weather forward.

---

## 4. Data flow

### World edits

Runtime block changes funnel through `World.setBlock(x, y, z, type, record)`.
The boolean controls persistence in `changedBlocks`, not notifications. Every
actual change calls `world.listener.onBlockChanged(...)`, which currently routes
to the water system through `Game`; heightmaps, mesh dirtiness and light-emitter
updates are handled in `World`. Fixture toggles pass `record = false` because
`world.fixtures` owns their saved state, while still notifying the listener and
dirtying meshes. Bulk edits use `beginBatch` / `endBatch` to defer heightmap and
light rebuilds, and still notify the listener for each change.

```
player action ─┐
explosion ─────┼─→ World.setBlock ─→ chunk data + heightmap + dirty flag
fire spread ───┤                  └─→ Game.onBlockChanged ─→ dependent systems
QA staging ────┘                       (independent of record)
```

### Save / load

#### Save compatibility policy (owner decision, 2026-11-06)

**Rule.** A build must open the saves written by its own version. That is the
only save-compatibility promise VEYLON makes.

- Saves written by earlier releases (0.2.0 to 0.9.0), and worlds of the
  unreleased development generators 4–19, are unsupported. A build may refuse
  them. No migration path, historical fixture or compatibility test is kept for
  them.
- A refused save is never modified or deleted. The player is told that it was
  written by another version and can start a new world.
- Within a version every existing guarantee stays: strict, bounded reading; a
  corrupt or refused save fails the whole load before the live world or the last
  good save is touched; atomic replacement; deterministic regeneration from the
  seed plus the saved deltas.
- "Current version" means the save epoch of the running build. A release that
  changes nothing save-relevant may keep the epoch, so its saves keep loading;
  that is allowed, not promised.

**What this means for contributors.**

- Do not add migration paths, legacy readers, frozen generator versions,
  content/layout revisions or downgrade promises to keep old saves loading.
- World generation, loot, layouts and persisted data may change between
  versions. A change that would make an earlier save load into a different world
  or state must make that save unloadable instead: the save header's epoch
  changes and the build refuses saves of any other epoch.
- Prefer appending to persisted enums; reorder or remove constants only together
  with an epoch change.
- Old-save code is removed, not extended. 0.9.1 replaced the v2 migration and
  the historical-save tests with the epoch check; 0.9.2 retired generators 1, 2
  and 4–19, leaving the city (20) and the wilderness (3).

**Status.** Implemented in 0.9.1 (roadmap milestone 03, decisions D-01 and
D-16 to D-19 in [the 0.9.1 design](roadmap/v0.9.1/DESIGN.md)). Saves carry the
save epoch in their header. 0.9.1 wrote and opened epoch 1 alone, so it refused
every save of 0.9.0 and earlier; this build writes and opens epoch 2 alone, so
it refuses 0.9.1's saves as well (D-11 in [the 0.9.2
design](roadmap/v0.9.2/DESIGN.md)). No code builds, plans or loads a world of a
retired generator.

#### The save epoch

A save starts with a fixed header (`save.SaveHeader`): the magic `VEYL`, the
format (4), the save epoch, the seed and the stored id of the world's kind. Formats 2 (0.1.0 to
0.2.0) and 3 (0.3.0 to 0.9.0) put the seed straight after the format and carry
no epoch. Every later format keeps the magic, the format and the epoch at the
same offsets, so any build can tell a save it must refuse from a damaged one.
The header carries no game version: the epoch alone decides, older and newer
follow from comparing it, and a development run has no version to write
(D-16).

`SaveSystem.open` reads the header before anything else. Another format or
epoch is refused at once: no world is built, the isolated verifier pass never
runs, the live world is untouched and the file is never modified. The result
(`save.LoadResult`) says why for the player: the slot picker shows a sentence
under its cards ("This save was written by an older version of VEYLON. Start a
new world."), and F9 writes a line short enough for the HUD's log panel ("Save
is from an older version."). The technical reason goes to the console. A
missing, unreadable, foreign or damaged file has its own sentence and line.
`load(Game, Path)` keeps its boolean for callers that need no reason.

#### The checksum and the summary

Since 0.9.1 milestone 04 (D-22) the header is followed by two things the slot
picker reads without building a world. `save.SaveChecksum` is a CRC-32C of the
whole file with its own four bytes read as zero; the writer fills it in once
everything else is on disk. `save.SaveSummary` is a length-prefixed record of
at most 1 KiB: when the save was written and by which build, the real seconds
played (`SaveSession` counts the frames that advance the world), the game mode
and the Creative mark, the in-game clock, and where the survivor stood (the
district and the HUD's building line in a city, the biome outside). The world's
kind is in the header. `SaveSummary.inspect` reads the
header, the summary and the checksum of a file in bounded pieces and says
whether it is intact or why it would not open.

A load reads the summary right after the header and checks the checksum last,
after every other check, so each refusal still names its own cause and the
checksum catches damage that happens to parse. A summary whose mode, mark or
clock disagrees with the body is refused; the play time lives in the summary
alone. The summary's time, version and place describe a save and decide
nothing, so `SaveEpochGuardTest` writes its samples with a fixed summary and
masks the checksum, and tests that compare two saves of one state compare them
without it (`SaveSeal.withoutSummary`). A test that edits save bytes reseals
them (`SaveSeal.resealed`), so the reader's own checks judge the edit.

#### Slots and backups

`save.SaveSlots` holds the three slots (O3, D-02, D-21) in the data directory's
`saves` folder: `slot-N.sav` and its backups `slot-N.backup-1.sav` (newest) and
`slot-N.backup-2.sav`. A save is written in full to a temporary file first
(`SaveSystem`'s writer takes the step that puts the file in place as a
parameter). Only then is the current save copied to a second temporary file and
the new one moved over it, and only once that replacement has happened do the
backups move along: backup 1 to backup 2, the copy to backup 1. A save that
fails at any step before the replacement keeps the slot and both backups byte
for byte. `describe` reads each slot's files as `inspect` does and reports it
empty, ready, of another version, or damaged (a current save that is not
intact, or none while a backup remains) with its newest intact backup.
`restore` loads that backup through `SaveSystem.open` first and only then
copies it over the slot's save, setting the damaged file aside as
`slot-N.damaged.sav`; `delete` removes a slot's save and backups. The folder's
other files, VEYLON 0.9.0's `veylon.sav` included, are never listed, moved or
deleted (D-15).

`SaveSession` (on `Game`, public as `saves`) owns the session's `SaveSlots` and
the active slot: the one a world was loaded from, restored into or started in.
F5 saves into it and F9 opens it (`HotkeyRouter`), the pause menu names it, and
NEW FRONTIER writes the new world into its slot at once, so F9 never brings
back what the slot held before. The frontend's slot picker
(`ui.SlotPickerScreen`, the `TITLE_SLOTS` state) sits between the title and
loading: LOAD FRONTIER opens it to load, restore or delete, NEW FRONTIER's
Enter to choose where the new world goes. Tests and the release smoke give a
session a folder of slots of their own.

Two builds share an epoch only if each opens every save the other writes, into
the same world and state (D-17). `SaveEpochGuardTest` digests what decides that:
a sample save of each world kind (the layout and every section's version), the
enum tables a save stores, what each kind of world makes
from a seed, including what a city's containers hold on their first search, and
the stored ids a load accepts with the layout, template and content numbers of
the city. That last is an input of its own (`loadable`), so a change to which
worlds may be loaded moves it alone (0.9.2 D-12). Its record of the current epoch may be
re-recorded until a release ships the epoch; after that any change, an appended enum constant
included, fails with the instruction to raise `SaveHeader.EPOCH`. Epoch 1
shipped with 0.9.1. 0.9.2 retired generators, which changed what a load accepts,
so it opened epoch 2 and shipped it (0.9.2 D-11). Both are recorded as released,
so the next change to any of these needs epoch 3.

Within one epoch the reader accepts exactly what the writer writes (D-18): the
extension tail, the eleven sections every save holds and the sections a city save
must hold (see the table below) are required, one version per section, and a
section id it does not know fails the load.

#### Autosave

`Autosave` (0.9.1 milestone 05, D-28 to D-32), owned by `SaveSession`, writes the
live world into its slot through `SaveSession.saveActive`, the path F5 takes, so
an autosave keeps the save it replaces as the newest backup and needs nothing in
the save format. Asking and writing are apart:

- **Asking.** `SleepSystem` asks on every waking (`wake`, and `wakeEarly` for
  Escape), `RefugeSystem.atBed` after a claim, and the interval asks once enough
  real seconds of simulated play have passed since the slot was last written
  (any successful save into it and any new or loaded world start it again). One
  request waits at a time.
- **Writing.** `Autosave.frame` runs at the end of `Game.playStep`, after the
  frame's outcome, and writes a due autosave once `blocker()` finds the moment
  safe: not dead or on an end card, not paused, asleep, searching or behind any
  screen, not burning, on the ground, no body still tumbling (a save settles
  it), nothing going for the player (`ai.Pursuit`, read from the AI states that
  exist, within 48 blocks), and no hit for ten seconds. A blocked autosave waits
  however long it takes. When it is safe the HUD shows SAVING... for 0.35 s and
  then the save runs synchronously, stalling that frame; a failed autosave is
  logged and spent, and the interval tries again.
- **Who may autosave.** `AutomatedRunDriver.configure` turns autosave off for
  every automated session unless `VEYLON_AUTOSAVE=on`; a game that never ran,
  as in every headless test, autosaves only once permitted. Nothing autosaves a
  world that belongs to no slot yet (`SaveSession.bound`): one started,
  loaded, restored or saved into a slot belongs to it; a QA scene's world built
  by `newWorld` alone does not. `save.AutosaveSettings` keeps the switch and the
  interval in `veylon_autosave.properties`, edited by `ui.AutosaveOptionsScreen`
  from the title and the pause menu.

#### How saving works

`SaveSystem.save(Game, Path)` walks the live object graph and writes format 4;
`load` reconstructs it. Load **goes through `newWorld` first**, so a load always
inherits the full reset above rather than merging into a live world
(`GameLoopIntegrationTest.loadingOverALiveWorldReplacesItRatherThanMerging`).

Structure is *re-derived*, not stored: settlement layouts and terrain come back
from the seed and the world's kind. Only deltas and dynamic state are
serialized. This is why the kind is part of the save: its header keeps the
kind's stored id.

A world is one of two kinds, `World.kind`: the city, stored as 20, or the wilderness
with its cave identities, stored as 3. Code names the kind or asks `World.isUrban()`;
the ids stand in `world.WorldKind` alone, which maps them both ways (`storedId`,
`ofStoredId`). They are the numbers of the generators that first made each world, and
0.9.2 retired the others without renumbering these: 1 (the terrain before 0.3.0), 2
(the 0.3.0 development generator before the cave identities) and 4–19 (the city's
development layouts). A save that names any other id is refused before it replaces the
live world. An ordinary new world is `WorldKind.DEFAULT`, the city since the urban
rollout (package 26; the wilderness before it), or the wilderness when NEW FRONTIER's
legacy choice is taken; the QA selector's `urban-dev` names the city too. The
wilderness's own features (deep caves, underground POIs, cave mouths, settlements,
fumaroles and the Gloomstalker depths) ask whether a world is a city, so the city gets
none of them. `WorldGeneratorFingerprintTest` pins what the current version makes of
both, the city by each kind of its plans as well as by its chunks, and its message says
what to do when a pin moves (see [DEVELOPING.md](DEVELOPING.md#what-a-world-generates)). `ShapedStairGenerationTest` checks that a building across chunk borders has
the same blocks in either chunk order. A building whose every attempt failed on
a roof opening that faces its own stair house is planned once more without that
opening (urban D-248); nothing that planned before reaches that step, and the two
repaired parcels are pinned by `RoofOpeningFallbackTest`.

A city save records two revision numbers in `urban.meta`, which every city writes
and a city save must carry (`UrbanRevision`). The layout revision, 17, stands for
everything a load re-derives: blocks, plans and stable ids. The content revision,
4, stands for what is rolled: the loot, encounter and trade tables. Each is the
only value this build writes and the only one it accepts, and neither selects
behaviour. A change to the city's blocks, plans, ids or tables changes the one
city; it adds no world kind and no revision, and the save epoch decides whether
older saves may still open. The layout is known from the start. The content
revision is resolved once per world: bootstrap records it for a fresh city before
any chunk generates, and a loading city has none until `urban.meta` has been read;
reading it before then throws. Until it is resolved the container ledger and the
encounter and site directors stay quiet, so the block state a load restores
earlier, such as `world.fixtures`, claims no container and admits nobody.
`urban.containers` repeats the content revision and is checked against it, and
`urban.population` records its own two numbers the same way: codec 2 and encounter
catalogue 6.

The hash inputs of the city's rolls are not revisions either. `UrbanDomains` names
them, one fixed number per kind of decision; most were once the revision that
introduced the decision, and they keep their values because changing one would
regenerate every city.

City state lives in stable-id sections of the extension envelope, each with its own
version, bounded counts and an explicit meaning when absent. What a writer checks
before the save is published differs by section:

- `urban.sites`, `urban.compounds`, `urban.fortifications`, `urban.utilities`,
  `urban.missions` and `urban.refuges` parse the bytes they wrote with the load's
  checks.
- `urban.containers` and `urban.population` pass every live record through the
  checks the reader applies to its row, and parse no bytes.
- `urban.discovery`, `urban.visits` and `world.fixtures` check their counts, and
  `urban.meta` that the world's revisions are resolved.

Sections are read in any order: those that cross-check others are
held until every section is in (urban package 25 loads them shuffled).

| Section | Version | Written by | When absent | Bounds |
| --- | --- | --- | --- | --- |
| `world.fixtures` | 1 | any world whose doors or windows hold state | the generated defaults, a city's planned locks included | 32,768 cells, exact length |
| `urban.meta` | 1 | every city | load fails | fixed 12 bytes |
| `urban.refuges` | 2 | every city | load fails | one starter anchor, 3 claims |
| `urban.containers` | 1 | every city | load fails | 32,768 rows of 36 bytes, exact length |
| `urban.population` | codec 2 | every city | load fails | 32,768 rows |
| `urban.discovery` | 1 | every city | nothing found | 4,096 ascending ids |
| `urban.sites` | 1 | every city | load fails | 1,024 sites |
| `urban.compounds` | 1 | every city | load fails | exactly the registered compounds |
| `urban.fortifications` | 1 | every city | load fails | 2,048 cells, 256 braces |
| `urban.utilities` | 1 | every city | load fails | 1,024 tapped buildings, 64 devices |
| `urban.missions` | 1 | every city | load fails | 256 records, 4 in hand |
| `urban.visits` | 1 | every city | nothing walked or entered | 1,024 + 4,096 ascending ids |

An absent default holds only while nothing else contradicts it: a refuge whose
people were met needs its discovery, and a brace needs its barred door, so
removing `urban.discovery` or `world.fixtures` from such a save fails it too.

The corruption policy is explicit and covered section by section on an
integrated city save (`UrbanSaveCorruptionTest`): a required section missing, any
section repeated, a version this world does not read, a payload cut short or
followed by stray bytes, a count past its cap or not matching its length, an
invalid id, kind, code or ordinal, a non-finite or out-of-range number, a
contradiction between sections and a file over 128 MiB each fail the whole load.
So does a section id this build does not know, since only another build could
have written it (D-18). A load over a live world is first proved on a throwaway
`Game`, so a refused load changes nothing in the session and never touches the
file. The second pass takes over the plans and `PlanFacts` of the first
(`UrbanWorldState.takePlans`): both are functions of the seed, so it plans again
only what the caches had dropped.

Before a city's block edits are applied, `UrbanLoadOrder` looks ahead at the places
the sections name and plans them region by region, so that a save naming more
regions than the caches hold does not plan a region once per section. It judges and
restores nothing: every record still passes its section's checks, and edits are
applied in the file's order. It is skipped when the checksum does not match, and a
section with more rows than its reader takes is passed over whole.

Saves are published from a sibling temporary file only after the whole payload
is written, flushed and checked. Besides the sections' checks above, the core
writer refuses any count its reader bounds (4,000,000 block edits, 100,000
general entries, 32,768 city crates, the inventory size) and any file over the
128 MiB a load reads, since publishing either would replace the last good save
with one nothing can open. A failed save, including a failed final replacement,
keeps the previous file byte for byte and leaves no temporary file
(`CorruptSaveResilienceTest`). The writers' checks are the guard on the last good
save (urban D-250). They compare each record with what the planners say of its
place, which `world.urban.PlanFacts` keeps after the plans have left their caches,
so a save does not plan the city explored again. Only a planner's answer is kept,
never a value from a record, and a record that contradicts its fact still refuses
the save (`PlanFactsSaveTest`). What a save may still plan is the region and building
the survivor stands in, which the summary names and play keeps cached, and a tap, claim
or mission whose fact no save or load has asked for yet.

A city's facts survive complete round trips (`UrbanIntegratedSaveTest`): its
extension sections are written again byte for byte after a load. The core's
block edits and crates iterate in hash order, which a load may change; their
contents are equal and no reader depends on their order.

Saves of other versions:

- this build, a save of 0.9.0 or earlier (format 2 or 3): refused from its
  header as written by an older version, before anything is built, with the file
  left byte for byte (`SaveEpochRefusalTest`, `SaveRefusalRoutingTest`; natively,
  a save written by the 0.9.0 build, in the 0.9.1 milestone 03 record);
- this build, a save of another epoch or a later format: refused the same way,
  as older or newer;
- 0.9.0 and earlier, a save of this build: they read formats 2 and 3 only, so
  they refuse format 4 before touching their live world. No downgrade is
  promised.

Urban ids (`world.urban.UrbanIds`) are packed from plan coordinates, never from
visit or list order. `urban.containers` validates generated fixture ids against
their immutable reservation and survivor owner building. An invalid, wrong-kind
or mismatched id fails the whole load, never resolves to another object.

### The playtest journal (0.9.2 milestone 07)

`PlaytestJournal` writes what happens in a tester's world as plain-text lines in
`playtest/journal.txt` of the data directory. It is off until the player switches it on.
It has nothing to do with the city map's journal, so on screen it is always "playtest
journal". [PLAYTESTING.md](PLAYTESTING.md) is the guide for testers.

| Class | Owns |
|---|---|
| `PlaytestJournal` | the open session, the event methods and the comparison at the end of a frame |
| `PlaytestFormat` | the words: events, keys, their order and the plain values, shared with the report |
| `PlaytestJournalFile` | appending, the 1 MiB limit and the rotation to `journal-1.txt` and `journal-2.txt` |
| `save.PlaytestSettings` | the player's choice, `enabled` in `veylon_journal.properties`, false by default |
| `entity.HarmSource`, `entity.HarmTally` | what took health, and the sums since the journal last took them (`Player.harm`) |
| `qa.PlaytestReport`, `qa.PlaytestReportInput` (`src/qa/java`) | the developer's summary of one or more journals (`playtestReport`), which does not ship |

- **Who may write.** `SaveSession` owns one journal for each `Game`, as it owns `Autosave`,
  and it is inert until permitted: a headless `Game`, and the scratch one a load proves a
  save in, write nothing. `AutomatedRunDriver.configure` permits it for a player's session;
  an automated one needs `VEYLON_JOURNAL=on`. While it is off there is neither file nor
  folder.
- **A session** is one world played by one process. It begins when a world is started in a
  slot or loaded from one, or when the journal is switched on over a live world, and ends
  when that world is let go, the game quits or crashes, or the journal is switched off. A
  killed process leaves a session without an `end` line. The switch acts on APPLY alone;
  switched on at the title, it makes the file ready at once, so that a folder which cannot
  be written shows there and not after an evening of play.
- **Two ways in.** A system that knows an event calls the journal's method for it with what
  it already holds. The area, the morning, the mode, the relay, the missions, the beacon and
  the wilderness request have too many writers, so `PlaytestJournal.frame`, at the end of
  `Game.playStep`, compares them with what it last wrote. It runs on paused frames and behind
  the end cards too, because the tick that completes the objective also stops the
  simulation.
- **It never changes the game.** It draws no random number, writes nothing to the event log
  (the log's tail is saved), enters no save, generates no chunk and never asks for a
  settlement or a site in a way that registers one. On and off run the same simulation code:
  `Player.harm` is kept either way, and nothing in the simulation reads it. An idle frame
  allocates nothing.
- **Harm has a name.** `Player.hurtPhysical`, `Player.hurt(float, HarmSource)`,
  `Player.killBy(boolean, HarmSource)` and the needs tick's own `drain` require a
  `HarmSource`, so new damage says what it is. They add to `Player.harm` after the Creative
  gate and just before the health goes. Only the form inherited from `Entity`,
  `hurt(float, boolean)`, needs none and counts as `UNKNOWN`; on the player only tests, QA
  staging and the release smoke's Creative check use it. The sums are written, one line a
  source, when the area or the mode changes, each morning and before a death, a sleep, a save
  and the end of the session.
- **What a line may hold.** ASCII, `Locale.ROOT`, no spaces inside a value. No path, no name
  of a person, user or computer, no exception message, which can hold a path, and no text the
  player typed, except that a whole number typed as a seed is the world's seed (`WorldSeed`) and
  so is in the start line. A value that is not plain is written as `unfit`.
- **Failure.** Each line reaches the file at once, but is not forced to the disk. A write that
  fails stops the journal until the next session, with one line on stderr and a note on the
  autosave options screen, and never throws into the frame. A file whose format line was cut
  off or taken out gets that line again after what it holds. If the player's choice cannot be
  stored, the options screen stays open and says that it holds until the game is closed.

### Urban city plans

The city is built from pure plans rather than from terrain noise.
`world.urban.CityPlanner.planDistricts(seed, rx, rz)` plans one 256 × 256-block
region and reads nothing else: no world state, no other region's plan and no
visit order. Every decision is a `UrbanHash` derivation of the seed, a fixed
domain from `UrbanDomains` (2 for the street lattice), stable coordinates and one
salt from `UrbanSalts`; there is no `Random` stream, so `reseedSimulation` is
unaffected.

- **Streets** (`StreetNetwork`): avenues 12 wide on every region edge, each region
  stamping its half, and three north-south and three east-west local streets per
  region, 8 wide. A north-south street's x depends only on the region column and
  an east-west street's z only on the region row, so streets continue straight
  across every avenue and the lattice is connected everywhere. An avenue
  segment's profile (plain or boulevard) is a function of the edge and the
  segment, so both regions agree without seeing each other.
- **Superblocks and parcels** (`DistrictPlan`, `SuperblockPlan`, `ParcelPlan`): 16
  superblocks per region, each courtyard housing (six parcels around a courtyard
  reached through two passages), a shop row (parcels back to back along a service
  alley), a park or a plaza, or one of the kinds only some districts have (see
  "Urban districts"). A parcel is 12–32 blocks a side, has index
  `superblock * 8 + slot` and a packed `UrbanIds` parcel id, a primary street
  entrance, a rear entrance onto its courtyard or alley, a reserved stair-core
  footprint and a storey envelope. Region (0, 0) reserves the starter refuge and a
  corner shop on one block, and the spawn anchor in front of the refuge door.
- **Overlap priority**: streets, then alleys and passages, then parcels, then open
  space, then tree beds. A cell is never taken from an earlier claimant; a
  collision is counted, not resolved.
- **Stamping** (`UrbanWorldState.stamp`): a chunk writes only its own blocks, so
  `pendingGen` stays empty. `UrbanChunkStamper` lays the plan of the one region that
  contains it: every surface is flush at the street datum (y 40) over stone fill,
  in the block `UrbanSurfaceMaterials` gives it, with the planned trees.
  `UrbanBuildingStamper` then sets the buildings over their lots. The overlays, the
  starter courtyard, routes, compounds, wrecks, growth and the relay follow, in that
  order.
- **Queries** (`UrbanWorldState`): `groundY`, `plannedRoofY` (a parcel's storey
  envelope, not its built roof), `surfaceAt`, `parcelAt`, `districtAt` and
  `spawnColumn` answer from the plan and never generate chunks. Use them, not
  `World.surfaceHeight`, which reports whatever is highest, a tree crown or a
  roof. `World.isColumnLoaded` tells an unloaded column from air
  without generating it.
- **Bounds**: each kind of plan has its own `BoundedPlanCache`, least recently used
  out first: `UrbanWorldState.MAX_REGION_PLANS` (24) district plans and as many route
  catalogues, survivor sites, ecologies, wreck sets and threat budgets,
  `MAX_BUILDING_PLANS` (512) buildings and `MAX_TRANSIT_SEGMENTS` (64) segments. An
  evicted plan is rebuilt identically, and plans hold nothing persistent. The starter
  site and the relay are planned once a world and kept. `RuntimeBudgetSnapshot` reports
  every cache against its cap.
- **Diagnostics**: `CityPlanDiagnostics.inspect` checks a region against its four
  neighbours (overlaps, parcel rules, routes, seams) with a bounded message list;
  the urban QA scenes print it. It is a developer tool of the QA source set.
- Regions beyond the range `UrbanIds` can name (about 33.5 million blocks out) are
  the flat street datum.

The city spawns no surface wildlife and rolls no event that places wolves, a
trader or a meteor at the column top (`EntityManager.slowTick`, `EventSystem`), since
in a city that is a roof. Its own wildlife is planned (see "Alien ecology and city
wildlife"). The wilderness has both.

### Building plans and physical accessibility

`BuildingPlanner.planRoutes` derives a whole immutable `BuildingPlan` from the
parcel, its district plan and the region's routes. It builds in steps,
which `UrbanRevision` numbers (`BUILDING_TEMPLATE_*`): the bare walk-up skeleton
(1, `BuildingTemplates`), its furnishings (2, `BuildingFurnishing`), shaped stairs
(3, `BuildingStairShapes`) and the finished walk-up (4, `UrbanStarterSite.furnish`);
a commercial or civic family on the same skeleton (5, `CivicTemplates`); and the
routes laid over either (7, `RouteTemplates`), for every building outside the
starter superblock. A plan's `templateRevision` names the step that finished it,
so the starter superblock's buildings carry 4 and all others, transit stations
included, 7. The number is plan data that the plan fingerprints hash; it selects
no version of the city.

Nested floor/room/fixture/stair records carry stable packed ids and an immutable,
bounded `PlanVolume` carries the proposed geometry. `UrbanWorldState.buildingAt` never
creates a chunk, fixture state, container or loot. Its per-world LRU holds at most 256
buildings and is recreated on new/load. There is no persistent state in the cache;
eviction recomputes identical plans.

`AccessibilityValidator` uses `VoxelClearance`, which owns the unchanged AABB
body collision shared by `Entity.collidesAt` and the passability/standing policy
shared by `Pathfinder`. It opens only physically declared unlocked doors in a
private proposal, keeps locks solid, and sweeps cardinal moves with step/drop
clearance. Directed forward/reverse floods prove access and escape for room
interiors, landings, roofs and fixture/container/quest interaction reservations.
Stair routes also need two-wide flights and reversible swept transitions.
Validation has fixed volume/metadata/edge/message limits, and a failed proposal
has at most three deterministic candidate/alternate/minimal attempts, which a
building with routes may repeat once without the roof openings that face its stair
house (urban D-248). Exhaustion
fails explicitly. No world or random stream is touched.

Occupied front-door locks have a proven unlatched rear route. A plan's
`fixtureStateAt` gives saved touched entries precedence over defaults, including
an explicit saved unlock. `World.fixtureLockAt` resolves these defaults, and a
compound gate's, without populating the touched-state map. Edited/replaced
doors do not regain a generated lock. No keyed-tool dependency is
invented here. See [urban floor examples](urban-survival/BUILDING_PLANS.md) and
[decisions D-58–D-61](urban-survival/DECISIONS.md#1-decision-log).

### Generated apartments and indoor observations

`BuildingFurnishing` overlays the bare skeleton (template 1) to produce template 2 before any
chunk geometry is written. It adds facade-side beds, basins, prep/living tables,
storage, varied floors, sparse clutter, broken partition panels and restrained
growth. Search reservations have derived room/container functions and stable
ids; no inventory or loot is generated. Corner shops also have
real rooms. The same production validator checks all playable room cells,
interaction targets and reversible stairs after furnishings.

`BuildingStairShapes` overlays template 2 to produce template 3. It changes only
the skeleton's full-block stair cells: four two-wide directional cells per
flight, with full concrete landings, so rooms, fixtures and ids stay as they were.
In the residential and commercial districts a walk-up's abandonment variant hashes
with the furnished template's number (`UrbanDomains.BUILDING_SELECTION`, 2); the
other districts weight it (`DistrictCatalogue`). Every apartment building has a
first basement.

`UrbanBuildingStamper` intersects whole plans with each chunk and parcel. It
writes only owned footprint cells, including AIR to carve B1, never the proposal's
paving halo or a neighbour's chunk. Generation has no contents, fixture-state or
cross-chunk edit side effects. `AccessibilityValidator.inspectGenerated` reads loaded
actual blocks, including approach context, and applies the same physical proof without
mistaking surrounding structures for geometry owned by the inspected plan.

`ChunkBlockEdits` keeps the public delta-map contract with a per-chunk index.
Generation restores that chunk's recorded edits after structure and before
saved fixture overrides, then finalises heights/lights once and dirties adjacent
meshes. The index adds transient memory proportional to the edit log. Because a
generated chunk gets its edits and fixture states back whenever it generates, package
24 can drop a city's far chunks and regenerate them identically (see "Dense-city
streaming and chunk retention"). No codec or enum changes.

`UrbanIndoorQueries` observes loaded voxels, never generating columns. A derived
precipitation-height map (1 KiB/chunk) treats opaque roofs and closed glass as
cover. Direct sky/glass transmission and bounded eight-block cardinal opening
rays provide daylight; diffuse interior light stays below the fire/collector
rain threshold. Roof/window edits refresh exposure and adjacent mesh lighting,
including diagonal vertex samples. This is a bounded approximation; walls stop
block light by a ray of its own (see "The ruined city's look and sound").

Infrequent `World.urbanLocation` resolves building/floor/room metadata.
Room-aware shelter still checks live enclosure, so damage is observed. Generated
urban temperature/audio use depth below the street datum rather than below the
roof. Covered rooms retain seasons, buffer weather/day-night variation and
reduce altitude cooling; ground and upper floors no longer become deep caves.
The day-night variation is `TimeSystem.tempOffset`, in every world a cosine at its
warmest at 14:00 (+6 °C) and its coldest at 02:00 (−8 °C), averaging −1 °C; until
0.9.1 its sign was inverted, so 14:00 was the coldest hour (B14). A covered room takes
0.65 of it and 0.35 of the weather's offset, so it is warmer than the street before
dawn and cooler in the afternoon.
The wilderness has its own light/weather/environment behavior. No
new simulation random stream or persistent indoor state is introduced.

### Commercial and civic catalogue

Commercial and civic families are building template 5. `DistrictCatalogue` picks each
parcel's family from the seed, its district plan and stable parcel ids (its own salts,
no random stream); the starter superblock keeps its walk-ups. `CivicCatalogue` holds
the choices the families share: the variant mix, a first basement, the fallback chain
of a family that does not fit its parcel, and the names on signs. `CivicTemplates`
runs the shared walk-up skeleton (`BuildingTemplates.Builder`) under a family
`FloorProgram`, so halls, walls, the stair core, entrances and reservation ids keep
the proven geometry, then overlays fittings in lanes, islands and racks, a secured
room, a frontage `SIGN` and the family facade, and finally the shaped stairs.
`UrbanWorldState.buildingAt` gives `BuildingPlanner.planRoutes` the parcel's cached
district plan and route catalogue.

`AccessibilityValidator` treats a locked door of a secured room (dispensary or
armoury) as its only entrance: with locks solid the room must be unreachable, the
door's corridor side must be on an ordinary route, and a forced phase with the
door broken must reach and leave every reservation inside. Every other lock stays
solid.
`BuildingPlan.survivorOwned` is the single ownership rule of a building: whole occupied
walk-ups, but only the held street floor and basement of a civic building. The
container ledger, theft and destruction attribution, loot table selection and
the `urban.containers` plan check all use it. `EncounterAnchors` gives a clinic or
security post lobby guards and any other specialist building its main back room (see
"Urban infected encounters"). Diagnostics (`BuildingPlanner.identity`,
`BuildingPlanDiagnostics.catalogue` and `familyMatrix`) name a failing template.

### Urban districts

`DistrictMap.districtOf(seed, rx, rz)` is pure: the spawn region is residential, its
neighbours residential or commercial, and rings two and three always hold an
industrial, a flooded, a civic and a quarantine region. Residential and commercial
regions follow the street-network rules above; `CityPlanner` gives the other four
their own superblocks (depot rows and fenced yards, canal basins with causeways, a
fenced civic square, a cordoned quarantine) on the same street lattice, so every seam
agrees. `DistrictOverlays` adds a separate per-column raster (`UrbanOverlay`: standing
water, duckboards, fences, checkpoints, contaminated ground, overgrowth, plants and
powder kegs) that keeps two cells from every parcel, off walkways, alleys, causeways
and the starter superblock, with avenues dry and clean. `UrbanOverlayStamper` writes
it after streets and buildings, chunk by chunk from the plan; `CityPlanDiagnostics`
checks it. Every water surface is the top of y 41 on a solid bed, so `WaterSystem`
never moves it.

`DistrictRules` gives each district one existing climate `Biome`, which
`World.biomeAt` and chunk soil moisture report, so temperature, weather, fog tint and
plants follow without new climate code and no biome ordinal changes. It also holds
a presentation-only fog visibility scale, the threat budget and the arrival line.
`DistrictCatalogue` picks each parcel's family and abandonment variant
by district. The encounter anchors spend each region's threat budget on unheld
buildings. The player tracks the district underfoot for the HUD and the arrival
line. `CONTAMINATED_GROUND` and the quarantine-only toxic fog roll sickness on the
player's existing seeded generator, and only on that ground or inside a quarantine
district, so the wilderness draws nothing for them. Overlays add no saved state: player
edits to them are ordinary block edits.

### Underground and rooftop routes

Two pure route layers join the districts' buildings. `TransitNetwork` puts tunnels
only under boundary avenues, where nothing else is built. Each segment of a candidate
avenue is a function of its name (axis, line, index), the seed and its two bordering
plans, so both regions stamp mirror halves in any chunk order. Every region owns one
segment, and a segment exists only with its `TransitStation`. A station is also a
`BuildingPlan` of family `TRANSIT`, so containers, room location, encounter anchors
and the portal graph handle it like a building; `TransitValidator` proves it before it
is sited. `RouteCatalogue` derives a region's service passages, hidden cellar, fire
escapes and roof connectors from what every plan of a parcel shares, and
`RouteTemplates` (building template 7) applies them to the district catalogue's plans
along with roof rails, stair bulkheads and the stair-well rail. `UrbanRouteStamper`
writes tunnels and the outside parts of routes after streets, buildings and overlays,
only where every building a route joins declared its end. `RouteProof` is the bounded
walking proof for anything that is not one building. A rope ladder there is climbed up
only, as the player's controller allows.

`UrbanPlaces` names the route a body stands in for the HUD, shelter and sound;
`UrbanDiscovery` records stations and cellars only when the player observes them
and is saved as `urban.discovery`. The loose panel over a hidden cellar is a
door kind (`Fixtures.Kind.HIDDEN_PANEL`) that AI never routes through.
A station outside the spawn region has two encounter slots inside its district's budget.

### Alien ecology and city wildlife

`EcologySites` is a pure per-region plan of growth sites (quarantine courtyards and
fenced squares only) and wildlife habitats (parks, residential courtyards, canal
basins). `UrbanEcologyStamper` writes each site's `GROWTH_NODE` and `VEIL_MEMBRANE`
carpet after the routes; wildlife stamps nothing. A `world.urban.Habitat` is where a
city creature may go: a territory circle round a node, or a rectangle with a height
band for birds. `CreatureAI` clamps every movement target of a homed creature into it.
`VeilmawAI` is the alien's territorial brain (senses inside its territory, telegraph,
one lunge, lure and smother, and withering when its node is gone); `BreacherAI` is the
blind infected variant that hammers wooden doors, planning through them with
`Pathfinder.findBreach` in a separate `NavigationCache` key space. Every encounter
anchor carries an `UrbanSpecies` (stable string id), and a creature's also its habitat:
ecology slots borrow parcel slot 6 of their superblock, and `EncounterAnchors.forEcology` adds roof
flocks over tall walk-ups. `UrbanEncounterDirector` admits creatures beside infected
under separate caps (4 alien organisms, 12 wildlife) and tombstones a Veilmaw whose
node is gone. `urban.population` stores the species and binds a row to the NPC or
creature list.

### Survivor camps and hidden refuges

`SurvivorSites` is a pure per-region
plan of at most one camp (the reclaimed ground floor of a held walk-up, outside the
quarantine) and one hidden refuge (the region's sealed cellar). Each is planned when it
is first asked for, and so are the compounds below: `resolve`, `owner`, `compoundOf` and
`refugeOf` plan only the site a building could be, `sites()` all of them. Each site lists its
stable residents (`UrbanIds.resident`), their roles, beds and day cells, the way
in, the safe cell, the lookout's post, its stash containers and, for a camp, spare
beds upstairs. Sites stamp no block; `SurvivorStash` overrides the loot roll of a
stash container so its first touch holds the people's rations and water.

At runtime `SettlementManager.urbanSites` (`UrbanSiteDirector`) owns them inside the
settlement slow tick. A site is registered as an `UrbanSite`, a `Settlement`
subclass keyed by its building id in `world.settlements`, the first time the player
comes near, steps onto its storeys or finds its cellar; every legacy settlement
path (planner, codecs, slow tick, trade and gift hooks, camp illness, `nearest()`)
skips these records, while attack, kill and reputation hooks route to the director.
The director activates and retires bodies in three dimensions from the home anchor,
records discovery only from sight, entry or the `urban.discovery` ledger, and steps
every met site's needs hour by hour in lockstep (`UrbanSiteNeeds`), active or
dormant, from the real stash containers. `UrbanSiteRelations` turns deeds into
trust, fear and alarm; `UrbanSiteDialogue` is the conversation's command seam
(fixed lines, trade from finite stores, the medic, threats, word of a camp);
`UrbanSiteRelocation` moves hidden civilians to a camp's spare beds while unseen.
`UrbanResidentAI` keeps the people to planned cells over bounded indoor routes, so
they never walk into walls or leave hiding for a street- or roof-height target; the
conversation and melee need a clear line to them. In the medium tick the director
also lets hiding civilians be heard near their panel (`SurvivorSounds`), a
presentation clue that discovers nothing. `urban.sites` v1 holds every registered
site and its people (D-150 in the urban decisions); every city save requires it,
and it is read after the population, binding active bodies by core NPC index.

### Guarded strongholds and raider yards

Civic regions and some industrial ones hold guarded compounds. `CompoundClaims`, a
pure function of the seed and the district plan, claims a civic courtyard block for
a stronghold and an industrial depot row for a raider yard before any building is
planned, and `RouteCatalogue.of(seed, plan, claims)` plans the claimed parcels held.
`CompoundSites` then derives each compound from the frozen building plans (the
gate, barricade lines, porch and yard, posts, patrol, stash, beds and people), and
`UrbanCompoundStamper` builds its barricades from existing blocks; the gate's keyed
lock is a plan default read through `World.fixtureLockAt`. `SurvivorSites.sites()`
lists compounds beside camps and refuges, so the same director registers,
activates and steps them as `UrbanSite` records of kind `STRONGHOLD` or `RAIDERS`,
on the urban sides `UrbanFactions.WARDENS` and `WRECKERS`, which never enter the
base faction map.

`CompoundResidentAI` gives a compound's people their duty: posts and a patrol by
day, a night watch, travel that passes the gate only through `CompoundGate` (which
swings, shuts and locks it), sight through `InfectedAI.seesPlayer` and occluded
hearing, and fights with infected inside a leash, and with the player for raiders or
a stronghold that has turned on them. `CompoundAccess` holds the rules and what
follows from what guards perceive: visitor's passes, warnings, intrusion and
wanted status, everyday sounds, theft by evidence (stores taken unseen are found
short at the stronghold's hourly step), bounded responses, raider hunts with a
cooldown, capture and a stronghold's single reward. The director's fast tick runs
the gate and these timers only while a compound has bodies or a held gate, and
clears the transient ones on dormancy. `urban.compounds` v1, required in every city
save and read after `urban.sites`, holds what each compound remembers.

Scripted urban QA routes (in `src/qa/java`) extend `UrbanRouteScene`: a task queue played through the
production input seam, mouse-look turns, bounded walking that opens doors with F,
threat handling, forcing and captures. `urban_slice`, `urban_catalogue`,
`urban_districts`, `urban_underground`, `urban_ecology`, `urban_survivors`,
`urban_strongholds`, `urban_refuge`, `urban_utilities`, `urban_missions` and `urban_onboarding` use it; the last six extend
`UrbanPeopleScene`, which adds the staged clock and poses, walking up to someone and
talking, conversation choices through the screen's command, a trade and F5 and F9.

### Refuges, salvage and fortification

The local streets hold burnt-out cars (`VehicleSites`, a pure function of the seed and
the region's plans with at most six a region, stamped as `CAR_WRECK` cells by
`UrbanVehicleStamper` after the compounds). The rules below apply in the city alone.

`SalvageTable` says what can be taken apart: per block kind, and per part of a wreck,
the seconds of work, the tool that halves them, whether that tool is required
(metal), and what a sound piece gives. Wear (sound, worn, wrecked) is a pure function
of the building's variant and the cell, so it is never saved. `Dismantling`, owned by
`PlayerBlockActions`, runs the hold: crouched for anything a standing hold carries
away whole, any hold for pieces with no item form, each blow a `WorldNoise` event.
Its completion is the single transfer: what the piece gives and whatever a container
still holds must fit before anything moves; a container's contents leave
`World.crateContents` once and its `UrbanContainers` identity is retired; the cell
becomes a recorded edit, so depletion persists with the other block edits.
Survivors' pieces raise the existing wrecked-stores consequence. A Creative break
removes the piece and gives no materials.

`Fortification` owns the use button on openings: a plank or sheet-metal barricade
(`BARRICADE`, `BARRICADE_METAL`, solid and opaque pane blocks) goes into a broken
frame or the cell before the aimed face; a door brace bars a closed door from the
player's side and reinforces the bar; planks and scrap repair; a salvaged door or
window refills a broken frame. `UrbanFortifications`, on `UrbanWorldState`, keeps
only damaged barricade cells (at most 2,048; a blow on one more breaks it) and braces
(at most 256), forgetting a cell that is no longer a barricade (`World.setBlock`
tells it) or a brace whose door is no longer barred. A Breacher plans through plank
barricades with `Pathfinder.breachAccess` (step cost 10, beside 8 for a locked
wooden door) and hammers them through `Fortification.breacherBlow` (15 a blow, a
brace before its door); every other body treats a barricade as a wall.
`urban.fortifications` v1, required in every city save, restores the damage once the
block edits are in (`UrbanFortificationsSection.finishLoad`).

`UrbanRefuges`, on `UrbanWorldState`, holds at most three claims, each a storey's
floor id with its sleeping cell and the minute it was claimed, and which is home.
Claims are plan ids, never a transient object, so edits inside one leave it whole.
`RefugeSystem`, a `Game` field reset by `WorldBootstrap`, applies the rules: claiming
at a bed (`WorldInteractions.rest`), the refusals (survivors' rooms through
`SurvivorSites` and `UrbanSiteDirector.abandoned`, something hostile on the storey,
roofs, stations and unloaded parcels), giving up, the bed prompt, home, the respawn
`UrbanBootstrap` asks for before the starter anchor, and the starter claim of a fresh
world. `UrbanEncounterDirector.safeSpawn` lets nothing new appear inside a claimed
storey; `UrbanPlaces` names it "Your refuge", the map marks the claims, and
`CrateTransactionSystem` labels storage there that nobody else owns.
`RefugeExposure` reads a claim's ways in (the building's outer and roof doors and the
claimed storey's windows) and its light from the live world. `SleepSystem` asks
`RefugeSystem.settleForNight` once as sleep begins, which may send the nearest real
infected to an open way and sets the minute it wakes the sleeper, and
`RefugeSystem.keepsOut` lets a refuge shut tight keep out a body beyond its walls.
`urban.refuges` holds the claims and home beside the starter refuge (see "Urban
starter progression").

### Refuge utilities

The utilities stamp nothing and change no plan or id; the rules below apply in the
city alone. `UrbanUtilities`, on `UrbanWorldState`, is the world's side: pure plan
queries and the persistent ledger.

- **Taps.** `UrbanUtilities.tapBuilding` makes a planned basin, standing where the plan
  put it with no recorded edit, a tap on its building's pipes; `capacity` derives the
  building's stale litres from its planned basins and variant. The ledger keeps the
  litres drawn per building id (at most 1,024). `UtilitySystem.tap`, reached from the
  rain-collector branch of `WorldInteractions`, fills an empty waterskin with untreated
  water or drinks it through `WorldInteractions.drinkUntreated`, the open-water rule
  and its seeded stream. `WaterSystem` is untouched: no voxel water moves.
- **Devices and circuits.** A `Device` (generator, work lamp or purifier, with a
  stable kind code) is keyed by its cell and remembers its building, read from the
  plan over its column. `placementRefusal` keeps devices inside buildings, one
  generator to a building and 64 in the world; `PlayerBlockActions` asks it before a
  placement and registers the device after. `settle` recomputes every circuit, the
  four nearest consumers of a running generator's building within 16 blocks, after
  any change of device, switch, fuel or wear, and refreshes the light of each lamp
  whose state changed. `World.setBlock` drops a device whenever its block is
  replaced, by any path, and settles at once.
- **Light.** `World.emitterOn` answers for every light block: a lantern by its fuel,
  a work lamp by `UrbanUtilities.lampLit`, anything else always. `Chunk.rebuildLights`
  and `Chunk.updateLightAt` ask it, so a lamp is in its chunk's light list exactly
  while it is switched on and fed, and `ChunkMesher` draws its dome lit or dark.
- **The game side.** `UtilitySystem`, owned by `RefugeSystem` and reset with it, holds
  the actions and prompts: F switches a device (`WorldInteractions.interactWithBlockAt`),
  the use button pours fuel, rebuilds a generator with spare parts and a pry tool,
  pours and draws water and packs a purifier's filter (`WorldInteractions.rightClick`
  asks it first), and `InteractPromptBuilder` reads its lines. Its medium tick, one
  line in `Game.mediumTick`, burns each running generator's fuel by time and load,
  wears it, emits its player-attributed `WorldNoise` and its `UtilitySounds` cues,
  runs the purifiers it feeds for exactly the seconds it ran (the pump draws the
  building's tap water into the untreated tank, the filter treats it into the clean
  tank), and stops it when its tank is dry or it seizes. It runs only while the world
  is simulated, and a generator more than 128 blocks from the player or in an
  unloaded column is dormant: nothing about its circuit changes.
- **Salvage.** `SalvageTable` gives the tank cell of a car that did not burn a fuel
  can, and takes devices apart for most of their parts and a generator's whole cans;
  device blocks have no drop, so nothing carries one away whole.

`urban.utilities` v1, required in every city save and rejected in a wilderness one,
holds the tap ledger and the devices in placement order, validated against the block
edits and the plans once every other section is in (`UrbanUtilitiesSection.finishLoad`
rejects a city save without it). The noise and sound timers and the pump's part-litre
are transient.

### Missions and the communications objective

The city has one relay mast, and the missions and the objective below exist in it
alone. The world's side is pure plans and one ledger:

- **The relay and the parts.** `RelaySites` plans the one relay from the seed and the
  frozen plans (a roof cell, a stand cell beside it and a three-cell guard-rail mast),
  cached once per world on `UrbanWorldState.relay()`; its stamp writes only inside
  the chunk being generated. `CommsComponents` names the containers whose first roll
  holds a part, and `UrbanContainers.touch` adds the part to that roll only.
- **The ledger.** `UrbanMissions`, on `UrbanWorldState`, keeps the objective's facts
  (`Comms`: rumoured, found, parts recovered and fitted, codes, radio built, seconds
  broadcast, complete) and the mission records, at most 256, four in hand. The stage a
  player sees is derived from the facts, never stored.

The game side reaches the ledger through the seams the screens and tests share:

- **`UrbanComms`** (settlement) answers "[9] Ask about the old radio relay", shares
  the codes, counts parts taken into the pack, finds the relay in the refuge
  system's medium tick once the survivor's own body stands beside it in a loaded
  column, and gives the HUD line and the map target of the objective's next step.
- **`UrbanMissionBoard`** (settlement) answers "[0]": offers, accepts, reports and the
  Wardens' price. Evidence arrives through hooks on the deed itself:
  `CrateTransactionSystem` after a storage-screen transfer, `UrbanSiteRelations.aided`,
  `UrbanSiteRelocation.guide`, `UtilitySystem` as a purifier treats water, and the
  survivor's own position on the relay roof in its medium tick, which also checks
  failures. Its journal line and target feed `Hud` and `QuestObjectiveView` before
  the objective's.
- **`CommsObjective`**, owned by `RefugeSystem` beside `UtilitySystem` and reset with
  it, fits parts at the relay (`WorldInteractions.rightClick` asks it first), gives the
  relay's and the radio's prompts, and in the refuge system's medium tick, the one
  line in `Game.mediumTick`, counts the broadcast, emits the radio's player-attributed
  `WorldNoise` and completes the objective once, which sets `AppState.VICTORY`. The
  radio itself is the fourth `UrbanUtilities` device kind, so power, load and wiring
  are `UtilitySystem`'s. On the ending card `Game` returns to play on Enter, and in a
  city on Escape too; the legacy beacon's card keeps Escape for the title.

`urban.missions` v1, required in every city save and rejected in a wilderness one,
holds the facts and the records, validated against the plans and each other
(`UrbanMissionsSection.finishLoad` rejects a city save without it). The noise timer
and the once-per-tick broadcast guard are transient.

### The city map, place lines and onboarding

Urban package 21 adds no system to `Game`. `Player.trackPlace`, when the feet cell
changes, also calls `UrbanVisits.observe`, which records in a city the
district underfoot and a building only from inside one of its rooms, plus a transient
memory of the rooms entered on the last 64 floors (`urban.visits` v1 keeps the first
two, never the rooms). `MapScreen.update` hands a city to `CityMapView`,
which draws what `CityMap` and `FloorSketch` answer: pure reads of plans, loaded
chunks, the visits and discovery ledgers, registered sites, refuge claims and the
mission ledger, never creating a chunk, rolling a container or registering a site. The
HUD's field panel reads `CityMap.hereLine`; `CrateTransactionSystem.containerPrompt`
gives the container line the prompt builder shows. The map, storage, conversation and
inventory screens keep the world running; only the pause menu and its screens pause it.

### The ruined city's look and sound

Urban package 22 adds no system to `Game`; it changes what existing owners derive in
the city, and nothing it adds is
saved. `World.blockLight` traces a bounded ray (`UrbanIndoorQueries.lightReaches`, at
most 48 cells) for a light that would brighten a cell, so walls, floors and closed
doors stop lamp and fire light; the mesher and every AI light read share it.
`ChunkMesher` grades city surfaces by district and lays at most 384 wall decals per
chunk, as thin quads with the face's own light, from the pure rules of
`world.urban.UrbanDressing` and the site-plan marks of `world.urban.UrbanTraces`;
`InteractPromptBuilder` reads a mark's words. `Environment.city` tells the terrain
shader to wet and frost only open sky and to bounce a little daylight into rooms, and
makes city water murky. `Player.toxicFogHarmfulHere` decides both the toxic-fog roll
and whether the screen draws the fog as harmful.

`AudioSceneState.urbanZone` classifies a city listener into the appended room, hall,
basement and tunnel zones, and `weatherReach` scales rain and wind by where they
stand. `AmbienceSystem` owns `CitySoundscape`, which runs on the emitter pass with
its own presentation generator (reseeded with the world) and plays
`engine.CitySounds` through `AudioManager.playCity`: distant and indoor scenery by
district, and the tells of resting infected, folded Veilmaws, people turning hostile
and fed lamps. It examines at most 64 people and 64 creatures, follows 8 of each kind
of tell and starts 2 sounds per pass, and never emits `WorldNoise`. Footsteps go
through `engine.FootstepSurface`, whose loudness follows what the AI hears of a step.
With `runQa`, `VEYLON_SCENE=urban_atmosphere` holds the camera at fixed places for before-and-after
captures and prints what a listener there is given.

### The survival economy

Urban package 23 adds no system to `Game` and changes no block or plan: it sets what
the city's containers hold and what its rules give back. `UrbanContainers.firstRoll`
is the first-touch roll that `touch` commits (the starter block's reservation, then a
site's stash, then the table, then the relay's part) and that censuses read without
touching the ledger; `LootTables` holds the city's tables, with a district's bias as a
percentage of each chance, and `UrbanStarterSite.economySupplies` the starter
reservations. Both hash with `UrbanDomains.LOOT`, 4, the number the saved content
revision also has. `SalvageTable.yields` caps a piece the player set down by the
recipe that makes it (`recipeFor`), and `Dismantling` takes a worn or wrecked piece
apart under any hold. `UrbanSiteDialogue.keepsBack` is a trader's reserve for the
people its stash feeds; `Npc.painGuard`, run down by `InfectedAI.ready`, is an
infected body's transient guard after a flinch; and `EncounterAnchors.starterThreat`
leaves one starter apartment its encounter slots. With `runQa`,
`VEYLON_SCENE=urban_economy` plays two and a half real-time days.

### Dense-city streaming and chunk retention

Urban package 24 moves the frame's streaming step out of `Game` into `ChunkStreaming`
(generation, retention, mesh rebuilds and planning ahead, each timed) and bounds what a
long journey keeps. Nothing in it is saved, and no generator, plan or codec changes.

- **Chunk storage.** `World.chunks` is a `ChunkMap`: open addressing on the packed key
  with a multiplicative hash. The old `HashMap<Long, Chunk>` hashed every key to
  `cx ^ cz`, so diagonals shared buckets and lookups of absent chunks walked trees.
- **Generation and meshing.** Streaming generates one ring beyond the render radius
  (`ChunkStreaming.generationRadius`). `Renderer.selectDirty` walks only the render
  window, nearest first by chunk steps, into a reused list and takes only dirty chunks
  whose eight neighbours exist. A chunk's border faces, corner shading and light depend
  on its neighbours, so waiting builds each final mesh once instead of about 2.6 times;
  the meshes are the same (`ChunkMesherFingerprintTest`). `selectVisible` walks the
  window too, and `Chunk.meshedChunks` counts meshed chunks for QA. `ChunkMesher`
  skips block-light sampling when no emitter stands in the 5 x 5 chunks around the
  chunk it builds: a light reaches 11.25 blocks, so every such sample is exactly 0.
- **Retention.** In a world whose chunks regenerate exactly (`World.evictsChunks`:
  the city), `ChunkRetention` runs after streaming once more
  than 2,048 chunks are held and drops the farthest down to 1,792 through
  `World.unloadChunk`, which deletes GPU meshes, clears both chunk lookup caches,
  forgets cached routes through the chunk's columns and advances `World.chunkUnloads`,
  which `RagdollCollision` and `RainCollision` compare before trusting a cached chunk
  reference. Nothing inside the kept window (render radius + 4, at least 13 chunks) is
  dropped, nor any chunk beside a cell that holds state only a loaded column runs or a
  save reads back by its block: burning cells and liquid fire, campfire fuel, lanterns,
  drying racks, rain collectors, lit fuses, gate and resident-door timers, flowing water,
  utility devices, containers holding food that still spoils, a survivor site's stash and
  a compound's running gate (`UrbanSiteDirector.heldCells`), and every body, piece and
  projectile. A dropped chunk therefore behaves as one a load has not brought back yet.
  The wilderness, whose trees and structures cross chunk borders, keeps every chunk.
- **Planning ahead** (0.9.2 milestone 06). A frame's streaming ends with
  `ChunkStreaming.lookAheadAfter`, which needs no GL, so headless journeys play it too.
  `world.LookAhead` is a queue of at most 256 units of pure planning work. It starts
  units until 1 ms has passed, always at least one, and never cuts one short, and starts
  at most 1,024 for a player who stays in one chunk. A frame whose chunks and meshes took
  4 ms or more leaves it to a later frame, four times in a row at most, and not while the
  streamed square itself lacks a plan, which the next chunks would build anyway.
  `world.TravelWindow` tells its sources what is wanted: the streamed square, four chunk
  rows (64 blocks) ahead in the direction the player's position has been moving, and one
  ring for a turn. The sources are asked only when the player enters
  another chunk, turns, jumps or changes the render distance, or when a finished unit
  names new work, so an idle frame costs a few comparisons. `CityLookAhead` is the city's
  source: district plans, route catalogues, buildings, sites, transit segments, wrecks,
  ecologies and threat budgets, the ones `UrbanWorldState.stamp`, meshing and the slow
  tick ask for. The buildings a region's sites stand in are units of their own, and its
  sites are done once the camp, the refuge and the compounds are all planned.
  The queue knows no city. A new kind of plan joins it as a `LookAhead.Kind`, which says
  whether a key's plan is there and builds one whole, and a source that offers its keys
  with how soon their ground is needed; see "A plan built ahead of the traveller" in
  [DEVELOPING.md](DEVELOPING.md).
  The queue decides when a plan is built, never what it is or what anybody gets: whoever
  needs a plan that is not there builds it on the spot, and no other code may ask whether
  one is cached. Only pure plans belong in it. Registering a site, generating a chunk or
  planning a wilderness settlement (`World.settlementForRegion` registers it) are state,
  and their order is part of a save. A unit that throws is not tried again and does not
  end the frame; the caller that needs the plan meets the exception.
  `LookAheadJourneyTest` holds a journey with and without the queue to the same people
  and the same save bytes, and counts the plans its ticks and chunks still build.
- **Asking late and little.** The directors measure before they plan: `UrbanSiteDirector`
  asks only regions within its activation distance for their sites, and
  `UrbanEncounterDirector` passes a station or superblock out of its scan without planning
  it, at the same cursor steps. `districtAt` answers from `DistrictMap`, the relay is
  ranked by `RouteCatalogue.expected` and planned while the world is made or loaded. The
  starter site, which creature spawns and every save ask for, and the starter block's one
  threat (`PlanFacts`) are worked out once a world.
- **Caches.** `EncounterAnchors` keeps each region's threat budget in
  `UrbanWorldState.threatBudget` (24 regions, rebuilt identically); the encounter
  director asked for it once per parcel. The snapshot reports `threatBudgets`, and
  `chunks={retained,unloaded}` in its occupancy line. `UrbanWorldState.facts`
  (`PlanFacts`) keeps the few numbers a save compares its records with, bounded by
  the ledgers it describes and reported as `planFacts`; `forgetPlans`, which stands for
  eviction in tests, leaves it and the starter site.
- **QA.** `runQa` with `VEYLON_SCENE=urban_performance` (`UrbanPerformanceQaScene`)
  reports measured legs; `cityPerformanceTest` runs `UrbanCityPerformanceTest` in its
  own worker under a 2 GiB heap.

### Doors, windows and urban fixtures

Urban package 04 appended 21 block ids (`ASPHALT` … `DEBRIS`): restrained urban
materials whose weathered and damaged looks are position-hash material variants,
not more ids; doors, windows and stairs; furniture. The rules live in
`world.Fixtures` (families and openings), `world.FixtureStates` (state no id
expresses), `world.FixtureGeometry` (thin boxes) and `FixtureActions` (what the
player and residents do). They apply in both worlds, though only Creative or salvage
can bring one into the wilderness.

- **Families.** A door or window kind has a closed, an open and a broken id. Closed
  retains a solid full-cell collider (glass is solid but not opaque), open is a non-solid leaf
  against a jamb, broken is a non-solid frame in the wall plane. Open paired doors
  use opposite outer jambs: a structural neighbour on the high side, with none on
  the low side, puts that leaf on the high jamb. This also preserves its side when
  its partner is broken or removed. Doors supported on both sides and casements
  retain the low-side leaf. A closed door renders as a 0.125-block panel centred
  in the wall plane, with visible jamb faces and matching targeting. Its existing
  collision and world-light blocking remain unchanged. Collision,
  pathing and meshing read the ids, so they agree; the targeting raycast and the
  mesher share `FixtureGeometry`, so the crosshair passes an open doorway and hits
  only the drawn leaf. An opening is a vertical stack of one kind, at most three
  cells; a door acts as a whole, a window pane shatters alone.
  Placement requires both door cells inside the world in a loaded column, with
  replaceable space and no body occupying either cell.
- **State and persistence.** Toggling swaps the id with `record = false` and writes
  the state to `World.fixtures`, keyed by block position: open, a keyed lock (both
  sides) or a bar (one side, with its axis and side). `world.fixtures` v1 saves it,
  only when non-empty, sorted, capped at `FixtureStates.MAX_ENTRIES` on both write
  and read. On load an entry turns the edited block into its variant; an entry whose
  chunk does not exist yet waits for `World.getOrCreateChunk`, which applies saved
  state after generation and drops stale entries. Forcing, shattering and
  dismantling are ordinary recorded edits, and `World.setBlock` drops the state of a
  cell that stops being an operable fixture. A save holds the section only when
  a door or window holds state, so an absent one means generated or edited
  defaults: the city derives occupied-door and compound-gate locks from its plans, while an
  explicit saved unlock overrides them. In the wilderness every default is unlocked. A
  malformed section fails the whole load.
- **Player.** F on an aimed door or window comes before nearby people
  (`WorldInteractions.interact`, `InteractPromptBuilder`, one decision). Crouch and F
  bars a door or latches a window from the player's side; in Creative it toggles a
  keyed lock. A Survival break forces a closed door into a broken doorway, shatters a
  pane (a bare hand is cut through `Player.hurtPhysical`), or dismantles an open
  fixture into its one item; Creative removes the block. Opening, closing, failed
  entry, forcing and shattering emit `WorldNoise` through its Creative gate.
- **Residents.** `Pathfinder` treats a closed, unlocked door as passable at the gate's
  cost and a locked or barred one as a wall; residents open doors on their path and
  `FixtureActions.tickResidentDoors` (settlement fast tick) shuts them behind,
  never on a body. Those timers are transient and bounded (`MAX_TRANSIT`); the save
  writes such a door shut. In urban worlds `Npc` steps up one full block, so
  residents climb full-block stairs by walking. `VoxelPhysics` first tries a
  half-height rise when it fits, retaining the full-block allowance.

- **Shaped stairs** (`StairGeometry`): four appended ids 78–81 encode the high
  end, with two half-height treads. Meshing, targeting, ordinary body collision,
  ragdoll contacts and projectile samples use the same bounds. The integer
  pathfinder conservatively routes above their high end; reversible generated
  flights are tested with both pathfinding and actual player movement in both
  modes and every frontage. Placement chooses direction from camera yaw. All
  directions share the existing stair item, icon, textures and one-item drop;
  direction persists through ordinary changed-block bytes. The catalogue uses
  97 of 128 non-negative byte ids. `STAIRS` itself remains a full cube.
  Voxel lighting treats shaped stairs as non-opaque to retain adjacent faces;
  it does not resolve light through individual tread subvolumes.
- **Containers and salvage.** The city uses the sparse
  per-world `UrbanContainers` ledger described below. A hand break first commits
  any unrolled contents, refuses if contents plus salvage would not fit, then
  transfers them once and retires the identity as MOVED. Salvage is at most the
  one item that places the block. Blast/fire retire it as DESTROYED and destroy
  its contents. `World.setBlock` reserves ledger capacity before mutation and
  creates an empty player identity for replacement furniture. The wilderness
  has its own crate rules. Open screens revalidate the live fixture, ledger
  entry and authoritative inventory before transfers; destruction closes them.

### Contextual storage and searches

`world.urban.LootTables` maps fourteen furniture functions to twelve contextual
tables, with six district biases. Pure rolls use seed, the fixed loot domain, stable
fixture id and distinct presence/count/condition salts. Kitchens and pantries supply
food/water; bathrooms, treatment cabinets and secured dispensaries supply treatment;
wardrobes supply clothing; utility/workshop/warehouse/stockroom storage supplies tools
and repair materials. Scarce firearms/ammunition occur only in the secured table,
which armoury lockers and survivor-held utility/stockroom storage roll. Picked-clean
sites roll empty. The quantities are those of "The survival economy"; the starter
block's reservations are under "Urban starter progression".

Lazy generation commits a record on first search or consequential mutation.
`UrbanContainers` holds at most 32,768 entries including permanent tombstones;
there is no eviction that could refill a fixture. Generated ids are packed
fixture ids; player storage uses a disjoint negative monotonic sequence. States
are UNSEARCHED, SEARCHING, SEARCHED, EMPTY, MOVED and DESTROYED with explicit
stable codes. Ownership is ABANDONED, SURVIVOR (stable building id) or PLAYER.
Only `World.crateContents` owns inventories: the ledger stores metadata, never
another item copy. Untouched furniture allocates neither record nor inventory;
empty records allocate no inventory. At capacity, new touches and
mutations needing a record fail without changing blocks or moving supplies.

`CrateTransactionSystem` advances 1.5/2.5/3.5-second searches on normal fast ticks
after needs, entities and settlements. Rummaging emits actual bounded
`WorldNoise` events and audio. Closing, damage, death, range over five blocks,
unloaded columns or fixture replacement interrupt the screen. Damage means a
discrete blow, fall, burn or blast counted by `Player.harmEvents`; cold, bleeding,
hunger and other over-time drains do not interrupt a search. Elapsed search
progress remains durable. Opening a screen never pauses simulation. Left click
transfers a stack, right click one item. Full destinations preserve the source;
partial transfers remove only delivered quantities. Stack merging preserves
durability/charge and weighted food freshness. Existing spoilage visits only
materialized core inventories; emptied inventories are removed.

Taking from abandoned/player storage bypasses legacy proximity theft. Taking
survivor storage applies the existing Free Settlers faction reputation penalty
(3 + count, capped at 12) once per logical theft event, with callback deduplication.
Player hand/blast/fire destruction costs 15 reputation; natural fire does not.
Legacy camp trust is separate. A stronghold's guards answer theft by their own rules
(see "Guarded strongholds and raider yards").

`urban.containers` v1 has a 20-byte header (version, content revision, next player
id, count), then 36-byte rows (id, cell, block, owner code/building, state code,
search progress, authoritative-inventory presence). Its maximum payload is
1,179,668 bytes, below the 16 MiB section limit; at most 32,768 core inventories
fit below the frozen core's 100,000-entry reader cap. Inventory bytes occur only
in that existing core map. In a city the core reader additionally requires
12 slots, unique cells and valid item counts, ordinals, condition, freshness and
charge. The section checks exact length, identities, owners, progress, active
cells and inventory references. Another version fails, as does an unknown
section id.

Load applies this section after `urban.meta`, regardless of section order.
Every city save requires it, a zero-entry ledger included:
absence cannot refill loot. Untouched decorative furniture allocates nothing.
New/load replaces the world-owned ledger; open targets and noise timers reset,
saved search progress does not. Save preparation binds/compacts the core map
before the existing sibling-temp, flush, force and atomic replacement path.
Invalid loads preserve the live session; failed writes preserve the previous
save.

### Urban starter progression

`CityPlanner` reserves the origin courtyard neighbourhood in region (0, 0): the
refuge, its neighbours and the spawn anchor. `UrbanStarterSite` supplies the refuge's
workbench and torch, the courtyard campfire and rain collector, and the starter
container reservations (`economySupplies`): every container of the refuge and the
household and shop storage on the neighbours' ground floors, while half of the
containers on the neighbours' other floors are empty. Ordinary search, ownership and depletion
remain authoritative; the kit and initial 3-litre collector / 240-second fire are
granted only by fresh bootstrap. There is no wilderness camp or camp population; what
protects the refuge is the encounter director's sanctuary (see "Urban infected
encounters"). Shelter uses the existing room/portal queries; a courtyard fire does not
count as indoor smoke. Sleep checks loaded support and any hostile body within 12
blocks (in a claimed refuge shut tight, not one beyond its walls) as well as the
existing conditions and predator gate.

`CraftingSystem.recipesFor` gives the city its own list
(`UrbanCrafting.RECIPES`) and the wilderness the original one. The city's
twenty-two recipes are repair and reuse, the membrane salve, the two barricades and
the door brace, the three refuge utilities and the radio workstation; a table comes
apart for planks only where it stands. Recovered wood, metal and textiles cover the
first reinforced spear, stations, treatment, containers, light, bedroll and
tool/weapon repair. Crafting, cooking, boiling, refilling and Survival drinking check
the complete output transaction before consuming ingredients or water. Failed capacity
leaves the source intact.

Every city save requires `urban.refuges`, version 2: version + strict presence byte,
then the optional generated refuge id and integer anchor, then at most three claimed
storeys (floor id, optional sleeping cell and the minute of the claim) and the home
floor. It validates the pure ground-floor plan and that each claim names a planned
storey. Load replaces it without restocking, and missing/corrupt sections reject
before publication. Respawn wakes the survivor at home first (see "Refuges, salvage
and fortification"). Failing that it checks actual loaded colliders/support at y=41 in
at most 4,225 cells within 32 blocks of the saved anchor. When every one of them is built
over, the survivor wakes on the lowest place to stand above them, in the nearest column
that has one, and the log says so; with no such place either, at the anchor itself. A
respawn never fails, since a survivor left dead would only get the death card again. It
retains the existing carried-inventory death policy.

### Urban infected encounters

`EntityManager.encounters` owns `UrbanEncounterDirector`, reset by bootstrap.
`EncounterAnchors` plans every body from the frozen plans; it is the encounter
catalogue that saves number 6. An unheld building it chooses has two slots, the street
at its door and a ground-floor room: a living room or kitchen in a walk-up, the lobby
of a clinic or security post, the main back room of another specialist building.

- The starter superblock has slots in one apartment only, the one whose street door
  lies farthest from the refuge's courtyard door (`starterThreat`).
- Every other choice comes out of the region's threat budget (`DistrictRules`, two
  anchors a building): clinics and security posts first, then a stable hash. Each
  starter apartment takes one building off the spawn region's budget. Elsewhere a
  transit station takes one building's share, and in the quarantine every two growth
  sites, rounded up, take one more, always leaving one building. Compound-held
  buildings are never chosen.
- In the industrial, civic and quarantine districts a Breacher stands at the street
  door of one chosen building in three. The ecology slots are described under "Alien
  ecology and city wildlife".

Packed kind 8 identifies the room/slot; it is unrelated to settlement residency.
`NpcArchetype.VEILBOUND` is an append-only humanoid appearance/combat profile
with its own `InfectedAI`, no faction/jobs/feeding/harvest, and shared weapon,
hit-zone, combustion, ragdoll and fragment handling. `Player.hurtPhysical` and
perception controls remain authoritative. Audio uses independent procedural cues.

Admission requires loaded whole footprints, supported clear bodies, breathing
room 16, refuge sanctuary 24 and no direct camera view or occupied property.
Caps: 12 active, two slots/building, two admissions/slow tick, 16 parcel checks
and 16 dormant snapshot checks/tick, 32,768 durable records. Shared NPC caps and
counterattack reservation apply. Activation/deactivation distances are 96/130.
An unloaded footprint freezes physics until dormancy, preserving its floor.
Routes, doors and hearing are under "Indoor navigation and evidence".

Every city save requires `urban.population`, codec 2 beside catalogue 6, even when
empty. Its 12-byte header and its rows preserve stable species/id, health, position,
yaw, torso wounds and an active frozen-core index (−1 otherwise), into the NPC list
for humanoids or the creature list for the Veilmaw and wildlife; a creature's yaw
lives only in the ledger. Health zero is a permanent death; dormancy pauses without
healing, migration or replacement. Saturation stops new encounters without evicting
tombstones. A save commits pending infected deaths before settling remains. Read waits
until `urban.meta`, validates planned anchors, duplicates, bounds and one-to-one core
bindings, and rejects missing/unknown/corrupt required state, another codec or another
catalogue before publishing. The wilderness has no planned encounters.

Transient state is deliberately **not** serialized: an in-flight reload is
cancelled on load, and bow draw resets. Combat and fire add more of it. An
ordinary human NPC's torso wound count and the shot id that last wounded it, the blast
record a lethal explosion leaves on the body it killed, a living body's
fire (`Entity.combustion`) and a burning person's or animal's panic
(`Npc.panic`, `Creature.panic`) live on the entity and die with it — a person who
leaves the world, through a save, a load or a settlement going dormant, comes
back unwounded, not burning and calm at their stored health. Infected retain
their torso wounds through the population ledger; the last shot id remains transient.
Saving leaves a body
that is burning in the live world burning. The flames and scorch a body dies with,
carried by its ragdoll, corpse, carcass or pieces (`BurnResidue`), are not saved
either: loaded remains show neither. Pools
of burning liquid and burning blocks are not saved either: a save taken with
the world alight loads with the fires out. What does survive is the remains of
every body blown apart once they have settled — people, animals and the
player, in the pose each died in, with an animal's harvest record still tied
to its torso (`world.remains`) — and a fire
bomb still in the air, which is saved with the other explosives and shatters
where it lands. If you add state, decide explicitly which side of that line it
sits on.

### Indoor navigation and evidence

`World.navigation` owns a transient `NavigationCache` and `PathBudget`.
`EntityManager.fastTick` resets the shared allowance once before any population
runs: four A* queries and 2,800 expansions, at most 700 per query. `Pathfinder`
enforces the allowance even for direct callers during a tick; cached hits use a
query and no expansions. Standalone diagnostics have the same local ceiling.
`PortalGraph` derives entry/floor/room waypoints from immutable building plans;
long loaded exterior legs advance through supported local anchors. Local A*
still validates every transition through the shared swept-body clearance proof.
Exhausted local searches may return a safe connected prefix, cached only to its
actual endpoint. This preserves progress through complicated legacy settlements
without expanding the allowance or pretending that the final goal was reached.

`IndoorNavigation` is the common resident/infected follower. It opens unlocked
doors/gates through existing actions, sweeps the live body, checks column/support
limits and waits when blocked or deferred. Replans are staggered by 0.8–1.5 s.
Up to 64 routes of 512 cells are retained. `World.setBlock` and fixture lock
notifications invalidate intersecting route envelopes; ordinary unlocked door
swings preserve equivalent routes. No path or search state is serialized.
New/load creates a fresh world/cache, and departures clear live pursuit references.

WorldNoise indoor listeners consume event identities once and use the actual
event position. Sixteen hearing queries / 4,096 ray samples are shared each fast
tick; closed doors, glass and other solids add distance losses of 6, 4 and 8 per
cell. Unloaded/exhausted rays fail closed. Perception decisions are staggered.
Veilbound retain sound for fourteen seconds and sight for eighteen, search the
remembered place and clear paths on expiry or Creative invisibility. Resident
melee rechecks loaded occlusion/elevation instead of tracking an unseen live
player coordinate. `RuntimeBudgetSnapshot` exposes cache/work/failure occupancy.

### Entity updates

`EntityManager` owns the creature/NPC/carcass/track lists and ticks them. It
calls back into `Game` for consequences that cross system boundaries —
`onCreatureKilled`, `onRaiderKilled`, `playerHasKnife` — which `Game` forwards
to `PlayerCombatSystem`.

---

## 5. Thread model

**Single-threaded.** Everything — input, simulation, meshing, rendering, audio
submission — runs on the main thread inside `Game.run()`.

This is a hard constraint of the GLFW/OpenGL setup: the GL context is current on
the thread that created the window, and GLFW event polling must happen on the
main thread. Chunk generation and meshing are kept responsive by *budgeting*
(`ensureChunks(..., budget)`, `buildDirtyMeshes(..., budget)`) rather than by
moving work off-thread.

Consequences for contributors:

- No synchronization exists anywhere. Adding a background thread that touches
  world, entity or GL state will corrupt it.
- Anything slow must take a budget parameter and spread across frames.
- Tests construct `Game` directly and never start the loop, so they run
  headless — but they must not touch `renderer`/`ui`/`audio` methods that
  require a GL context.

---

## 6. Extension points

| To add… | Touch | Also update |
|---|---|---|
| a block | `BlockType` (append only) | `MaterialRegistry`, `ChunkMesher` if a new shape, drops/hardness on the enum |
| an item | `ItemType` (append only) + `ItemProps` | `IconAtlas`, a `Recipe` in `CraftingSystem` |
| a recipe | `CraftingSystem` | the `Station` it needs |
| a creature | `Creature.CreatureType` | `CreatureModels`, `BodySkeleton`, a `BodyFamily` and its `FragmentAnatomy` table (append only, pinned in `SerializedEnumOrderTest`), spawn rules in `EntityManager`, `CreatureAI` if behaviour differs (after `FirePanic`) |
| an NPC role | `NpcArchetype` | `SettledNpcAI` job schedule, `NpcModels` |
| anything a world generates | `WorldGenerator` (the wilderness), its owner in `world/urban` (the city) | the pins of `WorldGeneratorFingerprintTest`, the inputs of `SaveEpochGuardTest`, the save epoch once a release has shipped it ([DEVELOPING.md](DEVELOPING.md#what-a-world-generates)) |
| a biome | `Biome` | `WorldGenerator` selection, surface/subsurface blocks, spawn tables |
| a settlement type | `SettlementType` | `SettlementPlanner` placement, `SettlementBuilder` layout |
| an affliction | `Affliction` | `PlayerConstants` damage rate, `Player.tickAfflictions` with its `HarmSource`, `PlayerTreatmentSystem` cure |
| a way to hurt the player | `HarmSource`, the required argument for new damage | Creative's gates, `HarmSourceCallersTest` ([DEVELOPING.md](DEVELOPING.md#a-new-way-to-hurt-the-player)) |
| a playtest journal event | `PlaytestFormat`, `PlaytestJournal` | the report, and [PLAYTESTING.md](PLAYTESTING.md) if it holds something new ([DEVELOPING.md](DEVELOPING.md#a-playtest-journal-event)) |
| a weather state | `WeatherSystem.Weather` | `SkyRenderer`, `Environment`, `TemperatureSystem` |
| a world event | `EventType`, `EventConstants`, `EventSystem.DEFINITIONS` | JavaDoc rung table, modifier query, `EventRollLadderTest` |
| a simulation system | new class + cadence interface in `simulation/` | matching `Game` tick, `newWorld` reset, `SimulationSystemContractTest`, save/load if it holds state |
| a flame that sets bodies alight | an `exposeContacts` adapter in the system that owns the flame, called from `CombustionSystem.sampleFlames`; a `CombustionSource` kind if none fits | `FlameSourceIgnitionTest`, `CombustionAllocationTest`, the contract's §4.1 source table |

**Enum ordinals are part of the save format.** `SerializedEnumOrderTest` guards
this: append new constants at the end, never reorder or delete. Reordering
`ItemType` silently turns every saved iron pickaxe into something else.

### Where gameplay rules live now

`Game` is orchestration only — the loop, the app state machine, world setup,
input routing and tick wiring. It went from 4,381 lines to 1,462 in 0.4.0, and
to 886 in 0.5.0. Every gameplay rule that used to be interleaved with it lives
in a named collaborator:

| Class | Owns |
|---|---|
| `WorldBootstrap` | reset, reseed, construct, dry-land spawn, starter camp, and releasing a world for the title |
| `AutomatedRunDriver` | `VEYLON_*` sessions: the seed, mode and world selectors, the capture queue, and finding and calling the QA tools (`QaTools`) |
| `ReleaseSmoke` | the smoke script (`SmokeFlight` for its Creative flight), its render statistics, report and gate |
| `SettingsOverrides` | the `VEYLON_*` graphics overrides, applied before the window opens |
| `FrontendController` | title, graphics, audio, controls and autosave options (the playtest journal's switch is on that screen), NEW FRONTIER's seeds, the slot picker, two-frame loading, the way back to the title and its question |
| `SaveSession` | the save slots, the active slot F5 and F9 use, the play time a save records, `Autosave` and `PlaytestJournal` |
| `HotkeyRouter` | global keys: screens, debug toggles, quick save/load, hotbar |
| `PlayerEnvironmentSystem` | shelter, smoke, fumaroles, POI discovery, station scan, mesh eviction |
| `PlayerCombatSystem` | all damage the player deals, durability, kill reputation |
| `PlayerBlockActions` | hold-to-mine, break drops/spill/vandalism, placement |
| `WorldInteractions` | F and RMB routing, NPC talk/rescue, stations, beacon endgame |
| `PlayerConsumables` | eat, drink, treat wounds, equip gear |
| `PlayerLifeCycle` | death transition, the death card's view of a lethal blast's remains while they settle (0.9.1 B13) and respawn; Game keeps its existing command delegates |
| `CrateTransactionSystem` | simulation-timed searches, crate transfers and theft attribution |
| `InteractPromptBuilder` | the `[F] …` hint (pure read — cannot change what F does) |
| `AmbienceSystem` | ambient particles and the audio mix; `BodyFireEffects`, what burning bodies give off and their sound |
| `SleepSystem` | sleep eligibility, quality scoring, night effects |

The QA source set has its own owners, which players do not get:

| Class (`src/qa/java`) | Owns |
|---|---|
| `QaToolkit` | the `QaTools` provider: which scene, screen or route a session plays, and its steps in the frame |
| `QaHarness` | benchmark scenes and showcases, and the updates of every scene class |
| `FrontendCaptures` | the front-end screens `VEYLON_FRONTEND` pins |
| `FrontendRouteQa` | the native routes from the title |

`OrchestratorSizeTest` holds `Game` under 1,000 lines, plus a budget on each of
the next-largest classes, `QaHarness` and `FrontendRouteQa` included, and on
`AutomatedRunDriver` and `ReleaseSmoke`, so that no scene grows back into what ships.
`Game` drifts in one direction and for one reason: `Game`
is the only object that can reach everything, so a feature spanning two systems
is always easiest to write inline in a tick, and each one is individually small.
The fix when it fails is to extract, keeping the public command on `Game` as a
one-line delegate — not to raise the ceiling.

Tuning values live in `PlayerConstants` plus one constants class per
simulation system — `TimeConstants`, `TemperatureConstants`, `WaterConstants`,
`WeatherConstants`, `FireConstants`, `PlantConstants`, `EventConstants` — and
as named constants inside each collaborator above.

Two conventions worth knowing when you edit them:

- **Per-state values belong on the enum, not in a switch.**
  `WeatherSystem.Weather` carries its own intensity, light, grayness, fog
  distances and temperature offset. That replaced six parallel switches, and it
  means the compiler now rejects a new weather state that forgets a value.
- **Constant extraction must not regroup float arithmetic.** IEEE754
  multiplication is not associative, so hoisting a shared subexpression out of
  two probability thresholds can shift them by an ULP. `PlantSystem` carries a
  comment where this bit.

## Audio ownership and frame work (0.6.0)

`AudioManager` owns the device/context, 122 generated PCM buffers, 24 one-shot
sources, 16 ambience emitters and one music source. `ProceduralAudio`,
`AudioFilters`, `AmbienceBeds`, `MusicPhrases` and `PcmAudio` are pure DSP; the
runtime streams one generated array at a time into mono signed-16 OpenAL buffers
and retains no float catalog. No sample assets, decoder dependency or worker
thread is involved.

`VoicePool` owns bounded admission, priority/quietness/age ordering and pending
steal releases; `VariantBank` advances only at actual playback. `AmbientEvents`
schedules four independent details and irregular gusts. `ThunderScheduler` owns
at most 16 transient strikes. `MusicDirector` schedules a 12-second phrase with
120-180 seconds of silence afterward on one independent source. These share the
presentation-only AudioManager RNG, deliberately excluded from reseedSimulation.

`EfxProcessor` feature-detects ALC_EXT_EFX and owns one reverb effect/slot with six
smooth presets. `AcousticSources` owns at most 40 direct low-pass filters, shared
four-ray/256-probe frame accounting and air absorption. Dry devices skip all EFX
calls; absent audio devices skip all playback/scheduling/native calls. Scene
classification reads loaded state and never plans a settlement or generates a
chunk. Music threat queries examine at most 64 entries in each entity list.

The existing six ambience gain calculations remain in AmbienceSystem. They also
supply weather intensity, nearest fire position, shelter state, environment and
music mood. The medium tick derives targets; AudioManager.update handles live
bus gains, smoothing, timers, source filters and native error/timing diagnostics
on the frame thread. Game is 889 lines, below its 1,000-line gate.

Before a new world is constructed, resetWorld cancels thunder and pending steals,
stops active one-shots/music, clears the occlusion world reference and reverb tail,
and silences/resets ambience. Successful loads use that same newWorld path;
return-to-title and failed frontend loads reset too. The native audio smoke
explicitly queues distant thunder before load and asserts no event survived.
Headless policy tests cover queue/director/pool reset without requiring OpenAL.
Audio schedules and the first-night marker are transient, never save fields.

AudioSettings mirrors graphics properties in AppPaths. Title and pause share
AudioOptionsScreen; it edits the same mix live, persists on Apply, and restores
its snapshot on Back. Its input owns Escape/F5 and pause options stop simulation.

## Game modes and abilities (0.7.0)

Every world is `SURVIVAL` or `CREATIVE` (`entity/GameMode`, stable ids
`survival`/`creative`, `fromId` rejects anything else) and carries a permanent
`creativeMarked` flag that is set the first time a world becomes Creative and is
never cleared. `GameModeController` is the single owner: `reset(mode)` runs in
`WorldBootstrap` before the new `Player` exists, `applyToPlayer` runs immediately
after it is constructed, `switchTo` applies the player-visible side effects of a
deliberate switch, and `restore` applies loaded state with no log line, no
healing and no perception effect. `Game` holds one-line delegates only.

**Gameplay code reads abilities, never the mode.** `entity/PlayerAbilities`
derives `invulnerable`, `mayFly`, `instantBuild`, `unlimitedItems` and
`perceivableByAi` from the mode in exactly one place; `flying` is the only
non-derived value and is forced off whenever `mayFly` is false. A grep for
`GameMode.CREATIVE` outside the controller, the save codec, the QA entry points
and the screens should find nothing.

Where the gates live:

- **Damage and needs** sit in `Player`: `hurt` and `hurtPhysical` return before
  armour wear, feedback and the bleed roll; `addAffliction` is a no-op;
  `onLanded` drops queued fall damage; `tickNeeds` keeps its observation refresh
  (biome, `envTemp`, `exposedToSky`, flash and noise decay) and then holds needs
  at their maxima instead of draining. Values other systems accumulate —
  `smokeExposure`, `fallDist`, wetness — are neutralised every tick so leaving
  Creative cannot apply them all at once.
- **Perception** has exactly one predicate, `Player.isPerceivableByAi()`, used at
  every detection, targeting, hearing and scent site in `ai/`, `settlement/` and
  `combat/`, and as the gate on player-sourced `WorldNoise` events. Proximity
  simulation, friendly interaction and every non-perception consequence
  (reputation, ownership, theft, vandalism, bounty) are untouched.
- **Items** read `unlimitedItems()` at each use-up site — placement, bow shots,
  firearm reloads, thrown bombs, eating, drinking, treatment, every
  `consumeDurability` path and the carried-inventory pass of
  `ItemConditionSystem`. Transforming, trading and moving items keep Survival
  rules everywhere.
- **World controls** (`CreativeWorldControls`) gate three places and no more:
  `Game.advanceClock` (the frame's only clock step), `WeatherSystem.mediumTick`
  (no new transition target while locked) and `EntityManager.slowTick` (no
  natural spawning, after the despawn pass). `SleepSystem` refuses to sleep while
  the clock is frozen, because sleeping fast-forwards that clock.

Two versioned, length-prefixed sections of the extension envelope, dispatched
by `save/ExtensionSections`, hold the mode: `player.game-mode` (mode id, mark,
flying) and `world.creative-controls` (frozen, locked, spawning paused), written
in that order so a load restores the mode first. Each codec rejects an
unsupported version, a truncated payload and trailing bytes, so a corrupt
section fails the whole load and the verifier leaves the live world intact.
Every save holds both, and since 0.9.1 a save without either is refused.

Reset and restore contract: every control and every transient timer is released
in the `newWorld` path and asserted in
`GameLoopIntegrationTest.newWorldClearsSimulationQueuesAndPlayerActionState`.
`clear()` on the world controls also runs on every mode switch in both
directions, and a load applies control flags only into a Creative world, so a
flag can only be true while the world is Creative.

| State | Persisted | Where |
| --- | --- | --- |
| Game mode | yes | `player.game-mode` |
| Creative mark | yes | `player.game-mode` |
| Flying | yes, restored only in Creative | `player.game-mode` |
| Other abilities | no, derived from the mode | — |
| World controls | yes, restored only in Creative | `world.creative-controls` |
| Double-tap timer, break-repeat timer, catalog query/tab/scroll/focus, pending confirmation, chosen new-world mode | no | reset with the world or the screen |

`AppState` gains the worldless `TITLE_NEW_WORLD`; `UiMode` gains `GAME_MODE`,
`CREATIVE_CATALOG` and `WORLD_CONTROLS`. `GAME_MODE` and `WORLD_CONTROLS` pause
the simulation like the options screens and are in the `HotkeyRouter` early
return, so they own Escape, F5, F9, Q and every other key while open; the
catalog behaves like the inventory screen and owns its keys from the opening
frame. No thread, asset, dependency or outcome-affecting `Random` was added, and
the hot paths gained only boolean reads. Game is 959 lines, below its 1,000-line
gate.

## Physical precipitation (0.7.1)

`AmbienceSystem` owns a `RainField` that emits over a 22-block radius in loaded
columns, using its existing world-seeded cosmetic RNG. The heightmap is only a
sky-entry bound; shelter exposure still drives gameplay and audio, never the
rain field. Per-column ceiling rejection limits deep-cave work. Drops remain in
world space as the camera moves; precipitation beyond 32 blocks or 42 vertical
blocks is recycled, including after teleportation.

`ParticleSystem.update(dt, world)` integrates the existing structure-of-arrays
pool. Rain relaxes toward a size-dependent terminal speed and smooth wind.
`RainCollision` traverses each old-to-new position segment with voxel DDA and
returns the first solid or water contact and its face normal. Unloaded space,
invalid segments and starts inside geometry retire particles without an impact.
Water uses the rendered 0.88 height; non-solid decorations retain world solidity
semantics. Exact contact alone creates 2–4 density-scaled ballistic droplets,
which collide and expire without recursively splashing. No collision writes
world state. The no-world overload is for ordinary effects and retires rain.

Descending packed-array iteration processes every original particle once even
when removal swaps a tail and impacts append droplets. New droplets first move
on the next update. The unchanged 4,000-slot pool admits rain below 2,400 total
particles and splash below 2,800, preserving at least 1,200 slots for other
emitters. Collision reuses one result and a 32-entry direct-mapped column cache:
references expose edits immediately, and another World or a chunk that the city
unloads empties the cache. Missing columns are never cached.

`ParticleRenderer` packs 13 floats per instance: position3, size1, RGBA4,
sprite/stretch2, velocity3 (attribute 5 at byte 40, stride 52). The shader aligns
a trailing streak with world velocity transformed into view space, with a short
fallback for end-on/zero motion and a close-camera fade. Depth testing and the
alpha/additive passes remain unchanged. HUD precipitation is snow-only.

## Death ragdolls and blood (0.7.2)

A body that dies is no longer removed and replaced in the same tick. `EntityManager.fastTick`
fires every consequence of the death where it always did — reputation, loot,
mission failure, `counterattacks.onMemberDied`, resident bookkeeping, the log
lines — and then hands the body to `RagdollSystem` instead of building the
carcass. The carcass, or for a person the new `HumanCorpse`, is created where
the body actually comes to rest. Quest credit and trust therefore still land on
the tick of the kill; only the object left behind waits.

`Entity.dead` means both "health hit 0" and "remove me from the world", and
seven sites use the second meaning with health untouched: an expired trader, a
raider fading at the camp edge, four war-party stand-downs and routed survivors.
`EntityManager.reallyDied` gates on `health <= 0`, the discriminator `fastTick`
already used for its "has died" line, so none of those drop dead on the road.
Death by illness goes through health and is a real death.

`RagdollSystem` is position-based dynamics over an articulated joint tree, not a
rigid-body solver and not a physics library. A body is a rigid torso box with a
quaternion orientation plus one endpoint mass per joint named in `BodySkeleton`:
at most twelve, listed parent-first, each a hinge or a cone with its own limits.
Humans have ten, quadrupeds twelve and birds six. A step integrates every point
with the same numbers ordinary entities use — 26 m/s² in air, 7 in water, a
−2.2 m/s descent clamp, 0.5 horizontal water drag, 0.2-block axis sub-steps —
runs six parent-first projection passes over segment lengths, joint limits,
limb-versus-torso contact and sampled segment sweeps through loaded voxels, and
then reads velocity back out of the distance actually travelled, which is what
keeps the chain stable without a solver that can explode. The killing blow
supplies an angular kick, raised to a one-time minimum toppling speed so a body
killed standing still falls over. After that only contacts, applied at their
lever arms, and joint reactions turn the torso. There is no rest-pose spring and
no roll or pitch target: what a body hits decides how it lies.

This replaced the 0.7.2 solver in 0.7.4. That solver had at most six free bones,
three relaxation passes, a pull toward each bone's rest offset and a spring that
rolled a grounded body onto a preset side. The authoring contract and every
tuning value are in [joint authoring](engineering/RAGDOLL_JOINTS.md); the
measurements behind them are in the
[validation record](engineering/RAGDOLL_VALIDATION.md).

The solver step is fixed at 1/60 s and driven per frame from the `simulate`
gate beside `particles.update` and `projectiles.update`, not from the 20 Hz
bucket. Creatures are drawn without interpolation and a tumbling body turns far
faster than a walking one, so 20 Hz strobes; the fixed sub-step keeps behaviour
frame-rate independent and a stalled frame clamps to four steps rather than
replaying hundreds. The accumulator is a double with a small tolerance, so a
death at 30 fps and the same death at 144 fps run identical steps and come to
the same rest. Only a body whose torso is supported counts quiet steps, and any
endpoint moving more than 4 cm or the root turning more than 0.06 rad from the
sleep snapshot restarts the count. A body settles after twelve quiet steps with
squared point and angular speeds under `SETTLE_ENERGY` (0.25), after thirty
quiet steps of bounded contact jitter, or on the 6-second timeout. Requiring
torso support is what stops a body freezing while it still stands on its legs;
measuring every endpoint is what stops a resting torso freezing a limb that is
still swinging; the timeout is what guarantees one can never stay unsettled.
Live bodies are capped at twelve and the oldest settles immediately over the
cap.

`World.getBlock` answers `AIR` for an ungenerated column, so `RagdollCollision`
treats an absent column as solid and a body killed at the streaming frontier
settles on the spot instead of falling forever. It caches chunk references in
the same direct-mapped 32-entry table `RainCollision` uses, and for the same
reasons; absent columns are never cached. The per-frame solver allocates
nothing.

**No new `Random` was added and none will be.** Everything a body does follows
from the impulse that killed it; where the choice is genuinely free — which side
a body falls on when nothing pushed it — the sign comes from a hash of the death
position. All the feature's randomness is presentation-only and lives in the
already-seeded `ParticleSystem`.

Rendering reuses the existing `entityShader` block: `renderCorpses` and
`renderRagdolls` sit beside `renderCarcasses`, stamp the body's own `BodyPose`
into the species' shared cached `EntityModel` through `Animator.poseBody`, and
draw through the same `setEntityLight` / `entityVisible` / `drawModel` path. No
new shader, mesh or draw-call class, and no model is cloned per body. Each joint
is posed by three parent-relative angles that its part composes as Rz·Ry·Rx, so
an unmoved joint reads as zero and keeps the pose its builder gave it. Forearms,
shins, lower legs and tail tips are real child parts: `ModelPart.split` halves
an existing box and, while the child is straight, still draws the original single
cuboid. Living animation never bends those children, which is why living models
render pixel-identical to 0.7.3. The humanoid is a superset model whose
accessories `resetPose` makes visible again, so `Animator.applyAppearance` —
extracted from `poseNpc` and taking primitives rather than an `Npc` — runs for
every body, and a corpse keeps the look of the person who died without holding
the entity the world already removed.

Orientation lives on the draw transform rather than the model root, because
applied after the heading `rotateZ` is a roll about the body's own spine.
`Carcass` gained a `BodyPose`; the positional-hash yaw the renderer used to
invent is now a stored default assigned at construction, so a carcass that never
settled, such as one staged by QA, looks exactly as it always did while a settled
one is drawn in the pose it really came to rest in.

`ParticleSystem.bloodBurst` throws a radial spray biased along the killing blow
plus a little fast-fading mist — at most 22 droplets and 5 puffs, every count
through `scaled(...)` so `particleDensity = 0` emits nothing. A body drips one
droplet every 0.12 s while it is moving faster than 1.6 m/s, and settling adds a
blood `Track`. Blood stops at `BLOOD_LIMIT` (3,600), and the worst case twelve
bodies can emit fits inside the 1,200 slots weather already reserves.

| State | Persisted | Where |
| --- | --- | --- |
| Settled carcass pose (yaw/pitch/roll/lift/pivot + three angles per joint) | yes | `world.bodies`, positional, one per carcass |
| Human corpses (position, decay, appearance, pose) | yes | `world.bodies` |
| Bodies still falling | no — a save settles them first, so a save taken mid-fall comes back as a corpse rather than a lost body | — |
| Solver accumulator, settle timers, lifetime counters | no | reset with the world |

`world.bodies` is a stable-ID section of the extension envelope, entirely
numeric (the archetype travels as a bounds-checked ordinal). 0.7.4 moved it to
version 2, which writes three floats per joint. Every save holds it, in
version 2 only: since 0.9.1 a save without it, or with version 1, is refused.

A human corpse is deliberately not an `Npc` and never enters `entities.npcs`, so
it is not a perception or combat target, costs nothing against
`SettlementManager.MAX_ACTIVE_NPCS`, and cannot disturb `residentIndex`
bookkeeping. It rots on the slow tick beside carcasses and is despawned past the
same 170 m radius wildlife uses. Birds tumble and leave nothing, as they always
have.

## Lethal combat, body fragments and body fire (0.8.0, then every living body)

0.8.0 introduced hit zones, lethal blasts that tore people apart, and the molotov.
The all-living combat and fire work that followed (not yet in a release) blows
every living body apart — each species at its own joints, every kind of person
and a Survival player — and gives every living body a fire of its own, a panic
for people and animals, and flames that carry over to its remains. The
paragraphs below describe the code as it is now; the
[engineering record](engineering/ALL_LIVING_COMBAT_FIRE.md) summarises the work
and its validation, and the
[combat and fire contract](engineering/ALL_LIVING_COMBAT_FIRE_CONTRACT.md) holds
every rule and number.

The rules meet in `EntityManager.fastTick`, which still fires every consequence
of a death where it always did and then decides what the body becomes.

**One order in every frame.** A simulated frame (`Game.advanceWorld`) runs the
fast ticks first, each in this order: the player's needs; `CombustionSystem`
(every living body's swept box asks the flames in the world for contacts, the
strongest one is applied, water and rain are checked, the fire is lit, refreshed
or burns down, and damage goes through `Entity.hurt`); `EntityManager` (per body:
fire panic before any other decision, physics, then death routing — every
consequence of the death once, then one body: pieces if a lethal blast killed
it, else a ragdoll); settlements. Then at most one medium tick (block and liquid
fire spread, burn out, meet the rain and arm kegs; they no longer hurt anyone)
and one slow tick (rot, and departures through `EntityManager.depart`). Then the
frame's own systems: projectiles (a bottle breaking on a body lights it, a bomb
whose fuse ends explodes), ragdolls, pieces, remains' flames, keg fuses, noise
and the ambient emitters, which give off the bodies' sparks and smoke. The
player's death transition comes after the world step. So in any frame a burn
death is processed before a blast, a body the fire killed is never blown apart,
and drawing reads a finished step. A projectile's kill therefore waits for the
next fast tick, and two things can come first: a slow tick in a frame with no
fast tick, whose settlement deactivation would write the fallen resident back,
and a save. Both commit the death themselves, exactly as the fast tick would
(`EntityManager.commitDeath` when a settlement goes dormant, `flushPendingDeaths`
for every person and animal before a save; 0.9.1 B12 and B17), so a death is never
written back, saved alive at negative health or left without its bookkeeping.

**Where a shot lands decides what it costs.** A bullet or an arrow that enters
an `Npc` is judged by `HitZone`, the height above the feet at which the
projectile's segment crossed into the hit box — the slab intersection, not the
sub-step sample, because `step` samples every 0.45 blocks and a steep shot
through the top of a head would otherwise be judged by a point in the chest. A
sleeping NPC lies down, so every hit on one is a torso hit. `ProjectileLethality`
holds the whole table: head kills outright, a torso hit adds three wound units
for a bullet and two for an arrow, six kills, and a non-lethal torso hit costs
at least half the victim's maximum health for a bullet and a third for an arrow.
Wounds count once per trigger pull — every pellet of one blunderbuss shot
carries the same `shotId` — and everything goes through `Entity.hurt`, so
attribution, reputation and the death pipeline see an ordinary hit. The switch
over `ProjectileSystem.Kind` has no default: a new projectile kind does not
compile until it is given a row or listed among the kinds that deal no impact
damage. The player and creatures keep the plain damage model.

**A lethal blast kills and dismembers.** `ExplosionSystem.explode` takes a
`lethalToLiving` flag; a scrap bomb and every powder keg, including one set off
by a blast that is not itself lethal, pass it. Every living body — NPC,
creature, and the player unless invulnerable (Creative), which is checked first —
whose body centre is within `power × LETHAL_RADIUS_FACTOR` (1.5, so 3.9 blocks
for a scrap bomb and 5.7 for a keg) dies through the ordinary damage path
(`Entity.killBy`) whatever its health and whatever stands between, and carries a
transient record of the blast that killed it (`Entity.recordBlastDeath`, first
fatal blast only). Everyone further out takes the existing falloff damage. A
fire bomb is not a bomb for this rule.

**`BodyFragmentSystem` is the ragdoll solver's rigid-body twin.** A body with a
blast record is split at its joints into its family's `FragmentAnatomy` pieces —
ten for a person, seven to twelve for an animal — instead of being handed to
`RagdollSystem`: NPCs and creatures in `EntityManager`'s death routing, the
player at `Game`'s death transition. An animal that leaves a carcass gets
exactly one, at once, tied to its torso piece; that torso outlasts the settled
cap and the despawn radius while the carcass does. Each piece
starts where the living model drew it, leaves with an impulse inversely
proportional to its mass (never less than `MIN_LAUNCH_MASS`), and then falls with the same numbers a ragdoll uses,
stepped from the same per-frame `simulate` gate at the same fixed 1/60 s. It
sweeps the world-axis box of its *turned* collision box, so a limb that lands
lying down rests on its lowest corner, and a grounded piece feels gravity's
torque about that corner. A box balances on an end face as well as on a side, so a
long piece (its longest half extent at least 1.5 times its others) standing within
about 37° of upright is also tipped over its end's edge, toward where it leans, for at
most two seconds (`BodyFragmentSystem.endTopple`, 0.9.1 B07): a leg that lands on its
end lies down, and one wedged upright against a wall stays. No generator was added: what the blast does not decide
comes from a hash of the piece's position, the way `RagdollSystem.positionBias`
picks a side. At most 120 pieces fly and 600 lie about; over either cap the
oldest gives way. Pieces rot on the corpse clock beside carcasses and corpses in
`EntityManager.tickWorldDetritus`, and the step allocates nothing. Each piece is
drawn from its own body's shared model — the humanoid for a person or the
player's remains (a plain, campless look), the species' model for an animal —
posed as the body died and cut down to its own parts by `Animator.poseFragment`,
with its wounds on the faces of its collision box (`FragmentModels`). An animal's
harvest record is never drawn as a whole carcass; its torso piece is the body.

**A fire bomb is a molotov.** It shatters on the first block or body it touches,
its fuse only a fallback for one that never lands, and makes no blast, no blast
damage and no broken blocks. `LiquidFireSystem` runs the pool it spills on the
medium tick beside `FireSystem`: a priority flood from the cell the bottle broke
over, biased along the throw, that only ever runs sideways and down, never into
a solid or water cell, at most 22 cells per bottle and 160 in the world. Each
patch lights the fuse of a neighbouring keg and rolls to set the flammable blocks
it touches alight **through `FireSystem.ignite`** — which is what keeps one
ceiling over both kinds of flame: block fires from bottles, blasts, lightning and
spread all compete for the same `FireSystem.MAX_ACTIVE_FIRES` (220), while the
pools have their own cap. A block fire a bottle lights remembers the bottle and
passes it on as it spreads, so it burns bodies for the thrower. A bottle that
breaks on a body sets that body alight before it spills, so a bird hit in the air
burns though the liquid finds no ground.

**A burning block shows its fire on the faces open to the air.** Every block that
burns is opaque, so nothing drawn inside it shows (0.9.1 B09). `BlockFireFaces`
names a burning block's open faces, the four sides and the top whose neighbour is
not opaque (never the bottom: fire climbs). On the ambience cadence each block in
range gives off a flame and, half the time, an ember from an open face picked at
random, scattered along the face and just outside it, and smoke off its top when
the top is open, else off an open side; a block with no open face gives off nothing,
and the pass stops at the particle splash ceiling. The renderer lays a thin glowing
sheet on each open face turned to the camera, at most three a block within the fog
and the view, climbing from a side's foot or spread over the top, in the burning
liquid's colours and pulsing on the particle clock, each block in its own phase.

**Rain is one predicate.** `FireSystem.isRainedOn` — precipitation falling and
sky light above `RAIN_EXPOSURE_SKYLIGHT` in the cell above — decides for burning
blocks, campfires and pools alike, and for drying racks and rain collectors, which
kept their own copy of it until 0.9.1 (B10). An exposed burning block holds still and goes
out after two seconds without being consumed; an exposed pool goes out after
one. Shelter needs headroom: the sky light is sampled one cell up, and the top
of a column is always fully lit, so a roof resting directly on a block does not
shelter it. A patch under cover burns on, but does not light a block the rain is
falling on, which the rain would only put out again. A pool or a burning block
the rain is reaching, or that is still wet from it, sets no body alight; a
campfire has no weather rule beyond faster fuel drain, so it does, and the rain on
the body's head then puts it out.

**A living body burns on its own clock.** Every `Entity` carries one
`BodyCombustion`, read-only outside the `entity` package; `CombustionSystem`
(`Game.combustion`) is its only writer and runs on the fast tick between the
player's needs and entity AI, so AI reads this tick's fire and a body the fire
kills is routed whole in the same tick (a dead creature no longer gets an AI step,
as a dead NPC never did). Each tick first sweeps every living body's box from
where it was sampled last to where it is now (`BodySweep`) and asks the flames
standing in the world whether they touch it — patches of burning liquid
(`LiquidFireSystem.exposeContacts`), burning blocks, fueled campfires and placed
torches (`FireSystem.exposeContacts`) — so a body crossing a small flame between
two samples still touches it; a fire bomb breaking on a body calls `ignite`.
These are the only ways a flame hurts a body: the block and liquid fires' medium
ticks no longer damage anyone. Each body keeps only the strongest contact of a
tick, so flames never stack, and one fire with one afterburn timer that later
contacts refresh up to a cap. When the player's flame lights or takes over a
person's fire, that is one attack per bottle, never per patch or tick. Damage
goes through `Entity.hurt` with the fire owner's credit, at a contact rate while
a flame touches the body and a lower afterburn rate as the fire fades; a burn
death falls whole. Water over most of the body
puts it out, water to the hips only shortens it, and rain puts it out when it
reaches the head — `FireSystem.isPrecipitationReaching` asked of the head's cell,
the same predicate `isRainedOn` asks of the cell above a block, so any roof over
the head shelters. The Survival player's medical burn injury is separate: it
comes once per fire, after a second alight, and neither hurts nor heals while
the flames burn. A Creative player never catches. People and animals keep out of
torch and campfire cells as they keep out of walls (`Entity.keepsOutOfFlames`,
applied in `VoxelPhysics`, steered round by `Steering.moveToward`, routed round by
`Pathfinder`), and walk out of one they find themselves in, so residents living
beside their fires do not set themselves alight; the player walks where they
choose, and cannot place a torch or campfire into a body that can burn. The
rules, numbers and API are in
[the combat and fire contract](engineering/ALL_LIVING_COMBAT_FIRE_CONTRACT.md) §10.1 and §4.1.

**Burning people and animals panic; the player never does.** `ai/FirePanic` is
the first decision of `NpcAI.update` — before a conversation holds a person
still and before every family's own brain, `SettledNpcAI` included (which
repeats the call for direct callers) — and of `CreatureAI.update`, before any
species' choice. While a body is alight, and for a second and a half after, it
drops what it was doing: no attack, shot, reload, trade, work, meal or sleep. It
runs toward goals a few blocks off, redrawn every 0.6–1.2 s from its own seeded
stream (`EntityManager.nextPanicFloat`): away from where the flame touched it,
turned by a seeded angle, each checked along a straight line with the
pathfinder's footing rules. It turns at a bounded rate, moves with the shared
`Steering`, stops short of a drop deeper than three blocks or the edge of the
loaded world, replans when blocked (never more than four goals a second), and a
bird flies its escape, climbing. Walls, cage bars and fires stop it as they stop
anyone. An open NPC screen closes when its speaker catches, and nobody offers to
talk while panicking. When the recovery ends, the body's plans are forgotten and
its ordinary AI decides afresh from the world as it is. Panic reads neither the
player nor the camera, so it cannot find a Creative player; the player's own fire
is damage and presentation only, and their controls are untouched. The intent
(`Npc.panic`, `Creature.panic`) is transient. Details in the contract §12.1.

**A fire goes on on the body a death leaves, and nowhere else.** A dead body's fire
is never ticked, it never panics, and the first lethal cause decides the death: the
fire's fast tick runs before the frame's projectiles and fuses, and a body already
dead neither takes a blast record nor gives its kill back to its fire's owner. At the
death transition — `RagdollSystem.spawn` for a body that falls whole,
`BodyFragmentSystem`'s launch for one blown apart, the player's remains included —
`BurnResidueSystem.capture` (`Game.burnResidues`) copies the body's scorch and, if it
was alight, the strength it burned with and its afterburn left into a `BurnResidue`
that refers to nothing. The ragdoll hands that same object to the corpse or carcass
it settles into; every piece of a body blown apart shares it, each by its mass
(`BodyFragment.burnShare`). Its flames die down within four seconds, sooner in water
or open rain, and smoke for three; at most 32 do at once, and whatever carries one
leaving the world lets it go. It is presentation only: nothing samples it as a flame.
A body that leaves the world without dying — a settlement going dormant, a party going
abstract or retired, a captive rescued, a routed fighter, a despawned animal — goes
through `EntityManager.depart` (`removeNpc`, `removeNpcs`, the entity tick's
administrative `dead` path): its fire and panic are forgotten, no AI keeps it as a
target, a conversation with it closes, and it leaves no body or residue; a dormant
resident keeps the health it left with. The player cannot fall asleep while alight,
and a fire wakes a sleeper. Details in the contract §14.2.

**How a burning body looks and sounds.** Presentation reads the fire and never
writes it. `gfx/BodyFireLook` turns a living body's `BodyCombustion` (including
presentation-only fields the fire keeps for it: how long ago and how its last fire
went out, how strongly it burned then, a flicker number per fire, and where the
flame touched it relative to its feet) or a `BurnResidue` into one look — flames,
how much of the body they cover, the swell and climb of catching, smoke, steam,
embers, scorch, glow and light — so every presentation tells the same story.
`gfx/model/BodyPosing` is the only way a body is posed for drawing (living,
falling, dead, a piece), and `gfx/model/FlameAnchors` finds bounded points on that
family's real boxes, spread by area, and resolves them through the same part
transforms the renderer draws with. Each frame `Renderer` draws the living first,
then the remains; for each burning one it sets the char, ember glow and firelight
uniforms of `entity.frag` and adds flame tongues on the alight anchors to
`gfx/BodyFlames` (≤ 1,024 a frame, shared evenly over the burning bodies in range,
a piece by its share of its body), which `ParticleRenderer` draws in one extra
premultiplied pass after the ordinary particles. On the ambience cadence
`BodyFireEffects` (inside `AmbienceSystem`, so it only runs in simulated frames)
gives off licks of flame, embers, smoke and steam from the same alight anchors with
the body's velocity, carried off by the wind (`ParticleSystem`'s per-particle air
response), and plays the nearest four burning bodies' crackle, catch and douse
sounds through `AudioManager`. The player's own fire is drawn at the edges of the
view by `post_final.frag` (`Environment.vigBurn`) and round the grip of a held
item, never inside the camera. Nothing here reads a simulation random stream,
allocates per frame, or changes a burn; flames flicker by the particle clock, which
stands still while the game is paused. The living are posed on the same clock, by the
renderer, by these effects and for the pose a body is blown apart in, so nothing that
lives breathes or sways while the game is paused (0.9.1 B08). Details, budgets and QA in
the contract §16.1.

| State | Persisted | Where |
| --- | --- | --- |
| Settled pieces of every body (family, piece, position, orientation, decay, appearance, the pose it died in) | yes | `world.remains`, one record per piece, oldest first; one pose per body |
| An animal's harvest record tied to its torso, and the arrows lodged in it | yes | the carcass, with its arrows, in the core body; the tie in `world.remains` |
| The arrows lodged in a whole carcass | yes | the carcass in the core body (0.9.1 B05; before it they were lost on every save) |
| Pieces still in flight | no — a save settles them first, so they come to rest rather than being lost | — |
| Pools of burning liquid, burning blocks | no — a save taken mid-burn loads with the fires out | — |
| A fire bomb still in the air | yes, with the other explosives; it shatters where it lands | active explosives |
| Torso wounds, the last shot id, the blast record, a living body's fire and panic | no — they live on the entity and die with it | — |
| The flames and scorch remains died with (`BurnResidue`) | no — a save leaves them burning; a load builds remains without them | — |

`world.remains` (0.8.1) is the stable-ID section of the extension envelope that
holds every settled piece. Until 0.9.1 the people's pieces were also written to
`world.fragments` version 1, which 0.8.0 read; 0.9.1 stopped writing it, and a
save that still holds it is refused like any section this build does not know.
Records are entirely numeric: a piece is its body family's ordinal plus its id
in that family's list, both append only (`SerializedEnumOrderTest` pins them),
and a person's id is its `BodyFragment.Piece` ordinal. A piece the reader would
refuse is left out on write, so one bad piece of debris can never cost the save;
a malformed section fails the whole load, and so does one that names a body
family, a piece or a joint table this build does not have. The exact layout and
policy are in the `RemainsSection` class comment and in
[the combat and fire contract](engineering/ALL_LIVING_COMBAT_FIRE_CONTRACT.md) §14.1.

Drawing reuses what the bodies already use. A piece is the shared humanoid model
with everything outside its own part subtree hidden, drawn from that part
because a hidden part draws nothing below it, plus one dark cut face per severed
end. `ModelPart.split` draws a straight limb as its original single box, so
hiding a forearm would still have drawn the whole arm; `forceSplitDraw`, cleared
by `resetPose`, makes a part draw only its own half. A pool is a thin emissive
sheet per cell with its own shimmer phase, and its flames, embers, smoke and
steam come from the existing particle emitters, under the same splash ceiling
rain uses, so a pool can never crowd out blood or blast debris.
