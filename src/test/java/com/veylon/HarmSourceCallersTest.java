package com.veylon;

import com.veylon.ai.CreatureAI;
import com.veylon.ai.NpcAI;
import com.veylon.combat.WeaponRegistry;
import com.veylon.entity.Affliction;
import com.veylon.entity.CombustionSource;
import com.veylon.entity.Creature;
import com.veylon.entity.GameMode;
import com.veylon.entity.HarmSource;
import com.veylon.entity.HarmTally;
import com.veylon.entity.Npc;
import com.veylon.entity.PlayerMovementSystem;
import com.veylon.item.ItemType;
import com.veylon.settlement.HumanFaction;
import com.veylon.settlement.NpcArchetype;
import com.veylon.settlement.Settlement;
import com.veylon.settlement.SettlementType;
import com.veylon.settlement.UrbanSite;
import com.veylon.util.Vec3i;
import com.veylon.world.WorldKind;
import com.veylon.world.urban.CompoundSites;
import com.veylon.world.urban.SurvivorSites;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.EnumSet;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Every way the game takes health from the player names its {@link HarmSource}, through the code
 * that really does it: the sums of {@link HarmTally} are the health that went, the fatal source is
 * the one that took the last of it, and a Creative body, which loses nothing, sums nothing.
 */
class HarmSourceCallersTest {

    private static final float DT = 0.05f;

    /** Starts the count: a hurt body does not heal in the middle of it, and nothing drains it yet. */
    private static Game ready(Game g) {
        g.appState = Game.AppState.PLAYING;
        g.player.hunger = g.player.thirst = 50;
        g.player.harm.clear();
        return g;
    }

    /** A world in which {@code source} has just done its worst, by its own production path. */
    private static Game suffer(HarmSource source, GameMode mode) {
        return switch (source) {
            case FALL -> {
                Game g = ready(CreativeTestArena.create(mode));
                g.player.pos.y = 50;
                g.player.onGround = false;
                var movement = new PlayerMovementSystem();
                var command = new PlayerMovementSystem.Command();
                var result = new PlayerMovementSystem.FrameResult();
                for (int i = 0; i < 100 && !g.player.onGround; i++) {
                    movement.update(g.player, g.world, command, DT, result);
                }
                g.player.tickNeeds(g, DT);
                yield g;
            }
            case FIRE -> {
                Game g = ready(CreativeTestArena.create(mode));
                g.combustion.ignite(g, g.player, CombustionSource.DIRECT_HIT, 1, false, 0, 310.5f, 41, 310.5f);
                for (int i = 0; i < 10; i++) {
                    g.combustion.fastTick(g, DT);
                }
                yield g;
            }
            case BLAST -> {
                Game g = ready(CreativeTestArena.create(mode));
                g.explosions.explode(g, 311.5f, 41, 310.5f, 2, 30, 0, false);
                yield g;
            }
            case ARROW, BULLET -> {
                Game g = ready(CreativeTestArena.create(mode));
                Npc shooter = g.entities.spawnNpc(g.world, "Shooter", 314.5f, 40, 310.5f);
                boolean arrow = source == HarmSource.ARROW;
                g.projectiles.fire(g, shooter, false, 313.5f, 41, 310.5f, -1, 0, 0,
                        WeaponRegistry.byId(arrow ? "primitive_bow" : "musket"), arrow ? ItemType.ARROW : null);
                for (int i = 0; i < 20; i++) {
                    g.projectiles.update(g, 0.01f);
                }
                yield g;
            }
            case GLASS -> {
                UrbanFixtureArena arena = UrbanFixtureArena.create(mode);
                Vec3i pane = arena.house.secondWindow();
                arena.standAt(new Vec3i(pane.x(), pane.y() - 1, pane.z() - 2));
                Game g = ready(arena.game);
                assertTrue(g.completePlayerBlockBreak(pane));
                yield g;
            }
            case VEILBOUND, BREACHER -> {
                UrbanFixtureArena arena = UrbanFixtureArena.create(mode);
                Vec3i room = arena.house.westRoom();
                Game g = ready(arena.game);
                NpcArchetype body = source == HarmSource.VEILBOUND ? NpcArchetype.VEILBOUND : NpcArchetype.BREACHER;
                Npc n = g.entities.spawnNpc(g.world, body.displayName, room.x() + .5f, room.y(), room.z() + .5f);
                n.archetype = body;
                n.health = n.maxHealth = body.maxHealth;
                n.yaw = 90;
                arena.standAt(room.offset(1, 0, 0));
                for (int i = 0; i < 40; i++) {
                    g.entities.fastTick(g, DT);
                }
                yield g;
            }
            case VEILMAW -> {
                Game g = ready(EcologyArena.create(1502));
                g.switchGameMode(mode);
                EcologyArena.veilmaw(g);
                float x = EcologyArena.REST.x() + 2.7f, z = EcologyArena.REST.z() + 0.5f;
                EcologyArena.stand(g, x, z);
                g.emitPlayerFootstepNoise(false, false);
                EcologyArena.hold(g, x, z, 6);
                yield g;
            }
            case ASHWOLF, THORNHORN, GLOOMSTALKER -> {
                Game g = ready(CreativeTestArena.create(mode));
                g.time.totalMinutes = 0;
                Creature c = g.entities.spawnCreature(g.world, switch (source) {
                    case ASHWOLF -> Creature.CreatureType.WOLF;
                    case THORNHORN -> Creature.CreatureType.THORNHORN;
                    default -> Creature.CreatureType.STALKER;
                }, 311.5f, 40.001f, 310.5f);
                c.hunger = 80;
                if (source == HarmSource.THORNHORN) {
                    c.health -= 1;
                    c.fear = 1;
                }
                for (int i = 0; i < 20; i++) {
                    CreatureAI.update(g, c, DT);
                }
                yield g;
            }
            case PEOPLE -> raided(mode);
            case STARVATION -> needs(mode, g -> g.player.hunger = 0);
            case DEHYDRATION -> needs(mode, g -> g.player.thirst = 0);
            case COLD -> needs(mode, g -> g.player.bodyTemp = 25);
            case HEAT -> needs(mode, g -> g.player.bodyTemp = 44);
            case BLEEDING, INFECTION, BURN, FOOD_POISONING, SICKNESS, SMOKE ->
                    needs(mode, g -> g.player.addAffliction(Affliction.valueOf(source.name()), 60));
            case UNKNOWN -> {
                Game g = ready(CreativeTestArena.create(mode));
                g.player.hurt(5, false);
                yield g;
            }
        };
    }

    private static Game needs(GameMode mode, java.util.function.Consumer<Game> state) {
        Game g = ready(CreativeTestArena.create(mode));
        state.accept(g);
        for (int i = 0; i < 20; i++) {
            g.player.tickNeeds(g, DT);
        }
        return g;
    }

    private static float total(HarmTally harm) {
        float sum = 0;
        for (HarmSource s : HarmSource.values()) {
            sum += harm.of(s);
        }
        return sum;
    }

    /**
     * No source but the staged one, the bleeding a wound may open and the sickness a Veilmaw's sting
     * may leave; what went is what was summed.
     */
    private static void assertSuffered(Game g, HarmSource source) {
        HarmTally harm = g.player.harm;
        assertTrue(harm.of(source) > 0, source + " is named by its own caller");
        assertEquals(g.player.maxHealth - g.player.health, total(harm), 1e-3f, source + ": the sums are the health lost");
        for (HarmSource other : HarmSource.values()) {
            boolean follows = other == HarmSource.BLEEDING
                    || other == HarmSource.SICKNESS && source == HarmSource.VEILMAW;
            if (other != source && !follows) {
                assertEquals(0f, harm.of(other), other + " did nothing here");
            }
        }
    }

    @ParameterizedTest
    @EnumSource(HarmSource.class)
    void everySourceIsNamedWhereItTakesHealthAndTheSumIsWhatWasLost(HarmSource source) {
        assertSuffered(suffer(source, GameMode.SURVIVAL), source);
    }

    @ParameterizedTest
    @EnumSource(HarmSource.class)
    void aCreativeBodyLosesNothingAndSumsNothing(HarmSource source) {
        Game g = suffer(source, GameMode.CREATIVE);
        assertEquals(g.player.maxHealth, g.player.health);
        assertEquals(0f, total(g.player.harm), source + " in Creative");
        assertSame(HarmSource.UNKNOWN, g.player.harm.fatal());
    }

    @Test
    void everyAfflictionThatDrainsHasItsSource() {
        for (Affliction a : EnumSet.complementOf(EnumSet.of(Affliction.SPRAIN))) {
            assertNotNull(HarmSource.valueOf(a.name()));
        }
    }

    // ------------------------------------------------------------------
    // People
    // ------------------------------------------------------------------

    private static Game raided(GameMode mode) {
        Game g = ready(CreativeTestArena.create(mode));
        Npc raider = g.entities.spawnNpc(g.world, "Attacker", 311.5f, 40.001f, 310.5f);
        raider.raider = true;
        raider.leaveTimer = 60;
        for (int i = 0; i < 10; i++) {
            NpcAI.update(g, raider, DT);
        }
        return g;
    }

    @Test
    void peopleAreOneSourceWithTheRoleOfWhoeverStruck() {
        Game g = raided(GameMode.SURVIVAL);
        assertSuffered(g, HarmSource.PEOPLE);
        assertEquals(g.player.harm.of(HarmSource.PEOPLE), g.player.harm.of(NpcArchetype.SCAVENGER));

        // A person of the crash site's camp has no role.
        g = ready(CreativeTestArena.create(GameMode.SURVIVAL));
        Npc camper = g.entities.spawnNpc(g.world, "Attacker", 311.5f, 40.001f, 310.5f);
        camper.faction = g.faction;
        g.faction.hostile = true;
        for (int i = 0; i < 10; i++) {
            NpcAI.update(g, camper, DT);
        }
        assertSuffered(g, HarmSource.PEOPLE);
        for (NpcArchetype role : NpcArchetype.values()) {
            assertEquals(0f, g.player.harm.of(role));
        }

        // A settlement's.
        g = ready(CreativeTestArena.create(GameMode.SURVIVAL));
        Npc brute = g.entities.spawnNpc(g.world, "Attacker", 311.5f, 40.001f, 310.5f);
        long id = Settlement.packId(700, 700);
        Settlement fort = new Settlement(id, 700, 700, SettlementType.FORT, new Vec3i(320, 40, 310),
                HumanFaction.HEADHUNTERS, Settlement.Alignment.HOSTILE);
        g.world.settlements.put(id, fort);
        brute.archetype = NpcArchetype.BRUTE;
        brute.settlementId = id;
        brute.residentIndex = 0;
        Settlement.Resident resident = new Settlement.Resident("Attacker", NpcArchetype.BRUTE);
        resident.live = brute;
        fort.residents.add(resident);
        brute.lastKnown.set(g.player.pos);
        brute.lastKnownAge = 0;
        for (int i = 0; i < 10; i++) {
            NpcAI.update(g, brute, DT);
        }
        assertSuffered(g, HarmSource.PEOPLE);
        assertEquals(g.player.harm.of(HarmSource.PEOPLE), g.player.harm.of(NpcArchetype.BRUTE));
    }

    @Test
    void theCitysPeopleAreNamedToo() {
        // A camp turned hostile: its lookout.
        Game g = SurvivorWorldArena.session(SurvivorWorldArena.SEED, GameMode.SURVIVAL);
        SurvivorSites.Site camp = SurvivorWorldArena.nearest(g, SurvivorSites.Kind.CAMP);
        SurvivorWorldArena.standAt(g, camp.entry());
        SurvivorWorldArena.slowTick(g);
        UrbanSite site = SurvivorWorldArena.site(g, camp);
        g.npcScreen.performAttack(g, site.resident(1).live);
        g.npcScreen.performAttack(g, site.resident(1).live);
        assertTrue(site.hostile());
        NpcArchetype role = site.resident(0).live.archetype;
        SurvivorWorldArena.standAt(g, camp.post());
        ready(g);
        for (int i = 0; i < 200 && g.player.harm.of(HarmSource.PEOPLE) == 0; i++) {
            g.advanceWorld(SurvivorWorldArena.DT);
        }
        assertTrue(g.player.harm.of(role) > 0, "struck by the " + role);
        assertSuffered(g, HarmSource.PEOPLE);

        // A stronghold's guards, driving an intruder out.
        g = SurvivorWorldArena.session(SurvivorWorldArena.SEED, GameMode.SURVIVAL);
        CompoundSites.Compound wardens = CompoundWorldArena.nearest(g, SurvivorSites.Kind.STRONGHOLD);
        CompoundWorldArena.setClock(g, 12 * 60);
        CompoundWorldArena.standFacing(g, wardens, CompoundWorldArena.street(wardens, 8), wardens.gate().outside());
        SurvivorWorldArena.slowTick(g);
        CompoundWorldArena.standFacing(g, wardens.gate().laneInside(), wardens.site().anchor());
        ready(g);
        for (int i = 0; i < 25 * 20 && g.player.harm.of(HarmSource.PEOPLE) == 0; i++) {
            g.advanceWorld(SurvivorWorldArena.DT);
        }
        assertSuffered(g, HarmSource.PEOPLE);
        float byRole = 0;
        for (NpcArchetype r : NpcArchetype.values()) {
            byRole += g.player.harm.of(r);
        }
        assertEquals(g.player.harm.of(HarmSource.PEOPLE), byRole, 1e-4f, "every guard has a role");
    }

    // ------------------------------------------------------------------
    // The fatal source
    // ------------------------------------------------------------------

    @Test
    void aLethalBlastTakesWhatWasLeftAndIsTheCause() {
        Game g = ready(CreativeTestArena.create(GameMode.SURVIVAL));
        g.player.health = 30;
        g.explosions.explode(g, 310.5f, 41, 310.5f, 2, 30, 0, false, true);
        assertTrue(g.player.dead);
        assertEquals(30f, g.player.harm.of(HarmSource.BLAST), 1e-4f, "no more than there was");
        assertSame(HarmSource.BLAST, g.player.harm.fatal());
    }

    @Test
    void ofTwoDrainsInOneTickTheOneThatTookTheLastHealthIsTheCause() {
        // Starvation comes first in the tick and leaves nothing; thirst and a wound find a dead body.
        Game g = dying(0.02f);
        assertSame(HarmSource.STARVATION, g.player.harm.fatal());
        assertEquals(0.02f, total(g.player.harm), 1e-6f);
        assertEquals(0f, g.player.harm.of(HarmSource.DEHYDRATION));
        // With a little more, hunger's share does not reach and thirst takes the rest.
        g = dying(0.05f);
        assertSame(HarmSource.DEHYDRATION, g.player.harm.fatal());
        assertEquals(0.05f, total(g.player.harm), 1e-6f);
        // And with more still, the wound does.
        g = dying(0.08f);
        assertSame(HarmSource.BLEEDING, g.player.harm.fatal());
        assertEquals(0.08f, total(g.player.harm), 1e-6f);
    }

    private static Game dying(float health) {
        Game g = ready(CreativeTestArena.create(GameMode.SURVIVAL));
        g.player.hunger = g.player.thirst = 0;
        g.player.addAffliction(Affliction.BLEEDING, 60);
        g.player.health = health;
        g.player.tickNeeds(g, DT);
        assertTrue(g.player.dead);
        g.player.tickNeeds(g, DT); // a dead body loses nothing more
        return g;
    }

    @Test
    void blowsAgainstADeadBodyAreNotCounted() {
        Game g = new Game();
        g.newWorld(20260731L, true, WorldKind.WILDERNESS);
        g.player.hurt(500, HarmSource.FIRE);
        g.player.hurtPhysical(g, 20, false, HarmSource.ASHWOLF);
        assertEquals(g.player.maxHealth, total(g.player.harm), 1e-3f);
        assertSame(HarmSource.FIRE, g.player.harm.fatal());
    }
}
