package cz.nyoncode.stopar.core.text;

/** What a run of characters is, for colouring. The window decides the colours; the core only names them. */
public enum TokenKind {
    PLAIN,
    /** Element name in markup, section header in a configuration file. */
    TAG,
    ATTRIBUTE,
    /** Attribute value, string literal. */
    STRING,
    NUMBER,
    /** true, false, null. */
    CONSTANT,
    COMMENT,
    KEYWORD,
    /** Key of a JSON object, of a .properties or YAML line. */
    KEY,
    PUNCTUATION,
    /** {@code &amp;} and friends; also XML declarations and processing instructions. */
    ENTITY,
    TIMESTAMP,
    LEVEL_ERROR,
    LEVEL_WARNING,
    LEVEL_INFO,
    LEVEL_DEBUG,
    LEVEL_TRACE,
    /** {@code [main]}, {@code [pool-1-thread-3]}. */
    THREAD,
    /** {@code cz.firma.Faktury}, the class that logged. */
    LOGGER,
    /** {@code java.io.IOException}, {@code Caused by:}. */
    EXCEPTION,
    /** {@code at cz.firma.Faktury.uloz(Faktury.java:42)}. */
    STACK,
    URL
}
