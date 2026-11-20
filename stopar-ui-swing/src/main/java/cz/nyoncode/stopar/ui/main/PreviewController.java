package cz.nyoncode.stopar.ui.main;

import cz.nyoncode.stopar.core.annotation.NotThreadSafe;
import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.model.FileResult;
import cz.nyoncode.stopar.core.model.Locations;
import cz.nyoncode.stopar.core.model.Occurrence;
import cz.nyoncode.stopar.core.model.SearchMode;
import cz.nyoncode.stopar.core.preview.Context;
import cz.nyoncode.stopar.core.preview.SheetSlice;
import cz.nyoncode.stopar.core.preview.Sheets;
import cz.nyoncode.stopar.core.preview.SourceSlice;
import cz.nyoncode.stopar.core.preview.Sources;
import cz.nyoncode.stopar.core.preview.Surroundings;
import cz.nyoncode.stopar.core.search.SearchOptions;
import cz.nyoncode.stopar.core.util.CancellationToken;

import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

/**
 * Which match the preview stands on, and reading its surroundings back from the file.
 *
 * <p>The passage the search kept is on screen the moment a row is clicked; what sits around it is read
 * off the event thread after a short pause, so holding an arrow key down costs one read instead of
 * fifty. The last few neighbourhoods are remembered, so going back to a file just looked at is free.
 */
@NotThreadSafe
final class PreviewController {

    /** What the window does when stepping runs off the current file. */
    interface Neighbours {
        /** Selects the next or previous visible row; returns it, or null at either end. */
        @Nullable FileResult move(FileResult from, int direction);

        void notice(String message);
    }

    private static final int REMEMBERED = 32;
    private static final int PANEL_DELAY = 120;
    private static final int DETACHED_DELAY = 300;
    private static final int DETACHED_BUDGET_CHARS = 120_000;
    private static final int DETACHED_CELL_BUDGET = 20_000;
    /** Lines either side of a match in a text file: what the panel has room for. */
    private static final int SOURCE_RADIUS = 12;
    private static final int DETACHED_SOURCE_RADIUS = 40;

    private final PreviewPane pane;
    private final Supplier<SearchOptions> options;
    private final Neighbours neighbours;
    private final ExecutorService reader = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "stopar-preview");
        thread.setDaemon(true);
        return thread;
    });

    private final Map<String, Surroundings> surroundings = new HashMap<>();
    private final Map<String, SheetSlice> slices = new HashMap<>();
    private final Map<String, Boolean> read = new HashMap<>();

    private @Nullable FileResult file;
    private int occurrenceIndex;
    private int matchIndex;
    private SearchMode ranMode = SearchMode.BOTH;
    private @Nullable DetachedPreview detached;

    private final Timer panelTimer;
    private final Timer detachedTimer;
    private int panelGeneration;
    private int detachedGeneration;

    /**
     * The reads under way. Moving on stops them at the next block, so arrowing past a few big logs does
     * not leave each of them being read to the match after nobody is looking any more.
     */
    private @Nullable CancellationToken panelRead;
    private @Nullable String panelReadKey;
    private @Nullable CancellationToken detachedRead;

    PreviewController(PreviewPane pane, Supplier<SearchOptions> options, Neighbours neighbours) {
        this.pane = pane;
        this.options = options;
        this.neighbours = neighbours;
        pane.onStep(this::step);
        pane.onJump(index -> {
            FileResult current = file;
            if (current != null) {
                show(current, index, 0);
            }
        });
        panelTimer = new Timer(PANEL_DELAY, e -> readForPanel());
        panelTimer.setRepeats(false);
        detachedTimer = new Timer(DETACHED_DELAY, e -> readForDetached());
        detachedTimer.setRepeats(false);
    }

    void setRanMode(SearchMode mode) {
        ranMode = mode;
    }

    void forget() {
        surroundings.clear();
        slices.clear();
        read.clear();
    }

    @Nullable FileResult file() {
        return file;
    }

    /** The block being looked at, or null. */
    @Nullable Occurrence occurrence() {
        FileResult current = file;
        if (current == null || occurrenceIndex >= current.occurrences().size()) {
            return null;
        }
        return current.occurrences().get(occurrenceIndex);
    }

    // ---------------------------------------------------------------- showing

    void show(@Nullable FileResult target, int occurrence, int match) {
        file = target;
        pane.showFile(target);
        if (target == null) {
            stopPanelRead(null);
            pane.showMessage("Vyberte soubor v tabulce", "Šipkami se pohybujete po řádcích, F3 skáče na další výskyt.");
            pushToDetached();
            return;
        }
        List<Occurrence> occurrences = target.occurrences();
        if (occurrences.isEmpty() || target.nameOnly()) {
            stopPanelRead(null);
            occurrenceIndex = 0;
            matchIndex = 0;
            String[] message = nameMatchMessage(target);
            pane.showMessage(message[0], message[1]);
            pushToDetached();
            return;
        }
        occurrenceIndex = Math.max(0, Math.min(occurrence, occurrences.size() - 1));
        Occurrence current = occurrences.get(occurrenceIndex);
        matchIndex = Math.max(0, Math.min(match, current.count() - 1));

        String key = key(target, current, Context.DEFAULT_RADIUS);
        stopPanelRead(key);
        SheetSlice slice = slices.get(key);
        pane.showMatch(target, occurrenceIndex, matchIndex, flatIndex(target, occurrenceIndex, matchIndex),
                surroundings.get(key), slice);
        pane.scrollToMatch(slice != null);
        if (current.blockIndex() >= 0 && !read.containsKey(key)) {
            panelGeneration++;
            panelTimer.restart();
        }
        pushToDetached();
    }

    /**
     * What the panel says instead of a passage: nothing was found inside, nothing was looked for inside,
     * or the inside could not be read at all.
     */
    private String[] nameMatchMessage(FileResult target) {
        String where = !target.occurrences().isEmpty()
                && Locations.FOLDER_NAME.equals(target.occurrences().get(0).location())
                ? "Shoda je v názvu složky."
                : "Shoda je v názvu souboru.";
        String reason = target.unreadableReason();
        if (reason != null) {
            return new String[] {reason, where};
        }
        return new String[] {where, ranMode == SearchMode.FILE_NAMES
                ? "Hledalo se jen v názvech, dovnitř se nedívalo."
                : "Uvnitř souboru se nic nenašlo."};
    }

    static int flatIndex(FileResult file, int occurrence, int match) {
        int index = 0;
        for (int i = 0; i < occurrence && i < file.occurrences().size(); i++) {
            index += file.occurrences().get(i).count();
        }
        return index + match;
    }

    private static String key(FileResult file, Occurrence occurrence, int reach) {
        return file.fullPath() + "#" + occurrence.blockIndex() + "@" + reach;
    }

    // ---------------------------------------------------------------- stepping

    /** Match by match, rolling over into the next or previous file, the way Find works in a browser. */
    void step(int direction) {
        FileResult current = file;
        if (current == null || current.occurrences().isEmpty() || current.nameOnly()) {
            moveToNeighbour(direction);
            return;
        }
        int occurrence = occurrenceIndex;
        int match = matchIndex + direction;
        List<Occurrence> occurrences = current.occurrences();
        while (occurrence >= 0 && occurrence < occurrences.size()) {
            int count = occurrences.get(occurrence).count();
            if (match >= 0 && match < count) {
                show(current, occurrence, match);
                return;
            }
            occurrence += direction;
            if (occurrence < 0 || occurrence >= occurrences.size()) {
                break;
            }
            match = direction > 0 ? 0 : occurrences.get(occurrence).count() - 1;
        }
        moveToNeighbour(direction);
    }

    private void moveToNeighbour(int direction) {
        FileResult current = file;
        FileResult target = current == null ? null : neighbours.move(current, direction);
        if (target == null) {
            neighbours.notice(direction > 0 ? "Poslední výskyt." : "První výskyt.");
            return;
        }
        int lastOccurrence = Math.max(0, target.occurrences().size() - 1);
        int lastMatch = target.occurrences().isEmpty() ? 0 : Math.max(0, target.occurrences().get(lastOccurrence).count() - 1);
        show(target, direction > 0 ? 0 : lastOccurrence, direction > 0 ? 0 : lastMatch);
    }

    // ---------------------------------------------------------------- reading around the match

    private void readForPanel() {
        FileResult target = file;
        if (target == null || target.nameOnly() || occurrenceIndex >= target.occurrences().size()) {
            return;
        }
        Occurrence occurrence = target.occurrences().get(occurrenceIndex);
        int generation = panelGeneration;
        String path = target.fullPath();
        int block = occurrence.blockIndex();
        SearchOptions run = options.get();
        String key = key(target, occurrence, Context.DEFAULT_RADIUS);
        stopPanelRead(null);
        CancellationToken token = new CancellationToken();
        panelRead = token;
        panelReadKey = key;
        String location = occurrence.location();
        reader.execute(() -> {
            SourceSlice lines = Sources.read(path, location, run, SOURCE_RADIUS, token);
            SheetSlice slice = lines != null ? null : Sheets.read(path, block, run, token);
            Surroundings around = lines != null ? new Surroundings(lines)
                    : slice != null ? Surroundings.NONE : Context.read(path, block, run, token);
            // Stopped part-way, what came back is not the neighbourhood and must not be remembered as one.
            if (token.isCancelled()) {
                return;
            }
            SwingUtilities.invokeLater(() -> {
                if (panelRead == token) {
                    panelRead = null;
                    panelReadKey = null;
                }
                remember(key, around, slice);
                // The selection may have moved on while this was being read.
                if (generation != panelGeneration || file != target || occurrenceIndex >= target.occurrences().size()
                        || target.occurrences().get(occurrenceIndex) != occurrence) {
                    return;
                }
                pane.showMatch(target, occurrenceIndex, matchIndex, flatIndex(target, occurrenceIndex, matchIndex), around, slice);
                pane.scrollToMatch(slice != null);
                DetachedPreview window = detached;
                if (window != null) {
                    window.offerSurroundings(target, occurrence, around, slice);
                }
            });
        });
    }

    /** Stops the panel's read, unless it is the one for {@code keep}, which is still wanted. */
    private void stopPanelRead(@Nullable String keep) {
        CancellationToken running = panelRead;
        if (running != null && (keep == null || !keep.equals(panelReadKey))) {
            running.cancel();
            panelRead = null;
            panelReadKey = null;
        }
    }

    private void stopDetachedRead() {
        CancellationToken running = detachedRead;
        if (running != null) {
            running.cancel();
            detachedRead = null;
        }
    }

    private void remember(String key, Surroundings around, @Nullable SheetSlice slice) {
        if (read.size() >= REMEMBERED) {
            forget();
        }
        surroundings.put(key, around);
        if (slice != null) {
            slices.put(key, slice);
        }
        read.put(key, Boolean.TRUE);
    }

    // ---------------------------------------------------------------- detached window

    void attach(DetachedPreview window) {
        detached = window;
        pushToDetached();
    }

    void detach() {
        detached = null;
        detachedGeneration++;
        stopDetachedRead();
    }

    private void pushToDetached() {
        DetachedPreview window = detached;
        FileResult target = file;
        if (window == null || target == null) {
            return;
        }
        window.showFromMain(target, occurrenceIndex, matchIndex);
        if (!target.nameOnly() && occurrenceIndex < target.occurrences().size()) {
            Occurrence occurrence = target.occurrences().get(occurrenceIndex);
            String key = key(target, occurrence, Context.DEFAULT_RADIUS);
            if (read.containsKey(key)) {
                window.offerSurroundings(target, occurrence, surroundings.get(key), slices.get(key));
            }
        }
        requestDetachedContext();
    }

    /** The wider neighbourhood the detached window shows; read after a longer pause, or cancelled by the next row. */
    void requestDetachedContext() {
        DetachedPreview window = detached;
        if (window == null) {
            return;
        }
        FileResult shown = window.shownFile();
        Occurrence occurrence = window.shownOccurrence();
        if (shown == null || occurrence == null || occurrence.blockIndex() < 0) {
            return;
        }
        int reach = Math.max(Context.DEFAULT_RADIUS, window.reach());
        String key = key(shown, occurrence, reach);
        if (read.containsKey(key)) {
            window.offerSurroundings(shown, occurrence, surroundings.get(key), slices.get(key));
            return;
        }
        detachedGeneration++;
        stopDetachedRead();
        detachedTimer.restart();
    }

    private void readForDetached() {
        DetachedPreview window = detached;
        if (window == null) {
            return;
        }
        FileResult shown = window.shownFile();
        Occurrence occurrence = window.shownOccurrence();
        if (shown == null || occurrence == null || occurrence.blockIndex() < 0) {
            return;
        }
        int reach = Math.max(Context.DEFAULT_RADIUS, window.reach());
        int generation = detachedGeneration;
        String path = shown.fullPath();
        int block = occurrence.blockIndex();
        SearchOptions run = options.get();
        String key = key(shown, occurrence, reach);
        stopDetachedRead();
        CancellationToken token = new CancellationToken();
        detachedRead = token;
        String location = occurrence.location();
        reader.execute(() -> {
            // The wider window reads lines in proportion: four blocks of a document are a dozen lines of a file.
            SourceSlice lines = Sources.read(path, location, run, Math.max(DETACHED_SOURCE_RADIUS, reach * 6), token);
            SheetSlice slice = lines != null ? null : Sheets.read(path, block, run, reach, DETACHED_CELL_BUDGET, token);
            Surroundings around = lines != null ? new Surroundings(lines) : slice != null ? Surroundings.NONE
                    : Context.read(path, block, run, reach, DETACHED_BUDGET_CHARS, token);
            if (token.isCancelled()) {
                return;
            }
            SwingUtilities.invokeLater(() -> {
                if (detachedRead == token) {
                    detachedRead = null;
                }
                remember(key, around, slice);
                DetachedPreview current = detached;
                if (generation == detachedGeneration && current != null) {
                    current.offerSurroundings(shown, occurrence, around, slice);
                }
            });
        });
    }

    void shutdown() {
        stopPanelRead(null);
        stopDetachedRead();
        reader.shutdownNow();
    }
}
