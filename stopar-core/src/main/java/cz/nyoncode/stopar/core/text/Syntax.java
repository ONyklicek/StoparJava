package cz.nyoncode.stopar.core.text;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** How a file's lines are coloured, chosen by its extension. */
public enum Syntax {
    PLAIN,
    XML,
    JSON,
    /** .properties, .ini, .env, .toml, .yaml: keys, values, comments and sections. */
    KEY_VALUE,
    /** Languages with {@code //} and {@code /* *}{@code /} comments. */
    CODE,
    /** Languages and shells with {@code #} comments. */
    SCRIPT,
    SQL,
    LOG;

    private static final Map<String, Syntax> BY_EXTENSION = new HashMap<>();

    static {
        put(XML, ".xml", ".xsd", ".xsl", ".xslt", ".wsdl", ".rss", ".atom", ".kml", ".gpx", ".config", ".csproj",
                ".vbproj", ".fsproj", ".vcxproj", ".props", ".targets", ".nuspec", ".resx", ".xaml", ".axaml", ".plist",
                ".storyboard", ".xib", ".manifest", ".isdoc", ".xlf", ".xliff", ".tmx", ".wxs", ".jrxml", ".bpmn",
                ".graphml", ".gml", ".dita", ".ditamap", ".pom", ".classpath", ".project", ".launch", ".mxml", ".xul",
                ".fo", ".svg", ".htm", ".html", ".xhtml", ".vue", ".svelte", ".jsp", ".asp", ".aspx", ".cshtml",
                ".razor", ".phtml", ".twig", ".hbs", ".mustache", ".ejs", ".tpl", ".dtd");
        put(JSON, ".json", ".jsonl", ".ndjson", ".ipynb", ".babelrc", ".eslintrc", ".prettierrc");
        put(KEY_VALUE, ".ini", ".cfg", ".conf", ".properties", ".yml", ".yaml", ".toml", ".env", ".editorconfig",
                ".gitattributes", ".npmrc", ".htaccess", ".tfvars");
        put(CODE, ".java", ".cs", ".js", ".mjs", ".cjs", ".ts", ".tsx", ".jsx", ".css", ".scss", ".less", ".php",
                ".kt", ".kts", ".go", ".rs", ".swift", ".c", ".h", ".cpp", ".hpp", ".scala", ".dart", ".groovy",
                ".gradle", ".proto", ".graphql", ".gql", ".prisma", ".m", ".vb", ".hcl", ".tf", ".sln");
        put(SCRIPT, ".py", ".rb", ".pl", ".sh", ".ps1", ".psm1", ".bat", ".cmd", ".r", ".jl", ".ex", ".exs",
                ".cmake", ".make", ".mk", ".gitignore", ".dockerignore", ".vbs", ".ahk", ".lua", ".tcl");
        put(SQL, ".sql");
        put(LOG, ".log", ".out", ".err", ".trace");
    }

    private static void put(Syntax syntax, String... extensions) {
        for (String extension : extensions) {
            BY_EXTENSION.put(extension, syntax);
        }
    }

    /** By the lower-case dotted extension; {@link #PLAIN} for anything unknown. */
    public static Syntax forExtension(String extension) {
        Syntax found = BY_EXTENSION.get(extension.toLowerCase(Locale.ROOT));
        return found == null ? PLAIN : found;
    }

    /**
     * By the file name: {@code catalina.2026-11-20.log}, {@code app.log.3} and {@code server.log.gz.txt}
     * are logs too, though only one of them ends in {@code .log}.
     */
    public static Syntax forFileName(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        int dot = lower.lastIndexOf('.');
        Syntax byExtension = forExtension(dot < 0 ? "" : lower.substring(dot));
        if (byExtension != PLAIN) {
            return byExtension;
        }
        return lower.contains(".log") || lower.endsWith("log") || lower.contains("log.") ? LOG : PLAIN;
    }

    /** Extensions known to be XML, for anything that wants the list. */
    public static List<String> xmlExtensions() {
        return Arrays.asList(".xml", ".xsd", ".xsl", ".xslt", ".wsdl", ".rss", ".atom", ".kml", ".gpx", ".config",
                ".csproj", ".vbproj", ".fsproj", ".vcxproj", ".props", ".targets", ".nuspec", ".resx", ".xaml",
                ".axaml", ".plist", ".storyboard", ".xib", ".manifest", ".isdoc", ".xlf", ".xliff", ".tmx", ".wxs",
                ".jrxml", ".bpmn", ".graphml", ".gml", ".dita", ".ditamap", ".pom", ".classpath", ".project",
                ".launch", ".mxml", ".xul", ".fo");
    }
}
