package com.veylon;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The playtest journal's file on disk (0.9.2 milestone 07). */
class PlaytestJournalFileTest {

    private static final String HEADER = PlaytestFormat.HEADER + "\n";

    @TempDir
    Path dir;

    private Path folder() {
        return dir.resolve("data").resolve("playtest");
    }

    private String text(String name) throws IOException {
        return Files.readString(folder().resolve(name));
    }

    private List<String> names() throws IOException {
        try (var files = Files.list(folder())) {
            return files.map(f -> f.getFileName().toString()).sorted().toList();
        }
    }

    @Test
    void nothingIsMadeBeforeTheFirstLineAndEachLineIsThereAtOnce() throws IOException {
        try (PlaytestJournalFile file = new PlaytestJournalFile(folder(), PlaytestJournalFile.CAP)) {
            assertFalse(Files.exists(dir.resolve("data")), "neither file nor folder");
            file.append("one");
            assertEquals(HEADER + "one\n", text("journal.txt"), "readable while the file is still open");
            file.append("two");
            assertEquals(HEADER + "one\ntwo\n", text("journal.txt"));
        }
        try (PlaytestJournalFile again = new PlaytestJournalFile(folder(), PlaytestJournalFile.CAP)) {
            again.append("three");
        }
        assertEquals(HEADER + "one\ntwo\nthree\n", text("journal.txt"), "a later session goes on in the same file");
    }

    @Test
    void aLineThatWasCutOffIsEndedBeforeTheNext() throws IOException {
        Files.createDirectories(folder());
        Files.writeString(folder().resolve("journal.txt"), HEADER + "one\nmorning day=3 ti");
        try (PlaytestJournalFile file = new PlaytestJournalFile(folder(), PlaytestJournalFile.CAP)) {
            file.append("two");
        }
        assertEquals(HEADER + "one\nmorning day=3 ti\ntwo\n", text("journal.txt"));
    }

    @Test
    void aFileThatLostItsFormatLineGetsItAgainOnce() throws IOException {
        String cut = "# VEYLON playt";
        String whole = PlaytestFormat.HEADER;
        String[][] files = {
                {cut, cut + "\n" + HEADER},                       // the first write of all failed half way
                {cut + "\none\n", cut + "\none\n" + HEADER},     // and sessions followed it
                {"one\n", "one\n" + HEADER},                     // somebody took it out
                {whole, whole + "\n"},                           // only its line break is missing
                {"\u00e9\n", "\u00e9\n" + HEADER}};
        for (String[] file : files) {
            Files.createDirectories(folder());
            Files.writeString(folder().resolve("journal.txt"), file[0], StandardCharsets.ISO_8859_1);
            for (String line : List.of("two", "three")) {
                try (PlaytestJournalFile again = new PlaytestJournalFile(folder(), PlaytestJournalFile.CAP)) {
                    again.append(line);
                }
            }
            assertEquals(file[1] + "two\nthree\n", Files.readString(folder().resolve("journal.txt"),
                    StandardCharsets.ISO_8859_1), file[0]);
        }
    }

    @Test
    void aFullFileIsPutAsideAndTheOldestOfThreeIsLost() throws IOException {
        Files.createDirectories(folder());
        Files.writeString(folder().resolve("notes.txt"), "the tester's own");
        long cap = HEADER.length() + 20;
        try (PlaytestJournalFile file = new PlaytestJournalFile(folder(), cap)) {
            for (int i = 0; i < 9; i++) {
                String line = "line-000" + i; // ten bytes with its break, so two fill a file exactly
                assertEquals(i > 0 && i % 2 == 0, file.makeRoom(line), "line " + i);
                file.append(line);
            }
        }
        assertEquals(List.of("journal-1.txt", "journal-2.txt", "journal.txt", "notes.txt"), names());
        assertEquals(HEADER + "line-0008\n", text("journal.txt"));
        assertEquals(HEADER + "line-0006\nline-0007\n", text("journal-1.txt"));
        assertEquals(HEADER + "line-0004\nline-0005\n", text("journal-2.txt"));
        assertEquals(cap, Files.size(folder().resolve("journal-1.txt")), "full to the last byte and no further");
        assertEquals("the tester's own", text("notes.txt"));
    }

    @Test
    void threeFilesHoldThreeMebibytesAtMost() throws IOException {
        String line = "x".repeat(4_095);
        try (PlaytestJournalFile file = new PlaytestJournalFile(folder(), PlaytestJournalFile.CAP)) {
            for (int i = 0; i < 1_200; i++) { // 4.7 MiB
                file.makeRoom(line);
                file.append(line);
            }
        }
        long all = 0;
        for (String name : names()) {
            long size = Files.size(folder().resolve(name));
            assertTrue(size <= 1L << 20, name + " holds " + size);
            all += size;
        }
        assertEquals(3, names().size());
        assertTrue(all > 2L << 20, "two of them full: " + all);
    }

    @Test
    void aFileThatCannotBePutAsideIsAFailureNotALongerFile() throws IOException {
        Files.createDirectories(folder().resolve("journal-1.txt").resolve("in the way"));
        Files.createDirectories(folder().resolve("journal-2.txt").resolve("in the way"));
        try (PlaytestJournalFile file = new PlaytestJournalFile(folder(), HEADER.length() + 10)) {
            file.append("line-0000");
            assertThrows(IOException.class, () -> file.makeRoom("line-0001"));
        }
        assertEquals(HEADER + "line-0000\n", text("journal.txt"));
    }
}
