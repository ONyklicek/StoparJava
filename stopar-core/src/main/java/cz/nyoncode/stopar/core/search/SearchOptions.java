package cz.nyoncode.stopar.core.search;

import cz.nyoncode.stopar.core.annotation.NotThreadSafe;
import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.model.SearchMode;
import cz.nyoncode.stopar.core.query.Join;
import cz.nyoncode.stopar.core.query.Query;
import cz.nyoncode.stopar.core.util.Texts;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/** Everything the engine needs for one run. Built by the window, read by the engine; not persisted directly. */
@NotThreadSafe
public final class SearchOptions {

    /** Defaults shared by the options and the settings. */
    public static final class Defaults {

        /**
         * Nothing, on purpose. A file skipped by a rule nobody set is the kind of silence this
         * application does not do; anyone who needs a list can type it in.
         */
        public static final String EXCLUDED_FOLDERS = "";

        public static final String EXCLUDED_FILES = "";

        /**
         * Where a copy asks whether a newer build exists. Every failure along the way is silent, so a
         * server without such an endpoint behaves exactly as no address at all. Switching it off means
         * writing something that is not an address; blank means "never set".
         */
        public static final String UPDATE_URL = "https://nyoncode.cz/api/updates/stopar/stable/java/jar";

        private Defaults() {
        }

        public static int parallelism() {
            return Math.min(16, Runtime.getRuntime().availableProcessors() * 2);
        }
    }

    private List<String> roots = new ArrayList<>();
    private String query = "";
    private List<String> terms = new ArrayList<>();
    private Join termJoin = Join.ALL;
    private @Nullable Query composed;
    private SearchMode mode = SearchMode.BOTH;
    private boolean caseSensitive;
    private boolean wholeWord;
    private boolean useRegex;
    private boolean ignoreDiacritics = true;
    private boolean includeSubfolders = true;
    private boolean includeHidden;
    private boolean searchZip;
    private String extensions = "";
    private String excludedFolders = Defaults.EXCLUDED_FOLDERS;
    private String excludedFiles = Defaults.EXCLUDED_FILES;
    private int maxFileSizeMb = 200;
    private int maxDegreeOfParallelism = Defaults.parallelism();
    private int maxHitsPerFile = 50;

    // ---------------------------------------------------------------- properties

    /**
     * Where to look, in order. More than one folder because last year's work on one server and this
     * year's on another is one search to the person doing it.
     */
    public List<String> getRoots() {
        return roots;
    }

    public void setRoots(List<String> roots) {
        this.roots = new ArrayList<>(roots);
    }

    /** The first folder. Setting it makes the list that one folder. */
    public String getRootPath() {
        return roots.isEmpty() ? "" : roots.get(0);
    }

    public void setRootPath(@Nullable String value) {
        roots.clear();
        if (Texts.hasText(value)) {
            roots.add(value);
        }
    }

    public String getQuery() {
        return query;
    }

    public void setQuery(@Nullable String query) {
        this.query = Texts.orEmpty(query);
    }

    /** Further things to look for beside {@link #getQuery()}; whether they all hold is a question about the file. */
    public List<String> getTerms() {
        return terms;
    }

    public void setTerms(List<String> terms) {
        this.terms = new ArrayList<>(terms);
    }

    public Join getTermJoin() {
        return termJoin;
    }

    public void setTermJoin(Join termJoin) {
        this.termJoin = termJoin;
    }

    /** A query put together in the builder. It wins over the typed query. */
    public @Nullable Query getComposed() {
        return composed;
    }

    public void setComposed(@Nullable Query composed) {
        this.composed = composed;
    }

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

    /** Off by default. Hidden folders hold repositories and caches, and hidden files are system plumbing. */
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

    /** Semicolon separated, dots optional. Empty means "all files". */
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

    /** Semicolon separated name masks; *, % and ? allowed. */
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

    public int getMaxHitsPerFile() {
        return maxHitsPerFile;
    }

    public void setMaxHitsPerFile(int maxHitsPerFile) {
        this.maxHitsPerFile = maxHitsPerFile;
    }

    /** 0 or less means no limit. */
    public long getMaxFileSizeBytes() {
        return maxFileSizeMb <= 0 ? Long.MAX_VALUE : maxFileSizeMb * 1024L * 1024L;
    }

    // ---------------------------------------------------------------- derived

    /**
     * The folders to walk: trimmed, in the order given, without duplicates and without a folder that
     * already sits inside another one on the list. Overlapping roots would hand every file under the
     * inner one to the search twice.
     */
    public List<String> rootList() {
        List<String> kept = new ArrayList<>();
        for (String raw : roots) {
            String folder = normalise(raw);
            if (folder.isEmpty()) {
                continue;
            }
            boolean covered = false;
            for (String k : kept) {
                if (covers(k, folder)) {
                    covered = true;
                    break;
                }
            }
            if (covered) {
                continue;
            }
            kept.removeIf(k -> covers(folder, k));
            kept.add(folder);
        }
        return kept;
    }

    /**
     * Which of the walked folders a file came out of, or empty when none. The folder names between the
     * two are what a search may still match on, so the root itself has to stay out of it.
     */
    public static String rootFor(List<String> roots, String path) {
        String best = "";
        for (String root : roots) {
            if (covers(root, path) && root.length() > best.length()) {
                best = root;
            }
        }
        return best;
    }

    /** Everything to look for: the typed query first, then the further lines. */
    public List<String> termList() {
        List<String> all = new ArrayList<>();
        if (!query.isEmpty()) {
            all.add(query);
        }
        for (String term : terms) {
            if (term != null && !term.isEmpty()) {
                all.add(term);
            }
        }
        return all;
    }

    /** The same run reading for one of the terms. Only what the matcher looks at is carried over. */
    public SearchOptions forTerm(String term) {
        SearchOptions o = new SearchOptions();
        o.setQuery(term);
        o.setUseRegex(useRegex);
        o.setCaseSensitive(caseSensitive);
        o.setWholeWord(wholeWord);
        o.setIgnoreDiacritics(ignoreDiacritics);
        return o;
    }

    /** Trailing separators off, so two spellings of one folder are one folder. */
    private static String normalise(@Nullable String folder) {
        String text = Texts.trim(Texts.orEmpty(folder));
        if (text.isEmpty()) {
            return "";
        }
        int end = text.length();
        while (end > 0 && isSeparator(text.charAt(end - 1))) {
            end--;
        }
        String trimmed = text.substring(0, end);
        // "S:" on its own means the current folder of that drive, which is not "S:\".
        return trimmed.isEmpty() || trimmed.endsWith(":") ? text : trimmed;
    }

    private static boolean isSeparator(char c) {
        return c == File.separatorChar || c == '/';
    }

    static boolean covers(String outer, String inner) {
        if (outer.equalsIgnoreCase(inner)) {
            return true;
        }
        String prefix = !outer.isEmpty() && isSeparator(outer.charAt(outer.length() - 1))
                ? outer
                : outer + File.separatorChar;
        return Texts.startsWithIgnoreCase(inner, prefix)
                || (File.separatorChar != '/' && Texts.startsWithIgnoreCase(inner, outer + '/'));
    }

    /** The extension filter as lower-case dotted extensions, or null for "no filter". */
    public @Nullable Set<String> extensionSet() {
        List<String> parts = Texts.splitTrimmed(extensions, ";, ");
        if (parts.isEmpty()) {
            return null;
        }
        Set<String> set = new TreeSet<>();
        for (String p : parts) {
            String lower = p.toLowerCase(Locale.ROOT);
            set.add(lower.startsWith(".") ? lower : "." + lower);
        }
        return set;
    }

    /** The file masks as expressions, or null when nothing is excluded. */
    public @Nullable List<Pattern> excludedFileMasks() {
        List<String> parts = Texts.splitTrimmed(excludedFiles, ";,");
        if (parts.isEmpty()) {
            return null;
        }
        List<Pattern> masks = new ArrayList<>(parts.size());
        for (String part : parts) {
            // The same three wildcards as the search box: a person who types %.tmp here has just
            // typed it there too.
            StringBuilder sb = new StringBuilder("^");
            for (int i = 0; i < part.length(); i++) {
                char c = part.charAt(i);
                if (c == '*' || c == '%') {
                    sb.append(".*");
                } else if (c == '?') {
                    sb.append('.');
                } else {
                    sb.append(Regexes.escape(String.valueOf(c)));
                }
            }
            sb.append('$');
            masks.add(Pattern.compile(sb.toString(), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.DOTALL));
        }
        return masks;
    }

    /** Excluded folder names, compared without regard to case. */
    public Set<String> excludedFolderSet() {
        Set<String> set = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        set.addAll(Texts.splitTrimmed(excludedFolders, ";,"));
        return Collections.unmodifiableSet(set);
    }
}
