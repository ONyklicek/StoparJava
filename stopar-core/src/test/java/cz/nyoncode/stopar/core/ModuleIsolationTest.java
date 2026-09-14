package cz.nyoncode.stopar.core;

import cz.nyoncode.stopar.core.util.Lists;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The core has no dependencies, and without a module descriptor nothing but this test says so. It
 * scans the core sources and allows imports only from the JDK — not its desktop toolkits — and from
 * the core itself. Fully qualified names written out in code are checked the same way.
 */
class ModuleIsolationTest {

    /** Package prefixes the core may use. */
    private static final List<String> ALLOWED = Lists.of(
            "java.", "javax.xml.", "javax.crypto.", "org.w3c.dom.", "org.xml.sax.", "cz.nyoncode.stopar.core.");

    /** Inside {@code java.*}, what a core without a screen has no business with. */
    private static final List<String> FORBIDDEN = Lists.of("java.awt.", "java.applet.", "javax.swing.");

    private static final Pattern IMPORT = Pattern.compile("^\\s*import\\s+(?:static\\s+)?([\\w.]+(?:\\.\\*)?)\\s*;");

    /** A qualified name written in code: {@code javax.swing.JFrame}, {@code java.awt.Color}. */
    private static final Pattern QUALIFIED = Pattern.compile("\\b((?:java|javax|sun|com|org|jdk)\\.[a-z][\\w]*(?:\\.[\\w]+)+)");

    private static List<Path> sources() throws IOException {
        Path sources = Paths.get("src", "main", "java");
        assertTrue(Files.isDirectory(sources), () -> "core sources not found in " + sources.toAbsolutePath());
        try (Stream<Path> walk = Files.walk(sources)) {
            return walk.filter(p -> p.toString().endsWith(".java")).sorted().collect(Collectors.toList());
        }
    }

    private static boolean allowed(String name) {
        return ALLOWED.stream().anyMatch(name::startsWith) && FORBIDDEN.stream().noneMatch(name::startsWith);
    }

    @Test
    @DisplayName("The core imports only JDK packages and itself")
    void coreImportsOnlyJdkPackages() throws IOException {
        List<Path> files = sources();
        assertFalse(files.isEmpty(), "no core source files scanned");
        int imports = 0;
        List<String> violations = new ArrayList<>();
        for (Path file : files) {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                Matcher m = IMPORT.matcher(line);
                if (!m.find()) {
                    continue;
                }
                imports++;
                if (!allowed(m.group(1))) {
                    violations.add(file.getFileName() + ": " + m.group(1));
                }
            }
        }
        assertTrue(imports > 0, "no imports found in the core sources");
        assertEquals(Lists.of(), violations);
    }

    @Test
    @DisplayName("Nothing outside the JDK is reached by a fully qualified name either")
    void noQualifiedNamesOutsideTheJdk() throws IOException {
        List<String> violations = new ArrayList<>();
        for (Path file : sources()) {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                String code = line.trim();
                if (code.startsWith("*") || code.startsWith("/*") || code.startsWith("//") || code.startsWith("import ")
                        || code.startsWith("package ")) {
                    continue;
                }
                Matcher m = QUALIFIED.matcher(code.replaceAll("\"(?:[^\"\\\\]|\\\\.)*\"", "\"\""));
                while (m.find()) {
                    if (!allowed(m.group(1))) {
                        violations.add(file.getFileName() + ": " + m.group(1));
                    }
                }
            }
        }
        assertEquals(Lists.of(), violations);
    }
}
