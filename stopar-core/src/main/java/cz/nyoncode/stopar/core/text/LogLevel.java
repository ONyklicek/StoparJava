package cz.nyoncode.stopar.core.text;

import cz.nyoncode.stopar.core.annotation.Nullable;

import java.util.Locale;

/** How serious a log line says it is. Ordered from the worst. */
public enum LogLevel {
    ERROR("Chyby"),
    WARNING("Varování"),
    INFO("Info"),
    DEBUG("Ladění"),
    TRACE("Trace");

    private final String label;

    LogLevel(String label) {
        this.label = label;
    }

    /** What the filter buttons say. */
    public String label() {
        return label;
    }

    public TokenKind kind() {
        switch (this) {
            case ERROR:
                return TokenKind.LEVEL_ERROR;
            case WARNING:
                return TokenKind.LEVEL_WARNING;
            case INFO:
                return TokenKind.LEVEL_INFO;
            case DEBUG:
                return TokenKind.LEVEL_DEBUG;
            default:
                return TokenKind.LEVEL_TRACE;
        }
    }

    /** The level a word names, as loggers spell them, or null. */
    public static @Nullable LogLevel named(String word) {
        switch (word.toUpperCase(Locale.ROOT)) {
            case "FATAL":
            case "ERROR":
            case "ERR":
            case "SEVERE":
            case "CRITICAL":
            case "CRIT":
            case "ALERT":
            case "EMERG":
            case "EMERGENCY":
            case "PANIC":
            case "FAIL":
            case "FAILURE":
                return ERROR;
            case "WARN":
            case "WARNING":
                return WARNING;
            case "INFO":
            case "INFORMATION":
            case "NOTICE":
                return INFO;
            case "DEBUG":
            case "DBG":
            case "FINE":
            case "CONFIG":
                return DEBUG;
            case "TRACE":
            case "FINER":
            case "FINEST":
            case "VERBOSE":
                return TRACE;
            default:
                return null;
        }
    }
}
