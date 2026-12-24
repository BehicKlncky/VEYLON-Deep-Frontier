package com.veylon;

import com.veylon.PlaytestFormat.Claimed;
import com.veylon.PlaytestFormat.Ended;
import com.veylon.PlaytestFormat.From;
import com.veylon.PlaytestFormat.How;
import com.veylon.PlaytestFormat.Refuge;
import com.veylon.PlaytestFormat.SaveTrigger;
import com.veylon.PlaytestFormat.Woke;
import com.veylon.entity.GameMode;
import com.veylon.entity.HarmSource;
import com.veylon.util.Vec3i;
import com.veylon.world.BlockType;
import com.veylon.world.WorldKind;
import com.veylon.world.urban.BuildingPlan;
import com.veylon.world.urban.LootTables;
import com.veylon.world.urban.UrbanContainers;
import com.veylon.world.urban.UrbanDistrict;

import java.nio.file.Path;
import java.time.Instant;

/**
 * A journal the game's own writer writes: a staged world whose hours pass by hand, for tests outside
 * this package that read what a player would send.
 */
public final class PlaytestSample {

    public static final long SEED = 20_260_731L;

    public final Game game = new Game();
    private Instant now = Instant.parse("2026-12-24T10:15:30Z");

    /** A new world in Survival with its session open, in files of at most {@code cap} bytes. */
    public PlaytestSample(Path folder, long cap, WorldKind kind) {
        game.newWorld(SEED, true, kind, GameMode.SURVIVAL);
        game.appState = Game.AppState.PLAYING;
        PlaytestJournal journal = game.saves.playtest();
        journal.useFolder(folder, cap);
        journal.useClock(() -> now);
        journal.permit(true);
        journal.settings().enabled = true;
        game.player.district = kind == WorldKind.CITY ? UrbanDistrict.RESIDENTIAL : null;
        journal.start(From.NEW);
        journal.frame();
    }

    /** Plays: the clock moves on by the minutes the seconds are worth, as a frame would move it. */
    public void play(int seconds) {
        now = now.plusSeconds(seconds);
        game.saves.countPlay(seconds);
        game.time.totalMinutes += seconds * 1.6;
        game.saves.playtest().frame();
    }

    public void search(LootTables.Table kind, BuildingPlan.Family family, boolean found, Vec3i at) {
        game.saves.playtest().container(How.SEARCHED, kind, BlockType.CRATE, family, UrbanContainers.Owner.ABANDONED,
                found, UrbanDistrict.RESIDENTIAL, at);
    }

    public void open(Vec3i at) {
        game.saves.playtest().opened(BlockType.CRATE, false, at);
    }

    public void harm(HarmSource source, float amount) {
        game.player.harm.add(source, null, game.player.health, amount);
        game.player.health -= amount;
    }

    /** Dies and wakes with 55 health where the body lay. */
    public void die() {
        game.saves.playtest().died();
        game.player.health = 55;
        game.saves.playtest().respawned();
    }

    /** Sleeps to {@code hour} of the next day, in a few seconds of play. */
    public void sleepTo(int hour) {
        PlaytestJournal journal = game.saves.playtest();
        journal.slept(true, 0.85f, Refuge.TIGHT);
        game.time.totalMinutes = game.time.day() * 1440 + hour * 60;
        now = now.plusSeconds(3);
        game.saves.countPlay(3);
        journal.woke(Woke.RESTED);
        journal.frame();
        save();
    }

    public void save() {
        game.saves.playtest().saved(SaveTrigger.WAKE, true, 80);
    }

    public void claim(Vec3i at) {
        game.saves.playtest().refuge(Claimed.CLAIMED, BuildingPlan.Family.APARTMENT, 1, 2, at);
    }

    public void mode(GameMode mode) {
        game.restoreGameMode(mode, true, false);
        game.saves.playtest().frame();
    }

    public void quit() {
        game.saves.playtest().end(Ended.QUIT);
    }
}
