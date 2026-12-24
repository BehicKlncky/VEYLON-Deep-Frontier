package com.veylon;

import com.veylon.entity.Creature;
import com.veylon.entity.GameMode;
import com.veylon.entity.Npc;
import com.veylon.entity.Player;
import com.veylon.item.ItemStack;
import com.veylon.item.ItemType;
import com.veylon.save.SaveSlots;
import com.veylon.save.SessionSave;
import com.veylon.settlement.NpcArchetype;
import com.veylon.settlement.UrbanSite;
import com.veylon.util.Vec3i;
import com.veylon.world.BlockType;
import com.veylon.world.World;
import com.veylon.world.WorldKind;
import com.veylon.world.urban.BuildingPlan;
import com.veylon.world.urban.SurvivorSites;
import com.veylon.world.urban.UrbanMissions;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.TreeSet;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.lwjgl.glfw.GLFW.*;

/**
 * One scripted Survival session of either world, frame by frame as {@link Game} plays it without
 * its window, that does what a tester's evening does: it is hurt, searches, talks, claims a
 * refuge, sleeps, dies, wakes, saves and loads. The player's place, the clock and who stands next to
 * them are staged; every outcome is the game's own. The same script on the same build always ends
 * in the same state, which the saves taken on the way ({@link #kept}) are compared by, together with
 * what no save holds ({@link #unsaved}).
 */
final class ScriptedPlay {
    static final long SEED = SurvivorWorldArena.SEED;
    static final float DT = 1f / 20f;

    final Game g = new Game();
    /** Every frame's needs, wounds and place, folded into one number. */
    long trace;
    /** The state at the script's stations, in order. */
    final List<byte[]> kept = new ArrayList<>();
    /**
     * At the same stations, what decides how the world goes on and is in no save: where every random
     * stream stands, which chunks exist and which settlements are registered.
     */
    final List<String> unsaved = new ArrayList<>();
    private final HotkeyRouter router = new HotkeyRouter(g);
    private final Path folder;

    /**
     * Starts a new world in slot 1, as NEW FRONTIER does, with autosave on.
     *
     * @param folder  where this session's saves go
     * @param prepare what is arranged before the world is made
     */
    ScriptedPlay(WorldKind kind, Path folder, Consumer<Game> prepare) {
        this.folder = folder;
        g.saves.useSlots(new SaveSlots(folder.resolve("saves")));
        g.saves.autosave().permit(true);
        prepare.accept(g);
        g.newWorld(SEED, true, kind, GameMode.SURVIVAL);
        assertTrue(g.saves.startIn(1), "the new world's first save");
        g.appState = Game.AppState.PLAYING;
        play(1);
    }

    /** The whole script of the world the session was started in. */
    ScriptedPlay perform() {
        if (g.world.isUrban()) {
            city();
        } else {
            wilderness();
        }
        return this;
    }

    // ------------------------------------------------------------------
    // The frame and the keys
    // ------------------------------------------------------------------

    /** One frame in the order of {@link Game}'s own, with its death card's timer. */
    void frame() {
        if (g.appState == Game.AppState.DEATH) {
            g.deathTimer -= DT;
            if (g.deathTimer <= 0) {
                g.respawn();
                g.appState = Game.AppState.PLAYING;
            }
        } else if (g.appState == Game.AppState.PLAYING) {
            router.update();
        }
        g.playStep(DT, DT);
        g.world.ensureChunks((int) g.player.pos.x, (int) g.player.pos.z, 4, 2);
        g.input.endFrame();
        Player p = g.player;
        trace = 31 * trace + Objects.hash(p.health, p.hunger, p.thirst, p.bodyTemp, p.fatigue, p.pos, p.vel,
                p.harmEvents, p.lastHitByPlayer, p.afflictions.size(), g.entities.npcs.size(), g.appState.ordinal());
    }

    void play(float seconds) {
        for (float t = 0; t < seconds; t += DT) {
            frame();
        }
    }

    void press(int key) {
        g.input.onKey(key, GLFW_PRESS);
        frame();
        g.input.onKey(key, GLFW_RELEASE);
    }

    private void until(String what, float seconds, java.util.function.BooleanSupplier done) {
        for (float t = 0; !done.getAsBoolean(); t += DT) {
            assertTrue(t < seconds, "never " + what + "; the log ends " + g.eventLog.recent(5));
            frame();
        }
    }

    private void keep() {
        unsaved.add(unsaved(g));
        kept.add(SessionSave.bytes(g, folder.resolve("kept.sav")));
    }

    static String unsaved(Game g) {
        return "streams " + SimulationStreams.peek(g)
                + "\nchunks " + new TreeSet<>(g.world.loadedChunks().stream().map(c -> World.key(c.cx, c.cz)).toList())
                + "\nsettlements " + new TreeSet<>(g.world.settlements.keySet());
    }

    /** Alone and unhurt, as a night or an autosave wants it. */
    private void calm() {
        g.entities.creatures.clear();
        for (Npc n : List.copyOf(g.entities.npcs)) {
            if (n.hostileToPlayer()) {
                g.entities.npcs.remove(n);
            }
        }
        g.player.afflictions.clear();
    }

    /** Moves the clock on to an hour of this day or the next. */
    private void waitFor(int hour) {
        g.time.advanceToNextHour(hour);
    }

    /** Sleeps where the player stands until something ends the night, then until the autosave is written. */
    private void night(boolean campBed) {
        calm();
        waitFor(22);
        g.player.fatigue = 80;
        g.startSleep(campBed);
        assertTrue(g.sleeping, "asleep: " + g.eventLog.recent(2));
        until("woke", 60, () -> !g.sleeping);
        calm();
        int written = g.saves.autosave().written();
        until("autosaved", 60, () -> g.saves.autosave().written() > written);
    }

    /** Falls to their death, lies there and wakes again. */
    private void fallToDeath() {
        g.player.pos.y += 45;
        g.player.onGround = false;
        until("died", 20, () -> g.appState == Game.AppState.DEATH);
        until("woke again", 10, () -> g.appState == Game.AppState.PLAYING && !g.player.dead);
        play(1);
    }

    // ------------------------------------------------------------------
    // The city
    // ------------------------------------------------------------------

    private void city() {
        // The nearest camp: hear of the relay and take a job.
        SurvivorSites.Site camp = SurvivorWorldArena.nearest(g, SurvivorSites.Kind.CAMP);
        SurvivorWorldArena.standAt(g, camp.entry());
        SurvivorWorldArena.slowTick(g);
        UrbanSite site = SurvivorWorldArena.site(g, camp);
        Npc speaker = site.resident(0).live;
        assertTrue(g.npcScreen.performSiteChoice(g, speaker, 9));
        frame();
        assertTrue(g.npcScreen.performSiteChoice(g, speaker, 10));
        assertEquals(UrbanMissions.Status.ACTIVE, g.world.urban.missions.missions().getFirst().status);
        frame();

        // An abandoned house: search a cupboard, interrupted once.
        BuildingPlan house = RefugeWorldArena.neighbour(g);
        BuildingPlan.Fixture cupboard = RefugeWorldArena.fixture(house, 0,
                f -> f.kind() == BuildingPlan.FixtureKind.CONTAINER);
        SurvivorWorldArena.standAt(g, cupboard.target());
        SurvivorWorldArena.pressF(g, cupboard.position());
        assertTrue(g.crateSearching(), "the cupboard is searched");
        play(0.5f);
        press(GLFW_KEY_F);
        assertEquals(Game.UiMode.NONE, g.uiMode);
        SurvivorWorldArena.pressF(g, cupboard.position());
        until("found out", 30, () -> !g.crateSearching());
        for (int slot = 0; g.openCrate != null && slot < g.openCrate.size(); slot++) {
            g.transferCrateItemToPlayer(slot);
        }
        press(GLFW_KEY_ESCAPE);

        // Something in the house.
        Npc body = g.entities.spawnNpc(g.world, "Veilbound", g.player.pos.x, g.player.pos.y, g.player.pos.z - 1);
        body.archetype = NpcArchetype.VEILBOUND;
        body.health = body.maxHealth = body.archetype.maxHealth;
        body.yaw = 180;
        int harm = g.player.harmEvents;
        until("struck", 20, () -> g.player.harmEvents > harm + 1);
        body.hurt(500, true);
        play(3);
        keep();

        // Upstairs: a bed to claim and a night in it.
        calm();
        BuildingPlan.Fixture bed = RefugeWorldArena.fixture(house, 1, f -> f.block() == BlockType.CAMP_BED);
        SurvivorWorldArena.standAt(g, bed.target());
        g.player.crouching = true;
        SurvivorWorldArena.pressF(g, bed.position());
        assertEquals(2, g.world.urban.refuges.size(), "claimed: " + g.eventLog.recent(2));
        g.player.crouching = false;
        play(12);
        night(true);
        keep();

        // A saved morning, a bad fall, and the morning again.
        waitFor(9);
        press(GLFW_KEY_F5);
        fallToDeath();
        keep();
        press(GLFW_KEY_F9);
        assertFalse(g.player.dead);
        play(2);
        keep();
        hungerAndThirst();
        keep();
    }

    // ------------------------------------------------------------------
    // The wilderness
    // ------------------------------------------------------------------

    private void wilderness() {
        // The camp's own crate, twice.
        Vec3i camp = g.world.campPos;
        Vec3i crate = null;
        for (int dx = -2; dx <= 2 && crate == null; dx++) {
            for (int dz = -2; dz <= 2 && crate == null; dz++) {
                Vec3i p = camp.offset(dx, 0, dz);
                if (g.world.getBlock(p.x(), p.y(), p.z()) == BlockType.CRATE) {
                    crate = p;
                }
            }
        }
        assertNotNull(crate, "the camp has a crate");
        SurvivorWorldArena.standAt(g, crate.offset(1, 0, 0));
        for (int i = 0; i < 2; i++) {
            assertTrue(g.openCrateAt(crate));
            play(0.5f);
            press(GLFW_KEY_ESCAPE);
        }

        // A job, and the beacon's first two steps.
        g.faction.makeQuestOfferAvailable();
        assertNotNull(g.faction.offerQuest(g, "Someone Named"));
        frame();
        placeBeacon();

        // Back at the crash site: a wolf in the dark, and a blast.
        calm();
        g.player.pos.set(g.spawnPos);
        waitFor(22);
        Creature wolf = g.entities.spawnCreature(g.world, Creature.CreatureType.WOLF,
                g.player.pos.x + 1, g.player.pos.y, g.player.pos.z);
        wolf.hunger = 90;
        int harm = g.player.harmEvents;
        until("bitten", 20, () -> g.player.harmEvents > harm);
        wolf.hurt(500, true);
        g.explosions.explode(g, g.player.pos.x + 3, g.player.pos.y + 1, g.player.pos.z, 2, 20, 0, false);
        play(3);
        keep();

        night(false);
        keep();
        press(GLFW_KEY_F5);
        fallToDeath();
        keep();
        press(GLFW_KEY_F9);
        play(2);
        keep();
        hungerAndThirst();
        keep();
    }

    private void placeBeacon() {
        g.player.hotbarSel = 0;
        g.player.inventory.set(0, new ItemStack(ItemType.BEACON_FRAME, 1));
        g.player.inventory.set(1, new ItemStack(ItemType.SIGNAL_CRYSTAL, 1));
        int x = (int) g.player.pos.x + 3, z = (int) g.player.pos.z + 3, y = g.world.surfaceHeight(x, z) + 1;
        assertTrue(g.placeSelectedBlockAt(x, y, z), "the beacon stands");
        frame();
        assertTrue(g.interactWithBlockAt(new Vec3i(x, y, z)));
        assertEquals(1, g.world.beaconStage);
        frame();
    }

    /** Starves in the open until two drains meet a wound and one of them is the last. */
    private void hungerAndThirst() {
        calm();
        g.player.hunger = g.player.thirst = 0;
        g.player.health = 4;
        g.player.addAffliction(com.veylon.entity.Affliction.BLEEDING, 60);
        until("died of it", 20, () -> g.appState == Game.AppState.DEATH);
        until("woke again", 10, () -> g.appState == Game.AppState.PLAYING && !g.player.dead);
        play(1);
    }
}
