# Changelog

All notable user-facing changes to VEYLON: Deep Frontier are recorded here.

## [Unreleased]

## [0.9.2] - 2026-12-24

### Added

- A playtest journal for players who want to help balance the game, off until you switch
  it on. The AUTOSAVE options, on the title and in the pause menu, have a new row,
  Playtest journal. While it is on, the game writes a plain-text line for each search,
  sleep, death, refuge, mission and relay step, for what hurt you, and for your food and
  water every morning, to `playtest/journal.txt` beside the saves. The files hold no name
  and no path, take 3 MB at most, and stay on your computer: the game sends nothing.
- [A guide for playtesters](docs/PLAYTESTING.md): how to switch the journal on, where the
  file is, what to send, and the questions the next balance changes depend on. The Windows
  download contains it, in its `docs` folder.

### Changed

- Saves written by 0.9.1 and earlier do not open in this version, since it retires the
  world generators that no new world used: see Compatibility below. Start a new world to
  play it.
- The abandoned city and the wilderness are the only two worlds the game can make or
  open. The same seed still makes the same city and the same wilderness as in 0.9.1.
- Travel through the city no longer hitches. The game plans the streets, the buildings
  and the people in them ahead of you, a little in each frame, where it used to plan
  whole neighbourhoods in the frame in which you came near them.
- Saving takes the same short time however much of the city you have explored, so an
  autosave there is no longer a stall you notice. LOAD FRONTIER and F9 open an explored
  city several times faster than before.
- The game no longer contains the developers' test scenes, tours and front-end routes,
  so the download is a little smaller. A packaged game that is started with
  `VEYLON_SCENE`, `VEYLON_FRONTEND` or `VEYLON_QA_SET_OPTIONS` set ignores them and
  prints one line that says so. The smoke test, `VEYLON_SMOKE`, is still in every build.

### Fixed

- Dying in a city whose ground floor is built over all around your refuge no longer
  leaves you dead with the death card coming back every three seconds. You wake above
  the blocks, and the log says so.
- The question on the way back to the title names all the play that returning without
  saving would lose. After an autosave that failed it counted from the failed attempt
  and so named less.
- The camp in the wilderness no longer takes its next meal, tends its fire or goes on
  building by the timers of the world you played before it in the same session.

### Compatibility

- Saves are format 4 with save epoch 2. Saves written by 0.9.1 (epoch 1) and by earlier
  releases (formats 2 and 3) do not open in 0.9.2: they are refused before anything is
  loaded, with the reason on the slot picker and from F9, and the file is left exactly
  as it is. Start a new world to play this release, from the same seed if you like.
- 0.9.1 refuses a 0.9.2 save as one of a newer version before it touches its live world,
  and leaves the file as it is.
- Epoch 2 is recorded as released. A later release that changes anything a save holds
  raises the epoch and then refuses 0.9.2 saves the same way.

## [0.9.1] - 2026-11-27

### Added

- Three save slots, each with two rotating backups. LOAD FRONTIER lists the slots
  with what each holds (the world and mode, the day and time, the time played,
  where you stood, when it was saved and by which version) or that it is empty,
  from another version or damaged, without loading anything. NEW FRONTIER asks
  which slot the new world goes into and saves it there at once; a slot that
  holds a save asks before it is replaced. F5 saves into the world's own slot and
  F9 loads it, and the pause menu names it.
- A damaged slot offers its newest good backup. Restoring it keeps the damaged
  save beside it in the saves folder instead of deleting it. Deleting a slot asks
  first.
- Every save carries a checksum, so damage anywhere in the file is caught: the
  slot picker shows the slot as damaged, and such a save never replaces the
  world you are in.
- Autosave, on by default: the world is saved into its own slot after you wake
  from sleep, after you claim a refuge at a bed and every 10 minutes of play.
  It waits for a safe moment, never saving while you are hurt, hunted, falling,
  burning, asleep or in a menu, and saves as soon as that moment comes. The HUD
  shows SAVING... just before it and the log says when it is done or failed;
  the save it replaces is kept as the newest backup, as with F5.
- AUTOSAVE on the title and `A` in the pause menu turn autosave off or set it to
  every 5, 10, 15 or 30 minutes; the choice is kept for the next launch.
- NEW FRONTIER shows the seed the new world will be built from, a new one each
  time. `E` types your own, a number or any words (the same words always make the
  same world), and `R` rolls another.
- `R` in the pause menu returns to the title. It says how much play the slot's
  save is behind and asks first: `Enter` saves into the world's slot and returns,
  `N` returns without saving and leaves the slot as it was, `Esc` stays. `Q` still
  quits the game.
- CONTROLS on the title and `C` in the pause menu set the mouse sensitivity, from
  10% to 300% of the turn of earlier releases, and invert the mouse's Y axis; the
  choice is kept for the next launch.

### Changed

- Saves carry a save epoch, and a build opens only the saves of its own. Saves
  written by 0.9.0 and earlier releases no longer open: they are refused before
  anything is loaded, the world you are in stays as it was, and the file is left
  exactly as it is. Start a new world to play this version.
- When a save cannot be opened, the slot picker and F9 say why: written by an
  older or a newer version of VEYLON, not a VEYLON save, damaged or unreadable,
  instead of "No compatible save was found."
- A failed save keeps the slot's save and both its backups as they were.
- The single save file of 0.9.0 and earlier, `saves/veylon.sav`, is no longer
  read. The slot picker mentions it, and it is never changed or deleted.
- The pause menu names the world you are in and its seed, for the wilderness as
  well as the city, and its keys take three lines: playing on and the mode, the
  settings, then saving and leaving. `C` there opens the controls rather than the
  crafting screen.

### Removed

- Loading saves of 0.1.0 to 0.9.0, with the v2 migration and every reader for
  earlier save layouts.
- NEW FRONTIER's notice that the new world would replace your save; the slot
  picker asks instead.

### Fixed

- A city's pause menu no longer calls the game a development build.
- Leaving a world for the title lets all of it go: fires, burning pools, shots in
  flight, body pieces, the log and a blast's camera shake no longer linger on the
  title, and the shake no longer carries into the next world.
- A captive in a fort's cage stands on the cage floor instead of hanging with its
  head in the roof bars, so it turns to you and, if it burns, struggles about; a
  leader is set down on the keep's floor instead of dropping onto it.
- An archer's quiver and slung bow, a powderman's slung gun, a held bow's tips and a
  held bomb's fuse are drawn at their angle again instead of hanging straight.
- A whole carcass keeps the arrows lodged in it through a save and load; skinning it
  gives them back.
- The name of the block you aim at no longer shows through the death card, the
  city's answer or the pause menu.
- Leg pieces of a body blown apart no longer come to rest standing on their ends.
- Nothing alive breathes or sways while the game is paused.
- A burning log, plank or leaf block shows its fire: glowing flames climb its faces
  open to the air, and its flames, embers and smoke rise from them instead of
  starting inside the block.
- Drying racks and rain collectors judge whether the rain reaches them exactly as
  fires do.
- A person killed by an arrow or a shot just as you leave their settlement behind is
  counted as killed, with everything that follows a death, instead of vanishing
  unremarked.
- A save made just after a killing shot no longer brings the person or animal back
  standing with no health: they stay dead, with their body or carcass.
- The death card after a blast that blew you apart looks at your remains from a
  little behind and above, instead of from inside them, and they fall to the ground
  while it shows.
- Health on the death card reads 0 after a hit far beyond what you had, instead of
  a negative number.
- The day is warmest in the afternoon and coldest in the night before dawn, in the
  city and the wilderness alike; until now it was the other way round, with 14:00 the
  coldest hour. The industrial yards are hot enough by day to make you thirsty, as
  their arrival line warns, and nights are colder everywhere, so a roof and a fire
  count for more after dark.

### Compatibility

- Saves are format 4 with save epoch 1. Saves written by 0.9.0 and earlier releases
  (formats 2 and 3) do not open in 0.9.1: they are refused before anything is loaded,
  with the reason on the slot picker and from F9, and the file is left exactly as it
  is. 0.9.0's `saves/veylon.sav` is never read, imported, changed or deleted. Start a
  new world to play this release.
- 0.9.0 and earlier releases refuse a 0.9.1 save as a format they do not read, before
  touching their live world, and leave the file as it is.
- Epoch 1 is recorded as released. A later release that changes anything a save holds
  raises the epoch and then refuses 0.9.1 saves the same way.

## [0.9.0] - 2026-11-06

### Added

- The abandoned city is the new world: a connected metropolis streamed region by
  region, with six districts (Reclaimed Residential, Commercial Downtown, Industrial
  Yards, Flooded Quarter, Civic Precinct and the Quarantine Zone) that differ in
  architecture, supplies, hazards, creatures and climate. Progress never needs a tree
  felled or ore mined.
- Every generated building can be entered: walk-up apartments, corner shops, grocers,
  clinics, schools, offices, security posts and warehouses, with furnished rooms,
  stairs, basements, service passages, transit stations under the avenues, fire
  escapes and rooftop routes. Doors open, lock, bar and break; windows shatter.
- Searching: cupboards, fridges, wardrobes, lockers and shelves hold what fits the
  room and the district. A search takes time and makes noise, and what is taken
  never returns. Survivors' stores are theirs, and taking from them is theft.
- Threats: the Veilbound, colonists changed by an alien membrane, who hunt by sound
  and sight; the Veilmaw, which grows out of the quarantine and telegraphs its
  strike; and the Breacher, which hammers through barricades. Skitterwings,
  Murkhares and Glowdeer live in parks, courtyards, canals and on roofs.
- People: small survivor camps that talk, trade and give work; civilians hidden
  behind loose panels in sealed cellars, heard before they are found; guarded
  strongholds with gates, rules and responses to theft; and a raider yard.
- A home: a starter refuge with a bed and a workbench, up to three claimed flats,
  plank and sheet-metal barricades and door braces, furniture and burnt-out cars
  taken apart for salvage, taps holding the last water in their pipes, and
  generators, work lamps and water purifiers built from salvage and fed from intact
  fuel tanks.
- A long goal: survivors' missions and the old radio relay, rumoured, repaired from
  three parts found across the districts and its codes earned or scanned for, then a
  broadcast from your own radio. The city answers, and survival goes on.
- A city map and journal (`M`) of the streets walked, the buildings entered, home,
  the sites found and the objectives, with a sketch of the storey underfoot; the HUD
  names the district, building and floor, and interaction prompts say what a search
  or a lock costs.
- The city's look and sound: walls that stop light, dry interiors, district
  dressing, door marks, toxic fog drawn where it harms, indoor and underground
  acoustics, and a district soundscape with the threats' tells.
- Long journeys stay bounded: a city drops its farthest chunks and regenerates them
  block for block, and each chunk is meshed once from a finished neighbourhood.

### Changed

- NEW FRONTIER chooses the world as well as the mode. It opens on the city; `W`
  switches to the wilderness of earlier releases, labelled as the legacy world. Saves
  reopen the world they were made in, and the replace-save notice names a new city.
- A city's death card says the survivor wakes at their refuge with what they carried.
- The release smoke (`VEYLON_SMOKE`) runs in the city; `VEYLON_GENERATOR=wilderness`
  runs it in the wilderness with its fortress approach.

### Compatibility

- Saves remain binary v3. This release opens every save from 0.2.0 to 0.8.1 in its
  own world; wilderness saves keep their terrain, settlements and rules, and saving
  them again adds only optional sections, so 0.8.1 still opens them.
- A city save names its generator and adds versioned `urban.*` sections. Releases up
  to 0.8.1 refuse it as an unsupported world generator before touching their live
  world. A damaged city section fails the whole load and keeps the last good save.
- The day's temperature curve is inverted in every world (14:00 is the coldest hour);
  it is unchanged so existing worlds keep their outcomes.

## [0.8.1] - 2026-09-28

### Changed

- A scrap bomb's or a powder keg's lethal radius now kills every living body
  inside it, not only people: every animal, including a bird in flight, and a
  Survival player. Each comes apart at its own joints — a person into ten
  pieces, a deer into eleven, a wolf, thornhorn or gloomstalker into twelve, a
  hare or a bird into seven — and an animal's meat, hide and lodged arrows stay
  with its torso, harvested once when it comes to rest. A Creative player is
  untouched, as before.
- Burning liquid, burning blocks, fueled campfires, placed torches and a fire
  bomb breaking on a body set it alight. The fire stays on the body after it
  leaves the flames, hurts it until it burns out, and goes out in deep water or
  open rain; a roof keeps it burning. Overlapping flames burn like one. The
  player catches too (not in Creative) and gets a burn injury after a second
  alight, which waits until the flames are out before it hurts.
- Burning people and animals drop whatever they were doing — fighting,
  working, trading, sleeping, talking — and run in erratic bursts away from
  the flames, birds by flying, then settle and decide afresh. The player keeps
  every control.
- A body that dies alight keeps burning briefly and then smokes on the corpse,
  carcass or pieces it leaves. Burning bodies char, give off licks of flame,
  embers and smoke, steam when they are put out and crackle; a burning player
  sees flames at the edges of the view and around the item in hand.
- People and animals no longer walk into torches and campfires.

### Added

- Capture scenes: `dismember_species`, `dismember_species_wall` and
  `dismember_species_close`, and `body_fire_row`, `body_fire_row_night`,
  `body_fire_close`, `body_fire_out`, `body_fire_blast`, `body_fire_panic`,
  `body_fire_bird`, `body_fire_rain`, `body_fire_ragdoll` and
  `body_fire_player`.
- The F3 overlay and the smoke report show burning and panicking bodies,
  ragdolls, pieces in flight and at rest, and remains still burning.
- An engineering record, a contract and a validation of the work in
  `docs/engineering/ALL_LIVING_COMBAT_FIRE.md`.

### Compatibility

- Saves gain an optional `world.remains` section for every body's pieces; the
  0.8.0 `world.fragments` section is still written unchanged, so 0.8.0 still
  opens these saves (without the animals' pieces). Fires on bodies and panic
  are not saved.

## [0.8.0] - 2026-09-20

### Changed

- Where you hit a person decides the fight. A bullet or an arrow in the head
  kills outright, and a chest takes two bullets or three arrows whoever they
  are and however much health they have; an arrow wound counts for less than a
  bullet's, wounds from both add up, and a limb still costs only the weapon's
  own damage. Every pellet of one blunderbuss shot counts as a single chest
  wound. Shots NPCs fire at each other follow the same rules; the player and
  animals are unchanged.
- Anyone caught inside a scrap bomb's or a powder keg's lethal radius — 3.9 and
  5.7 blocks — dies outright whatever their health and whatever cover they are
  behind, and is torn into ten pieces that fly, bounce off walls, come to rest
  where the terrain puts them and rot away like corpses. Further out, blasts
  deal the damage they always did. Deaths by any other cause still leave a whole
  body.
- Fire bombs are molotovs. One breaks on the first thing it hits instead of
  waiting on a fuse, makes no explosion at all, and spills a pool of burning
  liquid that runs downhill and around obstacles, burns whoever stands in it,
  sets light to grass, trees and buildings it touches and lights the fuse of a
  powder keg beside it.
- Rain, storm and snow put out any fire open to the sky within a couple of
  seconds and leave its block unburnt — a log stays a log — while fires under a
  roof or a tree's crown burn on. Fire spreads better than it did: it picks fuel
  rather than any neighbouring cell and climbs, so it now carries reliably up a
  bare trunk into a canopy or along a wooden wall. A lightning fire in a storm
  flares and goes out.

### Added

- Capture scenes for the new work: `dismember_showcase`, `dismember_wall` and
  `dismember_bomb` (a real scrap bomb thrown into a group), and
  `molotov_ground`, `molotov_tree` and `molotov_rain`.
- Cross-feature, bounds and allocation tests covering the three rules together,
  including a worst case of twelve people blown apart, seven burning pools and a
  full block-fire cap stepped side by side.
- An engineering record of the rules, the constants behind them, the test
  inventory and the deliberate limits, in
  `docs/engineering/COMBAT_LETHALITY_AND_MOLOTOV.md`.

### Compatibility

- The save format stays binary v3. Settled body pieces are written to a new
  optional `world.fragments` section rather than a new version of an existing
  one, so **older builds still open the save**: they skip the section they do
  not know and the pieces are simply absent. Pools of burning liquid and burning
  blocks are not saved, as burning blocks never were; a fire bomb still in the
  air is saved with the other explosives and breaks where it lands.

## [0.7.4] - 2026-09-18

### Changed

- Death ragdolls have articulated elbows, knees, head joints and linked tails;
  bird wings now flop. Joint limits replace the pose-restoring spring, while
  limb and torso contacts determine how a body lands and drapes over steps.
- Settled bodies retain their full joint pose through saves. Older body poses
  still load, and living silhouettes and animations retain their original shape.

### Added

- Close human, ledge and living-animation ragdoll QA scenes, joint-limit and
  collision regression tests, and a full-population ragdoll tick benchmark.

### Compatibility

- The save format stays binary v3. Joint poses move to version 2 of the optional
  `world.bodies` section; version 1 still loads, so every existing save keeps working.
- 0.7.2 and 0.7.3 cannot open a save written by 0.7.4: they reject the newer body
  section and report "No compatible save was found." The save file is not modified,
  and 0.7.4 still opens it.

## [0.7.3] - 2026-09-18

### Changed

- The gameplay HUD uses larger, framed survival vitals with procedural icons,
  numeric values and explicit low/critical warnings. Nutrition, temperatures,
  wetness, fatigue, shelter and load are grouped, with larger affliction chips.
- All nine hotbar slots are larger, with clearer selection, stack counts,
  condition and freshness indicators, and held-item text.
- Weapon status, reload and bow-draw progress share a readable panel above the
  hotbar. Interaction prompts use keycaps; target and mining feedback have
  clearer backgrounds while retaining the crosshair's aim geometry.
- Context and mission cards organize time, weather, biome, camp, quests and
  navigation. Long text truncates safely; recent events stay above the status
  module without overlapping it.
- Creative has a matching status panel for flight, environment and shelter,
  without survival or medical pressure. Other screens and default UI scale are
  unchanged.

### Added

- Deterministic HUD showcase scenes for daylight, fog and night, plus headless
  layout, text-fitting and weapon-label regression tests.

## [0.7.2] - 2026-09-18

### Added

- Animals and people you kill now fall. A dying body is simulated as a jointed
  ragdoll that carries the force of the blow that killed it, tumbles, catches on
  ledges, slides down slopes, sinks in water and comes to rest where the terrain
  puts it — and only then becomes the carcass or body you walk up to.
- Human bodies stay in the world. Someone you kill leaves a corpse lying where
  they fell instead of vanishing mid-stride. Corpses cannot be harvested, are not
  seen or fought by anyone, and rot away over time like carcasses.
- A burst of blood at the moment of death, thrown upward and along the direction
  of the killing blow, with drips that follow the body while it is still moving
  and a lasting stain under it once it settles.
- A `death_ragdoll_showcase` capture scene, plus `death_ragdoll_sequence` for a
  single body, with frozen physics snapshots for repeatable screenshots.

### Changed

- Dead animals no longer snap instantly into one fixed pose at the exact spot
  they died. A carcass is drawn lying the way its body actually landed, facing
  the way it fell, and is saved that way. Carcasses in existing saves look
  exactly as they always have.
- An animal you shoot lands a little away from where you hit it, so a killing
  shot at a running deer reads as a killing shot rather than an instant stop.
- Harvesting waits for the body. The `[F]` prompt says a body is still falling
  rather than offering a carcass that does not exist yet; lodged arrows are
  carried through the fall and still come back when you skin it.
- Saving while a body is mid-fall settles it first, so a save can never lose one.

## [0.7.1] - 2026-09-17

### Added

- World-space rain with smooth wind, varied fall speeds and velocity-aligned
  streaks. Storms produce a denser, more wind-deflected field than ordinary rain.
- Swept voxel impacts on roofs, terrain, leaves and water. A drop terminates at
  contact and creates a small, short-lived ballistic spray, subdued on soft surfaces.
- A repeatable `physical_rain` QA sequence and headless physics, rendering-data,
  density, determinism, pool-budget and allocation/performance coverage.
- The project is now licensed under the PolyForm Noncommercial License 1.0.0
  (`LICENSE.md`). Noncommercial use, modification and sharing are allowed; commercial
  use requires written permission. The license ships inside every jar and archive.

### Changed

- Outdoor rain remains visible while sheltered; nearby loaded columns determine
  emission, independently of gameplay exposure. Deep cave columns are rejected.
- Removed predicted ground splashes and the legacy HUD rain overlay. Rain now
  belongs to the depth-tested scene; the existing snow behavior is preserved.
- Weather emissions reserve room for combat/fire effects in the unchanged
  4,000-particle pool and still use at most two instanced render submissions.

## [0.7.0] - 2026-09-16

### Added

- **Creative mode.** Choose Survival or Creative when you start a new frontier, or
  switch an existing world from the pause menu with `G`. The first switch to Creative
  asks for confirmation and permanently marks the world.
- In Creative you cannot be hurt or killed, and hunger, thirst, temperature, fatigue,
  carry weight and injuries no longer apply. The HUD shows a Creative badge instead of
  the survival bars.
- Wildlife and settlement residents ignore Creative players: no detection, pursuit,
  alarms or attacks, while the frontier keeps living around you.
- Creative flight: double-tap `Space` to take off or land, hold `Space` to rise, `Ctrl`
  to descend and `Shift` to fly faster.
- Creative catalog: press `E` to browse every item by category or search by name, take
  full stacks or single items, and delete unwanted stacks.
- Creative building: blocks break instantly without drops or tool wear, placing never
  uses up the held stack, and the middle mouse button picks the block you are looking at.
- In Creative, arrows, ammunition, bombs, food and medicine are never used up, and
  carried items keep their durability and freshness.
- The Creative catalog includes natural and structural blocks that had no item form
  before: grass, leaves, ice, basalt, stone brick, ruin stone, ores and wreckage.
- Creative world controls (`T` while paused): set the time of day, freeze the daylight
  cycle, choose and lock the weather, and pause wildlife spawning.

### Changed

- Reputation, ownership, theft and vandalism rules still apply in Creative; only the
  consequences that need an NPC to notice you are gone.
- Crafting, cooking, drying, smelting, fuelling, trade, gifts and quest deliveries keep
  their normal costs in Creative. Only actions that use an item up for its own effect
  are free.
- The pause menu names the world's mode and its permanent Creative mark.

### Quality

- Survival behaviour is unchanged: the same rules, the same RNG draw order and the same
  outcome for the same seed. 638 tests across 97 classes, and every performance budget
  is met at its 0.6.0 value.

### Compatibility

- The save format stays binary v3. Game mode, the permanent mark, flight and the world
  controls live in two new optional sections; a save without them loads as an unmarked
  Survival world, so every existing save keeps working.
- Older builds skip the new sections, so they open a 0.7.0 Creative save as Survival and
  discard the mark, flight and world controls if they save over it. A save holding the
  new Creative-only block items loads there too, but silently drops those stacks;
  blocks already placed in the world survive.

## [0.6.11] - 2026-09-15

### Added

- Creative world controls in the pause menu: set the time of day, freeze the daylight
  cycle, choose and lock the weather, and pause wildlife spawning.

## [0.6.10] - 2026-09-15

### Added

- The Creative catalog now includes natural and structural blocks such as grass,
  leaves, ice, basalt, stone brick, ruin stone, ores and wreckage.

## [0.6.9] - 2026-09-15

### Added

- In Creative, arrows, ammunition, bombs, food and medicine are never used up, and
  carried items keep their durability and freshness. Crafting, cooking, trading and
  station inputs still follow the normal rules.

## [0.6.8] - 2026-09-15

### Added

- Creative building: blocks break instantly without drops or tool wear, placing never
  uses up the held stack, and the middle mouse button picks the block you are looking at.

## [0.6.7] - 2026-09-15

### Added

- Creative catalog: press E in Creative to browse every item by category or search by
  name, take full stacks or single items, and delete unwanted stacks.

## [0.6.6] - 2026-09-14

### Added

- Creative flight: double-tap Space to take off or land, hold Space to rise, Ctrl
  to descend and Shift to fly faster.

## [0.6.5] - 2026-09-14

### Added

- Choose Survival or Creative when starting a new frontier.
- Switch an existing world from the pause menu with G. The first switch to Creative
  asks for confirmation and permanently marks the world.

## [0.6.4] - 2026-09-14

### Added

- Wildlife and settlement residents ignore Creative players: no detection, pursuit,
  alarms or attacks, while the frontier keeps living around you. Reputation and
  ownership rules still apply.

## [0.6.3] - 2026-09-14

### Added

- Creative worlds: the player cannot be hurt or killed and has no hunger,
  thirst, temperature, fatigue, carry-weight or medical pressure. The HUD
  shows a Creative badge instead of survival bars.

## [0.6.2] - 2026-09-14

### Quality

- Worlds now record a game mode in an optional save section. Existing saves load
  unchanged as Survival worlds.

## [0.6.1] - 2026-09-11

### Quality

- Survival behavior that Creative mode will interact with (damage, needs, mining,
  placement, ammunition, wear and hostile perception) is pinned by deterministic tests
  before any change.
- Recorded the Creative mode research, design decisions and milestone plan.

## [0.6.0] - 2026-09-11

### Added

- Audio controls on the title and pause menus: master, sound effects, ambience,
  music and mute, with live changes and saved preferences.
- Six sparse, fully synthesized musical phrases for exploration, night, nearby
  danger, deep caves, the first night and the repaired beacon. Long stretches of
  silence leave room for the frontier; music can be disabled completely.
- Optional reverb for open land, forest, shallow underground, deep caves,
  shelters and large stone structures.

### Changed

- All sounds now run at 44.1 kHz, with filters tuned in real frequency units.
- Weather uses longer layered beds, wide independent emitters, irregular gusts
  and separately scheduled details. Intensity changes the balance of rain body
  and sizzle, not just volume.
- Frequent footsteps, block hits, impacts, swings and firearm reports rotate
  through four independently generated takes.
- A 24-voice priority pool gives injury, explosions and alarms precedence over
  footsteps, fading an occupied voice before reusing it.

### Fixed

- Fire ambience comes from the nearest audible fire as you move around it.
- Walls muffle positional sounds and distance absorbs high frequencies when EFX
  is available. Sheltered rain loses its outdoor brightness.
- Thunder comes from the lightning strike after a distance-based delay and grows
  darker and quieter with distance.
- Procedural buffers receive click-safe edges, DC correction and peak headroom.
  Old-world thunder, music and pending sounds are cleared on world replacement.

### Quality

- Deterministic headless audio tests cover signal safety, spectra, durations,
  variants, voice priority, weather queues, settings and sparse music.
- Startup, PCM payload, ray work and music scheduling have measured budgets.
  Native smoke runs exercise audio, save/load, voice pressure and graphics limits.
- Every milestone passed its full build and documentation gate. Listening-based
  tuning still needs human acceptance; automated checks do not establish taste.

### Compatibility

- Every sound and musical phrase is generated by project code. No recordings,
  sound fonts, decoding library or other dependency was added.
- Missing audio devices remain safe; devices without EFX use dry playback.
- Save format v3, generator version 3, persisted enum order, combat and AI rules
  are unchanged. Java 25, LWJGL 3.3.6 and OpenGL 3.3 remain the baseline.

## [0.5.11] - 2026-09-10

### Changed

- Sparse, fully synthesized musical phrases respond to exploration, night, danger, deep caves and the beacon, with long periods of silence.

## [0.5.10] - 2026-09-10

### Changed

- Adjust master, sound effects, ambience and music live from title or pause menus, with saved levels and a mute toggle.

## [0.5.9] - 2026-09-10

### Changed

- Thunder now arrives from the lightning strike after a distance-based delay; sheltered rain loses its outdoor brightness.

## [0.5.8] - 2026-09-10

### Changed

- Explosions, injury and alarms take precedence over footsteps in a larger voice pool, with brief fades before a busy voice is reused.

## [0.5.7] - 2026-09-10

### Changed

- Frequent footsteps, impacts, swings and firearm reports rotate through four independently generated takes.

## [0.5.6] - 2026-09-10

### Changed

- Solid terrain muffles positional sounds through bounded voxel occlusion, while air absorption softens distant reports.

## [0.5.5] - 2026-09-10

### Changed

- Forests, shelters, ruins and the cave depths now have distinct smoothly changing reverberation, with automatic dry fallback on devices without EFX.

## [0.5.4] - 2026-09-09

### Changed

- Weather surrounds the listener with independent directions, and nearby fueled fires now crackle from their world position.

## [0.5.3] - 2026-09-09

### Changed

- Rain and wind now change texture with weather strength; long continuous beds surround irregular droplets, fire details, cave drips and night insects.

## [0.5.2] - 2026-09-09

### Changed

- Audio now uses 44.1 kHz synthesis with frequency-calibrated filters and corrected wildlife chirp phase.

## [0.5.1] - 2026-09-09

### Fixed

- Sounds now retain headroom instead of flattening loud peaks, with softened
  boundaries and removed DC offset to reduce clicks.

### Quality

- All 48 procedural sounds can be tested without an audio device. The new
  harness checks durations, amplitude, seams, spectra and silent playback.
- Recorded the original audio measurements and the Signal & Silence upgrade plan.

## [0.5.0] - 2026-07-31

A stability and technical-baseline release. No new content; existing saves and
worlds are unchanged.

### Fixed

- A corrupt or truncated save no longer crashes the game. Five readers in the
  save format used a number taken straight from the file as an array index or a
  list capacity, so a file damaged by a power loss during a quick save could
  take the running game down with it — after the live world had already been
  released. Dangerous counts, ordinals and player scalars are now validated,
  and a damaged file fails the load with a message instead.
- Save publication is failure-atomic: a complete payload is flushed to a
  sibling temporary file before it replaces the destination. A failed write
  therefore keeps the previous save intact, and a failed quick load validates
  in isolation before it can replace the live session.
- Unsupported world-generator versions are rejected at the save boundary
  instead of being interpreted as current terrain rules.
- Bleeding, sprains, wound infection, food and water poisoning, sleep sickness,
  toxic-fog sickness and break drops now replay from the world seed. Fourteen
  gameplay rolls used the global random number generator, which meant the
  survival layer's entire failure model was the one part of the game a seed did
  not reproduce.
- An under-drawn bow shot no longer slows an arrow that is already in flight.
  Once 96 projectiles were airborne, the draw-power adjustment was applied to
  the newest earlier arrow instead of the one just fired.
- A save that loads with a non-finite player value is now rejected rather than
  producing a character who cannot die, heal or eat.

### Changed

- Loading a world is about 27% faster; the simulation tick is 18–24% cheaper.
  World terrain is bit-identical, so existing saves are unaffected.
- `Game` is down from 1,496 lines to 886, with world setup, the automated-run
  driver, the front-end states, hotkey routing and the player-environment tick
  extracted into named collaborators. No gameplay rule moved.

### Quality

- 302 deterministic tests across 61 classes, up from 266 across 55.
- Generated terrain is now pinned against recorded fingerprints, so a refactor
  that reshapes worlds fails the build instead of silently rewriting the ground
  under existing saves.
- A per-system tick profile joins the benchmark suite, and the wall-clock
  baselines were lowered to match the new figures rather than left where a
  regression to the previous release would still pass.
- A source-size budget holds `Game` under 1,000 lines.
- AI decision randomness is owned by each `Game` instance rather than three
  mutable static generators, preserving the seeded sequences without allowing
  validation or test instances to perturb one another.
- `javadoc` doclint is clean and is now part of the ordinary `check`/release
  build rather than an optional broken task.
- The Gradle wrapper pins the official 9.1.0 binary distribution checksum; a
  substituted build-tool archive now fails verification before execution.
- The fixed-seed 30-second OpenGL release smoke passes at 1600x900 with save/load
  complete, all hard limits respected and zero GL/KHR errors.

### Compatibility

- Save format v3 and world generator version 3 are unchanged. Existing saves
  load with identical terrain.
- Persisted enum order is unchanged.
- Java 25, OpenGL 3.3 Core, LWJGL 3.3.6 and the dependency set are unchanged.

## [0.4.1] - 2026-07-30

### Fixed

- Starting or loading a world now clears the player's melee cooldown, so the first
  swing cannot be silently consumed by combat state from the previous world.
- New-world reset now clears weather lightning/flash state and cached heat-source
  positions from the world being replaced.

### Changed

- Converted the ordered 13-branch event roll ladder into an explicit
  `EventDefinition` table while preserving cumulative bounds, season bias,
  rejected-rung fall-through and the empty-camp illness exception.
- Extracted off-screen food, illness, morale and replenishment rules into
  `DormantSettlementSimulation`. Replenishment uses its own world-seeded RNG stream;
  its distribution is unchanged, but a given seed's interval sequence differs from
  0.4.0.
- Added `SimulationSystem` cadence contracts and moved time, weather and temperature
  world-reset ownership onto the systems themselves.
- Reduced internal UI-screen and debug-toggle fields on `Game` from public to
  package-private. `Game` remains the application composition root; these fields were
  not a supported external API.

### Quality

- Added characterization coverage around all event-roll rungs before the data-driven
  conversion, plus focused dormant-settlement and simulation-reset contract tests.
- Added production-path integration coverage for the complete beacon endgame,
  save/load during a partial repair and melee cooldown reset.
- The portable deterministic suite contains 266 tests across 55 classes. Four
  hardware-calibrated wall-clock benchmarks run separately through
  `performanceTest`, keeping platform packaging independent of single-machine
  budgets.

### Compatibility

- Binary save version remains v3; historical v0.2.0/v2 and original v3 saves retain
  their existing migration paths.
- World generator version remains 3, serialized enum order is unchanged and existing
  world edits and beacon progress continue to load.
- OpenGL 3.3 Core, Java 25, LWJGL 3.3.6 and the dependency set are unchanged.

## [0.4.0] - 2026-07-29

### Changed

- Reduced `Game` from 4,380 to 1,489 lines by extracting nine focused
  collaborators for QA automation, combat, block actions, world interaction,
  consumables, crate transactions, prompts, ambience and sleep. Existing `Game`
  commands remain as compatibility delegates for input, UI, saves and tests.
- Moved player and simulation tuning values into eight focused constants classes.
  Weather-specific values now live on the `Weather` enum so new weather states must
  supply their complete configuration.
- Added architecture and development guides covering initialization, tick ordering,
  save/load contracts, extension recipes, deterministic RNG rules and known rough
  edges.
- Java sources are normalized to LF through the repository attributes policy.

### Fixed

- Every simulation RNG reachable from `Game` is now reseeded from the world seed with
  an independent salt. Recreating a seed after another world has run in the same
  process no longer inherits hidden random state.

### Quality

- Expanded the deterministic suite from 223 to 240 tests across 51 suites. New
  coverage exercises tick-bucket ordering, world replacement/reset behavior,
  save/load through production tick paths, projectile pool bounds and complete
  simulation RNG reseeding.
- Added reflection-backed protection that fails when a newly introduced simulation
  `Random` is omitted from world reseeding.

### Compatibility

- Binary save version remains v3 and the historical v2 migration path is retained.
- World generator version remains 3; existing saves and seed output are unchanged.
- Serialized enums retain their existing order and append-only contract.
- OpenGL 3.3 Core, Java 25, LWJGL 3.3.6 and the dependency set are unchanged.

### Known limitations

- `EventSystem` still selects events through an ordered 13-branch roll ladder.
  Converting it to data-driven rules requires boundary and precondition regression
  tests because failed conditions deliberately fall through differently.
- The proposed nine interfaces, nine facades and service locator were not added.
  That shape would retain the existing `Game` coupling while hiding dependencies
  behind another delegation layer; future interfaces should follow concrete
  substitution or testing needs.

## [0.3.1] - 2026-07-22

### Fixed

- Settlement crate transfers now separate bounded event and transfer identities, so
  duplicate callbacks cannot repeat effects, distinct same-type stacks all update stock,
  and one logical theft applies reputation/alert penalties only once.
- Bounded A* reconstruction now returns failure when its defensive cache cap is reached
  instead of returning a reversed path suffix disconnected from the NPC's start.
- Voxel DDA raycasts correctly hit an adjacent voxel when starting exactly on a boundary.
- Settled NPC perception no longer decrements its schedule twice per simulation tick.
- Player collision now supports a tested one-voxel step while rejecting taller ledges.

### Changed

- Extracted headless player movement/voxel physics, medical treatment and high-level
  gameplay action routing from `Game`; `Game.updateActions()` is now orchestration only.
- Added caller-owned mutable raycast results to the per-frame target and fluid queries;
  the immutable compatibility API remains available for occasional callers.
- Runtime light emitter changes update one chunk-list entry instead of rescanning every
  cell; bulk generation/load retains the safe full rebuild.
- Chunk meshing reuses per-face scratch arrays, projectile objects return to a strict
  bounded pool, and OpenAL listener/ambience update arrays are retained.
- Human LOS evaluation keeps the documented deterministic 0.3-second cadence.

### Quality

- Expanded the deterministic suite from 160 to 223 tests. New coverage includes player
  stepping/collision/falling/swimming/ladders/chunk edges, DDA axes/boundaries/fluids/
  result reuse, theft transactions, reconstruction limits, fire and afflictions, water,
  temperature, shelter, plant growth, coordinate safety and performance invariants.
- Added the v0.3.1 engineering validation matrix and release notes.

### Compatibility

- Save format remains binary v3 and historical v2 migration remains supported.
- World generator version remains 3; existing seeds and generated output are unchanged.
- Serialized enums remain append-only with no reordered or removed constants.

## [0.3.0] - 2026-07-17

### Added

- **Procedural settlements**: deterministic regional planning places at most one
  settlement per 384-block region — camps and homesteads (25%), common villages
  (45%), uncommon forts (18%), rare castles (9%) and very rare fortresses (3%) —
  with minimum-separation rules for castles/fortresses, a guaranteed friendly
  starter area and no hostiles beside spawn. Modular biome-adapted construction:
  timber palisades in pine forest, stone in the highlands, stilted platforms in
  the marsh, clay in scrubland; houses, storage, workshops, medic huts, trader
  stalls, wells, farms, watchtowers, walls, gates, barracks, prisons, powder
  magazines, two-story keeps, campfire squares and connecting paths.
- **Living residents**: every settled human has a home settlement, an archetype,
  a bed and a duty point. Residents sleep at night, work, patrol, guard gates,
  heal the wounded, investigate sounds, raise alarms, defend their walls, flee
  when morale breaks, eat from real stocks and produce role-specific supplies —
  and are simulated abstractly (stocks, hunger, illness, mortality, replenishment,
  morale) while the player is away. Population never insta-respawns.
- **Headhunter faction** with distinct silhouettes and roles: trackers that read
  your footprints and share your position, bow scouts that sprint for the alarm
  bell, spear hunters, armored brutes on the gates, musket powdermen guarding
  the magazine, and leaders whose death breaks garrison morale.
- **Capture and siege**: forts and larger holds require command neutralization,
  alarm suppression and central-objective control in addition to defeating or
  routing the garrison. Supply the cleared campfire with food and logs to claim a
  **friendly outpost** with safe beds, storage and limited trade. Expect
  counterattacks; distant raids resolve abstractly against your garrison.
  Fortresses offer staged assaults: outer walls, gatehouse, courtyard, inner
  wall, keep, powder magazine, prison with rescuable captives and a concealed
  rear breach for infiltration. A regional **bounty** system sends Headhunter
  hunting parties out from real settlements when you make enemies. Parties travel
  outbound, search, retreat/return and let surviving scouts report contact.
- **Deep caves 2.0** (new worlds): three depth identities measured below the
  local surface — root caves (roots, dirt intrusions, animal dens), basalt
  depths (sulfur, saltpeter, extra iron, glow fungus, larger chambers, smoking
  **fumarole** vents that build up the smoke affliction until mined out) and
  rare resonant depths with crystal formations — carved from density noise plus
  domain-warped worm tunnels; guaranteed reserved ladder-shaft **cave mouth** and
  bounded deterministic POI connectors per region; new
  underground POIs (abandoned mine, smuggler cache, Headhunter hideout, resonant
  shrine, gloomstalker nest, lost expedition camp). Lakes remain sealed.
- **Gloomstalker ecology**: nests claim dark territory with visible bone
  evidence, stalkers ambush laterally from darkness, refuse to chase brightly
  lit prey, retreat from fire and strong light, and the population stays capped;
  root-cave dens spawn their wolves underground.
- **Ranged combat**: shared data-driven weapon stats for player and NPCs.
  Primitive bow with draw-and-release, arrow drop, arrow recovery from carcasses
  and surfaces, and iron arrows. **Black powder** (sulfur + saltpeter + charcoal)
  unlocks the muzzle-loading **Veylan musket**, **scrap flintlock** and
  **scrap blunderbuss** — high damage, long reloads, and gunshots are huge noise
  events that alert settlements and wildlife. HUD shows ammo, loaded rounds,
  reload progress, bow draw and crosshair spread; `R` reloads.
- **Explosives**: placeable **powder kegs** with visible sputtering fuses (lit by
  interaction, adjacent fire, or other blasts; bounded chain reactions), thrown
  **scrap bombs** and **fire bombs**. A reusable explosion system applies
  distance falloff, line-of-sight cover, per-block blast resistance (ancient and
  progression-critical blocks are immune; reinforced stone resists), bounded
  fire ignition, reputation consequences and a single batched world edit per
  blast (one heightmap/light/mesh pass).
- **Relic weapons** (loot-only, never craftable): the accurate semi-auto
  **Frontier Carbine** and the loud full-auto **Scavenged Auto-Rifle**, found
  extremely rarely in research pods and castle/fortress armories, dependent on
  scarce relic cartridges and restorable at an anvil with relic components.
- **Cave gear**: climbable **rope ladders**, long-lived placeable **lanterns**
  and cheap emissive **trail markers**.
- **Perception**: positional world-noise events (gunshots, explosions, alarms,
  fuses, shouts) with radius and intensity; humans hear them, wildlife flees or
  investigates; human sight is block-occluded, cone-limited and darkness- and
  crouch-aware, with last-known-position searching and return-to-duty.
- **Factions & reputation**: per-faction reputation and bounty plus per-settlement
  local standing. Trade, gifts, healing, defense and rescues improve relations;
  theft, property damage and violence sour them. Neutral Free Settler communities
  flip friendly or hostile at thresholds, while hostile Free Settlers require an
  explicit restitution offer to de-escalate. Regional traders/leaders offer delivery,
  village defense, trader escort, fort scouting, rescue, patrol clearance, alarm
  sabotage, stolen-supply recovery, fort capture, outpost defense and cave quests.
- **Navigation**: bounded voxel A* for settlement NPCs (1-block step-up, limited
  drops, water costs, gate and rope-ladder awareness, strict per-query budget,
  cached paths, repath cooldowns) with steering fallback. Gates open for NPCs
  and the player and close on their own — never on someone standing in them.
- 13 new blocks and 21 new items, every one with procedural textures, icons and
  held models; new synthesized audio for bow draw/release, arrow and bullet
  impacts, musket/pistol reports (long-carry), dry fire, reload, fuses,
  explosions, alarm bells and gate creaks. Explosion VFX reuse the instanced
  particle pipeline (flash, sparks, debris, dust, embers) under the existing
  4000-particle cap, with restrained motion-setting-aware camera shake.
- Map screen: settlement markers with alignment colors, tier letters (C/V/F/K/X),
  cleared/occupied states and a wrapping POI legend; debug overlay reports
  settlements, projectiles, noise events and lit fuses.
- The deterministic test suite grew to **160 tests across 39 suites**
  (settlement planning determinism/order-independence/rarity/spacing, deep-cave
  identity/connectivity/lake protection, v2→v3 migration incl. an authentic
  0.2.0 fixture, v3 round-trips, pathfinding, perception, combat and bow/firearm
  workflows, explosions and keg breaches, faction reputation, captive rescue,
  counterattack lifecycle, NPC budgets, lantern fuel, quest targeting and
  long-run boundedness). AI decision jitter is reseeded from the world seed on
  world creation/load, so a fixed seed replays identically.

### Compatibility

- Save format is now **binary v3**; v2 saves load through an explicit migration
  path and keep their exact legacy terrain (the generator version is persisted).
  Settlements, deep caves, sulfur/saltpeter and cave POIs appear only in worlds
  created on 0.3.0+. `BlockType`/`ItemType` and all other serialized enums are
  append-only; ordinals from v0.1.0 are unchanged.
- OpenGL 3.3 Core remains the platform baseline; all new art and audio is
  procedural/synthesized in code.

### Known limitations

- v2 worlds never gain the new world content (documented in the README).
- Human pathfinding is bounded local A*, not a navmesh; very rough terrain can
  still stall an NPC, which then falls back to direct steering.
- Gates are block swaps rather than animated doors; no aim-down-sights.
- Switching slots or loading a save cancels an in-progress reload; loaded rounds
  persist. Open-gate close timers persist and resume.

## [0.2.0] - 2026-07-16

### Added

- Procedural 64×64 terrain material system with stable visual IDs, variants,
  biome/season tinting and documented PNG override support.
- Forward PBR-lite rendering with vertex AO, directional lighting, PCF shadows,
  wet/frost response and gamma-correct HDR output.
- Procedural sky, animated depth-tinted water, bloom, tonemapping, FXAA and
  gameplay-state color/vignette effects.
- Articulated procedural models and animation states for all creatures, NPC
  roles and first-person held items.
- Instanced particle rendering, mining cracks, tracks, blood, beacon and weather
  effects.
- Source Sans 3 UI rendering, generated icons for all 70 items, redesigned HUD,
  title/loading/death/victory presentation and persistent graphics options.
- Deterministic capture scenes, OpenGL diagnostics, render statistics, automated
  save/load smoke testing and a configurable `VEYLON_MIN_FPS` release gate.
- Unit tests protecting graphics settings, procedural textures, stable visual IDs,
  window sizing and serialized enum ordering.
- Self-contained native packages for Windows x64, macOS Apple Silicon and macOS
  Intel, built on matching GitHub-hosted runners.

### Changed

- Default presentation now starts at a title screen instead of entering a world
  immediately.
- Chunk meshes now use textures, normals, lighting, AO and dedicated water data.
- Far GPU chunk meshes are released according to the configured render distance.
- Release tooling now selects LWJGL natives by operating system and CPU architecture
  and produces a self-contained app-image ZIP for each supported target.

### Compatibility

- Save format remains binary v2; `BlockType` and `ItemType` serialized order is
  unchanged from v0.1.0.
- Windows 10/11 and macOS (Apple Silicon or Intel) are supported; OpenGL 3.3 Core
  remains the platform/API baseline.
- The regular distribution and fat JAR require JDK 25. The `-windows.zip`
  and `-macos-*.zip` app-images include their own Java runtime.

### Known limitations

- Exact 2560×1440 visual validation was not available on the 1080p validation
  display; 2560-wide layout and exact fullscreen 1920×1080 were tested.
- Lighting is not flood-filled, water uses full cells, and entity animation is
  procedural cuboid animation rather than skeletal animation.
- NVIDIA may emit one-time shader-state recompilation performance messages;
  validation observed no OpenGL errors or steady-state frame-time impact.
- macOS packages are not yet Developer ID signed or notarized, so Gatekeeper may
  require explicit first-launch approval.

## [0.1.0]

- Initial playable survival simulation release.
