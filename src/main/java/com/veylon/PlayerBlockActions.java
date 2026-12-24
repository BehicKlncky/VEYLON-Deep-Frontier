package com.veylon;

import com.veylon.entity.CombustionSystem;
import com.veylon.entity.Creature;
import com.veylon.entity.Entity;
import com.veylon.entity.HarmSource;
import com.veylon.entity.Npc;
import com.veylon.entity.PlayerConstants;
import com.veylon.item.BlockItemForms;
import com.veylon.item.CreativeGrants;
import com.veylon.item.Inventory;
import com.veylon.item.ItemStack;
import com.veylon.item.ItemType;
import com.veylon.item.ToolKind;
import com.veylon.simulation.FireSystem;
import com.veylon.util.Vec3i;
import com.veylon.world.BlockType;
import com.veylon.world.Fixtures;
import com.veylon.world.RackBatch;

import java.util.Random;

/**
 * Breaking and placing blocks: the hold-to-mine timer, what a broken block
 * drops or spills, and the consequences of destroying something that belongs
 * to someone.
 *
 * <p>Mining is split in two on purpose. {@link #mine(float)} advances the timer
 * and the feedback (swing, dust, sound, noise events) each frame;
 * {@link #completePlayerBlockBreak(Vec3i)} is the command that actually removes
 * the block. Keeping the outcome in its own command is what lets gameplay tests
 * exercise real drops, durability, container spill and reputation without
 * simulating five seconds of held mouse button.
 */
final class PlayerBlockActions {

    // Mining feedback.
    /** Swing animation floor while mining, in seconds. */
    private static final float MINE_SWING_SECONDS = 0.18f;
    /** Player noise added per second of mining. */
    private static final float MINE_NOISE_PER_SECOND = 0.35f;
    /** Minimum gap between mining impact sounds, in seconds. */
    private static final float HIT_SOUND_INTERVAL = 0.32f;
    private static final int MINE_DUST_PARTICLES = 3;
    private static final float MINE_NOISE_RADIUS = 24f;
    private static final float MINE_NOISE_STRENGTH = 0.35f;
    /** Hardness floor, so a near-zero value cannot divide progress to infinity. */
    private static final float MIN_EFFECTIVE_HARDNESS = 0.05f;

    // Breaking.
    /** Leaves only sometimes drop, so canopies do not flood the inventory. */
    private static final double LEAF_DROP_CHANCE = 0.35;
    private static final int BREAK_DUST_PARTICLES = 12;
    private static final float BREAK_DURABILITY_COST = 1f;
    private static final float BREAK_NOISE_SELF = 0.3f;
    /** Breaking built structures carries much further than breaking terrain. */
    private static final float STRUCTURE_NOISE_RADIUS = 32f;
    private static final float STRUCTURE_NOISE_STRENGTH = 0.55f;
    private static final float TERRAIN_NOISE_RADIUS = 22f;
    private static final float TERRAIN_NOISE_STRENGTH = 0.35f;
    /** Trust lost for wrecking camp property, and the radius the camp watches. */
    private static final int CAMP_VANDALISM_TRUST = -15;
    private static final int CAMP_VANDALISM_RADIUS = 14;

    // Placing.
    /** Seconds of fuel a freshly placed campfire starts with. */
    private static final float CAMPFIRE_INITIAL_FUEL = 300f;
    private static final int CRATE_SLOTS = 12;
    private static final int PLACE_DUST_PARTICLES = 5;

    // Creative building.
    /** R19: seconds between breaks while the Creative primary button stays held. */
    static final float CREATIVE_BREAK_REPEAT_SECONDS = 0.30f;
    /** Absorbs float drift from summing frame times against the repeat interval. */
    private static final float CREATIVE_BREAK_EPSILON = 0.000001f;

    private final Game game;
    /** Taking pieces apart for materials in a city (urban milestone 18). */
    final Dismantling dismantling;
    /** Whether the last held frame was taking a piece apart; a change restarts the work. */
    private boolean wasDismantling;
    /** Break-outcome rolls; reseeded per world by {@code Game.reseedSimulation}. */
    private final Random rng = new Random();
    /**
     * Seconds until a held Creative break repeats. Transient: release, melee or
     * ranged routing, mode switches, screen close and world replacement clear it.
     */
    private float creativeBreakRemaining;

    PlayerBlockActions(Game game) {
        this.game = game;
        this.dismantling = new Dismantling(game);
    }

    void setRandomSeed(long seed) {
        rng.setSeed(seed);
    }

    // ------------------------------------------------------------------
    // Mining
    // ------------------------------------------------------------------

    /** Advances the hold-to-mine timer against the currently targeted block. */
    void mine(float dt) {
        if (game.player.abilities.instantBuild()) {
            mineCreative(dt);
            return;
        }
        BlockType t = game.targetHit.type();
        if (t.hardness < 0) {
            return; // indestructible
        }
        Vec3i pos = new Vec3i(game.targetHit.x(), game.targetHit.y(), game.targetHit.z());
        boolean dismantle = dismantling.applies(pos, t);
        if (dismantle != wasDismantling) {
            // Crouching down or standing up changes the job: the work starts again.
            wasDismantling = dismantle;
            dismantling.reset();
            game.miningProgress = 0;
            game.miningTarget = null;
        }
        if (dismantle) {
            dismantling.work(dt, pos, t);
            return;
        }
        if (!pos.equals(game.miningTarget)) {
            game.miningTarget = pos;
            game.miningProgress = 0;
        }
        ItemStack held = game.player.selected();
        float mult = 1f;
        if (held != null && held.type.tool != ToolKind.NONE && held.type.tool == t.preferredTool) {
            mult = held.type.toolPower;
        }
        if (t.requiresTool && (held == null || held.type.tool != t.preferredTool)) {
            game.miningProgress = 0;
            return;
        }
        game.swingTimer = Math.max(game.swingTimer, MINE_SWING_SECONDS);
        game.player.noise = Math.min(1f, game.player.noise + MINE_NOISE_PER_SECOND * dt);
        if (game.hitSoundTimer <= 0) {
            game.hitSoundTimer = HIT_SOUND_INTERVAL;
            game.audio.playBlockHit(t, pos.x() + 0.5f, pos.y() + 0.5f, pos.z() + 0.5f);
            game.particles.blockDust(t, pos.x() + 0.5f, pos.y() + 0.5f, pos.z() + 0.5f,
                    MINE_DUST_PARTICLES);
            game.noise.emit(game, pos.x() + 0.5f, pos.y() + 0.5f, pos.z() + 0.5f,
                    MINE_NOISE_RADIUS, MINE_NOISE_STRENGTH, "mining", true, game.player);
        }
        game.miningProgress += dt * mult / Math.max(MIN_EFFECTIVE_HARDNESS, t.hardness);
        if (game.miningProgress >= 1f) {
            completePlayerBlockBreak(pos);
            game.miningProgress = 0;
            game.miningTarget = null;
        }
    }

    /**
     * R19: a press breaks at once, and a held button repeats every
     * {@code CREATIVE_BREAK_REPEAT_SECONDS}. Reaching another block while held
     * restarts that interval rather than breaking at once: the raycast retargets
     * the block behind every broken one on the next frame, so an immediate break
     * there would tunnel one block per frame. Survival arithmetic is untouched.
     */
    private void mineCreative(float dt) {
        var hit = game.targetHit;
        game.miningProgress = 0;
        if (hit == null || hit.type().hardness < 0) {
            reset();
            return;
        }
        Vec3i pos = game.miningTarget;
        if (pos == null) {
            pos = new Vec3i(hit.x(), hit.y(), hit.z());
            game.miningTarget = pos;
            creativeBreakRemaining = 0;
        } else {
            if (pos.x() != hit.x() || pos.y() != hit.y() || pos.z() != hit.z()) {
                pos = new Vec3i(hit.x(), hit.y(), hit.z());
                game.miningTarget = pos;
                creativeBreakRemaining = CREATIVE_BREAK_REPEAT_SECONDS;
            }
            creativeBreakRemaining = Math.max(0, creativeBreakRemaining - Math.max(0, dt));
        }
        if (creativeBreakRemaining <= CREATIVE_BREAK_EPSILON) {
            if (completePlayerBlockBreak(pos)) game.swingTimer = MINE_SWING_SECONDS;
            creativeBreakRemaining = CREATIVE_BREAK_REPEAT_SECONDS;
        }
    }

    /** Clears mining progress, target and the Creative repeat timer; the next press breaks at once. */
    void reset() {
        creativeBreakRemaining = 0;
        game.miningProgress = 0;
        game.miningTarget = null;
        wasDismantling = false;
        dismantling.reset();
    }

    /**
     * Takes apart the piece at a cell for its materials (urban milestone 18): the command a held,
     * finished dismantle ends in, and the one gameplay tests drive.
     */
    boolean completePlayerDismantle(Vec3i pos) {
        return dismantling.complete(pos);
    }

    float creativeBreakRemaining() { return creativeBreakRemaining; }

    /** R21: prefer an existing hotbar stack, then an empty slot, then the selected slot. */
    boolean pickBlock() {
        if (!game.player.abilities.instantBuild() || game.targetHit == null) return false;
        // An open or broken door or window picks the item that places its closed form.
        BlockType picked = game.targetHit.type();
        Fixtures.Kind kind = Fixtures.kindOf(picked);
        if (kind != null) {
            picked = kind.closed;
        } else if (picked == BlockType.BROKEN_DOOR) {
            picked = BlockType.WOOD_DOOR;
        } else if (picked == BlockType.BROKEN_WINDOW) {
            picked = BlockType.WINDOW;
        }
        ItemType item = BlockItemForms.of(picked);
        if (item == null) {
            game.log("This block has no item form.");
            return false;
        }
        Inventory inventory = game.player.inventory;
        int empty = -1;
        for (int i = 0; i < PlayerConstants.HOTBAR_SLOTS; i++) {
            ItemStack stack = inventory.get(i);
            if (stack != null && stack.type == item) {
                game.player.hotbarSel = i;
                return true;
            }
            if (stack == null && empty < 0) empty = i;
        }
        int slot = empty >= 0 ? empty : game.player.hotbarSel;
        inventory.set(slot, CreativeGrants.fresh(item, true));
        game.player.hotbarSel = slot;
        return true;
    }

    /**
     * Completes a player mining action after the hold-to-mine timer succeeds.
     * Keeping the block outcome in this command lets gameplay integration tests
     * exercise real drops, durability, changed-block persistence and hooks.
     */
    boolean completePlayerBlockBreak(Vec3i pos) {
        if (pos == null) {
            return false;
        }
        BlockType type = game.world.getBlock(pos.x(), pos.y(), pos.z());
        ItemStack held = game.player.selected();
        if (type.hardness < 0
                || (!game.player.abilities.instantBuild() && type.requiresTool
                && (held == null || held.type.tool != type.preferredTool))) {
            return false;
        }
        com.veylon.world.urban.UrbanContainers.Entry container = null;
        if (com.veylon.world.urban.UrbanContainers.manages(game.world) && Fixtures.isContainer(type)) {
            container = game.world.urban.containers.touch(game.world,pos);
            if (container == null) {
                game.log("This container cannot be changed: the world's storage record is full.");
                return false;
            }
        }
        // Urban blocks never lose what they hold or give: refuse instead (D-51).
        if (!FixtureActions.mayBreak(game, pos, type, held)) {
            return false;
        }
        // A door braced behind takes blows on its brace before it can be forced.
        if (Fixtures.isClosedDoor(type) && Fortification.braceTakesPlayerBlow(game, pos)) {
            game.combat.consumeDurability(held, BREAK_DURABILITY_COST);
            return true;
        }
        if (container != null) {
            game.crates.onContainerSalvaged(container);
            game.world.urban.containers.moved(container);
        }
        breakBlock(pos, type, held);
        return true;
    }

    private void breakBlock(Vec3i pos, BlockType t, ItemStack held) {
        boolean creative = game.player.abilities.instantBuild();
        int brokenCrateContents = spillContainerContents(pos, t);
        if (!creative) awardDrops(pos, t, held);

        // A Survival break forces a closed door or shatters a closed pane; a door
        // is one object over its whole opening.
        BlockType remains = FixtureActions.remainsOf(t, creative);
        if (FixtureActions.breaksWholeOpening(t)) {
            FixtureActions.replaceOpening(game.world, pos, t, remains);
        } else {
            game.world.setBlock(pos.x(), pos.y(), pos.z(), remains, true);
        }
        boolean forcedDoor = remains == BlockType.BROKEN_DOOR;
        boolean shattered = remains == BlockType.BROKEN_WINDOW;
        float cx = pos.x() + 0.5f, cy = pos.y() + 0.5f, cz = pos.z() + 0.5f;
        if (forcedDoor) {
            game.audio.playDoorForced(cx, cy, cz);
        } else if (shattered) {
            game.audio.playGlassBreak(cx, cy, cz);
        } else {
            game.audio.playBlockBreak(cx, cy, cz);
        }
        game.particles.blockDust(t, cx, cy, cz, BREAK_DUST_PARTICLES);
        if (!creative) game.combat.consumeDurability(held, BREAK_DURABILITY_COST);
        if (shattered && FixtureActions.bareHanded(held)) {
            // Punching out a pane cuts; the damage gate spares a Creative body.
            game.player.hurtPhysical(game, FixtureActions.BARE_HAND_GLASS_DAMAGE, true, HarmSource.GLASS);
            game.log("The glass cuts your hand.");
        }
        if (game.player.isPerceivableByAi()) {
            game.player.noise = Math.min(1f, game.player.noise + BREAK_NOISE_SELF);
        }

        boolean structure = isBuiltStructure(t);
        if (forcedDoor || shattered) {
            game.noise.emit(game, cx, cy, cz,
                    forcedDoor ? FixtureActions.FORCED_NOISE_RADIUS : FixtureActions.GLASS_NOISE_RADIUS,
                    forcedDoor ? FixtureActions.FORCED_NOISE : FixtureActions.GLASS_NOISE,
                    forcedDoor ? "door-forced" : "glass-break", true, game.player);
        } else {
            game.noise.emit(game, cx, cy, cz,
                    structure ? STRUCTURE_NOISE_RADIUS : TERRAIN_NOISE_RADIUS,
                    structure ? STRUCTURE_NOISE_STRENGTH : TERRAIN_NOISE_STRENGTH,
                    structure ? "structure-break" : "mining-break", true, game.player);
        }

        applyVandalismConsequences(pos, t, brokenCrateContents);
        if (t == BlockType.POWDER_KEG) {
            game.world.kegFuses.remove(pos);
        }
    }

    /**
     * Empties any container state the block held.
     *
     * @return the item count spilled out of a crate, which drives the theft
     *         penalty a settlement applies for smashing its storage
     */
    private int spillContainerContents(Vec3i pos, BlockType t) {
        int brokenCrateContents = 0;
        if (Fixtures.isContainer(t)) {
            Inventory crate = game.world.crateContents.remove(pos);
            if (crate != null) {
                for (int i = 0; i < crate.size(); i++) {
                    ItemStack s = crate.get(i);
                    if (s != null) {
                        brokenCrateContents += s.count;
                        game.player.inventory.addStack(s);
                    }
                }
            }
        }
        if (t == BlockType.CAMPFIRE) {
            game.world.campfireFuel.remove(pos);
        }
        if (t == BlockType.DRYING_RACK) {
            RackBatch batch = game.world.rackBatches.remove(pos);
            if (batch != null) {
                game.player.inventory.add(
                        batch.done() ? batch.output() : batch.input, batch.count);
            }
        }
        if (t == BlockType.RAIN_COLLECTOR) {
            game.world.collectorWater.remove(pos);
        }
        if (t == BlockType.BEACON && pos.equals(game.world.beaconPos)) {
            game.world.beaconPos = null;
            game.world.beaconStage = -1;
            game.log("You dismantled the distress beacon.");
        }
        return brokenCrateContents;
    }

    private void awardDrops(Vec3i pos, BlockType t, ItemStack held) {
        if (FixtureActions.isUrbanBlock(t)) {
            // Salvage: at most the one item that places the block; mayBreak has
            // already checked that it fits.
            boolean toolOk = !t.requiresTool || (held != null && held.type.tool == t.preferredTool);
            ItemStack salvage = toolOk ? FixtureActions.salvageOf(game.world, pos, t) : null;
            if (salvage != null) {
                game.player.inventory.addStack(salvage);
            }
            return;
        }
        if (t.drop != null) {
            boolean dropOk = !t.requiresTool || (held != null && held.type.tool == t.preferredTool);
            if (t == BlockType.LEAVES) {
                dropOk = rng.nextFloat() < LEAF_DROP_CHANCE;
            }
            if (dropOk) {
                game.player.inventory.add(t.drop, t.dropCount);
            }
        }
        if (t == BlockType.BERRY_BUSH) {
            game.player.inventory.add(ItemType.FIBER, 1);
        }
    }

    /** Built blocks make a louder, more suspicious noise than natural terrain. */
    private static boolean isBuiltStructure(BlockType t) {
        return t == BlockType.WALL || t == BlockType.STONE_BRICK
                || t == BlockType.GATE || t == BlockType.CRATE || t == BlockType.CAMPFIRE
                || t == BlockType.CAMP_BED || t == BlockType.PLANK || t == BlockType.LOG
                || t == BlockType.WORKBENCH || t == BlockType.FURNACE || t == BlockType.ANVIL
                || FixtureActions.isUrbanBlock(t) && t != BlockType.DEBRIS && t != BlockType.RUBBLE;
    }

    /** Camp trust and settlement reputation both react to destroyed property. */
    private void applyVandalismConsequences(Vec3i pos, BlockType t, int brokenCrateContents) {
        if (com.veylon.world.urban.UrbanContainers.manages(game.world) && Fixtures.isContainer(t)) { return; }
        if (game.world.campPos != null && !game.faction.hostile
                && isCampProperty(t)
                && pos.distSq(game.world.campPos.x(), game.world.campPos.y(),
                        game.world.campPos.z()) < CAMP_VANDALISM_RADIUS * CAMP_VANDALISM_RADIUS) {
            game.faction.addTrust(game, CAMP_VANDALISM_TRUST,
                    "The camp saw you wreck their property!");
        }

        var bs = game.world.settlementAt(pos.x(), pos.z());
        if (bs == null) {
            return;
        }
        if (t == BlockType.ALARM_BELL && bs.hostile()) {
            game.log("The alarm bell clatters down — the garrison can't ring it now.");
            game.settlementManager.onAlarmSabotaged(game, bs);
        } else if (Fixtures.isContainer(t)) {
            game.settlementManager.onContainerBroken(game, bs, brokenCrateContents);
        } else {
            game.settlementManager.onStructureDestroyed(game, bs, t);
        }
    }

    private static boolean isCampProperty(BlockType t) {
        return t == BlockType.CRATE || t == BlockType.CAMPFIRE || t == BlockType.WALL
                || t == BlockType.WORKBENCH || t == BlockType.TORCH || t == BlockType.CAMP_BED
                || t == BlockType.HERB_STATION || t == BlockType.DRYING_RACK;
    }

    // ------------------------------------------------------------------
    // Placing
    // ------------------------------------------------------------------

    /** Gameplay placement command shared by RMB and integration tests. */
    boolean placeSelectedBlockAt(int px, int py, int pz) {
        ItemStack held = game.player.selected();
        BlockType place = held == null ? null : held.type.places();
        if (place == null || !game.world.getBlock(px, py, pz).isReplaceable()) {
            return false;
        }
        if (place == BlockType.STAIRS) {
            double yaw = Math.toRadians(game.camera.yaw);
            place = com.veylon.world.StairGeometry.ascending(
                    Math.sin(yaw), -Math.cos(yaw));
        }
        // Don't place inside the player or an entity, nor a flame into anyone who can burn.
        if (place.solid && wouldCollide(px, py, pz) || flameWouldTouch(place, px, py, pz)) {
            return false;
        }
        // A door is placed whole: it needs a free, unoccupied cell above too.
        boolean door = Fixtures.isClosedDoor(place);
        if (door && (!FixtureActions.doorFits(game.world, px, py, pz) || wouldCollide(px, py + 1, pz))) {
            return false;
        }
        // A device goes on a building's wiring, one generator to a building (urban 19).
        String wiring = game.refuges.utilities.placementRefusal(new Vec3i(px, py, pz), place);
        if (wiring != null) {
            game.log(wiring + ".");
            return false;
        }
        game.world.setBlock(px, py, pz, place, true);
        if (game.world.getBlock(px, py, pz) != place) {
            return false; // the world rejected it (protected region, chunk edge)
        }
        if (door) {
            game.world.setBlock(px, py + 1, pz, place, true);
        }
        Vec3i pos = new Vec3i(px, py, pz);
        if (Fixtures.isUrbanContainer(place) && !com.veylon.world.urban.UrbanContainers.manages(game.world)) {
            game.world.crateContents.put(pos, new Inventory(CRATE_SLOTS));
        }
        switch (place) {
            case CAMPFIRE -> game.world.campfireFuel.put(pos, CAMPFIRE_INITIAL_FUEL);
            case CRATE -> {
                if (!com.veylon.world.urban.UrbanContainers.manages(game.world)) {
                    game.world.crateContents.put(pos, new Inventory(CRATE_SLOTS));
                }
            }
            case RAIN_COLLECTOR -> game.world.collectorWater.put(pos, 0f);
            case LANTERN -> game.log(
                    "Lantern placed empty. Hold charcoal and press [F] to refuel it.");
            case GENERATOR, ELECTRIC_LAMP, WATER_PURIFIER, RADIO -> game.refuges.utilities.placed(pos, place);
            case BEACON -> {
                game.world.beaconPos = pos;
                game.world.beaconStage = 0;
                game.log("Beacon frame placed. It needs a signal crystal, "
                        + "copper wiring and calibration.");
            }
            default -> {
            }
        }
        if (!game.player.abilities.unlimitedItems()) game.player.inventory.shrink(game.player.hotbarSel, 1);
        game.audio.playBlockPlace(px + 0.5f, py + 0.5f, pz + 0.5f);
        game.particles.blockDust(place, px + 0.5f, py + 0.8f, pz + 0.5f, PLACE_DUST_PARTICLES);
        return true;
    }

    /** True when a solid block at these coordinates would trap the player or an entity. */
    private boolean wouldCollide(int bx, int by, int bz) {
        if (aabbIntersectsBlock(game.player, bx, by, bz)) {
            return true;
        }
        for (Creature c : game.entities.creatures) {
            if (aabbIntersectsBlock(c, bx, by, bz)) {
                return true;
            }
        }
        for (Npc n : game.entities.npcs) {
            if (aabbIntersectsBlock(n, bx, by, bz)) {
                return true;
            }
        }
        return false;
    }

    /**
     * True when a torch or campfire placed here would put its flame into a
     * body that can burn: the Survival player placing it at their own feet,
     * or a person or animal standing there. Placing never sets anyone alight;
     * walking into a flame does.
     */
    private boolean flameWouldTouch(BlockType place, int bx, int by, int bz) {
        if (CombustionSystem.canBurn(game.player)
                && FireSystem.flameWouldTouch(place, bx, by, bz, game.player)) {
            return true;
        }
        for (Creature c : game.entities.creatures) {
            if (CombustionSystem.canBurn(c) && FireSystem.flameWouldTouch(place, bx, by, bz, c)) {
                return true;
            }
        }
        for (Npc n : game.entities.npcs) {
            if (CombustionSystem.canBurn(n) && FireSystem.flameWouldTouch(place, bx, by, bz, n)) {
                return true;
            }
        }
        return false;
    }

    private static boolean aabbIntersectsBlock(Entity e, int bx, int by, int bz) {
        float hw = e.width / 2f;
        return e.pos.x + hw > bx && e.pos.x - hw < bx + 1
                && e.pos.y + e.height > by && e.pos.y < by + 1
                && e.pos.z + hw > bz && e.pos.z - hw < bz + 1;
    }
}
