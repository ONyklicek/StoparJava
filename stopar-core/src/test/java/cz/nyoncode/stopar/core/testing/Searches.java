package cz.nyoncode.stopar.core.testing;

import cz.nyoncode.stopar.core.model.FileResult;
import cz.nyoncode.stopar.core.model.ScanError;
import cz.nyoncode.stopar.core.model.ScanProgress;
import cz.nyoncode.stopar.core.model.SearchSummary;
import cz.nyoncode.stopar.core.search.SearchEngine;
import cz.nyoncode.stopar.core.search.SearchListener;
import cz.nyoncode.stopar.core.search.SearchOptions;
import cz.nyoncode.stopar.core.util.CancellationToken;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Runs the engine the way the window does and collects everything it reports. Test-only. */
public final class Searches {

    public static final boolean WINDOWS =
            System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");

    private Searches() {
    }

    /** The whole outcome of one run. */
    public static final class Outcome {
        public final SearchSummary summary;
        public final List<FileResult> results;
        public final List<ScanError> errors;
        public final List<ScanProgress> progress;

        Outcome(SearchSummary summary, List<FileResult> results, List<ScanError> errors, List<ScanProgress> progress) {
            this.summary = summary;
            this.results = results;
            this.errors = errors;
            this.progress = progress;
        }

        /** The names of the files found, sorted. */
        public List<String> names() {
            return results.stream().map(FileResult::fileName).sorted().collect(Collectors.toList());
        }

        public boolean found(String name) {
            return results.stream().anyMatch(r -> r.fileName().equals(name));
        }

        /** The one result of that name; fails when there is not exactly one. */
        public FileResult single(String name) {
            List<FileResult> matching = results.stream().filter(r -> r.fileName().equals(name))
                    .collect(Collectors.toList());
            assertEquals(1, matching.size(), () -> "expected exactly one " + name + " in " + names());
            return matching.get(0);
        }

        /** The one result with that full path. */
        public FileResult at(Path path) {
            List<FileResult> matching = results.stream().filter(r -> r.fullPath().equals(path.toString()))
                    .collect(Collectors.toList());
            assertEquals(1, matching.size(), () -> "expected exactly one " + path + " in " + names());
            return matching.get(0);
        }
    }

    public static Outcome run(SearchOptions options) {
        return run(new SearchEngine(), options, CancellationToken.none());
    }

    public static Outcome run(SearchEngine engine, SearchOptions options, CancellationToken token) {
        List<FileResult> results = Collections.synchronizedList(new ArrayList<>());
        List<ScanError> errors = Collections.synchronizedList(new ArrayList<>());
        List<ScanProgress> progress = Collections.synchronizedList(new ArrayList<>());
        SearchSummary summary = engine.run(options, token, new SearchListener() {
            @Override
            public void resultFound(FileResult result) {
                results.add(result);
            }

            @Override
            public void errorFound(ScanError error) {
                errors.add(error);
            }

            @Override
            public void progressChanged(ScanProgress update) {
                progress.add(update);
            }
        });
        return new Outcome(summary, new ArrayList<>(results), new ArrayList<>(errors), new ArrayList<>(progress));
    }

    /** Content-mode options over one folder, diacritics folded: what most tests start from. */
    public static SearchOptions options(Path root, String query) {
        SearchOptions options = new SearchOptions();
        options.setRootPath(root.toString());
        options.setQuery(query);
        options.setMode(cz.nyoncode.stopar.core.model.SearchMode.CONTENT);
        options.setIgnoreDiacritics(true);
        return options;
    }

    /** UTF-8 without a byte-order mark, folders created as needed. */
    public static Path write(Path file, String text) throws IOException {
        return write(file, text, StandardCharsets.UTF_8);
    }

    public static Path write(Path file, String text, Charset charset) throws IOException {
        return write(file, text.getBytes(charset));
    }

    public static Path write(Path file, byte[] bytes) throws IOException {
        Path parent = file.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        return Files.write(file, bytes);
    }

    /** A string of {@code count} copies of {@code c}. */
    public static String repeat(char c, int count) {
        StringBuilder sb = new StringBuilder(count);
        for (int i = 0; i < count; i++) {
            sb.append(c);
        }
        return sb.toString();
    }

    /** Hidden the way this platform hides things: a leading dot, and on Windows the attribute as well. */
    public static void hide(Path path, boolean system) throws IOException {
        if (WINDOWS) {
            Files.setAttribute(path, "dos:hidden", true);
            if (system) {
                Files.setAttribute(path, "dos:system", true);
            }
        }
    }
}
