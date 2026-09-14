package cz.nyoncode.stopar.formats;

import cz.nyoncode.stopar.core.extract.Extractors;
import cz.nyoncode.stopar.core.extract.ReadContext;
import cz.nyoncode.stopar.core.io.BytesInput;
import cz.nyoncode.stopar.core.model.FileResult;
import cz.nyoncode.stopar.core.model.ScanError;
import cz.nyoncode.stopar.core.model.SearchMode;
import cz.nyoncode.stopar.core.model.SearchSummary;
import cz.nyoncode.stopar.core.model.SkipReason;
import cz.nyoncode.stopar.core.model.TextBlock;
import cz.nyoncode.stopar.core.search.SearchEngine;
import cz.nyoncode.stopar.core.search.SearchListener;
import cz.nyoncode.stopar.core.search.SearchOptions;
import cz.nyoncode.stopar.core.util.CancellationToken;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Reading test documents the way the application does: through the registry found on the class path. */
final class Documents {

    /** A notice a reader gave about something it left unread. */
    static final class Notice {
        final String reason;
        final SkipReason kind;

        Notice(String reason, SkipReason kind) {
            this.reason = reason;
            this.kind = kind;
        }

        @Override
        public String toString() {
            return kind + ": " + reason;
        }
    }

    private Documents() {
    }

    static SearchOptions options() {
        SearchOptions options = new SearchOptions();
        options.setSearchZip(true);
        return options;
    }

    static List<TextBlock> blocks(String extension, byte[] bytes) throws IOException {
        return blocks(extension, bytes, options(), new ArrayList<>());
    }

    static List<TextBlock> blocks(String extension, byte[] bytes, SearchOptions options, List<Notice> notices)
            throws IOException {
        ReadContext context = ReadContext.of(options, Extractors.standard())
                .withNotice((reason, kind) -> notices.add(new Notice(reason, kind)));
        return Extractors.standard().extractAll(extension, new BytesInput(bytes), context);
    }

    static boolean contains(List<TextBlock> blocks, String location, String text) {
        for (TextBlock block : blocks) {
            if (block.location().equals(location) && block.text().contains(text)) {
                return true;
            }
        }
        return false;
    }

    static boolean anyText(List<TextBlock> blocks, String text) {
        for (TextBlock block : blocks) {
            if (block.text().contains(text)) {
                return true;
            }
        }
        return false;
    }

    /** The outcome of a whole search over a folder. */
    static final class Outcome {
        final List<FileResult> results = Collections.synchronizedList(new ArrayList<>());
        final List<ScanError> errors = Collections.synchronizedList(new ArrayList<>());
        SearchSummary summary;

        Outcome() {
            summary = new SearchSummary(0, 0, 0, false, 0, 0);
        }

        FileResult result(String fileName) {
            synchronized (results) {
                for (FileResult result : results) {
                    if (result.fileName().equals(fileName)) {
                        return result;
                    }
                }
            }
            throw new AssertionError("No result for " + fileName + " in " + results);
        }
    }

    static Outcome search(Path root, String query, SearchMode mode, boolean searchZip) {
        SearchOptions options = new SearchOptions();
        options.setRootPath(root.toString());
        options.setQuery(query);
        options.setMode(mode);
        options.setIgnoreDiacritics(true);
        options.setSearchZip(searchZip);
        Outcome outcome = new Outcome();
        outcome.summary = new SearchEngine(Extractors.standard()).run(options, CancellationToken.none(), new SearchListener() {
            @Override
            public void resultFound(FileResult result) {
                outcome.results.add(result);
            }

            @Override
            public void errorFound(ScanError error) {
                outcome.errors.add(error);
            }
        });
        return outcome;
    }
}
