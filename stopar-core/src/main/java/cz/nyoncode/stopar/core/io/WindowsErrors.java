package cz.nyoncode.stopar.core.io;

import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.annotation.ThreadSafe;
import cz.nyoncode.stopar.core.util.Texts;

import java.io.FileInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Locale;

/**
 * Recognises a file that another program holds, whatever language Windows speaks.
 *
 * <p>Java passes a Windows error on as text only, and the text is in the language of the
 * installation: "The process cannot access the file because it is being used by another process"
 * on an English one, "Proces nemůže přistupovat k souboru, protože jej používá jiný proces" on a
 * Czech one. The error code is not exposed. So the texts are learnt from Windows itself, the first
 * time an error needs explaining, by causing both errors on a scratch file: a sharing violation and
 * a lock violation.
 */
@ThreadSafe
public final class WindowsErrors {

    private static final boolean WINDOWS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");

    private final @Nullable String sharingViolation;
    private final @Nullable String lockViolation;

    WindowsErrors(@Nullable String sharingViolation, @Nullable String lockViolation) {
        this.sharingViolation = normalise(sharingViolation);
        this.lockViolation = normalise(lockViolation);
    }

    /** Learnt once, on first use; not a single file is touched until an error actually needs it. */
    private static final class Holder {
        static final WindowsErrors SYSTEM = WINDOWS ? learn() : new WindowsErrors(null, null);
    }

    /** The texts of this installation. Elsewhere than on Windows it recognises nothing. */
    public static WindowsErrors system() {
        return Holder.SYSTEM;
    }

    /** Whether the error, or anything it was caused by, says another program has the file open or locked. */
    public boolean isHeldByAnotherProgram(Throwable error) {
        int depth = 0;
        for (Throwable e = error; e != null && depth < 8; e = e.getCause(), depth++) {
            if (!(e instanceof IOException)) {
                continue;
            }
            String text = normalise(e instanceof FileSystemException ? ((FileSystemException) e).getReason() : e.getMessage());
            if (text != null && (matches(text, sharingViolation) || matches(text, lockViolation))) {
                return true;
            }
        }
        return false;
    }

    private static boolean matches(String text, @Nullable String known) {
        return known != null && text.contains(known);
    }

    /** Windows ends its messages with a line break and sometimes a full stop; neither is part of the match. */
    private static @Nullable String normalise(@Nullable String text) {
        if (text == null) {
            return null;
        }
        String trimmed = Texts.trim(text);
        while (trimmed.endsWith(".")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed.isEmpty() ? null : trimmed;
    }

    // ---------------------------------------------------------------- learning the texts

    private static WindowsErrors learn() {
        Path folder = null;
        Path file = null;
        try {
            folder = Files.createTempDirectory("stopar-");
            file = folder.resolve("zkouska.tmp");
            return new WindowsErrors(sharingViolation(file), lockViolation(file));
        } catch (IOException | RuntimeException e) {
            // Without the texts only the English ones are recognised, by the caller.
            return new WindowsErrors(null, null);
        } finally {
            deleteQuietly(file);
            deleteQuietly(folder);
        }
    }

    /**
     * Deleting a file that is open without delete sharing. {@code FileInputStream} opens exactly like
     * that on Windows, which is why nothing that searches uses it.
     */
    private static @Nullable String sharingViolation(Path file) {
        try {
            Files.write(file, new byte[] {0});
            FileInputStream held = new FileInputStream(file.toFile());
            try {
                Files.delete(file);
            } catch (IOException e) {
                return reasonOf(e);
            } finally {
                held.close();
            }
        } catch (IOException | RuntimeException e) {
            // not learnt
        }
        return null;
    }

    /**
     * Reading a range that another handle has locked. Windows refuses a second handle even within the
     * same process, which is what Outlook, Access and accounting databases do to their files.
     */
    private static @Nullable String lockViolation(Path file) {
        try {
            Files.write(file, new byte[] {0});
            try (FileChannel owner = FileChannel.open(file, StandardOpenOption.READ, StandardOpenOption.WRITE);
                 FileChannel other = FileChannel.open(file, StandardOpenOption.READ)) {
                FileLock lock = owner.lock();
                try {
                    other.read(ByteBuffer.allocate(1), 0);
                } catch (IOException e) {
                    return reasonOf(e);
                } finally {
                    lock.release();
                }
            }
        } catch (IOException | RuntimeException e) {
            // not learnt
        }
        return null;
    }

    /** The text of a refusal that has only text; AccessDeniedException and its kind carry a class of their own. */
    private static @Nullable String reasonOf(IOException e) {
        if (e instanceof FileSystemException) {
            return e.getClass() == FileSystemException.class ? ((FileSystemException) e).getReason() : null;
        }
        return e.getMessage();
    }

    private static void deleteQuietly(@Nullable Path path) {
        if (path == null) {
            return;
        }
        try {
            Files.deleteIfExists(path);
        } catch (IOException | RuntimeException e) {
            // a scratch file in the temporary folder
        }
    }
}
