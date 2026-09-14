package cz.nyoncode.stopar.core.settings;

import cz.nyoncode.stopar.core.annotation.NotThreadSafe;
import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.model.SearchMode;
import cz.nyoncode.stopar.core.query.Join;
import cz.nyoncode.stopar.core.query.Shape;
import cz.nyoncode.stopar.core.query.Shapes;
import cz.nyoncode.stopar.core.search.SearchOptions;
import cz.nyoncode.stopar.core.util.Json;
import cz.nyoncode.stopar.core.util.Texts;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Settings kept between runs, in the same JSON shape the original application wrote (property names
 * in PascalCase, enums as numbers), so a settings file can be carried over. The search term is
 * deliberately not part of it. Any failure here is swallowed: settings must never be able to take
 * the application down.
 */
@NotThreadSafe
public final class AppSettings {

    public static final int MAX_RECENT_FOLDERS = 10;

    /** The file that makes a copy portable. It ships in the portable download and nowhere else. */
    public static final String PORTABLE_MARKER = "Stopar.portable";

    /** The file name. Not the original's own, so the two editions never overwrite each other's update address. */
    public static final String FILE_NAME = "settings-java.json";

    /** What the original application called its file; read once when this edition has none yet. */
    public static final String ORIGINAL_FILE_NAME = "settings.json";

    /**
     * Lists that shipped as defaults before. A value that is still exactly one of these is cleared,
     * while a list somebody edited is left alone.
     */
    private static final List<String> FORMER_EXCLUDED_FOLDERS = Arrays.asList(
            "$RECYCLE.BIN;System Volume Information;.git;.svn;node_modules;obj;bin",
            "$RECYCLE.BIN;System Volume Information;.git;.svn;.hg;.vs;.idea;.vscode;"
                    + "node_modules;bower_components;vendor;packages;__pycache__;.venv;venv;"
                    + "obj;bin;dist;build;out;target;.next;.nuxt;.gradle;.cache;coverage;"
                    + "TestResults;artefakty");

    private static final List<String> FORMER_EXCLUDED_FILES = Arrays.asList(
            "*.min.js;*.min.css;*.map;package-lock.json;yarn.lock;pnpm-lock.yaml;"
                    + "composer.lock;Cargo.lock;poetry.lock;*.designer.cs;*.g.cs;*.g.i.cs");

    private SearchMode mode = SearchMode.BOTH;
    private boolean caseSensitive;
    private boolean wholeWord;
    private boolean useRegex;
    private boolean ignoreDiacritics = true;
    private boolean includeSubfolders = true;
    private boolean includeHidden;
    private boolean searchZip;
    private String extensions = "";
    private String excludedFolders = SearchOptions.Defaults.EXCLUDED_FOLDERS;
    private String excludedFiles = SearchOptions.Defaults.EXCLUDED_FILES;
    private int maxFileSizeMb = 200;
    private int maxDegreeOfParallelism = SearchOptions.Defaults.parallelism();
    private boolean filtersExpanded;
    private String theme = "System";
    private String updateUrl = SearchOptions.Defaults.UPDATE_URL;
    private String declinedVersion = "";
    private double windowWidth = 1280;
    private double windowHeight = 800;
    private boolean windowMaximized;
    private List<String> recentFolders = new ArrayList<>();
    private List<String> folders = new ArrayList<>();
    private Join termJoin = Join.ALL;
    private boolean rememberFolders = true;
    private List<String> hiddenColumns = new ArrayList<>(Arrays.asList("created"));
    private Map<String, Double> columnWidths = new TreeMap<>();
    private boolean showEmptyColumns = true;
    private List<Shape> shapes = new ArrayList<>();
    private boolean exportAllHits;
    private boolean exportWithoutText;
    private boolean archiveWithList = true;

    // ---------------------------------------------------------------- properties

    public SearchMode getMode() {
        return mode;
    }

    public void setMode(SearchMode mode) {
        this.mode = mode;
    }

    public boolean isCaseSensitive() {
        return caseSensitive;
    }

    public void setCaseSensitive(boolean caseSensitive) {
        this.caseSensitive = caseSensitive;
    }

    public boolean isWholeWord() {
        return wholeWord;
    }

    public void setWholeWord(boolean wholeWord) {
        this.wholeWord = wholeWord;
    }

    public boolean isUseRegex() {
        return useRegex;
    }

    public void setUseRegex(boolean useRegex) {
        this.useRegex = useRegex;
    }

    public boolean isIgnoreDiacritics() {
        return ignoreDiacritics;
    }

    public void setIgnoreDiacritics(boolean ignoreDiacritics) {
        this.ignoreDiacritics = ignoreDiacritics;
    }

    public boolean isIncludeSubfolders() {
        return includeSubfolders;
    }

    public void setIncludeSubfolders(boolean includeSubfolders) {
        this.includeSubfolders = includeSubfolders;
    }

    public boolean isIncludeHidden() {
        return includeHidden;
    }

    public void setIncludeHidden(boolean includeHidden) {
        this.includeHidden = includeHidden;
    }

    public boolean isSearchZip() {
        return searchZip;
    }

    public void setSearchZip(boolean searchZip) {
        this.searchZip = searchZip;
    }

    public String getExtensions() {
        return extensions;
    }

    public void setExtensions(@Nullable String extensions) {
        this.extensions = Texts.orEmpty(extensions);
    }

    public String getExcludedFolders() {
        return excludedFolders;
    }

    public void setExcludedFolders(@Nullable String excludedFolders) {
        this.excludedFolders = Texts.orEmpty(excludedFolders);
    }

    public String getExcludedFiles() {
        return excludedFiles;
    }

    public void setExcludedFiles(@Nullable String excludedFiles) {
        this.excludedFiles = Texts.orEmpty(excludedFiles);
    }

    public int getMaxFileSizeMb() {
        return maxFileSizeMb;
    }

    public void setMaxFileSizeMb(int maxFileSizeMb) {
        this.maxFileSizeMb = maxFileSizeMb;
    }

    public int getMaxDegreeOfParallelism() {
        return maxDegreeOfParallelism;
    }

    public void setMaxDegreeOfParallelism(int maxDegreeOfParallelism) {
        this.maxDegreeOfParallelism = maxDegreeOfParallelism;
    }

    /** Closed until the user opens it; then remembered like any other preference. */
    public boolean isFiltersExpanded() {
        return filtersExpanded;
    }

    public void setFiltersExpanded(boolean filtersExpanded) {
        this.filtersExpanded = filtersExpanded;
    }

    /** "Light", "Dark" or "System". */
    public String getTheme() {
        return theme;
    }

    public void setTheme(@Nullable String theme) {
        this.theme = theme == null ? "System" : theme;
    }

    /** Where to ask whether a newer build exists; anything that is not an https address means never ask. */
    public String getUpdateUrl() {
        return updateUrl;
    }

    public void setUpdateUrl(@Nullable String updateUrl) {
        this.updateUrl = Texts.orEmpty(updateUrl);
    }

    /** A version the user said no to, so the offer is made once and not every day. */
    public String getDeclinedVersion() {
        return declinedVersion;
    }

    public void setDeclinedVersion(@Nullable String declinedVersion) {
        this.declinedVersion = Texts.orEmpty(declinedVersion);
    }

    public double getWindowWidth() {
        return windowWidth;
    }

    public void setWindowWidth(double windowWidth) {
        this.windowWidth = windowWidth;
    }

    public double getWindowHeight() {
        return windowHeight;
    }

    public void setWindowHeight(double windowHeight) {
        this.windowHeight = windowHeight;
    }

    public boolean isWindowMaximized() {
        return windowMaximized;
    }

    public void setWindowMaximized(boolean windowMaximized) {
        this.windowMaximized = windowMaximized;
    }

    public List<String> getRecentFolders() {
        return recentFolders;
    }

    /**
     * The folders the window had listed when it was last closed. Somebody who searches the same two
     * shares every morning should find them both still there.
     */
    public List<String> getFolders() {
        return folders;
    }

    public Join getTermJoin() {
        return termJoin;
    }

    public void setTermJoin(Join termJoin) {
        this.termJoin = termJoin;
    }

    /**
     * Whether the folders searched are kept from one run to the next. Off is for the case where the
     * folder names are themselves the sensitive part. Nothing is encrypted instead: the key would
     * have to sit beside the file. Not writing it down is the only answer that holds.
     */
    public boolean isRememberFolders() {
        return rememberFolders;
    }

    public void setRememberFolders(boolean rememberFolders) {
        this.rememberFolders = rememberFolders;
    }

    /** Optional result columns the user switched off. */
    public List<String> getHiddenColumns() {
        return hiddenColumns;
    }

    /** Widths the user dragged the result columns to. */
    public Map<String, Double> getColumnWidths() {
        return columnWidths;
    }

    /** Whether the detached preview draws a spreadsheet column that nothing in the shown rows fills. */
    public boolean isShowEmptyColumns() {
        return showEmptyColumns;
    }

    public void setShowEmptyColumns(boolean showEmptyColumns) {
        this.showEmptyColumns = showEmptyColumns;
    }

    /**
     * The named forms the query builder offers. Empty means "the ones that ship"; once it is not empty
     * it is entirely theirs, deletions included.
     */
    public List<Shape> getShapes() {
        return shapes;
    }

    public void setShapes(List<Shape> shapes) {
        this.shapes = new ArrayList<>(shapes);
    }

    /** What the builder should offer: their list if they made one, otherwise ours. */
    public List<Shape> knownShapes() {
        return shapes.isEmpty() ? Shapes.BUILT_IN : shapes;
    }

    public boolean isExportAllHits() {
        return exportAllHits;
    }

    public void setExportAllHits(boolean exportAllHits) {
        this.exportAllHits = exportAllHits;
    }

    public boolean isExportWithoutText() {
        return exportWithoutText;
    }

    public void setExportWithoutText(boolean exportWithoutText) {
        this.exportWithoutText = exportWithoutText;
    }

    /** Whether a ZIP of the found files also carries the list of findings. */
    public boolean isArchiveWithList() {
        return archiveWithList;
    }

    public void setArchiveWithList(boolean archiveWithList) {
        this.archiveWithList = archiveWithList;
    }

    // ---------------------------------------------------------------- behaviour

    public void addRecentFolder(@Nullable String folder) {
        if (!rememberFolders || Texts.isBlank(folder)) {
            return;
        }
        recentFolders.removeIf(f -> f.equalsIgnoreCase(folder));
        recentFolders.add(0, folder);
        while (recentFolders.size() > MAX_RECENT_FOLDERS) {
            recentFolders.remove(recentFolders.size() - 1);
        }
    }

    public void applyTo(SearchOptions o) {
        o.setMode(mode);
        o.setCaseSensitive(caseSensitive);
        o.setWholeWord(wholeWord);
        o.setUseRegex(useRegex);
        o.setIgnoreDiacritics(ignoreDiacritics);
        o.setIncludeSubfolders(includeSubfolders);
        o.setIncludeHidden(includeHidden);
        o.setSearchZip(searchZip);
        o.setExtensions(extensions);
        o.setExcludedFolders(excludedFolders);
        o.setExcludedFiles(excludedFiles);
        o.setMaxFileSizeMb(maxFileSizeMb);
        o.setMaxDegreeOfParallelism(maxDegreeOfParallelism);
        o.setTermJoin(termJoin);
    }

    public void captureFrom(SearchOptions o) {
        mode = o.getMode();
        caseSensitive = o.isCaseSensitive();
        wholeWord = o.isWholeWord();
        useRegex = o.isUseRegex();
        ignoreDiacritics = o.isIgnoreDiacritics();
        includeSubfolders = o.isIncludeSubfolders();
        includeHidden = o.isIncludeHidden();
        searchZip = o.isSearchZip();
        extensions = o.getExtensions();
        excludedFolders = o.getExcludedFolders();
        excludedFiles = o.getExcludedFiles();
        maxFileSizeMb = o.getMaxFileSizeMb();
        maxDegreeOfParallelism = o.getMaxDegreeOfParallelism();
        termJoin = o.getTermJoin();
        // Discretion is applied here rather than at the moment of writing, or a run that ended in a
        // crash would leave the previous list behind and the switch would look as if it had lied.
        folders = rememberFolders ? new ArrayList<>(o.rootList()) : new ArrayList<>();
    }

    /** Drops everything written down about where the user has been, and writes that out at once. */
    public void forgetFolders(Path path) {
        recentFolders.clear();
        folders.clear();
        save(path);
    }

    public void forgetFolders() {
        forgetFolders(filePath());
    }

    // ---------------------------------------------------------------- where the file lives

    /** The folder the running jar sits in, or empty when it cannot be told (run from classes, say). */
    public static String applicationFolder() {
        try {
            java.net.URL location = AppSettings.class.getProtectionDomain().getCodeSource().getLocation();
            Path jar = Paths.get(location.toURI());
            if (Files.isRegularFile(jar)) {
                Path parent = jar.getParent();
                return parent == null ? "" : parent.toString();
            }
        } catch (Exception e) {
            // not from a jar, or a location that is not a file
        }
        return "";
    }

    /** Where the profile keeps application data: %APPDATA% on Windows, the usual place elsewhere. */
    public static String profileFolder() {
        String appData = System.getenv("APPDATA");
        if (Texts.hasText(appData)) {
            return appData;
        }
        String home = System.getProperty("user.home", ".");
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.contains("mac")) {
            return Paths.get(home, "Library", "Application Support").toString();
        }
        String xdg = System.getenv("XDG_CONFIG_HOME");
        return Texts.hasText(xdg) ? xdg : Paths.get(home, ".config").toString();
    }

    public static Path filePath() {
        return resolveFilePath(applicationFolder(), profileFolder());
    }

    /** True when this copy keeps its settings beside itself. The About box says so. */
    public static boolean isPortable() {
        return isPortableFolder(applicationFolder());
    }

    /**
     * Beside the jar when the portable marker sits there, in the user's profile otherwise. Both folders
     * are parameters so the rule can be tested without moving this machine's own settings around.
     */
    public static Path resolveFilePath(String applicationFolder, String profileFolder) {
        return isPortableFolder(applicationFolder)
                ? Paths.get(applicationFolder, FILE_NAME)
                : Paths.get(profileFolder, "Stopar", FILE_NAME);
    }

    public static boolean isPortableFolder(@Nullable String folder) {
        if (Texts.isBlank(folder)) {
            return false;
        }
        try {
            return Files.isRegularFile(Paths.get(folder, PORTABLE_MARKER));
        } catch (RuntimeException e) {
            return false;
        }
    }

    // ---------------------------------------------------------------- reading and writing

    public static AppSettings load() {
        Path path = filePath();
        if (!Files.exists(path)) {
            // First run of this edition beside the original: take over what the person set up there,
            // except where updates come from, which is this edition's own.
            Path parent = path.getParent();
            Path original = parent == null ? null : parent.resolve(ORIGINAL_FILE_NAME);
            if (original != null && Files.isRegularFile(original)) {
                AppSettings imported = load(original);
                imported.updateUrl = SearchOptions.Defaults.UPDATE_URL;
                imported.declinedVersion = "";
                return imported;
            }
        }
        return load(path);
    }

    /** The path is a parameter so the upgrade rules can be tested without touching this machine's settings. */
    public static AppSettings load(Path path) {
        try {
            if (Files.isRegularFile(path)) {
                byte[] bytes = Files.readAllBytes(path);
                String text = new String(bytes, StandardCharsets.UTF_8);
                if (text.startsWith("\uFEFF")) {
                    text = text.substring(1);
                }
                Object parsed = Json.parse(text);
                if (parsed instanceof Map) {
                    AppSettings loaded = fromMap(caseInsensitive((Map<?, ?>) parsed));
                    if (FORMER_EXCLUDED_FOLDERS.contains(loaded.excludedFolders)) {
                        loaded.excludedFolders = SearchOptions.Defaults.EXCLUDED_FOLDERS;
                    }
                    if (FORMER_EXCLUDED_FILES.contains(loaded.excludedFiles)) {
                        loaded.excludedFiles = SearchOptions.Defaults.EXCLUDED_FILES;
                    }
                    // Blank means "never set" and takes the built-in address; anything somebody did
                    // write, address or not, is left alone.
                    if (Texts.isBlank(loaded.updateUrl)) {
                        loaded.updateUrl = SearchOptions.Defaults.UPDATE_URL;
                    }
                    return loaded;
                }
            }
        } catch (Exception e) {
            // Corrupt or unreadable settings simply fall back to defaults.
        }
        return new AppSettings();
    }

    public void save() {
        save(filePath());
    }

    /** Writes to a temporary file first, so a crash half way leaves the previous settings intact. */
    public void save(Path path) {
        try {
            Path parent = path.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path temporary = path.resolveSibling(path.getFileName() + ".tmp");
            Files.write(temporary, Json.write(toMap()).getBytes(StandardCharsets.UTF_8));
            try {
                Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException e) {
                Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Exception e) {
            // Never fatal.
        }
    }

    Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("Mode", (long) mode.ordinal());
        m.put("CaseSensitive", caseSensitive);
        m.put("WholeWord", wholeWord);
        m.put("UseRegex", useRegex);
        m.put("IgnoreDiacritics", ignoreDiacritics);
        m.put("IncludeSubfolders", includeSubfolders);
        m.put("IncludeHidden", includeHidden);
        m.put("SearchZip", searchZip);
        m.put("Extensions", extensions);
        m.put("ExcludedFolders", excludedFolders);
        m.put("ExcludedFiles", excludedFiles);
        m.put("MaxFileSizeMb", (long) maxFileSizeMb);
        m.put("MaxDegreeOfParallelism", (long) maxDegreeOfParallelism);
        m.put("FiltersExpanded", filtersExpanded);
        m.put("Theme", theme);
        m.put("UpdateUrl", updateUrl);
        m.put("DeclinedVersion", declinedVersion);
        m.put("WindowWidth", windowWidth);
        m.put("WindowHeight", windowHeight);
        m.put("WindowMaximized", windowMaximized);
        m.put("RecentFolders", new ArrayList<>(recentFolders));
        m.put("Folders", new ArrayList<>(folders));
        m.put("TermJoin", (long) termJoin.ordinal());
        m.put("RememberFolders", rememberFolders);
        m.put("HiddenColumns", new ArrayList<>(hiddenColumns));
        m.put("ColumnWidths", new LinkedHashMap<>(columnWidths));
        m.put("ShowEmptyColumns", showEmptyColumns);
        List<Object> shapeList = new ArrayList<>();
        for (Shape shape : shapes) {
            Map<String, Object> s = new LinkedHashMap<>();
            s.put("Name", shape.name());
            s.put("Pattern", shape.pattern());
            s.put("Example", shape.example());
            s.put("Bounded", shape.bounded());
            shapeList.add(s);
        }
        m.put("Shapes", shapeList);
        m.put("ExportAllHits", exportAllHits);
        m.put("ExportWithoutText", exportWithoutText);
        m.put("ArchiveWithList", archiveWithList);
        return m;
    }

    private static Map<String, Object> caseInsensitive(Map<?, ?> map) {
        Map<String, Object> result = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            Object value = entry.getValue();
            if (value != null) {
                result.put(String.valueOf(entry.getKey()), value);
            }
        }
        return result;
    }

    private static AppSettings fromMap(Map<String, Object> m) {
        AppSettings s = new AppSettings();
        SearchMode[] modes = SearchMode.values();
        s.mode = modes[clamp(integer(m, "Mode", s.mode.ordinal()), modes.length)];
        s.caseSensitive = bool(m, "CaseSensitive", s.caseSensitive);
        s.wholeWord = bool(m, "WholeWord", s.wholeWord);
        s.useRegex = bool(m, "UseRegex", s.useRegex);
        s.ignoreDiacritics = bool(m, "IgnoreDiacritics", s.ignoreDiacritics);
        s.includeSubfolders = bool(m, "IncludeSubfolders", s.includeSubfolders);
        s.includeHidden = bool(m, "IncludeHidden", s.includeHidden);
        s.searchZip = bool(m, "SearchZip", s.searchZip);
        s.extensions = string(m, "Extensions", s.extensions);
        s.excludedFolders = string(m, "ExcludedFolders", s.excludedFolders);
        s.excludedFiles = string(m, "ExcludedFiles", s.excludedFiles);
        s.maxFileSizeMb = integer(m, "MaxFileSizeMb", s.maxFileSizeMb);
        s.maxDegreeOfParallelism = integer(m, "MaxDegreeOfParallelism", s.maxDegreeOfParallelism);
        s.filtersExpanded = bool(m, "FiltersExpanded", s.filtersExpanded);
        s.theme = string(m, "Theme", s.theme);
        s.updateUrl = string(m, "UpdateUrl", s.updateUrl);
        s.declinedVersion = string(m, "DeclinedVersion", s.declinedVersion);
        s.windowWidth = number(m, "WindowWidth", s.windowWidth);
        s.windowHeight = number(m, "WindowHeight", s.windowHeight);
        s.windowMaximized = bool(m, "WindowMaximized", s.windowMaximized);
        s.recentFolders = strings(m, "RecentFolders", s.recentFolders);
        s.folders = strings(m, "Folders", s.folders);
        Join[] joins = Join.values();
        s.termJoin = joins[clamp(integer(m, "TermJoin", s.termJoin.ordinal()), joins.length)];
        s.rememberFolders = bool(m, "RememberFolders", s.rememberFolders);
        s.hiddenColumns = strings(m, "HiddenColumns", s.hiddenColumns);
        Object widths = m.get("ColumnWidths");
        if (widths instanceof Map) {
            Map<String, Double> parsed = new TreeMap<>();
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) widths).entrySet()) {
                if (entry.getValue() instanceof Number) {
                    parsed.put(String.valueOf(entry.getKey()), ((Number) entry.getValue()).doubleValue());
                }
            }
            s.columnWidths = parsed;
        }
        s.showEmptyColumns = bool(m, "ShowEmptyColumns", s.showEmptyColumns);
        Object shapeList = m.get("Shapes");
        if (shapeList instanceof List) {
            List<Shape> parsed = new ArrayList<>();
            for (Object item : (List<?>) shapeList) {
                if (item instanceof Map) {
                    Map<String, Object> shape = caseInsensitive((Map<?, ?>) item);
                    parsed.add(new Shape(string(shape, "Name", ""), string(shape, "Pattern", ""),
                            string(shape, "Example", ""), bool(shape, "Bounded", true)));
                }
            }
            s.shapes = parsed;
        }
        s.exportAllHits = bool(m, "ExportAllHits", s.exportAllHits);
        s.exportWithoutText = bool(m, "ExportWithoutText", s.exportWithoutText);
        s.archiveWithList = bool(m, "ArchiveWithList", s.archiveWithList);
        return s;
    }

    private static int clamp(int value, int size) {
        return value < 0 || value >= size ? 0 : value;
    }

    private static boolean bool(Map<String, Object> m, String key, boolean fallback) {
        Object v = m.get(key);
        return v instanceof Boolean ? (Boolean) v : fallback;
    }

    private static String string(Map<String, Object> m, String key, String fallback) {
        Object v = m.get(key);
        return v instanceof String ? (String) v : fallback;
    }

    private static int integer(Map<String, Object> m, String key, int fallback) {
        Object v = m.get(key);
        if (v instanceof Number) {
            return ((Number) v).intValue();
        }
        if (v instanceof String) {
            // Enums written by name by some other tool.
            String text = (String) v;
            for (SearchMode candidate : SearchMode.values()) {
                if (candidate.name().replace("_", "").equalsIgnoreCase(text)) {
                    return candidate.ordinal();
                }
            }
            for (Join candidate : Join.values()) {
                if (candidate.name().equalsIgnoreCase(text)) {
                    return candidate.ordinal();
                }
            }
        }
        return fallback;
    }

    private static double number(Map<String, Object> m, String key, double fallback) {
        Object v = m.get(key);
        return v instanceof Number ? ((Number) v).doubleValue() : fallback;
    }

    private static List<String> strings(Map<String, Object> m, String key, List<String> fallback) {
        Object v = m.get(key);
        if (!(v instanceof List)) {
            return fallback;
        }
        List<String> result = new ArrayList<>();
        for (Object item : (List<?>) v) {
            if (item instanceof String) {
                result.add((String) item);
            }
        }
        return result;
    }
}
