package com.veylon;

import com.veylon.entity.Affliction;
import com.veylon.entity.Creature;
import com.veylon.simulation.ShelterSystem;

import java.util.Random;

/**
 * Sleeping: whether the player may, how restful it is, and what wakes them.
 *
 * <p>Sleep quality is scored once when it starts, from shelter coverage, bed
 * type, nearby fire, wetness and cold. That score then drives fatigue recovery,
 * whether body temperature keeps falling, and the odds of waking up ill — so a
 * bad camp is punished across the whole night rather than at a single check.
 *
 * <p>{@code sleeping} and {@code sleepFade} stay on {@link Game} because the
 * renderer reads them to drive the screen fade.
 *
 * <p>In a claimed refuge of a city (urban milestone 18) the refuge's exposure is
 * read as sleep begins ({@link RefugeSystem#settleForNight}): shut tight with no light showing it
 * rests better, and an exposed one may draw a real infected body that wakes the sleeper early.
 * A refuge shut tight also keeps out a hostile body beyond its building's walls, which elsewhere
 * keeps a city sleeper awake within twelve blocks.
 */
final class SleepSystem {

    /** Predators within this radius make sleeping impossible. */
    private static final float PREDATOR_WATCH_RADIUS = 12f;
    private static final float NIGHT_START_HOUR = 19f;
    private static final float NIGHT_END_HOUR = 5f;
    /** Daytime naps need at least this much fatigue. */
    private static final float MIN_DAYTIME_FATIGUE = 55f;

    // Sleep quality scoring.
    private static final float BASE_QUALITY = 0.35f;
    private static final float FULL_COVERAGE_BONUS = 0.3f;
    private static final float CAMP_BED_BONUS = 0.2f;
    private static final float NEARBY_FIRE_BONUS = 0.15f;
    /** Fire heat in degrees that counts as "beside a fire". */
    private static final float FIRE_HEAT_MIN = 3f;
    private static final float WET_PENALTY = 0.25f;
    private static final float WET_THRESHOLD = 0.5f;
    private static final float FREEZING_PENALTY = 0.2f;
    private static final float FREEZING_ENV_TEMP = 0f;
    private static final float MIN_QUALITY = 0.1f;
    /** Quality above which the player settles down comfortably. */
    private static final float COMFORTABLE_QUALITY = 0.7f;
    /** Quality below which the night is miserable and can cause sickness. */
    private static final float MISERABLE_QUALITY = 0.4f;
    /** Urban milestone 18: a claimed refuge shut tight, with no light showing, rests better. */
    static final float SHUT_TIGHT_BONUS = 0.1f;

    // While asleep.
    private static final float FADE_PER_SECOND = 1.5f;
    /** In-game minutes that pass per real second of sleep. */
    private static final float MINUTES_PER_SECOND = 170f;
    private static final float FATIGUE_RECOVERY_PER_SECOND = 9f;
    private static final float SLEEP_HUNGER_DRAIN_PER_SECOND = 0.10f;
    private static final float SLEEP_THIRST_DRAIN_PER_SECOND = 0.14f;
    /** Degrees lost per second when the night is miserable. */
    private static final float POOR_SLEEP_TEMP_LOSS_PER_SECOND = 0.25f;

    // Waking.
    private static final float WAKE_HOUR_MIN = 5.5f;
    private static final float WAKE_HOUR_MAX = 9f;
    /** In-game minutes before a morning wake-up is allowed. */
    private static final float MIN_SLEEP_MINUTES = 90f;
    /** In-game minutes after which full rest ends the night. */
    private static final float RESTED_SLEEP_MINUTES = 120f;
    private static final float FULLY_RESTED_FATIGUE = 1f;
    /** Damage flash above which the player is judged to be under attack. */
    private static final float ATTACKED_DAMAGE_FLASH = 0.5f;
    private static final double POOR_SLEEP_SICKNESS_CHANCE = 0.45;
    private static final float SICKNESS_SECONDS = 150f;

    private final Game game;
    /** The wake-up sickness roll; reseeded per world by {@code Game.reseedSimulation}. */
    private final Random rng = new Random();
    private float sleepQuality;
    private float sleptMinutes;
    /** The game minute something drawn to an exposed refuge wakes the sleeper, or -1. */
    private double disturbAt = -1;

    void setRandomSeed(long seed) {
        rng.setSeed(seed);
    }

    SleepSystem(Game game) {
        this.game = game;
    }

    /** Attempts to begin sleeping; logs the reason and does nothing when refused. */
    void startSleep(boolean campBed) {
        if (game.world.isUrban()) {
            int x = (int) Math.floor(game.player.pos.x), y = (int) Math.floor(game.player.pos.y);
            int z = (int) Math.floor(game.player.pos.z);
            if (!game.world.isColumnLoaded(x, z) || !game.world.getBlock(x, y - 1, z).solid) {
                game.log("Find a loaded, supported floor before resting.");
                return;
            }
            for (var npc : game.entities.npcs) {
                // A claimed refuge shut tight keeps out a body beyond its building's walls.
                if (!npc.dead && npc.hostileToPlayer()
                        && npc.distSqTo(game.player.pos.x, game.player.pos.y, game.player.pos.z) < 144
                        && !game.refuges.keepsOut(npc)) {
                    game.log(npc.infected() ? "Something infected is too close to sleep safely."
                            : "A hostile survivor is too close to sleep safely.");
                    return;
                }
            }
        }
        if (game.combustion.isBurning(game.player)) {
            // Sleep fast-forwards the night but not a fire, which would burn on unseen.
            game.log("You can't sleep while you're on fire!");
            return;
        }
        if (game.daylightFrozen()) {
            // Sleeping fast-forwards the very clock the control is holding (R25).
            game.log("The daylight cycle is frozen - unfreeze it in [T] World controls to sleep.");
            return;
        }
        Creature threat = game.entities.nearestCreature(game.player.pos.x, game.player.pos.y,
                game.player.pos.z, PREDATOR_WATCH_RADIUS, c -> c.type.predator);
        if (threat != null) {
            game.log("Too dangerous to sleep - a predator prowls nearby!");
            return;
        }
        boolean night = game.time.hourF() >= NIGHT_START_HOUR
                || game.time.hourF() < NIGHT_END_HOUR;
        if (!night && game.player.fatigue < MIN_DAYTIME_FATIGUE) {
            game.log("You aren't tired enough to sleep (wait for night or fatigue "
                    + (int) MIN_DAYTIME_FATIGUE + "+).");
            return;
        }
        // A claimed refuge's exposure decides what the night draws (milestone 18).
        RefugeSystem.Night refuge = game.refuges.settleForNight();
        sleepQuality = scoreSleepQuality(campBed);
        if (refuge != null && refuge.shutTight()) {
            sleepQuality = Math.min(1f, sleepQuality + SHUT_TIGHT_BONUS);
        }
        disturbAt = refuge == null || refuge.drawn() == null ? -1 : refuge.wakeMinute();
        game.sleeping = true;
        sleptMinutes = 0;
        game.audio.playSleep();
        game.log("You settle down to sleep"
                + (sleepQuality > COMFORTABLE_QUALITY ? " comfortably."
                : (sleepQuality < MISERABLE_QUALITY ? " - cold, wet and uneasy." : ".")));
        if (refuge != null) {
            game.log(refuge.shutTight() ? "Your refuge is shut tight."
                    : "Your refuge: " + RefugeSystem.exposureLine(refuge.exposure(), refuge.light()) + ".");
        }
        game.saves.playtest().slept(campBed, sleepQuality, refuge == null ? PlaytestFormat.Refuge.NONE
                : refuge.shutTight() ? PlaytestFormat.Refuge.TIGHT : PlaytestFormat.Refuge.EXPOSED);
    }

    /** The quality the current sleep was scored at. */
    float quality() {
        return sleepQuality;
    }

    /** Scores the resting conditions once, at the moment sleep begins. */
    private float scoreSleepQuality(boolean campBed) {
        ShelterSystem.Shelter sh = ShelterSystem.evaluate(game.world,
                game.player.pos.x, game.player.pos.y, game.player.pos.z);
        float quality = BASE_QUALITY;
        quality += sh.coverage() * FULL_COVERAGE_BONUS;
        if (campBed) {
            quality += CAMP_BED_BONUS;
        }
        if (game.player.nearFireHeat(game) > FIRE_HEAT_MIN) {
            quality += NEARBY_FIRE_BONUS;
        }
        if (game.player.wetness > WET_THRESHOLD) {
            quality -= WET_PENALTY;
        }
        if (game.player.envTemp < FREEZING_ENV_TEMP) {
            quality -= FREEZING_PENALTY;
        }
        return Math.max(MIN_QUALITY, Math.min(1f, quality));
    }

    /** Advances an active sleep, fast-forwarding the clock and needs. */
    void tickSleep(float dt) {
        game.sleepFade = Math.min(1f, game.sleepFade + dt * FADE_PER_SECOND);
        float minutes = dt * MINUTES_PER_SECOND;
        game.time.totalMinutes += minutes;
        sleptMinutes += minutes;

        if (game.player.abilities.invulnerable()) {
            game.player.restoreCreativeBody();
        } else {
            // Reduced needs while asleep, faster fatigue recovery with quality.
            game.player.fatigue = Math.max(0,
                    game.player.fatigue - dt * FATIGUE_RECOVERY_PER_SECOND * sleepQuality);
            game.player.hunger = Math.max(0,
                    game.player.hunger - dt * SLEEP_HUNGER_DRAIN_PER_SECOND);
            game.player.thirst = Math.max(0,
                    game.player.thirst - dt * SLEEP_THIRST_DRAIN_PER_SECOND);
            if (sleepQuality < MISERABLE_QUALITY) {
                game.player.bodyTemp -= dt * POOR_SLEEP_TEMP_LOSS_PER_SECOND;
            }
        }

        boolean morning = game.time.hourF() >= WAKE_HOUR_MIN && game.time.hourF() < WAKE_HOUR_MAX
                && sleptMinutes > MIN_SLEEP_MINUTES;
        boolean rested = game.player.fatigue <= FULLY_RESTED_FATIGUE
                && sleptMinutes > RESTED_SLEEP_MINUTES;
        boolean attacked = game.player.damageFlash > ATTACKED_DAMAGE_FLASH;
        // A fire wakes the sleeper even in afterburn, whose flash stays below that line.
        boolean burning = game.combustion.isBurning(game.player);
        boolean disturbed = disturbAt >= 0 && game.time.totalMinutes >= disturbAt;
        if (morning || rested || attacked || burning || disturbed) {
            wake(attacked, burning, disturbed);
        }
    }

    /** Escape: the sleeper gets up before the night is over. */
    void wakeEarly() {
        game.saves.playtest().woke(PlaytestFormat.Woke.EARLY);
        game.sleeping = false;
        disturbAt = -1;
        game.log("You wake up early.");
        game.saves.autosave().request(Autosave.Trigger.WAKE);
    }

    /** Every waking asks for an autosave (milestone 05), which waits until the moment is safe. */
    private void wake(boolean attacked, boolean burning, boolean disturbed) {
        game.saves.playtest().woke(burning ? PlaytestFormat.Woke.FIRE : attacked ? PlaytestFormat.Woke.ATTACKED
                : disturbed ? PlaytestFormat.Woke.DISTURBED : PlaytestFormat.Woke.RESTED);
        game.sleeping = false;
        disturbAt = -1;
        game.saves.autosave().request(Autosave.Trigger.WAKE);
        if (burning) {
            game.log("You wake up on fire!");
            return;
        }
        if (attacked) {
            game.log("You are attacked in your sleep!");
            return;
        }
        if (disturbed) {
            game.log("You wake with a start: something out there has found your refuge.");
            return;
        }
        game.log("You wake after " + (int) (sleptMinutes / 60f * 10) / 10f + " hours. Fatigue "
                + (int) game.player.fatigue + ".");
        if (!game.player.abilities.invulnerable() && sleepQuality < MISERABLE_QUALITY
                && rng.nextFloat() < POOR_SLEEP_SICKNESS_CHANCE) {
            game.player.addAffliction(Affliction.SICKNESS, SICKNESS_SECONDS);
            game.log("That miserable night left you SICK. Sleep warm, dry and sheltered.");
        }
    }
}
