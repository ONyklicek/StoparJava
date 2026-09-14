package cz.nyoncode.stopar.core.search;

import cz.nyoncode.stopar.core.model.FileResult;
import cz.nyoncode.stopar.core.model.ScanError;
import cz.nyoncode.stopar.core.model.ScanProgress;

/**
 * What a run reports while it goes. Called from worker threads: buffer, do not touch the UI from here.
 */
public interface SearchListener {

    default void resultFound(FileResult result) {
    }

    default void errorFound(ScanError error) {
    }

    default void progressChanged(ScanProgress progress) {
    }
}
