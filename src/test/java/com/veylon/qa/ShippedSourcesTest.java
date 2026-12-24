package com.veylon.qa;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Players receive {@code src/main} and nothing else, so a scene, tour or route written there ships.
 *
 * <p>The compiler keeps the game from referring to the QA source set, and the Gradle task
 * {@code checkShippedJars} keeps that source set out of the JARs. Neither notices a QA class that is
 * simply written in the wrong place. Its name gives it away.
 *
 * <h2>What to do when this fails</h2>
 *
 * <p>Move the class to {@code src/qa/java}, in the same package. If the game needs a part of it, give
 * that part its own class with a name that says what it does for the game. A QA class whose name says
 * nothing gets a better name, or its kind of name joins the pattern.
 */
class ShippedSourcesTest {

    /** How QA classes are named: scenes, harness, tours and their plans, captures, plan and playtest reports. */
    private static final Pattern QA_NAME = Pattern.compile(
            "Qa|(Tour|Slice|Catalogue)Plan$|Scene$|Showcase$|Captures$|Diagnostics$|^Benchmark|^PlaytestReport");
    /** The seam itself: what the game knows of the QA tools when there are none. */
    private static final String SEAM = "QaTools";

    @Test
    void noShippedClassIsNamedLikeAQaClass() throws IOException {
        List<String> named = classNames("main").stream().filter(QA_NAME.asPredicate()).toList();
        assertEquals(List.of(SEAM), named, "these are in src/main/java, so players would receive them; "
                + "QA classes belong in src/qa/java");
    }

    @Test
    void everyQaClassIsRecognisedByItsName() throws IOException {
        List<String> qa = classNames("qa");
        assertTrue(qa.size() > 40, "the QA source set was not read: " + qa);
        assertEquals(List.of(), qa.stream().filter(QA_NAME.asPredicate().negate()).toList(),
                "in src/main/java these would pass the test above");
    }

    private static List<String> classNames(String sourceSet) throws IOException {
        Path root = Path.of("src", sourceSet, "java");
        if (!Files.isDirectory(root)) {
            root = Path.of("..").resolve(root); // an IDE may not start in the project root
        }
        try (Stream<Path> files = Files.walk(root)) {
            return files.map(file -> file.getFileName().toString()).filter(name -> name.endsWith(".java"))
                    .map(name -> name.substring(0, name.length() - ".java".length())).sorted().toList();
        }
    }
}
