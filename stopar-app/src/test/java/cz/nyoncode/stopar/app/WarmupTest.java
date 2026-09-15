package cz.nyoncode.stopar.app;

import cz.nyoncode.stopar.core.extract.Extractors;
import cz.nyoncode.stopar.core.extract.ReadContext;
import cz.nyoncode.stopar.core.io.BytesInput;
import cz.nyoncode.stopar.core.model.TextBlock;
import cz.nyoncode.stopar.core.search.SearchOptions;
import cz.nyoncode.stopar.core.util.CancellationToken;
import cz.nyoncode.stopar.core.util.Texts;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The splash warm-up: samples that are really read by their readers, and a budget that is kept. */
class WarmupTest {

    @Test
    @DisplayName("The samples in the application are the ones the test kit builds, and all of them are warmed")
    void samplesMatchTheGenerator() throws IOException {
        Map<String, byte[]> built = WarmupSamples.build();
        assertEquals(new TreeSet<>(built.keySet()), new TreeSet<>(Arrays.asList(Warmup.SAMPLES)));
        for (Map.Entry<String, byte[]> sample : built.entrySet()) {
            byte[] shipped = Files.readAllBytes(Paths.get(WarmupSamples.FOLDER, sample.getKey()));
            assertArrayEquals(sample.getValue(), shipped, () -> sample.getKey() + " differs; run WarmupSamples.main");
        }
    }

    @Test
    @DisplayName("Every sample is read by its own reader and its text comes out, so the warm-up exercises that reader")
    void everySampleIsReadByItsReader() throws IOException {
        Extractors extractors = Extractors.standard();
        SearchOptions options = new SearchOptions();
        options.setSearchZip(true);
        for (String name : Warmup.SAMPLES) {
            String extension = name.substring(name.lastIndexOf('.'));
            assertTrue(extractors.isSupported(extension), name);
            byte[] bytes = Files.readAllBytes(Paths.get(WarmupSamples.FOLDER, name));
            List<TextBlock> blocks = extractors.extractAll(extension, new BytesInput(bytes), ReadContext.of(options, extractors));
            assertFalse(blocks.isEmpty(), name);
            assertTrue(blocks.stream().anyMatch(b -> Texts.containsIgnoreCase(b.text(), "smlouva")), () -> name + ": " + blocks.get(0).text());
        }
    }

    @Test
    @DisplayName("The warm-up keeps to its budget")
    void keepsToItsBudget() {
        long start = System.nanoTime();

        Warmup.run(Extractors.standard(), 300, CancellationToken.none());

        long millis = (System.nanoTime() - start) / 1_000_000;
        assertTrue(millis >= 300 && millis < 3000, "took " + millis + " ms");
    }

    @Test
    @DisplayName("A search starting stops the warm-up at once, so it takes no cores from the search")
    void stopsWhenTheSearchStarts() throws InterruptedException {
        CancellationToken stop = new CancellationToken();
        Thread thread = Warmup.start(stop);
        Thread.sleep(200);
        assertTrue(thread.isAlive(), "still warming up within its budget");

        long start = System.nanoTime();
        stop.cancel();
        thread.join(1000);

        assertFalse(thread.isAlive(), "stopped");
        assertTrue((System.nanoTime() - start) / 1_000_000 < 500, "stopped within half a second");
    }
}
