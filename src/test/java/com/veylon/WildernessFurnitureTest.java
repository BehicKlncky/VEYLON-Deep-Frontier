package com.veylon;

import com.veylon.entity.GameMode;
import com.veylon.item.ItemStack;
import com.veylon.item.ItemType;
import com.veylon.util.Vec3i;
import com.veylon.world.BlockType;
import com.veylon.world.FixtureStates;
import com.veylon.world.Raycaster;
import com.veylon.world.urban.UrbanContainers;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * City furniture in the wilderness, where the Creative catalogue lets a player set it down. The
 * city's container ledger, its dismantling and its refuges do not exist there: a cabinet keeps its
 * inventory as a crate does, and what it holds must neither vanish nor double (D-51); a door names
 * only what it can do; and a bed is slept in, never claimed.
 */
class WildernessFurnitureTest {
    private static final Vec3i CELL = new Vec3i(310, 40, 312);

    @Test
    void aCabinetIsSearchedLikeACrateAndItsContentsNeverVanishOrDouble() {
        Game g = CreativeTestArena.create(GameMode.SURVIVAL);
        assertFalse(UrbanContainers.manages(g.world), "no ledger in the wilderness");
        place(g, ItemType.CABINET);
        assertTrue(g.world.crateContents.get(CELL).isEmpty(), "placed with an empty inventory of its own");
        aim(g);
        assertEquals("[F] Search cabinet", prompt(g));
        g.interactions.interact();
        assertSame(Game.UiMode.CRATE, g.uiMode);
        assertSame(g.world.crateContents.get(CELL), g.openCrate);
        g.openCrate.add(ItemType.BANDAGE, 5);
        g.openCrate.add(ItemType.COOKED_MEAT, 3);
        g.closeScreens();

        fill(g);
        assertFalse(g.completePlayerBlockBreak(CELL), "no room: the cabinet stays whole");
        assertSame(BlockType.CABINET, block(g));
        assertEquals(5, g.world.crateContents.get(CELL).count(ItemType.BANDAGE));
        assertEquals(0, g.player.inventory.count(ItemType.BANDAGE));

        g.player.inventory.clear();
        assertTrue(g.completePlayerBlockBreak(CELL));
        assertSame(BlockType.AIR, block(g));
        assertNull(g.world.crateContents.get(CELL));
        assertEquals(5, g.player.inventory.count(ItemType.BANDAGE));
        assertEquals(3, g.player.inventory.count(ItemType.COOKED_MEAT));
        assertEquals(1, g.player.inventory.count(ItemType.CABINET), "the cabinet itself, once");

        g.player.inventory.remove(ItemType.CABINET, 1);
        place(g, ItemType.CABINET);
        assertTrue(g.world.crateContents.get(CELL).isEmpty(), "a rebuilt cabinet is empty");
    }

    @Test
    void anOpenStorageScreenStopsTradingOnceItsFurnitureIsGone() {
        Game g = CreativeTestArena.create(GameMode.SURVIVAL);
        place(g, ItemType.LOCKER);
        assertTrue(g.openCrateAt(CELL));
        g.openCrate.add(ItemType.BANDAGE, 3);
        g.player.inventory.set(4, new ItemStack(ItemType.SCRAP, 2));
        // A blast takes the locker while its screen is open.
        g.world.setBlock(CELL.x(), CELL.y(), CELL.z(), BlockType.AIR, true);
        assertEquals(0, g.transferCrateItemToPlayer(0), "destroyed contents are not handed out");
        assertEquals(0, g.player.inventory.count(ItemType.BANDAGE));
        assertNotEquals(Game.UiMode.CRATE, g.uiMode, "the screen closes");
        assertEquals(0, g.transferPlayerItemToCrate(4), "nothing is deposited into storage the world no longer holds");
        assertEquals(2, g.player.inventory.count(ItemType.SCRAP));
    }

    @Test
    void aBlastOrFireTakesAContainersContentsWithItSoNothingResurrects() {
        Game g = CreativeTestArena.create(GameMode.SURVIVAL);
        place(g, ItemType.SHELF);
        assertTrue(g.openCrateAt(CELL));
        g.openCrate.add(ItemType.BANDAGE, 2);
        g.closeScreens();
        g.world.setBlock(CELL.x(), CELL.y(), CELL.z(), BlockType.ASH, true); // a fire's burn-out
        assertNull(g.world.crateContents.get(CELL), "no orphaned inventory remains");
        g.world.setBlock(CELL.x(), CELL.y(), CELL.z(), BlockType.AIR, true);
        place(g, ItemType.SHELF);
        assertTrue(g.openCrateAt(CELL));
        assertTrue(g.openCrate.isEmpty(), "the burnt shelf's bandages do not come back");
    }

    @Test
    void creativeEmptiesAContainerIntoTheInventoryButGainsNoFurniture() {
        Game g = CreativeTestArena.create(GameMode.CREATIVE);
        place(g, ItemType.LOCKER);
        g.player.inventory.clear();
        assertTrue(g.openCrateAt(CELL));
        g.openCrate.add(ItemType.SCRAP, 4);
        g.closeScreens();
        assertTrue(g.completePlayerBlockBreak(CELL));
        assertEquals(4, g.player.inventory.count(ItemType.SCRAP));
        assertEquals(0, g.player.inventory.count(ItemType.LOCKER));
    }

    @Test
    void aDoorsPromptNamesOnlyWhatTheWildernessOffers() {
        Game g = CreativeTestArena.create(GameMode.SURVIVAL);
        place(g, ItemType.WOOD_DOOR);
        g.player.inventory.clear();
        aim(g);
        g.player.crouching = true;
        assertEquals("[F] Bar the door from this side", prompt(g), "no dismantling outside the city");
        g.interactions.interact();
        assertEquals(FixtureStates.LOCK_BARRED, g.world.fixtureLockAt(CELL.x(), CELL.y(), CELL.z()));
        g.player.crouching = false;
        assertEquals("[F] Lift the bar", prompt(g));
        g.interactions.interact();
        assertEquals(FixtureStates.LOCK_NONE, g.world.fixtureLockAt(CELL.x(), CELL.y(), CELL.z()), "no brace to come down with it");
        g.interactions.interact();
        assertSame(BlockType.WOOD_DOOR_OPEN, block(g));
        aim(g);
        assertEquals("[F] Close door", prompt(g), "no dismantling outside the city");

        // Open it comes away as one door; closed it is forced, and gives none back.
        assertTrue(g.completePlayerBlockBreak(CELL.offset(0, 1, 0)));
        assertSame(BlockType.AIR, block(g));
        assertEquals(1, g.player.inventory.count(ItemType.WOOD_DOOR), "two cells, one door");
        place(g, ItemType.WOOD_DOOR);
        g.player.inventory.clear();
        assertTrue(g.completePlayerBlockBreak(CELL));
        assertSame(BlockType.BROKEN_DOOR, block(g));
        assertEquals(0, g.player.inventory.count(ItemType.WOOD_DOOR), "a forced door is not salvage");
    }

    @Test
    void aBedIsSleptInAndNeverClaimed() {
        Game g = CreativeTestArena.create(GameMode.SURVIVAL);
        place(g, ItemType.BEDROLL);
        g.time.totalMinutes = 22 * 60;
        aim(g);
        g.player.crouching = true;
        assertNull(g.refuges.bedPrompt(CELL));
        assertEquals("[F] Sleep (bedroll)", prompt(g), "no refuge to claim outside the city");
        g.interactions.interact();
        assertTrue(g.sleeping, "a crouched press sleeps as a standing one does");
    }

    private static void place(Game g, ItemType item) {
        g.player.hotbarSel = 0;
        g.player.inventory.set(0, new ItemStack(item, 1));
        assertTrue(g.placeSelectedBlockAt(CELL.x(), CELL.y(), CELL.z()));
    }

    private static void aim(Game g) {
        g.targetHit = new Raycaster.Hit(CELL.x(), CELL.y(), CELL.z(), 0, 0, -1, 2, block(g));
    }

    private static String prompt(Game g) {
        g.updatePrompt();
        return g.interactPrompt;
    }

    private static BlockType block(Game g) {
        return g.world.getBlock(CELL.x(), CELL.y(), CELL.z());
    }

    private static void fill(Game g) {
        for (int i = 0; i < g.player.inventory.size(); i++) {
            g.player.inventory.set(i, new ItemStack(ItemType.STONE, ItemType.STONE.maxStack));
        }
    }
}
