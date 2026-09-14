package cz.nyoncode.stopar.formats.support;

import cz.nyoncode.stopar.core.extract.ExtractionFailedException;
import cz.nyoncode.stopar.core.io.RandomInput;
import cz.nyoncode.stopar.core.io.ZipArchive;
import cz.nyoncode.stopar.formats.cfb.CompoundFile;

import java.io.IOException;
import java.nio.file.FileSystemException;

/** Opening the ZIP package an OOXML or OpenDocument file is. */
public final class Containers {

    /** What the user reads about a package that is not one. */
    public static final String DAMAGED = "Dokument je poškozený nebo v neobvyklém formátu.";

    /** What the user reads about a package locked with a password. */
    public static final String LOCKED = "Dokument je chráněný heslem.";

    private Containers() {
    }

    /**
     * The package of a document.
     *
     * @throws ExtractionFailedException when the file is no ZIP archive: damaged, or — for Office —
     *                                   locked with a password, which turns the package into a compound
     *                                   file with an {@code EncryptedPackage} stream
     */
    public static ZipArchive open(RandomInput input) throws IOException {
        try {
            return ZipArchive.open(input);
        } catch (FileSystemException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            if (isEncryptedOffice(input)) {
                throw ExtractionFailedException.locked(LOCKED, e);
            }
            throw new ExtractionFailedException(DAMAGED, e);
        }
    }

    private static boolean isEncryptedOffice(RandomInput input) {
        try {
            return CompoundFile.hasSignature(input) && CompoundFile.open(input).find("EncryptedPackage") != null;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }
}
