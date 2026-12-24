package com.veylon;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

/**
 * The playtest journal's file on disk: {@value #CURRENT} in its own folder, and the two before it,
 * {@value #NEWER} and {@value #OLDEST}. No file grows past the cap, so the three together hold at
 * most three times that, and no other name in the folder is ever touched.
 *
 * <p>Nothing exists on disk until the first line. Each line goes to the system in one piece with
 * nothing kept back, so a crash of the game loses none; only a power cut can. The bytes are UTF-8
 * with a bare line feed on every system. Every method passes its failure on, and whoever calls
 * decides what a failure means.
 */
final class PlaytestJournalFile implements AutoCloseable {

    static final String CURRENT = "journal.txt";
    static final String NEWER = "journal-1.txt";
    static final String OLDEST = "journal-2.txt";
    /** Bytes a file may hold. */
    static final long CAP = 1L << 20;

    private final Path folder;
    private final long cap;
    private FileChannel channel;

    PlaytestJournalFile(Path folder, long cap) {
        this.folder = folder;
        this.cap = cap;
    }

    /**
     * Opens the file for appending, with its folder and the line that names the format if they are
     * missing. A last line that was cut off by a power cut or a full disk is ended first, so the
     * next one does not run into it. Where the format's own line was the one cut off, or somebody
     * took it out, it is written again after what the file holds.
     */
    void open() throws IOException {
        if (channel != null) {
            return;
        }
        Files.createDirectories(folder);
        Path current = folder.resolve(CURRENT);
        boolean cut = endsInsideALine(current), named = namesTheFormat(current);
        channel = FileChannel.open(current, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                StandardOpenOption.APPEND);
        if (cut) {
            write("\n");
        }
        if (!named) {
            write(PlaytestFormat.HEADER + "\n");
        }
    }

    /**
     * Puts the file aside when {@code line} no longer fits: it becomes {@value #NEWER}, that one
     * {@value #OLDEST}, and the oldest is lost.
     *
     * @return whether a new file was begun
     */
    boolean makeRoom(String line) throws IOException {
        open();
        if (channel.size() + bytes(line + "\n").length <= cap) {
            return false;
        }
        close();
        Path newer = folder.resolve(NEWER);
        if (Files.exists(newer)) {
            Files.move(newer, folder.resolve(OLDEST), StandardCopyOption.REPLACE_EXISTING);
        }
        Files.move(folder.resolve(CURRENT), newer, StandardCopyOption.REPLACE_EXISTING);
        open();
        return true;
    }

    /** Appends one line; {@link #makeRoom} comes first. */
    void append(String line) throws IOException {
        open();
        write(line + "\n");
    }

    private void write(String text) throws IOException {
        ByteBuffer bytes = ByteBuffer.wrap(bytes(text));
        while (bytes.hasRemaining()) {
            channel.write(bytes);
        }
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static boolean endsInsideALine(Path path) throws IOException {
        if (!Files.exists(path)) {
            return false;
        }
        try (FileChannel in = FileChannel.open(path, StandardOpenOption.READ)) {
            ByteBuffer last = ByteBuffer.allocate(1);
            return in.size() > 0 && in.read(last, in.size() - 1) == 1 && last.get(0) != '\n';
        }
    }

    /** Whether a line of the file is the header: the first one, unless something happened to it. */
    private static boolean namesTheFormat(Path path) throws IOException {
        if (!Files.exists(path)) {
            return false;
        }
        // One byte is one character here, so a damaged file is read and not refused.
        try (BufferedReader in = Files.newBufferedReader(path, StandardCharsets.ISO_8859_1)) {
            for (String line = in.readLine(); line != null; line = in.readLine()) {
                if (line.equals(PlaytestFormat.HEADER)) {
                    return true;
                }
            }
            return false;
        }
    }

    /** Lets the file go; the next line opens it again. */
    @Override
    public void close() throws IOException {
        FileChannel open = channel;
        channel = null;
        if (open != null) {
            open.close();
        }
    }
}
