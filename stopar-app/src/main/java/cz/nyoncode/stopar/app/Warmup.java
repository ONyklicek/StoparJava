package cz.nyoncode.stopar.app;

import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.extract.Extractors;
import cz.nyoncode.stopar.core.extract.ReadContext;
import cz.nyoncode.stopar.core.io.BytesInput;
import cz.nyoncode.stopar.core.search.ExpressionMatcher;
import cz.nyoncode.stopar.core.search.SearchOptions;
import cz.nyoncode.stopar.core.search.TextMatcher;
import cz.nyoncode.stopar.core.util.CancellationToken;
import cz.nyoncode.stopar.core.util.CancelledException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Reads a set of small sample documents over and over from the moment the splash appears, so the first
 * search does not run on code the JVM has not compiled yet.
 *
 * <p>Stopař is usually started for one search and closed again, so every search would otherwise be the
 * first. Measured in a fresh JVM, the first search over 3 000 Word and Excel files took 4.4 s, and 2.4 s
 * after a second of this; over a mixed folder 3.7 s, and 1.2 s after two seconds.
 *
 * <p>It does not hold up the start: making the splash wait for it cost more than it saved for PDFs and
 * logs. It runs beside the start-up and on while the query is typed, and stops at its budget or when
 * the search begins, whichever is first — then it would only take cores from the search.
 *
 * <p>One thread on purpose: more threads warming up compete with the JIT compiler threads for the cores
 * and made the first search slower, not faster. Every reader is exercised with plain text, a wildcard,
 * a regular expression and whole words, with and without diacritics and case.
 */
final class Warmup {

    /** The longest it runs; past about two seconds the first search gained nothing more. */
    static final long BUDGET_MILLIS = 2000;

    static final String FOLDER = "warmup/";

    static final String[] SAMPLES = {
            "ukazka.txt", "ukazka.html", "ukazka.eml", "ukazka.rtf", "ukazka.docx", "ukazka.xlsx", "ukazka.pptx",
            "ukazka.odt", "ukazka.doc", "ukazka.xls", "ukazka.pdf", "ukazka.zip"};

    private static final class Sample {
        final String extension;
        final byte[] bytes;

        Sample(String extension, byte[] bytes) {
            this.extension = extension;
            this.bytes = bytes;
        }
    }

    private Warmup() {
    }

    /** Starts warming up on a thread of its own, at low priority; the start-up does not wait for it. */
    static Thread start(CancellationToken stop) {
        Thread thread = new Thread(() -> {
            try {
                run(Extractors.standard(), BUDGET_MILLIS, stop);
            } catch (RuntimeException | LinkageError e) {
                // the first search is only slower without it
            }
        }, "stopar-warmup");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        thread.start();
        return thread;
    }

    /**
     * Runs for about {@code budgetMillis}, or until {@code stop} is cancelled, which it notices at the
     * next block. A sample that cannot be found or read warms nothing and stops nothing.
     */
    static void run(Extractors extractors, long budgetMillis, CancellationToken stop) {
        List<Sample> samples = load();
        if (samples.isEmpty()) {
            return;
        }
        List<SearchOptions> searches = searches();
        List<TextMatcher> matchers = new ArrayList<>();
        for (SearchOptions options : searches) {
            matchers.add(new ExpressionMatcher(options));
        }

        long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(budgetMillis);
        int round = 0;
        while (true) {
            SearchOptions options = searches.get(round % searches.size());
            TextMatcher matcher = matchers.get(round % matchers.size());
            ReadContext context = ReadContext.of(options, extractors).withToken(stop);
            for (Sample sample : samples) {
                if (stop.isCancelled() || System.nanoTime() >= end) {
                    return;
                }
                try {
                    extractors.extract(sample.extension, new BytesInput(sample.bytes), context, (location, text) -> {
                        stop.throwIfCancelled();
                        matcher.matches(text);
                    });
                } catch (CancelledException e) {
                    return;
                } catch (IOException | RuntimeException | StackOverflowError e) {
                    // a sample that does not read is no reason not to go on
                }
            }
            round++;
        }
    }

    private static List<SearchOptions> searches() {
        List<SearchOptions> searches = new ArrayList<>();
        searches.add(search("zakazka", false, false, false, true));
        searches.add(search("Zakázka", true, false, false, false));
        searches.add(search("fakt*ra 2*", false, false, false, true));
        searches.add(search("\\b\\d{3,}\\b", false, true, false, true));
        searches.add(search("smlouva", false, false, true, true));
        return searches;
    }

    private static SearchOptions search(String query, boolean caseSensitive, boolean regex, boolean wholeWord, boolean fold) {
        SearchOptions options = new SearchOptions();
        options.setQuery(query);
        options.setCaseSensitive(caseSensitive);
        options.setUseRegex(regex);
        options.setWholeWord(wholeWord);
        options.setIgnoreDiacritics(fold);
        options.setSearchZip(true);
        return options;
    }

    private static List<Sample> load() {
        List<Sample> samples = new ArrayList<>();
        for (String name : SAMPLES) {
            byte[] bytes = resource(FOLDER + name);
            if (bytes != null) {
                samples.add(new Sample(name.substring(name.lastIndexOf('.')), bytes));
            }
        }
        return samples;
    }

    private static byte @Nullable [] resource(String name) {
        try (InputStream in = Warmup.class.getResourceAsStream(name)) {
            if (in == null) {
                return null;
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] chunk = new byte[16384];
            int n;
            while ((n = in.read(chunk)) > 0) {
                out.write(chunk, 0, n);
            }
            return out.toByteArray();
        } catch (IOException e) {
            return null;
        }
    }
}
