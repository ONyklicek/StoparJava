package cz.nyoncode.stopar.core.update;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;

/**
 * The helper an update starts from the downloaded jar: it waits until the old jar can be moved aside
 * (that is, until the application has exited), copies the new jar into its place and starts it. If
 * the copy fails, the old jar is put back rather than leaving the machine with no application at all.
 */
public final class Swapper {

    private static final int ATTEMPTS = 240;
    private static final long PAUSE_MILLIS = 250;

    private Swapper() {
    }

    /** Arguments: the jar to replace, the downloaded jar. */
    public static void main(String[] args) throws InterruptedException {
        if (args.length != 2) {
            return;
        }
        Path current = Paths.get(args[0]);
        Path downloaded = Paths.get(args[1]);
        Path previous = Paths.get(args[0] + ".old");

        for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
            try {
                Files.deleteIfExists(previous);
                Files.move(current, previous, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                // still in use by the application that is shutting down
                Thread.sleep(PAUSE_MILLIS);
                continue;
            }
            try {
                // Copied rather than moved: this very process runs from the downloaded jar.
                Files.copy(downloaded, current, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                try {
                    Files.move(previous, current, StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException ignored) {
                    // nothing more can be done from here
                }
            }
            start(current);
            return;
        }
    }

    private static void start(Path jar) {
        try {
            new ProcessBuilder(Arrays.asList(Updates.javaExecutable(), "-jar", jar.toString())).start();
        } catch (IOException e) {
            // the user starts it by hand
        }
    }
}
