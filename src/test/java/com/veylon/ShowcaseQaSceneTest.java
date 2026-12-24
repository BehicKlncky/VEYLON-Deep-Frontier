package com.veylon;

import com.veylon.entity.Creature;
import com.veylon.entity.Creature.CreatureType;
import com.veylon.entity.GameMode;
import com.veylon.item.ItemType;
import com.veylon.world.WorldKind;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The scenes built on the model lineup: {@code phase4}, {@code held_*}, {@code held_cycle} and
 * {@code ui_cycle}. None of them could be staged between the Veilmaw's arrival, when the lineup
 * still took every species but had six poses, and 0.9.2.
 */
class ShowcaseQaSceneTest {

    private static final List<CreatureType> LINEUP = List.of(CreatureType.DEER, CreatureType.WOLF,
            CreatureType.BIRD, CreatureType.HARE, CreatureType.THORNHORN, CreatureType.STALKER);

    private final Game game = new Game();

    @Test
    void everySceneOfTheLineupStagesTheSixRecordedSpeciesAndThreePeople() {
        game.newWorld(20_261_224L, true, WorldKind.WILDERNESS, GameMode.SURVIVAL);
        for (String scene : List.of("phase4", "verticalslice", "held_cycle", "ui_cycle", "screens",
                "held_pickaxe", "held_axe", "held_spear", "held_knife", "held_torch", "held_food",
                "held_berry", "held_medicine", "held_building", "held_bow", "held_musket", "held_bomb")) {
            stage(scene);
            assertEquals(LINEUP, game.entities.creatures.stream().map(c -> c.type).toList(), scene);
            assertEquals(3, game.entities.npcs.size(), scene);
            assertTrue(game.simPaused, scene);
        }
        assertEquals(ItemType.SCRAP_BOMB, game.player.inventory.get(0).type, "the last scene's item is in hand");

        List<Creature> lineup = List.copyOf(game.entities.creatures);
        for (int i = 1; i < lineup.size(); i++) {
            assertEquals(3f, lineup.get(i).pos.x - lineup.get(i - 1).pos.x, 0.01f, "the row is evenly spaced");
        }
    }

    @Test
    void theTwoCyclesPlayToTheirLastStep() {
        game.newWorld(20_261_224L, true, WorldKind.WILDERNESS, GameMode.SURVIVAL);
        QaHarness held = stage("held_cycle");
        assertEquals(ItemType.IRON_PICKAXE, game.player.inventory.get(0).type);
        for (int second = 0; second <= 8; second++) {
            held.updateShowcases(second);
        }
        assertEquals(ItemType.WORKBENCH, game.player.inventory.get(0).type);

        QaHarness screens = stage("ui_cycle");
        assertEquals(Game.UiMode.INVENTORY, game.uiMode);
        for (int second = 0; second <= 3; second++) {
            screens.updateShowcases(second);
        }
        assertEquals(Game.UiMode.PAUSE, game.uiMode);
        screens.updateShowcases(4);
        assertTrue(game.simPanelShown);
        screens.updateShowcases(5);
        assertEquals(Game.UiMode.CRATE, game.uiMode);
        screens.updateShowcases(6);
        assertEquals(Game.UiMode.NPC, game.uiMode);
    }

    private QaHarness stage(String scene) {
        QaHarness harness = new QaHarness(game);
        harness.applyBenchmarkScene(scene);
        return harness;
    }
}
