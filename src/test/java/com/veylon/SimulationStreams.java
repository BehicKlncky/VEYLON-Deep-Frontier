package com.veylon;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

/**
 * Every random stream of a live game's systems, found by reflection, so that a system added later
 * is looked at without being named here.
 */
final class SimulationStreams {

    /** Systems whose randomness is presentation only and cannot affect outcomes. */
    private static final List<String> PRESENTATION_ONLY = List.of(
            "com.veylon.engine.AudioManager",
            "com.veylon.ui.NpcScreen");

    private SimulationStreams() {
    }

    /**
     * The {@link Random} fields of every system, and of the player, that {@link Game} holds, by
     * {@code system.field}. They are the game's own: a draw from one changes what happens next.
     */
    static Map<String, Random> of(Game game) {
        Map<String, Random> found = new TreeMap<>();
        try {
            for (Field gameField : Game.class.getDeclaredFields()) {
                gameField.setAccessible(true);
                Object system = gameField.get(game);
                if (system == null || system instanceof Game
                        || PRESENTATION_ONLY.contains(system.getClass().getName())) {
                    continue;
                }
                for (Field f : system.getClass().getDeclaredFields()) {
                    if (f.getType() == Random.class) {
                        f.setAccessible(true);
                        Random stream = (Random) f.get(system);
                        if (stream != null) {
                            found.put(gameField.getName() + "." + f.getName(), stream);
                        }
                    }
                }
            }
        } catch (IllegalAccessException e) {
            throw new AssertionError(e);
        }
        return found;
    }

    /** What each stream would draw next, read from a copy, so the game's own do not move. */
    static Map<String, Long> peek(Game game) {
        Map<String, Long> next = new TreeMap<>();
        of(game).forEach((name, stream) -> next.put(name, copy(stream).nextLong()));
        return next;
    }

    private static Random copy(Random stream) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(stream);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            return (Random) in.readObject();
        } catch (IOException | ClassNotFoundException e) {
            throw new AssertionError(e);
        }
    }
}
