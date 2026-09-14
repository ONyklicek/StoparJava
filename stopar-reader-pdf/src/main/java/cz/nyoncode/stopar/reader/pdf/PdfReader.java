package cz.nyoncode.stopar.reader.pdf;

import cz.nyoncode.stopar.core.annotation.ThreadSafe;
import cz.nyoncode.stopar.core.extract.BlockSink;
import cz.nyoncode.stopar.core.extract.DocumentReader;
import cz.nyoncode.stopar.core.extract.ExtractionFailedException;
import cz.nyoncode.stopar.core.extract.ReadContext;
import cz.nyoncode.stopar.core.io.RandomInput;
import cz.nyoncode.stopar.core.util.CancellationToken;
import cz.nyoncode.stopar.core.util.CancelledException;
import cz.nyoncode.stopar.core.util.Texts;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Collections;
import java.util.Set;

/**
 * The text of a PDF, one block per page: {@code "Strana 3"}. Pages without text give no block but
 * still count, so the number is the one a viewer shows. A page that cannot be read is skipped; a
 * document whose pages hold no text at all is reported as a scan.
 *
 * <p>Stateless: everything about one document lives in objects created for the call.
 */
@ThreadSafe
public final class PdfReader implements DocumentReader {

    static final String CANNOT_OPEN = "PDF se nepodařilo otevřít.";
    static final String PASSWORD = "PDF je chráněné heslem.";
    static final String ONLY_IMAGES = "PDF je jen obrázek (nejspíš sken), text v něm není.";

    private static final Set<String> EXTENSIONS = Collections.singleton(".pdf");

    @Override
    public String id() {
        return "pdf";
    }

    @Override
    public Set<String> extensions() {
        return EXTENSIONS;
    }

    @Override
    public boolean hasBinaryFallback(String extension) {
        return false;
    }

    @Override
    public void read(String extension, RandomInput input, ReadContext context, BlockSink sink) throws IOException {
        CancellationToken token = context.token();
        PdfFile file;
        PageTree pages;
        try {
            file = PdfFile.open(input);
            pages = file.pages();
        } catch (CancelledException e) {
            throw e;
        } catch (UncheckedIOException e) {
            throw e.getCause();
        } catch (PdfPasswordException e) {
            throw new ExtractionFailedException(PASSWORD, e);
        } catch (RuntimeException | StackOverflowError e) {
            throw new ExtractionFailedException(CANNOT_OPEN, e);
        }

        TextExtractor extractor = new TextExtractor(file, token);
        int pageNumber = 0;
        boolean anyText = false;
        while (true) {
            token.throwIfCancelled();
            String text;
            try {
                PageTree.Page page = pages.next();
                if (page == null) {
                    break;
                }
                pageNumber++;
                text = extractor.pageText(page);
            } catch (CancelledException e) {
                throw e;
            } catch (UncheckedIOException e) {
                throw e.getCause();
            } catch (PdfPasswordException e) {
                throw new ExtractionFailedException(PASSWORD, e);
            } catch (RuntimeException | StackOverflowError e) {
                if (pageNumber == 0) {
                    throw new ExtractionFailedException(CANNOT_OPEN, e);
                }
                // a damaged page is left out; the others are still worth reading
                continue;
            }
            if (!Texts.hasText(text)) {
                continue;
            }
            anyText = true;
            sink.accept("Strana " + pageNumber, text);
        }
        if (!anyText && pageNumber > 0) {
            throw new ExtractionFailedException(ONLY_IMAGES);
        }
    }
}
