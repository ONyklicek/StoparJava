package cz.nyoncode.stopar.formats;

import cz.nyoncode.stopar.core.extract.BlockSink;
import cz.nyoncode.stopar.core.extract.Extractors;
import cz.nyoncode.stopar.core.extract.ExtractionFailedException;
import cz.nyoncode.stopar.core.extract.ReadContext;
import cz.nyoncode.stopar.core.io.BytesInput;
import cz.nyoncode.stopar.core.model.TextBlock;
import cz.nyoncode.stopar.core.util.CancellationToken;
import cz.nyoncode.stopar.core.util.CancelledException;
import cz.nyoncode.stopar.testkit.office.Docx;
import cz.nyoncode.stopar.testkit.office.OfficeSamples;
import cz.nyoncode.stopar.testkit.office.Pptx;
import cz.nyoncode.stopar.testkit.office.Xls;
import cz.nyoncode.stopar.testkit.office.Xlsx;
import cz.nyoncode.stopar.testkit.office.ZipWriter;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Damaged files, cancellation and determinism. A reader may fail on a file; it may not fail with anything
 * but a message for the user, and it may not swallow the engine's own signals.
 */
class RobustnessTest {

    private static Stream<Arguments> samples() {
        Xlsx workbook = new Xlsx();
        int amount = workbook.style(4);
        workbook.sheet("List1").text("A1", "první").number("B1", "12480.5", amount).formula("C1", "A1&B1", "x");
        workbook.sheet("List2").text("A1", "druhý");
        workbook.comments("komentář");

        Xls xls = new Xls();
        int date = xls.style(14);
        xls.sheet("List1").label(0, 0, "první").number(0, 1, 46034, date).formulaText(0, 2, "text vzorce");
        xls.sheet("List2").label(0, 0, "druhý").rk(1, 1, Xls.rkInteger(5), Xls.DEFAULT_STYLE);

        return Stream.of(
                Arguments.of(".docx", new Docx().document("první", "druhý").header(1, "záhlaví").footnotes("pozn").build()),
                Arguments.of(".xlsx", workbook.build()),
                Arguments.of(".pptx", new Pptx().slide("první", "druhý").slide("třetí").notes(1, "poznámka").build()),
                Arguments.of(".odt", OfficeSamples.openDocument("druhý")),
                Arguments.of(".doc", OfficeSamples.wordBinary()),
                Arguments.of(".xls", xls.build()),
                Arguments.of(".zip", new ZipWriter().add("a.txt", "první\ndruhý").add("b.docx", OfficeSamples.wordOpenXml("třetí")).build()));
    }

    private static ReadContext context() {
        return ReadContext.of(Documents.options(), Extractors.standard());
    }

    private static List<TextBlock> read(String extension, byte[] bytes) throws IOException {
        return Extractors.standard().extractAll(extension, new BytesInput(bytes), context());
    }

    /** Reads a damaged file: either it gives something, or it fails with a message; nothing else. */
    private static void survives(String extension, byte[] bytes) {
        try {
            read(extension, bytes);
        } catch (ExtractionFailedException e) {
            assertFalse(e.getMessage().isEmpty());
        } catch (IOException | RuntimeException | StackOverflowError e) {
            throw new AssertionError(extension + " failed with " + e, e);
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("samples")
    void reading_the_same_file_twice_gives_the_same_blocks(String extension, byte[] bytes) throws IOException {
        List<TextBlock> first = read(extension, bytes);
        List<TextBlock> second = read(extension, bytes);
        assertTrue(first.size() >= 2, first.toString());
        assertEquals(first, second);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("samples")
    void random_bytes_fail_with_a_message(String extension, byte[] ignored) {
        Random random = new Random(extension.hashCode());
        for (int i = 0; i < 20; i++) {
            byte[] noise = new byte[random.nextInt(5000)];
            random.nextBytes(noise);
            if (i % 2 == 0 && noise.length >= 8) {
                // noise behind a genuine signature gets further into the reader
                byte[] signature = extension.equals(".doc") || extension.equals(".xls")
                        ? new byte[] {(byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0, (byte) 0xA1, (byte) 0xB1, 0x1A, (byte) 0xE1}
                        : new byte[] {0x50, 0x4B, 0x03, 0x04};
                System.arraycopy(signature, 0, noise, 0, signature.length);
            }
            survives(extension, noise);
        }
        if (!extension.equals(".zip")) {
            assertThrows(ExtractionFailedException.class, () -> read(extension, new byte[0]));
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("samples")
    void truncated_files_fail_with_a_message(String extension, byte[] bytes) {
        for (int length = 0; length < bytes.length; length += Math.max(1, bytes.length / 97)) {
            survives(extension, Arrays.copyOf(bytes, length));
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("samples")
    void flipped_bytes_fail_with_a_message(String extension, byte[] bytes) {
        Random random = new Random(42);
        for (int i = 0; i < 300; i++) {
            byte[] damaged = bytes.clone();
            int flips = 1 + random.nextInt(8);
            for (int f = 0; f < flips; f++) {
                damaged[random.nextInt(damaged.length)] = (byte) random.nextInt(256);
            }
            survives(extension, damaged);
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("samples")
    void cancellation_from_the_sink_passes_through(String extension, byte[] bytes) {
        CancelledException stop = new CancelledException();
        CancelledException thrown = assertThrows(CancelledException.class, () ->
                Extractors.standard().extract(extension, new BytesInput(bytes), context(), (location, text) -> {
                    throw stop;
                }));
        assertSame(stop, thrown);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("samples")
    void other_signals_from_the_sink_pass_through_untouched(String extension, byte[] bytes) {
        IllegalStateException signal = new IllegalStateException("from the sink");
        List<String> seen = new ArrayList<>();
        BlockSink sink = (location, text) -> {
            seen.add(location);
            throw signal;
        };
        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> Extractors.standard().extract(extension, new BytesInput(bytes), context(), sink));
        assertSame(signal, thrown);
        assertEquals(1, seen.size());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("samples")
    void a_cancelled_token_stops_the_read(String extension, byte[] bytes) {
        CancellationToken token = new CancellationToken();
        token.cancel();
        ReadContext cancelled = context().withToken(token);
        assertThrows(CancelledException.class, () -> Extractors.standard().extract(extension, new BytesInput(bytes), cancelled,
                (location, text) -> token.throwIfCancelled()));
    }
}
