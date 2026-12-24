package com.veylon.save;

import com.veylon.Game;
import com.veylon.world.urban.UrbanRevision;
import com.veylon.world.urban.UrbanWorldState;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

/**
 * The section {@code urban.meta}: the layout and content numbers a city records
 * (urban-survival decision D-04). Every city writes it and a city save
 * without it is refused; a wilderness world never writes it.
 *
 * <p>Version 1 holds the layout revision and the content revision as two ints.
 *
 * <p>Reading it validates rather than trusts. Neither number selects anything:
 * each must be the city's own, {@link UrbanRevision#LAYOUT_ECONOMY} and
 * {@link UrbanRevision#ECONOMY_CONTENT}, the only ones this build writes.
 * Any mismatch, a section in a non-urban world, another section version or
 * trailing bytes fails the whole load.
 */
final class UrbanMetaSection {
    static final String ID = "urban.meta";
    private static final int VERSION = 1;

    private UrbanMetaSection() {
    }

    static byte[] write(Game game) throws IOException {
        UrbanWorldState urban = game.world.urban;
        if (urban == null || !urban.contentRevisionResolved()) {
            throw new IOException("urban revisions are not resolved for this world");
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeInt(VERSION);
            out.writeInt(urban.layoutRevision());
            out.writeInt(urban.contentRevision());
        }
        return bytes.toByteArray();
    }

    static void read(byte[] payload, Game game) throws IOException {
        UrbanWorldState urban = game.world.urban;
        if (urban == null) {
            throw new IOException("urban.meta section in a non-urban world (generator "
                    + game.world.generatorVersion + ")");
        }
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(payload))) {
            int version = in.readInt();
            if (version != VERSION) {
                throw new IOException("unsupported urban.meta section version " + version);
            }
            int layoutRevision = in.readInt();
            int contentRevision = in.readInt();
            if (in.available() != 0) {
                throw new IOException("unexpected bytes after urban.meta section");
            }
            if (layoutRevision != urban.layoutRevision()) {
                throw new IOException("urban layout revision " + layoutRevision
                        + " is not the city's, " + urban.layoutRevision());
            }
            int written = UrbanRevision.ECONOMY_CONTENT;
            if (contentRevision != written) {
                throw new IOException("urban content revision " + contentRevision
                        + " is not the city's, " + written);
            }
            try {
                urban.resolveContentRevision(contentRevision);
            } catch (IllegalArgumentException | IllegalStateException invalid) {
                throw new IOException(invalid.getMessage(), invalid);
            }
        }
    }

    /** Refuses an urban save without the section. */
    static void finishLoad(Game game) throws IOException {
        UrbanWorldState urban = game.world.urban;
        if (urban != null && !urban.contentRevisionResolved()) {
            throw new IOException("missing required " + ID);
        }
    }
}
