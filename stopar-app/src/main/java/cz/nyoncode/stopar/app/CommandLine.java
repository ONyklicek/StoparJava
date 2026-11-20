package cz.nyoncode.stopar.app;

import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.annotation.VisibleForTesting;
import cz.nyoncode.stopar.core.export.ResultArchive;
import cz.nyoncode.stopar.core.export.ResultWriter;
import cz.nyoncode.stopar.core.export.ResultWriters;
import cz.nyoncode.stopar.core.model.FileResult;
import cz.nyoncode.stopar.core.model.Hit;
import cz.nyoncode.stopar.core.model.ScanError;
import cz.nyoncode.stopar.core.model.SearchMode;
import cz.nyoncode.stopar.core.model.SearchSummary;
import cz.nyoncode.stopar.core.query.Join;
import cz.nyoncode.stopar.core.search.ExpressionMatcher;
import cz.nyoncode.stopar.core.search.SearchEngine;
import cz.nyoncode.stopar.core.search.SearchListener;
import cz.nyoncode.stopar.core.search.SearchOptions;
import cz.nyoncode.stopar.core.search.TermList;
import cz.nyoncode.stopar.core.util.CancellationToken;
import cz.nyoncode.stopar.core.util.FileNames;
import cz.nyoncode.stopar.core.util.Plural;
import cz.nyoncode.stopar.core.util.Version;

import java.io.Console;
import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Stopař without the window: {@code java -jar Stopar.jar --slozka S:\Zakazky --hledat smlouva}. For a
 * scheduled task, a script, or a server nobody sits at. Prints the found files, one per line, and can
 * save the same export and archive the window does.
 *
 * <p>Exit codes: 0 something was found, 1 nothing was found, 2 the command or a folder is wrong or
 * the search failed.
 */
final class CommandLine {

    static final int FOUND = 0;
    static final int NOTHING = 1;
    static final int FAILED = 2;

    private final PrintWriter out;
    private final PrintWriter err;

    CommandLine(PrintWriter out, PrintWriter err) {
        this.out = out;
        this.err = err;
    }

    /** Whether these arguments ask for the command line rather than the window. */
    static boolean wanted(String[] args) {
        if (!logFiles(args).isEmpty()) {
            return false;
        }
        for (String arg : args) {
            if (!"--software".equalsIgnoreCase(arg)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The files after {@code --log}: {@code java -jar Stopar.jar --log server.log app.log} opens the
     * log reader on them, without the search window.
     */
    static List<String> logFiles(String[] args) {
        List<String> files = new ArrayList<>();
        boolean after = false;
        for (String arg : args) {
            if ("--log".equalsIgnoreCase(arg) || "--logy".equalsIgnoreCase(arg)) {
                after = true;
            } else if (after && !arg.startsWith("--")) {
                files.add(arg);
            }
        }
        return files;
    }

    /** Runs with the console's own encoding, so accents come out right in cmd.exe too. */
    static int runOnConsole(String[] args) {
        Console console = System.console();
        PrintWriter out = console != null ? console.writer() : new PrintWriter(System.out, true);
        PrintWriter err = console != null ? console.writer() : new PrintWriter(System.err, true);
        try {
            return new CommandLine(out, err).run(args);
        } finally {
            out.flush();
            err.flush();
        }
    }

    /** What was asked for on the command line. */
    @VisibleForTesting
    static final class Request {
        final SearchOptions options = new SearchOptions();
        final List<String> terms = new ArrayList<>();
        @Nullable Join join;
        @Nullable String export;
        @Nullable String archive;
        boolean allHits;
        boolean withoutText;
        boolean pathsOnly;
        boolean help;
        boolean version;
    }

    int run(String[] args) {
        Request request;
        try {
            request = parse(args);
        } catch (IllegalArgumentException e) {
            err.println("Stopař: " + e.getMessage());
            err.println("Nápověda: java -jar Stopar.jar --napoveda");
            return FAILED;
        }
        if (request.help) {
            out.print(usage());
            return FOUND;
        }
        if (request.version) {
            out.println("Stopař " + Version.current());
            return FOUND;
        }

        SearchOptions options = request.options;
        String problem = validate(request);
        if (problem != null) {
            err.println("Stopař: " + problem);
            return FAILED;
        }

        List<FileResult> found = Collections.synchronizedList(new ArrayList<>());
        List<ScanError> problems = Collections.synchronizedList(new ArrayList<>());
        CancellationToken token = new CancellationToken();
        Thread stop = new Thread(token::cancel, "stopar-stop");
        Runtime.getRuntime().addShutdownHook(stop);
        SearchSummary summary;
        try {
            summary = new SearchEngine().run(options, token, new SearchListener() {
                @Override
                public void resultFound(FileResult result) {
                    found.add(result);
                }

                @Override
                public void errorFound(ScanError error) {
                    problems.add(error);
                }
            });
        } catch (RuntimeException | LinkageError e) {
            err.println("Stopař: hledání selhalo: " + SearchEngine.describe(e));
            return FAILED;
        } finally {
            try {
                Runtime.getRuntime().removeShutdownHook(stop);
            } catch (IllegalStateException e) {
                // already shutting down
            }
        }

        List<FileResult> results = new ArrayList<>(found);
        results.sort(Comparator.comparing(FileResult::fullPath, String.CASE_INSENSITIVE_ORDER));
        for (FileResult result : results) {
            out.println(describe(result, request.pathsOnly));
        }
        out.flush();

        for (ScanError error : problems) {
            err.println("Nepřečteno: " + error.path() + " – " + error.reason());
        }
        err.println((summary.cancelled() ? "Zastaveno. " : "") + "Prohledáno " + summary.filesScanned()
                + ", nalezeno " + results.size() + (problems.isEmpty() ? "." : ", nepřečteno " + problems.size() + "."));

        int code = results.isEmpty() ? NOTHING : FOUND;
        if (request.export != null && !save(request, results)) {
            code = FAILED;
        }
        if (request.archive != null && !results.isEmpty() && !pack(request, results)) {
            code = FAILED;
        }
        err.flush();
        return code;
    }

    private static String describe(FileResult result, boolean pathsOnly) {
        if (pathsOnly) {
            return printable(result.fullPath());
        }
        Hit hit = result.firstHit();
        StringBuilder line = new StringBuilder(printable(result.fullPath()));
        line.append('\t').append(result.hitCount());
        if (hit != null) {
            line.append('\t').append(printable(hit.location())).append('\t').append(printable(hit.preview()));
        }
        return line.toString();
    }

    /**
     * No control characters on the terminal: a sheet name or a file name with an escape sequence in it
     * could otherwise move the cursor, retitle the window or rewrite what was printed above. A tab
     * becomes a space, so the columns stay columns.
     */
    static String printable(String text) {
        StringBuilder sb = null;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            boolean control = c < 0x20 || c == 0x7F || (c >= 0x80 && c <= 0x9F);
            if (control && sb == null) {
                sb = new StringBuilder(text.length());
                sb.append(text, 0, i);
            }
            if (sb != null) {
                sb.append(!control ? c : c == '\t' ? ' ' : '\uFFFD');
            }
        }
        return sb == null ? text : sb.toString();
    }

    private boolean save(Request request, List<FileResult> results) {
        String target = request.export;
        if (target == null) {
            return true;
        }
        String extension = FileNames.lowerExtension(target);
        ResultWriter writer = ResultWriters.byId(extension.startsWith(".") ? extension.substring(1) : extension);
        if (writer == null) {
            err.println("Stopař: export umí jen " + formats() + ", ne " + target);
            return false;
        }
        try {
            ResultWriters.write(writer, Paths.get(target), results, request.allHits, !request.withoutText);
            err.println("Uloženo: " + target);
            return true;
        } catch (IOException | RuntimeException e) {
            err.println("Stopař: export se nezdařil: " + SearchEngine.describe(e));
            return false;
        }
    }

    private boolean pack(Request request, List<FileResult> results) {
        String target = request.archive;
        if (target == null) {
            return true;
        }
        try {
            ResultArchive.Report report = ResultArchive.write(Paths.get(target), results, request.options.rootList(),
                    true, request.allHits, !request.withoutText, request.options, CancellationToken.none(),
                    (done, total, path) -> { });
            for (ScanError skipped : report.skipped()) {
                err.println("Nezabaleno: " + skipped.path() + " – " + skipped.reason());
            }
            err.println("Zabaleno " + Plural.count(report.files(), "soubor", "soubory", "souborů") + " do " + target);
            return true;
        } catch (IOException | RuntimeException e) {
            err.println("Stopař: archiv se nepodařilo vytvořit: " + SearchEngine.describe(e));
            return false;
        }
    }

    private static String formats() {
        List<String> ids = new ArrayList<>();
        for (ResultWriter writer : ResultWriters.available()) {
            ids.add(writer.extension());
        }
        return String.join(", ", ids);
    }

    // ---------------------------------------------------------------- arguments

    @VisibleForTesting
    static Request parse(String[] args) {
        Request r = new Request();
        SearchOptions o = r.options;
        List<String> roots = new ArrayList<>();
        o.setMode(SearchMode.BOTH);
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            String name = arg;
            String inline = null;
            int equals = arg.indexOf('=');
            if (arg.startsWith("--") && equals > 2) {
                name = arg.substring(0, equals);
                inline = arg.substring(equals + 1);
            }
            switch (name.toLowerCase(Locale.ROOT)) {
                case "-h":
                case "-?":
                case "/?":
                case "--help":
                case "--napoveda":
                    r.help = true;
                    break;
                case "--version":
                case "--verze":
                    r.version = true;
                    break;
                case "--software":
                    break;
                case "-s":
                case "--slozka":
                case "--folder":
                    roots.add(absolute(value(args, i, inline, arg)));
                    i += inline == null ? 1 : 0;
                    break;
                case "-q":
                case "--hledat":
                case "--query":
                    r.terms.add(value(args, i, inline, arg));
                    i += inline == null ? 1 : 0;
                    break;
                case "-l":
                case "--seznam":
                case "--list":
                    String list = value(args, i, inline, arg);
                    i += inline == null ? 1 : 0;
                    try {
                        List<String> read = TermList.read(Paths.get(list));
                        if (read.isEmpty()) {
                            throw new IllegalArgumentException("v seznamu " + list + " není nic k hledání");
                        }
                        r.terms.addAll(read);
                        if (r.join == null) {
                            r.join = Join.ANY;
                        }
                    } catch (IOException e) {
                        throw new IllegalArgumentException("seznam " + list + " se nepodařilo načíst");
                    }
                    break;
                case "-r":
                case "--rezim":
                case "--mode":
                    o.setMode(mode(value(args, i, inline, arg)));
                    i += inline == null ? 1 : 0;
                    break;
                case "--nazvy":
                    o.setMode(SearchMode.FILE_NAMES);
                    break;
                case "--obsah":
                    o.setMode(SearchMode.CONTENT);
                    break;
                case "--vsechny":
                case "--all":
                    r.join = Join.ALL;
                    break;
                case "--kterykoli":
                case "--any":
                    r.join = Join.ANY;
                    break;
                case "-z":
                case "--zip":
                    o.setSearchZip(true);
                    break;
                case "--velikost-pismen":
                case "--case":
                    o.setCaseSensitive(true);
                    break;
                case "--s-diakritikou":
                    o.setIgnoreDiacritics(false);
                    break;
                case "--cele-slovo":
                case "--word":
                    o.setWholeWord(true);
                    break;
                case "--regex":
                    o.setUseRegex(true);
                    break;
                case "--bez-podslozek":
                    o.setIncludeSubfolders(false);
                    break;
                case "--skryte":
                case "--hidden":
                    o.setIncludeHidden(true);
                    break;
                case "--pripony":
                case "--extensions":
                    o.setExtensions(value(args, i, inline, arg));
                    i += inline == null ? 1 : 0;
                    break;
                case "--vynechat-slozky":
                    o.setExcludedFolders(value(args, i, inline, arg));
                    i += inline == null ? 1 : 0;
                    break;
                case "--vynechat-soubory":
                    o.setExcludedFiles(value(args, i, inline, arg));
                    i += inline == null ? 1 : 0;
                    break;
                case "--max-mb":
                    o.setMaxFileSizeMb(number(value(args, i, inline, arg), arg, true));
                    i += inline == null ? 1 : 0;
                    break;
                case "--vlaken":
                case "--threads":
                    o.setMaxDegreeOfParallelism(number(value(args, i, inline, arg), arg, false));
                    i += inline == null ? 1 : 0;
                    break;
                case "-o":
                case "--export":
                    r.export = value(args, i, inline, arg);
                    i += inline == null ? 1 : 0;
                    break;
                case "--zabalit":
                case "--archive":
                    r.archive = value(args, i, inline, arg);
                    i += inline == null ? 1 : 0;
                    break;
                case "--vsechny-nalezy":
                    r.allHits = true;
                    break;
                case "--bez-textu":
                    r.withoutText = true;
                    break;
                case "--jen-cesty":
                case "--paths":
                    r.pathsOnly = true;
                    break;
                default:
                    if (arg.startsWith("-") && arg.length() > 1) {
                        throw new IllegalArgumentException("neznámá volba " + arg);
                    }
                    // A bare word: a folder when there is one by that name, otherwise what to look for.
                    if (new File(arg).isDirectory()) {
                        roots.add(absolute(arg));
                    } else {
                        r.terms.add(arg);
                    }
            }
        }
        o.setRoots(roots);
        if (!r.terms.isEmpty()) {
            o.setQuery(r.terms.get(0));
            o.setTerms(r.terms.subList(1, r.terms.size()));
        }
        o.setTermJoin(r.join == null ? Join.ALL : r.join);
        return r;
    }

    /** The engine reports full paths; a relative folder has to be one too, or nothing lies under it. */
    private static String absolute(String folder) {
        try {
            return Paths.get(folder).toAbsolutePath().normalize().toString();
        } catch (RuntimeException e) {
            return folder;
        }
    }

    private static @Nullable String validate(Request request) {
        SearchOptions options = request.options;
        List<String> roots = options.rootList();
        if (roots.isEmpty()) {
            return "zadejte složku: --slozka CESTA";
        }
        for (String root : roots) {
            if (!new File(root).isDirectory()) {
                return "složka neexistuje nebo není dostupná: " + root;
            }
        }
        if (options.termList().isEmpty()) {
            return "zadejte, co hledat: --hledat VÝRAZ nebo --seznam SOUBOR";
        }
        boolean names = options.getMode() == SearchMode.FILE_NAMES;
        for (String term : options.termList()) {
            String problem = ExpressionMatcher.validate(options.forTerm(term), names);
            if (problem != null) {
                return problem;
            }
        }
        return null;
    }

    private static String value(String[] args, int i, @Nullable String inline, String option) {
        if (inline != null) {
            return inline;
        }
        if (i + 1 >= args.length) {
            throw new IllegalArgumentException("u volby " + option + " chybí hodnota");
        }
        return args[i + 1];
    }

    private static SearchMode mode(String value) {
        switch (value.toLowerCase(Locale.ROOT)) {
            case "nazvy":
            case "názvy":
            case "nazev":
            case "název":
            case "names":
                return SearchMode.FILE_NAMES;
            case "obsah":
            case "content":
                return SearchMode.CONTENT;
            case "oba":
            case "obojí":
            case "oboji":
            case "both":
                return SearchMode.BOTH;
            default:
                throw new IllegalArgumentException("režim je nazvy, obsah nebo oba, ne " + value);
        }
    }

    private static int number(String value, String option, boolean zeroAllowed) {
        try {
            int number = Integer.parseInt(value.trim());
            if (number > 0 || (zeroAllowed && number == 0)) {
                return number;
            }
        } catch (NumberFormatException e) {
            // said below
        }
        throw new IllegalArgumentException("u volby " + option + " má být kladné číslo, ne " + value);
    }

    static String usage() {
        String nl = System.lineSeparator();
        return String.join(nl,
                "Stopař " + Version.current() + " – hledání v názvech a obsahu souborů",
                "",
                "Bez parametrů se otevře okno. S parametry hledá v příkazové řádce:",
                "",
                "  java -jar Stopar.jar --slozka S:\\Zakazky --hledat smlouva",
                "  java -jar Stopar.jar -s S:\\Zakazky -s T:\\Archiv --seznam nazvy.txt --nazvy --zip --zabalit nalezy.zip",
                "",
                "Kde a co hledat:",
                "  -s, --slozka CESTA        složka, ve které hledat (i vícekrát)",
                "  -q, --hledat VÝRAZ        co hledat (i vícekrát); hvězdička zastoupí cokoli",
                "  -l, --seznam SOUBOR       výrazy ze souboru TXT (jeden na řádek) nebo CSV (první sloupec)",
                "  -r, --rezim nazvy|obsah|oba   kde hledat (výchozí oba); zkráceně --nazvy, --obsah",
                "      --vsechny             soubor musí obsahovat všechny výrazy (výchozí, kromě --seznam)",
                "      --kterykoli           stačí kterýkoli z výrazů (výchozí u --seznam)",
                "  -z, --zip                 hledat i uvnitř archivů ZIP (v režimu nazvy jejich názvy)",
                "",
                "Upřesnění:",
                "      --velikost-pismen     rozlišovat velká a malá písmena",
                "      --s-diakritikou       rozlišovat diakritiku (c nenajde č)",
                "      --cele-slovo          jen celá slova",
                "      --regex               výraz je regulární výraz",
                "      --bez-podslozek       jen zadaná složka, bez podsložek",
                "      --skryte              i skryté složky a soubory",
                "      --pripony docx;pdf    jen soubory s těmito příponami",
                "      --vynechat-slozky A;B vynechat složky s těmito názvy",
                "      --vynechat-soubory M  vynechat soubory podle masky, například *.tmp",
                "      --max-mb N            větší soubory jen podle názvu (0 = bez omezení, výchozí 200)",
                "      --vlaken N            kolik souborů číst najednou",
                "",
                "Čtečka logů (otevře okno, které sleduje změny souboru):",
                "      --log SOUBOR…         java -jar Stopar.jar --log C:\\app\\server.log",
                "",
                "Výstup:",
                "  -o, --export SOUBOR       uložit výsledky do .csv nebo .xlsx",
                "      --zabalit SOUBOR.zip  zabalit nalezené soubory se záznamem o hledání",
                "      --vsechny-nalezy      v exportu všechny nálezy, ne jen první",
                "      --bez-textu           export a archiv bez ukázek textu z dokumentů",
                "      --jen-cesty           vypsat jen cesty nalezených souborů",
                "",
                "Na výstup jde jeden nalezený soubor na řádek: cesta, počet výskytů, místo a ukázka,",
                "oddělené tabulátorem. Souhrn a nepřečtené soubory jdou na chybový výstup.",
                "Návratový kód: 0 něco nalezeno, 1 nic nenalezeno, 2 chyba.",
                "");
    }
}
