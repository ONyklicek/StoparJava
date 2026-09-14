package cz.nyoncode.stopar.app;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The standalone jar merges all modules into one, so the per-module service files would overwrite each
 * other; it carries merged copies instead. They have to list exactly what the modules register.
 */
class StandaloneServicesTest {

    private static final Path PROJECT = Paths.get("..").toAbsolutePath().normalize();

    @Test
    void mergedServiceFilesListEveryProvider() throws IOException {
        Map<String, TreeSet<String>> fromModules = new TreeMap<>();
        try (Stream<Path> modules = Files.list(PROJECT)) {
            for (Path module : modules.filter(p -> p.getFileName().toString().startsWith("stopar-")
                    && !p.getFileName().toString().equals("stopar-testkit")
                    && !p.getFileName().toString().equals("stopar-app")).collect(Collectors.toList())) {
                collect(module.resolve("src/main/resources/META-INF/services"), fromModules);
            }
        }
        Map<String, TreeSet<String>> merged = new TreeMap<>();
        collect(Paths.get("src/standalone/resources/META-INF/services"), merged);
        assertEquals(fromModules, merged);
    }

    private static void collect(Path folder, Map<String, TreeSet<String>> into) throws IOException {
        if (!Files.isDirectory(folder)) {
            return;
        }
        try (Stream<Path> files = Files.list(folder)) {
            for (Path file : files.collect(Collectors.toList())) {
                TreeSet<String> providers = into.computeIfAbsent(file.getFileName().toString(), k -> new TreeSet<>());
                for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                    String trimmed = line.replaceAll("#.*", "").trim();
                    if (!trimmed.isEmpty()) {
                        providers.add(trimmed);
                    }
                }
            }
        }
    }
}
