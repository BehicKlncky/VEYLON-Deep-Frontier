package com.veylon.item;

import com.veylon.world.World;
import com.veylon.world.WorldKind;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** The city's membrane salve: the one craft use of a Veilmaw's sacs, by hand (D-137). */
class MembraneSalveTest {

    @Test
    void theCityWorksTwoPoulticesFromASacAndAFibreByHand() {
        List<Recipe> recipes = CraftingSystem.recipesFor(new World(7, WorldKind.CITY));
        Recipe salve = recipes.stream()
                .filter(r -> r.ingredients.containsKey(ItemType.MEMBRANE_SAC))
                .findFirst().orElseThrow();
        assertSame(ItemType.HERBAL_POULTICE, salve.result);
        assertSame(Station.HAND, salve.station);
        assertEquals(1, recipes.stream().filter(r -> r.ingredients.containsKey(ItemType.MEMBRANE_SAC)).count(),
                "the sac's one craft use");

        Inventory inv = new Inventory(36);
        inv.add(ItemType.MEMBRANE_SAC, 2);
        inv.add(ItemType.FIBER, 1);
        assertEquals(salve.name, CraftingSystem.craft(inv, salve, Set.of(), new HashSet<>()));
        assertEquals(2, inv.count(ItemType.HERBAL_POULTICE));
        assertEquals(1, inv.count(ItemType.MEMBRANE_SAC));
        assertEquals(0, inv.count(ItemType.FIBER));
        assertNull(CraftingSystem.craft(inv, salve, Set.of(), new HashSet<>()), "no fibre left");
    }
}
