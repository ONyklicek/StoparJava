package cz.nyoncode.stopar.core.model;

/**
 * Why something inside a file was left unread. A file nobody could open is a fault and a file the
 * user's own size limit skipped is not — but both have to be said out loud, or "nic nenalezeno"
 * stops meaning anything.
 */
public enum SkipReason {
    /** It could not be read: locked with a password, or an archive one level too deep. */
    UNREADABLE,
    /** It is bigger than the limit the user set. */
    TOO_BIG
}
