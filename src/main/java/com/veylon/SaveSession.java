package com.veylon;

import com.veylon.entity.GameMode;
import com.veylon.entity.Player;
import com.veylon.save.LoadResult;
import com.veylon.save.SaveSlots;
import com.veylon.ui.CityMap;
import com.veylon.world.World;
import com.veylon.world.WorldKind;
import com.veylon.world.urban.UrbanWorldState;

import java.util.Objects;

/**
 * This session's saves (0.9.1 milestone 04): the three slots it reads and writes, the one the live
 * world belongs to, how long that world has been played, and the words a save's summary uses for
 * where the survivor stands. The active slot is the one a world was loaded from or started in;
 * F5 saves into it and F9 opens it. Since milestone 05 the session also owns the {@link Autosave}
 * that writes into that slot by itself, and since 0.9.2 the {@link PlaytestJournal}. None of this
 * changes anything the simulation does.
 */
public final class SaveSession {

    private final Game game;
    private final Autosave autosave;
    private final PlaytestJournal playtest;
    /** Real seconds the live world has been simulated, over every session that played it. */
    private double playSeconds;
    /** {@link #playSeconds} as the newest save of the live world holds it; 0 before there is one. */
    private double savedPlaySeconds;
    /** The player's slots, or a test's or QA run's own folder of them. */
    private SaveSlots slots = SaveSlots.inDataDirectory();
    /** The slot the live world belongs to. */
    private int active = 1;
    /** Whether the live world belongs to a slot yet: started, loaded or saved into one. */
    private boolean bound;

    SaveSession(Game game) {
        this.game = game;
        this.autosave = new Autosave(game, this);
        this.playtest = new PlaytestJournal(game);
    }

    /** The autosave that writes the live world into its slot. */
    public Autosave autosave() {
        return autosave;
    }

    /** The playtest journal: off unless the player turned it on, and no part of any save. */
    public PlaytestJournal playtest() {
        return playtest;
    }

    /**
     * Whether the live world belongs to a slot: NEW FRONTIER started it in one, LOAD FRONTIER, a
     * restore or F9 opened it from one, or F5 saved it into one. A world built any other way, such
     * as a QA scene's, belongs to none until then, and nothing autosaves it.
     */
    public boolean bound() {
        return bound;
    }

    /** The slots this session reads and writes. */
    public SaveSlots slots() {
        return slots;
    }

    /** Points the session at another folder of slots: a test's, or the release smoke's. */
    void useSlots(SaveSlots slots) {
        this.slots = Objects.requireNonNull(slots, "slots");
    }

    /** The slot the live world belongs to, which F5 saves into and F9 opens. */
    public int activeSlot() {
        return active;
    }

    /** Makes {@code slot} the active one, the live world's from now on, without saving or loading. */
    void activate(int slot) {
        slots.current(slot); // refuses a slot that does not exist
        active = slot;
        bound = true;
    }

    /**
     * F5, and every autosave: saves the live world into the active slot, which it then belongs to,
     * and starts the autosave interval again.
     */
    boolean saveActive() {
        boolean saved = slots.save(game, active);
        if (saved) {
            bound = true;
            savedPlaySeconds = playSeconds;
            autosave.saved();
        }
        return saved;
    }

    /** {@link #saveActive()} for one of the reasons the playtest journal names. */
    boolean saveActive(PlaytestFormat.SaveTrigger trigger) {
        long start = System.nanoTime();
        boolean saved = saveActive();
        playtest.saved(trigger, saved, (System.nanoTime() - start) / 1e6);
        return saved;
    }

    /** F9: opens the active slot over the live world, which a refused or failed load keeps. */
    LoadResult openActive() {
        return opened(slots.open(game, active), active, PlaytestFormat.From.RELOAD);
    }

    /** LOAD FRONTIER: opens {@code slot}; once it has loaded, it is the active slot. */
    LoadResult load(int slot) {
        return opened(slots.open(game, slot), slot, PlaytestFormat.From.LOAD);
    }

    /** Restores a damaged slot from one of its backups; once it has loaded, it is the active slot. */
    LoadResult restore(int slot, int generation) {
        return opened(slots.restore(game, slot, generation), slot, PlaytestFormat.From.RESTORE);
    }

    /** A loaded world belongs to the slot it came from, and its playtest session begins. */
    private LoadResult opened(LoadResult result, int slot, PlaytestFormat.From from) {
        if (result.loaded()) {
            active = slot;
            bound = true;
            playtest.start(from);
        }
        return result;
    }

    /**
     * NEW FRONTIER: the new live world belongs to {@code slot} from now on and is saved into it at
     * once, so F9 never brings back what the slot held before and its old save is the newest backup.
     *
     * @return whether the first save was written
     */
    boolean startIn(int slot) {
        activate(slot);
        boolean saved = saveActive();
        playtest.start(PlaytestFormat.From.NEW); // saved or not, the world plays on
        return saved;
    }

    /** F5's line after a save. */
    static String savedLine(int slot) {
        return "Saved to slot " + slot + ".";
    }

    /** F5's line when the save failed; the console says why. */
    static String saveFailedLine(int slot) {
        return "Could not save to slot " + slot + ".";
    }

    /** F9's line after a load. */
    static String loadedLine(int slot) {
        return "Loaded slot " + slot + ".";
    }

    /** F9's line when the load did not happen: the slot is empty, or the result's own short line. */
    static String notLoadedLine(int slot, LoadResult result) {
        return result.outcome() == LoadResult.Outcome.NO_SAVE ? "Slot " + slot + " is empty." : result.logLine();
    }

    /** Real seconds the live world has been played; what a save's summary records. */
    public double playSeconds() {
        return playSeconds;
    }

    /**
     * The world a load restores a save into, in place of the live one.
     *
     * @param plans the city of a world the load has thrown away after proving the save in it, whose
     *        plan caches the new city takes over; null for none
     */
    public void newWorldToLoad(long seed, WorldKind kind, UrbanWorldState plans) {
        game.bootstrap.newWorld(seed, false, kind, GameMode.SURVIVAL, plans);
    }

    /**
     * Real seconds of play that no save of the live world holds: what returning to the title without
     * saving would lose. A save that failed changes nothing here, while the autosave's interval
     * ({@link Autosave#sinceSave}) starts again after a failed autosave too.
     */
    double unsavedPlaySeconds() {
        return playSeconds - savedPlaySeconds;
    }

    /** Called by a load with what the save's summary recorded. */
    public void restorePlayTime(double seconds) {
        if (!Double.isFinite(seconds) || seconds < 0) {
            throw new IllegalArgumentException("invalid play time: " + seconds);
        }
        playSeconds = savedPlaySeconds = seconds;
    }

    /** A simulated frame of {@code realSeconds}. */
    void countPlay(double realSeconds) {
        playSeconds += realSeconds;
    }

    /**
     * A new or loaded world starts its count again, which a load then restores from its save; it
     * belongs to no slot until one is named, and its autosave interval starts over.
     */
    void resetForNewWorld() {
        playSeconds = savedPlaySeconds = 0;
        bound = false;
        autosave.reset();
    }

    /**
     * Where the survivor stands, for a save's summary: in a city its district and the HUD's line for
     * the building or ground ("Clinic · floor 2", "Street"); in the wilderness the biome. Read from
     * the world, not from the per-tick trackers, so a world saved before its first frame still names
     * its place.
     */
    public String placeName() {
        World world = game.world;
        Player player = game.player;
        if (world == null || player == null) {
            return "";
        }
        int x = (int) Math.floor(player.pos.x), z = (int) Math.floor(player.pos.z);
        if (CityMap.applies(world)) {
            String district = CityMap.districtName(world, x, z);
            return (district == null ? "Beyond the city plan" : district) + " · " + CityMap.hereLine(game);
        }
        return world.biomeAt(x, z).displayName;
    }
}
