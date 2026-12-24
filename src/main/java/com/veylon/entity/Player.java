package com.veylon.entity;

import com.veylon.Game;
import com.veylon.item.EquipSlot;
import com.veylon.item.Inventory;
import com.veylon.item.ItemStack;
import com.veylon.item.ItemType;
import com.veylon.settlement.NpcArchetype;
import com.veylon.simulation.FireConstants;
import com.veylon.simulation.ShelterSystem;
import com.veylon.util.MathUtil;
import com.veylon.world.Biome;
import com.veylon.world.BlockType;
import com.veylon.world.World;
import com.veylon.world.urban.DistrictRules;
import com.veylon.world.urban.StreetNetwork;
import com.veylon.world.urban.UrbanDistrict;
import com.veylon.world.urban.UrbanPlaces;

import java.util.EnumMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static com.veylon.entity.PlayerConstants.*;

/** The player: physics body plus the full survival-needs simulation. */
public class Player extends Entity {

    public final PlayerAbilities abilities = new PlayerAbilities();

    public final Inventory inventory = new Inventory(INVENTORY_SLOTS);
    /** Worn gear, indexed by {@link EquipSlot#ordinal()}. */
    public final ItemStack[] equipment = new ItemStack[EquipSlot.values().length];
    public int hotbarSel;
    /** Discrete harm received (blows, falls, burns, blasts); over-time drains subtract health directly. */
    public int harmEvents;
    /** Health lost by source, for the playtest journal alone; nothing in the simulation reads it. */
    public final HarmTally harm = new HarmTally();

    public float hunger = MAX_NEED;
    public float thirst = MAX_NEED;
    public float stamina = MAX_NEED;
    public float bodyTemp = NORMAL_BODY_TEMP;
    public float fatigue = 0;
    public float wetness = 0;
    /** Nutrition balance 0..100: animal protein and plant vitamins. */
    public float protein = STARTING_NUTRITION;
    public float vitamins = STARTING_NUTRITION;

    /** Active medical conditions -> remaining seconds. */
    public final Map<Affliction, Float> afflictions = new EnumMap<>(Affliction.class);
    /** Blueprints decoded at a map table. */
    public final Set<String> blueprints = new HashSet<>();

    public boolean sprinting;
    public boolean crouching;
    /** Cached environment readings, updated each fast tick. */
    public float envTemp = STARTING_ENV_TEMP;
    public Biome biome = Biome.MEADOW;
    /** The city district underfoot (milestone 13); null beyond the city plan and in the wilderness. */
    public UrbanDistrict district;
    /** The district last announced or started in; a crossing is announced off the boundary avenue. */
    private UrbanDistrict announcedDistrict;
    /** The route place underfoot in a city (milestone 14); NONE in the wilderness. */
    public UrbanPlaces.Place place = UrbanPlaces.Place.NONE;
    private int placeX = Integer.MIN_VALUE, placeY, placeZ;
    public boolean exposedToSky = true;
    /** Cached shelter evaluation (refreshed on the medium tick). */
    public ShelterSystem.Shelter shelter = ShelterSystem.OPEN;

    /** How loud the player has recently been, 0..1 (sprinting, mining). */
    public float noise;
    /** How strongly the player smells of blood/meat, 0..1. */
    public float scent;
    /** Red-flash feedback for the HUD; decays each frame. */
    public float damageFlash;
    /** Smoke buildup 0..100 from enclosed fires and Basalt-depth fumaroles. */
    public float smokeExposure;
    /** Set by antiseptic: the current wound won't get infected when it closes. */
    public boolean woundClean;

    private float pendingFallDamage;
    /**
     * Seconds since the last Space press that did not toggle flight (R13).
     * Transient input state owned by PlayerMovementSystem: a new world builds a
     * new Player, so it never crosses worlds, and it is never saved.
     */
    float secondsSinceJumpTap = Float.POSITIVE_INFINITY;

    /**
     * Every roll that decides whether the player is wounded, sprained,
     * infected or made sick.
     *
     * <p>These used {@code Math.random()}, which meant the survival layer's
     * whole failure model was the one part of the simulation a world seed did
     * not reproduce. A bug report with a seed, a seeded QA capture and a fixed-
     * seed regression test all silently observed a different game from the one
     * being described. A player belongs to exactly one world, so seeding from
     * that world here is enough — there is no cross-world state to reset.
     */
    private final Random rng;

    public Player(World world) {
        super(world);
        width = BODY_WIDTH;
        height = BODY_HEIGHT;
        maxHealth = MAX_HEALTH;
        health = MAX_HEALTH;
        rng = new Random(world.seed ^ AFFLICTION_RNG_SALT);
    }

    public float eyeHeight() {
        return crouching ? EYE_HEIGHT_CROUCHED : EYE_HEIGHT_STANDING;
    }

    public ItemStack selected() {
        return inventory.get(hotbarSel);
    }

    public ItemStack equipped(EquipSlot slot) {
        return equipment[slot.ordinal()];
    }

    // ------------------------------------------------------------------
    // Derived gear stats
    // ------------------------------------------------------------------

    public float insulation() {
        float sum = 0;
        for (ItemStack s : equipment) {
            if (s != null) {
                sum += s.type.insulation;
            }
        }
        return sum;
    }

    public float wetResistance() {
        float sum = 0;
        for (ItemStack s : equipment) {
            if (s != null) {
                sum += s.type.wetResist;
            }
        }
        return Math.min(MAX_WET_RESISTANCE, sum);
    }

    public float armor() {
        float sum = 0;
        for (ItemStack s : equipment) {
            if (s != null) {
                sum += s.type.armor * s.durabilityFrac();
            }
        }
        return sum;
    }

    public float carryCapacity() {
        float cap = BASE_CARRY_CAPACITY;
        for (ItemStack s : equipment) {
            if (s != null) {
                cap += s.type.carryBonus;
            }
        }
        return cap;
    }

    public float carriedWeight() {
        float w = inventory.totalWeight();
        for (ItemStack s : equipment) {
            if (s != null) {
                w += s.type.weight * WORN_GEAR_WEIGHT_FRACTION;
            }
        }
        return w;
    }

    /** 0..1+ load factor; above 1 the player is overloaded. */
    public float encumbrance() {
        return carriedWeight() / carryCapacity();
    }

    /** Movement speed multiplier from load and injuries. */
    public float moveSpeedMul() {
        if (abilities.invulnerable()) return 1f;
        float mul = 1f;
        float enc = encumbrance();
        if (enc > 1f) {
            mul *= OVERLOADED_SPEED_MULT;
        } else if (enc > HEAVY_LOAD_ENCUMBRANCE) {
            mul *= HEAVY_LOAD_SPEED_MULT;
        }
        if (has(Affliction.SPRAIN)) {
            mul *= SPRAIN_SPEED_MULT;
        }
        if (fatigue > EXHAUSTED_FATIGUE) {
            mul *= EXHAUSTED_SPEED_MULT;
        }
        return mul;
    }

    public boolean canSprint() {
        return abilities.invulnerable() || stamina > SPRINT_MIN_STAMINA && hunger > SPRINT_MIN_HUNGER
                && !has(Affliction.SPRAIN) && encumbrance() <= 1f;
    }

    // ------------------------------------------------------------------
    // Afflictions
    // ------------------------------------------------------------------

    public boolean has(Affliction a) {
        return afflictions.containsKey(a);
    }

    public void addAffliction(Affliction a, float seconds) {
        if (abilities.invulnerable()) return;
        afflictions.merge(a, seconds, Math::max);
    }

    public void cure(Affliction a) {
        afflictions.remove(a);
    }

    /** Damage with armor applied from anything but a person; wears down worn gear. */
    public void hurtPhysical(Game g, float dmg, boolean canBleed, HarmSource source) {
        hurtPhysical(g, dmg, canBleed, source, null);
    }

    /**
     * Damage with armor applied; wears down worn gear.
     *
     * @param role the attacker's role when a person strikes, or null when it has none
     */
    public void hurtPhysical(Game g, float dmg, boolean canBleed, HarmSource source, NpcArchetype role) {
        if (abilities.invulnerable()) return;
        float reduced = Math.max(dmg * MIN_DAMAGE_FRACTION, dmg - armor());
        hurt(reduced, false, source, role);
        damageFlash = 1f;
        for (ItemStack s : equipment) {
            if (s != null && s.type.armor > 0 && s.type.hasDurability()) {
                s.durability -= ARMOR_DURABILITY_PER_HIT;
                if (s.durability <= 0) {
                    g.log("Your " + s.type.displayName + " is destroyed!");
                    equipment[s.type.equipSlot.ordinal()] = null;
                }
            }
        }
        if (canBleed && rng.nextDouble() < BLEED_CHANCE) {
            if (!has(Affliction.BLEEDING)) {
                g.log("You are BLEEDING! Bandage the wound before it festers.");
            }
            addAffliction(Affliction.BLEEDING,
                    BLEEDING_DURATION_MIN + rng.nextFloat() * BLEEDING_DURATION_RANGE);
            woundClean = false;
        }
    }

    @Override
    protected void onLanded(float fall) {
        pendingFallDamage = abilities.invulnerable() ? 0
                : (fall - FALL_SAFE_DISTANCE) * FALL_DAMAGE_PER_BLOCK;
    }

    /** Harm nobody names; the game itself always names one through the other forms. */
    @Override
    public void hurt(float dmg, boolean byPlayer) {
        hurt(dmg, byPlayer, HarmSource.UNKNOWN, null);
    }

    /** Direct environmental damage shares the same body gate as weapon damage. */
    public void hurt(float dmg, HarmSource source) {
        hurt(dmg, false, source, null);
    }

    private void hurt(float dmg, boolean byPlayer, HarmSource source, NpcArchetype role) {
        if (abilities.invulnerable()) return;
        if (!dead) {
            if (dmg > 0) harmEvents++;
            harm.add(source, role, health, dmg);
        }
        super.hurt(dmg, byPlayer);
    }

    /** {@link #killBy(boolean)} by a named source. */
    public void killBy(boolean byPlayer, HarmSource source) {
        hurt(health + 1f, byPlayer, source, null);
    }

    /** Over-time harm, which no armour and no gate stands before: the needs tick has asked already. */
    private void drain(HarmSource source, float amount) {
        harm.add(source, null, health, amount);
        health -= amount;
    }

    @Override
    public void knockback(float fromX, float fromZ, float strength) {
        if (!abilities.invulnerable()) super.knockback(fromX, fromZ, strength);
    }

    /** Restart fall accounting at an explicit mode or flight transition. */
    public void resetFallState() {
        fallDist = 0;
        pendingFallDamage = 0;
    }

    /** Restore the fixed Creative body without changing environment observations or items. */
    public void restoreCreativeBody() {
        health = maxHealth;
        dead = false;
        hunger = thirst = stamina = protein = vitamins = MAX_NEED;
        bodyTemp = NORMAL_BODY_TEMP;
        fatigue = wetness = smokeExposure = damageFlash = 0;
        afflictions.clear();
        woundClean = false;
        // A Creative body never dies, so it has no blast death to come apart from.
        clearBlastDeath();
        // Nor does it burn: a fire it carried into Creative is forgotten, not paused.
        combustion.clear();
        resetFallState();
    }

    /**
     * R11: the single predicate every AI perception and targeting site reads.
     * An imperceptible player still exists physically: collision, gates, chunk
     * streaming, settlement activation and reputation never consult it.
     */
    public boolean isPerceivableByAi() {
        return abilities.perceivableByAi();
    }

    // ------------------------------------------------------------------
    // Needs tick (20 Hz)
    // ------------------------------------------------------------------

    /** Survival needs update; called on the fast tick (20 Hz). */
    public void tickNeeds(Game g, float dt) {
        int bx = (int) Math.floor(pos.x), bz = (int) Math.floor(pos.z);
        biome = world.biomeAt(bx, bz);
        trackDistrict(g, bx, bz);
        trackPlace(g, bx, (int) Math.floor(pos.y + 0.01f), bz);
        envTemp = g.temperature.envTempAt(g, pos.x, pos.y, pos.z);
        exposedToSky = world.isSkyExposed(bx, (int) Math.floor(pos.y + SKY_EXPOSURE_EYE_OFFSET), bz);

        damageFlash = Math.max(0, damageFlash - DAMAGE_FLASH_DECAY_PER_SECOND * dt);
        noise = Math.max(0, noise - NOISE_DECAY_PER_SECOND * dt);
        if (!isPerceivableByAi()) {
            // R11: recent actions, carried meat and blood leave no trace to sense.
            noise = 0;
            scent = 0;
        }

        if (abilities.invulnerable()) {
            restoreCreativeBody();
            return;
        }
        if (dead) {
            // Up to ten fast ticks can follow a death within one frame before its
            // transition: a dead body neither heals nor keeps taking injury damage.
            return;
        }

        applyPendingFallDamage(g);
        tickHungerAndThirst(g, dt);
        tickStamina(dt);
        tickWetness(g, dt);
        tickBodyTemperature(g, dt);

        if (hunger <= 0) drain(HarmSource.STARVATION, STARVATION_DAMAGE_PER_SECOND * dt);
        if (thirst <= 0) drain(HarmSource.DEHYDRATION, DEHYDRATION_DAMAGE_PER_SECOND * dt);

        tickAfflictions(g, dt);
        updateScent();
        tickHealthRegen(dt);
        tickFatigue(g, dt);

        if (health <= 0 && !dead) {
            dead = true;
        }
        health = MathUtil.clamp(health, 0, maxHealth);
    }

    private void applyPendingFallDamage(Game g) {
        if (pendingFallDamage <= 0) {
            return;
        }
        hurtPhysical(g, pendingFallDamage, false, HarmSource.FALL);
        g.log("You hit the ground hard (-" + (int) pendingFallDamage + " HP)");
        g.audio.playHurt();
        if (pendingFallDamage > SPRAIN_DAMAGE_THRESHOLD && rng.nextDouble() < SPRAIN_CHANCE
                && !has(Affliction.SPRAIN)) {
            addAffliction(Affliction.SPRAIN,
                    SPRAIN_DURATION_MIN + rng.nextFloat() * SPRAIN_DURATION_RANGE);
            g.log("You SPRAINED your leg in the fall. Splint it or hobble.");
        }
        pendingFallDamage = 0;
    }

    private void tickHungerAndThirst(Game g, float dt) {
        float hungerRate = BASE_HUNGER_DRAIN_PER_SECOND
                + (sprinting ? SPRINT_HUNGER_DRAIN_PER_SECOND : 0f)
                + (encumbrance() > HEAVY_LOAD_ENCUMBRANCE
                        ? ENCUMBERED_HUNGER_DRAIN_PER_SECOND : 0f);
        hunger = Math.max(0, hunger - hungerRate * dt);

        float thirstRate = BASE_THIRST_DRAIN_PER_SECOND
                * (envTemp > HOT_WEATHER_TEMP ? HOT_WEATHER_THIRST_MULT : 1f)
                * g.events.thirstMul();
        if (has(Affliction.INFECTION) || has(Affliction.FOOD_POISONING)) {
            thirstRate *= ILLNESS_THIRST_MULT;
        }
        thirst = Math.max(0, thirst - thirstRate * dt);

        // Nutrition balance drains slowly; starving drains it faster.
        float nutriDrain = NUTRITION_DRAIN_PER_SECOND * dt
                * (hunger <= 0 ? STARVING_NUTRITION_MULT : 1f);
        protein = Math.max(0, protein - nutriDrain);
        vitamins = Math.max(0, vitamins - nutriDrain * VITAMIN_DRAIN_MULT);
    }

    /** Stamina regeneration; the drain happens in the movement code. */
    private void tickStamina(float dt) {
        if (sprinting) {
            return;
        }
        float regen = BASE_STAMINA_REGEN_PER_SECOND;
        if (hunger < LOW_HUNGER) regen *= LOW_HUNGER_REGEN_MULT;
        if (thirst < LOW_THIRST) regen *= LOW_THIRST_REGEN_MULT;
        if (bodyTemp < COLD_REGEN_BODY_TEMP) regen *= COLD_REGEN_MULT;
        if (protein < LOW_PROTEIN) regen *= LOW_PROTEIN_REGEN_MULT;
        if (has(Affliction.FOOD_POISONING) || has(Affliction.SICKNESS)) {
            regen *= ILLNESS_REGEN_MULT;
        }
        if (has(Affliction.BURN)) regen *= BURN_REGEN_MULT;
        if (has(Affliction.SMOKE)) regen *= SMOKE_REGEN_MULT;
        regen *= 1f - fatigue / FATIGUE_REGEN_DIVISOR;
        stamina = Math.min(maxStamina(), stamina + regen * dt);
    }

    /** Wetness: rain blocked partially by gear and shelter. */
    private void tickWetness(Game g, float dt) {
        if (inWater) {
            wetness = 1f;
        } else if (g.weather.isPrecip() && exposedToSky) {
            float gain = RAIN_WETNESS_PER_SECOND * g.weather.intensity()
                    * (1f - wetResistance())
                    * (1f - shelter.coverage() * SHELTER_RAIN_BLOCK);
            wetness = Math.min(1f, wetness + gain * dt);
        } else {
            float dry = BASE_DRY_PER_SECOND
                    + (envTemp > WARM_DRY_TEMP ? WARM_DRY_BONUS_PER_SECOND : 0f)
                    + (nearFireHeat(g) > FIRE_HEAT_THRESHOLD ? FIRE_DRY_BONUS_PER_SECOND : 0f);
            wetness = Math.max(0, wetness - dry * dt);
        }
    }

    /** Body temperature drifts toward an environment-driven target. */
    private void tickBodyTemperature(Game g, float dt) {
        float insul = insulation();
        float effectiveEnv = envTemp;
        if (envTemp < COLD_ENV_TEMP) {
            effectiveEnv += Math.min(insul * INSULATION_EFFECTIVENESS, COLD_ENV_TEMP - envTemp);
            // Wind chill in storms when not behind walls.
            if (g.weather.isStormy() && exposedToSky) {
                effectiveEnv -= STORM_WIND_CHILL * (1f - shelter.enclosure());
            }
        }
        float target = NORMAL_BODY_TEMP + (effectiveEnv - TEMP_NEUTRAL_ENV) * ENV_TEMP_INFLUENCE
                - wetness * WETNESS_CHILL
                * (effectiveEnv < COLD_ENV_TEMP ? 1f : WETNESS_CHILL_WARM_MULT);
        if (has(Affliction.INFECTION)) {
            target += FEVER_TEMP_RISE; // fever
        }
        bodyTemp = MathUtil.approach(bodyTemp, target,
                (TEMP_APPROACH_RATE + wetness * TEMP_APPROACH_WET_BONUS) * dt);
        bodyTemp = MathUtil.clamp(bodyTemp, MIN_BODY_TEMP, MAX_BODY_TEMP);

        if (bodyTemp < FREEZING_THRESHOLD) {
            drain(HarmSource.COLD, (FREEZING_THRESHOLD - bodyTemp) * FREEZING_DAMAGE_PER_DEGREE * dt);
        } else if (bodyTemp > OVERHEAT_THRESHOLD) {
            drain(HarmSource.HEAT, (bodyTemp - OVERHEAT_THRESHOLD) * OVERHEAT_DAMAGE_PER_DEGREE * dt);
            thirst = Math.max(0, thirst - OVERHEAT_THIRST_DRAIN_PER_SECOND * dt);
        }
    }

    /** Raw/spoiled meat carried and open wounds attract predators. */
    private void updateScent() {
        int meatCarried = inventory.count(ItemType.RAW_MEAT)
                + inventory.count(ItemType.SPOILED_MEAT);
        scent = Math.min(1f, meatCarried * SCENT_PER_MEAT
                + (has(Affliction.BLEEDING) ? BLEEDING_SCENT : 0f));
    }

    /** Slow regeneration when well fed, hydrated and uninjured. */
    private void tickHealthRegen(float dt) {
        boolean healthyEnough = !has(Affliction.BLEEDING) && !has(Affliction.INFECTION)
                && !has(Affliction.FOOD_POISONING);
        if (hunger > REGEN_MIN_HUNGER && thirst > REGEN_MIN_THIRST
                && bodyTemp > REGEN_MIN_BODY_TEMP && health < maxHealth && healthyEnough) {
            float regen = BASE_HEALTH_REGEN_PER_SECOND;
            if (protein > BALANCED_DIET_THRESHOLD && vitamins > BALANCED_DIET_THRESHOLD) {
                regen = BALANCED_DIET_REGEN_PER_SECOND; // balanced diet heals faster
            } else if (protein < POOR_DIET_THRESHOLD || vitamins < POOR_DIET_THRESHOLD) {
                regen = POOR_DIET_REGEN_PER_SECOND;
            }
            health = Math.min(maxHealth, health + regen * dt);
        }
    }

    private void tickFatigue(Game g, float dt) {
        boolean moving = Math.abs(vel.x) > MOVEMENT_EPSILON || Math.abs(vel.z) > MOVEMENT_EPSILON;
        fatigue += (moving ? MOVING_FATIGUE_PER_SECOND : IDLE_FATIGUE_PER_SECOND) * dt
                * (encumbrance() > 1f ? OVERLOADED_FATIGUE_MULT : 1f);
        if (nearFireHeat(g) > FIRE_HEAT_THRESHOLD && !moving) {
            fatigue -= FIRE_REST_RECOVERY_PER_SECOND * dt;
        }
        fatigue = MathUtil.clamp(fatigue, 0, MAX_FATIGUE);
    }

    private void tickAfflictions(Game g, float dt) {
        var it = afflictions.entrySet().iterator();
        boolean bleedEnded = false;
        // While the player is alight the flames are the only burn damage, so the
        // burn injury neither hurts nor heals until they are out (read from the
        // previous fast tick's fire, which runs after the needs).
        boolean aflame = combustion.burning();
        while (it.hasNext()) {
            var e = it.next();
            Affliction a = e.getKey();
            if (a == Affliction.BURN && aflame) {
                continue;
            }
            float left = e.getValue() - dt;
            switch (a) {
                case BLEEDING -> drain(HarmSource.BLEEDING, BLEEDING_DAMAGE_PER_SECOND * dt);
                case INFECTION -> drain(HarmSource.INFECTION, INFECTION_DAMAGE_PER_SECOND * dt);
                case BURN -> drain(HarmSource.BURN, BURN_DAMAGE_PER_SECOND * dt);
                case FOOD_POISONING -> {
                    drain(HarmSource.FOOD_POISONING, FOOD_POISONING_DAMAGE_PER_SECOND * dt);
                    hunger = Math.max(0, hunger - FOOD_POISONING_HUNGER_DRAIN_PER_SECOND * dt);
                }
                case SICKNESS -> drain(HarmSource.SICKNESS, SICKNESS_DAMAGE_PER_SECOND * dt);
                case SMOKE -> drain(HarmSource.SMOKE, SMOKE_DAMAGE_PER_SECOND * dt);
                case SPRAIN -> {
                }
            }
            if (left <= 0) {
                it.remove();
                if (a == Affliction.BLEEDING) {
                    bleedEnded = true;
                } else {
                    g.log(a.displayName + " has passed.");
                }
            } else {
                e.setValue(left);
            }
        }
        // A wound that clotted on its own (never bandaged) risks infection.
        if (bleedEnded) {
            if (!woundClean && rng.nextDouble() < INFECTION_FROM_UNCLEAN_WOUND_CHANCE) {
                addAffliction(Affliction.INFECTION,
                        INFECTION_DURATION_MIN + rng.nextFloat() * INFECTION_DURATION_RANGE);
                g.log("The untreated wound has become INFECTED. Fever sets in...");
            } else {
                g.log("The bleeding stopped on its own.");
            }
        }

        tickSmokeExposure(g, dt);
    }

    /**
     * Follows the district underfoot in a city and, on crossing into another one, logs what it
     * means: its name and what to expect there. The district the player starts or loads in is
     * noted silently, so only real transitions are announced. Every district boundary runs
     * down an avenue's centre line, so the announcement waits until the player steps off the
     * avenue on the new side; drifting back and forth across the centre line changes the HUD
     * but logs nothing.
     */
    private void trackDistrict(Game g, int bx, int bz) {
        UrbanDistrict here = world.urban != null ? world.urban.districtAt(bx, bz) : null;
        district = here;
        if (here == null || announcedDistrict == null) {
            announcedDistrict = here;
        } else if (here != announcedDistrict && !StreetNetwork.onBoundaryAvenue(bx, bz)) {
            DistrictRules.Profile rules = DistrictRules.of(here);
            g.log("Entering " + rules.displayName() + ". " + rules.arrival());
            announcedDistrict = here;
        }
    }

    /**
     * Follows the route place underfoot (milestone 14) whenever the feet cell changes, and records
     * a station or hidden cellar the first time the player stands in it, with one log line.
     */
    private void trackPlace(Game g, int x, int y, int z) {
        if (x == placeX && y == placeY && z == placeZ) { return; }
        placeX = x; placeY = y; placeZ = z;
        UrbanPlaces.Observation seen = UrbanPlaces.at(world, x, y, z);
        place = seen.place();
        com.veylon.world.urban.UrbanVisits.observe(world, x, y, z); // what the map may label (urban 21)
        if (seen.site() != 0 && world.urban.discovery.discover(seen.site())) {
            g.log(UrbanPlaces.discoveryLine(seen.place()));
        }
        if (seen.place() == UrbanPlaces.Place.HIDDEN_CELLAR) {
            g.settlementManager.urbanSites.onCellarFound(g, seen.site());
        } else if (seen.place() == UrbanPlaces.Place.CAMP) {
            g.settlementManager.urbanSites.onCampEntered(g, x, y, z);
        } else if (seen.place() == UrbanPlaces.Place.STRONGHOLD || seen.place() == UrbanPlaces.Place.RAIDER_YARD) {
            g.settlementManager.urbanSites.onCompoundEntered(g, x, y, z);
        }
    }

    /** Asks the next tick to read the place underfoot again: a claim changed what it is (milestone 18). */
    public void forgetPlace() {
        placeX = Integer.MIN_VALUE;
    }

    /**
     * The HUD's location line: the district in a city, the climate biome elsewhere,
     * then the route place underfoot when there is one.
     */
    public String locationLine() {
        String line = district != null ? "District / " + DistrictRules.of(district).displayName()
                : "Biome / " + biome.displayName;
        return place == UrbanPlaces.Place.NONE ? line : line + " / " + place.label;
    }

    /** The Creative panel's terrain value: the district name where there is one, else the biome. */
    public String terrainLabel() {
        return district != null ? DistrictRules.of(district).displayName() : biome.displayName;
    }

    /**
     * Whether toxic fog sickens where the player stands, should it be about. In a city the fog is the
     * quarantine's own hazard: it drifts over the whole city but only sickens inside the cordon
     * (milestone 13); in the wilderness it sickens everywhere. The screen draws the fog as harmful only
     * where this holds (milestone 22).
     */
    public boolean toxicFogHarmfulHere() {
        return district == null || district == UrbanDistrict.QUARANTINE;
    }

    /**
     * Rolls for sickness while a toxic-fog event has the player out in the
     * open. Driven from the medium tick, which is what evaluates shelter.
     *
     * <p>This lived inline in {@code Game.mediumTick}. It is one more roll that
     * decides whether the player gets an affliction, so it belongs beside the
     * others and shares their seeded generator rather than reaching for
     * {@code Math.random()}.
     *
     * @return true only when this call inflicted sickness
     */
    public boolean tickToxicFogExposure(Game g) {
        boolean harmless = !toxicFogHarmfulHere();
        if (abilities.invulnerable() || !g.events.toxicFog() || harmless || !exposedToSky || shelter.roofed()
                || has(Affliction.SICKNESS)
                || rng.nextDouble() >= TOXIC_FOG_SICKNESS_CHANCE) {
            return false;
        }
        addAffliction(Affliction.SICKNESS, TOXIC_FOG_SICKNESS_SECONDS);
        g.log("The toxic fog claws at your lungs... SICKNESS takes hold.");
        return true;
    }

    /**
     * Rolls for sickness while the player stands on contaminated ground: chemical spills in the
     * industrial yards and quarantine runoff (milestone 13). Driven from the medium tick beside
     * the toxic-fog roll and drawing on the same seeded generator, but only on that ground, so
     * worlds without it consume nothing. Worn boots cut the chance to a quarter; a Creative
     * body is immune.
     *
     * @return true only when this call inflicted sickness
     */
    public boolean tickContaminationExposure(Game g) {
        if (abilities.invulnerable() || dead || !onGround || has(Affliction.SICKNESS)) {
            return false;
        }
        BlockType under = world.getBlock((int) Math.floor(pos.x), (int) Math.floor(pos.y - 0.05f),
                (int) Math.floor(pos.z));
        if (under != BlockType.CONTAMINATED_GROUND) {
            return false;
        }
        double chance = equipped(EquipSlot.FEET) != null
                ? BOOTED_CONTAMINATION_SICKNESS_CHANCE : CONTAMINATION_SICKNESS_CHANCE;
        if (rng.nextDouble() >= chance) {
            return false;
        }
        addAffliction(Affliction.SICKNESS, CONTAMINATION_SICKNESS_SECONDS);
        g.log("The contaminated ground seeps through... SICKNESS takes hold. Get off it.");
        return true;
    }

    /**
     * The burn injury active flames leave behind, given by
     * {@link CombustionSystem} once per burn episode. Its length is rolled here
     * with the other injuries, and a shorter roll never shortens a burn already
     * carried.
     */
    void inflictBurnInjury(Game g) {
        if (abilities.invulnerable() || dead) {
            return;
        }
        if (!has(Affliction.BURN)) {
            g.log("The flames sear you - BURNS! Treat them with a herbal poultice.");
        }
        addAffliction(Affliction.BURN, FireConstants.BURN_AFFLICTION_SECONDS_MIN
                + rng.nextFloat() * FireConstants.BURN_AFFLICTION_SECONDS_RANGE);
    }

    /** Smoke exposure converts to the smoke affliction. */
    private void tickSmokeExposure(Game g, float dt) {
        smokeExposure = MathUtil.clamp(smokeExposure, 0, MAX_SMOKE_EXPOSURE);
        if (smokeExposure >= SMOKE_AFFLICTION_THRESHOLD && !has(Affliction.SMOKE)) {
            addAffliction(Affliction.SMOKE, SMOKE_AFFLICTION_SECONDS);
            g.log("Smoke fills your lungs - get to fresh air or ventilate the shelter!");
        }
        if (!has(Affliction.SMOKE)) {
            smokeExposure = Math.max(0, smokeExposure - SMOKE_DECAY_CLEAN_AIR_PER_SECOND * dt);
        } else if (smokeExposure < SMOKE_CLEAR_THRESHOLD) {
            cure(Affliction.SMOKE);
        } else {
            smokeExposure = Math.max(0, smokeExposure - SMOKE_DECAY_AFFLICTED_PER_SECOND * dt);
        }
    }

    public float maxStamina() {
        if (abilities.invulnerable()) return MAX_NEED;
        float max = MAX_NEED;
        if (fatigue > FATIGUE_STAMINA_THRESHOLD) {
            max -= (fatigue - FATIGUE_STAMINA_THRESHOLD) * FATIGUE_STAMINA_PENALTY;
        }
        if (vitamins < LOW_VITAMINS) {
            max -= LOW_VITAMIN_STAMINA_PENALTY;
        }
        return Math.max(MIN_MAX_STAMINA, max);
    }

    /** Heat bonus in degrees from nearby campfires/torches (via temperature system cache). */
    public float nearFireHeat(Game g) {
        return g.temperature.fireHeatAt(pos.x, pos.y + FIRE_HEAT_SAMPLE_HEIGHT, pos.z);
    }
}
