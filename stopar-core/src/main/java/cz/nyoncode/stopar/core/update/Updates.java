package cz.nyoncode.stopar.core.update;

import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.util.CancellationToken;
import cz.nyoncode.stopar.core.util.Json;
import cz.nyoncode.stopar.core.util.Texts;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.DoubleConsumer;

/**
 * Checking for, fetching and swapping in a new build.
 *
 * <p>Nothing here is allowed to keep anyone from working: a server that is down, a proxy that
 * answers with a login page, a folder the user cannot write to — every one of those ends as "no
 * update today" rather than as an error.
 */
public final class Updates {

    /** Where the downloaded build waits beside the running one. */
    public static final String DOWNLOADED_NAME = "Stopar.new.jar";

    private static final int MAX_ANSWER = 1024 * 1024;

    private Updates() {
    }

    // ---------------------------------------------------------------- asking

    /**
     * Asks the server what the newest build is. Null when there is nothing newer, when the address is
     * not an absolute https address (so "vypnuto" or a blank value turns the check off), or when
     * anything at all goes wrong.
     */
    public static @Nullable Release check(@Nullable String endpoint) {
        URL address = httpAddress(endpoint);
        if (address == null) {
            return null;
        }
        try {
            HttpURLConnection connection = open(address);
            try (InputStream in = connection.getInputStream()) {
                ByteArrayOutputStream body = new ByteArrayOutputStream();
                byte[] chunk = new byte[8192];
                int n;
                while ((n = in.read(chunk)) > 0) {
                    body.write(chunk, 0, n);
                    if (body.size() > MAX_ANSWER) {
                        return null;
                    }
                }
                return offered(new String(body.toByteArray(), StandardCharsets.UTF_8), Version.current());
            } finally {
                connection.disconnect();
            }
        } catch (IOException | RuntimeException e) {
            // Down, unreachable, behind a proxy that answers with HTML: not worth a word.
            return null;
        }
    }

    /**
     * The release in the answer if it is newer than {@code current}, to be fetched over https and
     * complete enough to install, otherwise null. Split out from the request so it can be tested
     * without a server.
     */
    public static @Nullable Release offered(String json, Version current) {
        Object parsed;
        try {
            parsed = Json.parse(json.startsWith("\uFEFF") ? json.substring(1) : json);
        } catch (RuntimeException e) {
            return null;
        }
        if (!(parsed instanceof Map)) {
            return null;
        }
        Map<String, Object> fields = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (Map.Entry<?, ?> entry : ((Map<?, ?>) parsed).entrySet()) {
            if (entry.getValue() != null) {
                fields.put(String.valueOf(entry.getKey()), entry.getValue());
            }
        }

        String version = text(fields.get("version"));
        Version offered = Version.parse(version);
        if (offered == null || offered.compareTo(current) <= 0) {
            return null;
        }

        // Without somewhere to fetch it from and something to check it against, an offer is not one.
        String url = text(fields.get("url"));
        if (httpAddress(url) == null) {
            return null;
        }
        String sha256 = text(fields.get("sha256"));
        if (sha256.length() != 64 || !isHex(sha256)) {
            return null;
        }
        Object size = fields.get("size");
        Object notes = fields.get("notes");
        return new Release(version, url, size instanceof Number ? ((Number) size).longValue() : 0, sha256,
                notes instanceof String ? (String) notes : null);
    }

    // ---------------------------------------------------------------- fetching

    /**
     * Downloads the build beside the running one and checks it against the hash the server gave.
     * Returns the finished file, or null if anything did not add up.
     */
    public static @Nullable Path download(Release release, @Nullable DoubleConsumer progress, CancellationToken token) {
        Path target = Paths.get(folder(), DOWNLOADED_NAME);
        URL address = httpAddress(release.url());
        if (address == null) {
            return null;
        }
        try {
            HttpURLConnection connection = open(address);
            long total = connection.getContentLengthLong() > 0 ? connection.getContentLengthLong() : release.size();
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream in = new DigestInputStream(connection.getInputStream(), digest);
                 OutputStream out = Files.newOutputStream(target)) {
                byte[] buffer = new byte[81920];
                long written = 0;
                int n;
                while ((n = in.read(buffer)) > 0) {
                    token.throwIfCancelled();
                    out.write(buffer, 0, n);
                    written += n;
                    if (progress != null && total > 0) {
                        progress.accept(Math.min(100.0, written * 100.0 / total));
                    }
                }
            } finally {
                connection.disconnect();
            }
            if (!hex(digest.digest()).equalsIgnoreCase(release.sha256())) {
                forget(target);
                return null;
            }
            // The file came off the network, so Windows marks it; the application fetched it itself
            // and checked it against the hash it was given.
            unblock(target);
            return target;
        } catch (IOException | NoSuchAlgorithmException | RuntimeException e) {
            forget(target);
            return null;
        }
    }

    /** Whether the file on disk is the one the server described. */
    public static boolean matches(Path path, String sha256) {
        try (InputStream in = Files.newInputStream(path)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[81920];
            int n;
            while ((n = in.read(buffer)) > 0) {
                digest.update(buffer, 0, n);
            }
            return hex(digest.digest()).equalsIgnoreCase(sha256);
        } catch (IOException | NoSuchAlgorithmException e) {
            return false;
        }
    }

    // ---------------------------------------------------------------- swapping

    /**
     * Whether the application is in a position to replace itself: started from a jar, in a folder it
     * can write to, and not somewhere an installer put it for the whole machine.
     */
    public static boolean canReplaceItself() {
        String jar = runningJar();
        if (jar.isEmpty() || isMachineWide(folder())) {
            return false;
        }
        try {
            Path probe = Paths.get(folder(), ".stopar-zapis");
            Files.write(probe, new byte[0]);
            Files.delete(probe);
            return true;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    /**
     * Whether this copy sits where an installer put it for everybody — Program Files. A machine that is
     * given its software by a distribution tool is updated by that tool.
     */
    public static boolean isMachineWide(@Nullable String folder) {
        if (Texts.isBlank(folder)) {
            return false;
        }
        List<String> roots = new ArrayList<>();
        for (String variable : new String[] {"ProgramFiles", "ProgramFiles(x86)", "ProgramW6432"}) {
            String value = System.getenv(variable);
            if (Texts.hasText(value)) {
                roots.add(value);
            }
        }
        return isInsideAny(roots, folder);
    }

    static boolean isInsideAny(List<String> roots, String folder) {
        for (String root : roots) {
            if (inside(root, folder)) {
                return true;
            }
        }
        return false;
    }

    private static boolean inside(String root, String folder) {
        try {
            String one = trimSeparators(Paths.get(root).toAbsolutePath().normalize().toString());
            String other = trimSeparators(Paths.get(folder).toAbsolutePath().normalize().toString());
            return other.equalsIgnoreCase(one) || Texts.startsWithIgnoreCase(other, one + File.separator);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static String trimSeparators(String path) {
        String result = path;
        while (result.length() > 1 && (result.endsWith("\\") || result.endsWith("/"))) {
            result = result.substring(0, result.length() - 1);
        }
        return result;
    }

    /**
     * Puts the downloaded build in place and starts it. A running jar cannot always be overwritten, so
     * a small helper from the new jar waits for this process to end, moves the old jar aside, copies
     * the new one in and starts it. The caller exits right after this returns true.
     */
    public static boolean applyAndRestart(Path downloaded) {
        String current = runningJar();
        if (current.isEmpty()) {
            return false;
        }
        try {
            List<String> command = new ArrayList<>();
            command.add(javaExecutable());
            command.add("-cp");
            command.add(downloaded.toAbsolutePath().toString());
            command.add(Swapper.class.getName());
            command.add(current);
            command.add(downloaded.toAbsolutePath().toString());
            new ProcessBuilder(command).start();
            return true;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    /** Clears up after the previous update. Safe to call whenever, costs nothing. */
    public static void cleanUp() {
        String jar = runningJar();
        if (!jar.isEmpty()) {
            forget(Paths.get(jar + ".old"));
        }
        forget(Paths.get(folder(), DOWNLOADED_NAME));
    }

    // ---------------------------------------------------------------- helpers

    /** The jar this code runs from, or empty when it runs from classes. */
    public static String runningJar() {
        try {
            URL location = Updates.class.getProtectionDomain().getCodeSource().getLocation();
            Path path = Paths.get(location.toURI());
            return Files.isRegularFile(path) && path.toString().toLowerCase(Locale.ROOT).endsWith(".jar")
                    ? path.toString()
                    : "";
        } catch (URISyntaxException | RuntimeException e) {
            return "";
        }
    }

    private static String folder() {
        String jar = runningJar();
        Path parent = jar.isEmpty() ? null : Paths.get(jar).getParent();
        return parent == null ? System.getProperty("java.io.tmpdir") : parent.toString();
    }

    static String javaExecutable() {
        String home = System.getProperty("java.home", "");
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
        Path bin = Paths.get(home, "bin", windows ? "javaw.exe" : "java");
        return Files.isRegularFile(bin) ? bin.toString() : (windows ? "javaw" : "java");
    }

    /**
     * An absolute https address, or null. Plain http is refused on purpose: the hash that proves a
     * download is genuine arrives in the same answer, so over an unencrypted connection whoever can
     * change the file can change the hash too.
     */
    static @Nullable URL httpAddress(@Nullable String text) {
        if (Texts.isBlank(text)) {
            return null;
        }
        try {
            URI uri = new URI(Texts.trim(text));
            String scheme = uri.getScheme();
            if (!uri.isAbsolute() || scheme == null || uri.getHost() == null
                    || !scheme.equalsIgnoreCase("https")) {
                return null;
            }
            return uri.toURL();
        } catch (URISyntaxException | IOException | RuntimeException e) {
            return null;
        }
    }

    /** Follows redirects itself, so none of them can lead away from https. */
    private static HttpURLConnection open(URL address) throws IOException {
        URL current = address;
        for (int hop = 0; hop < 5; hop++) {
            HttpURLConnection connection = (HttpURLConnection) current.openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(60000);
            connection.setRequestProperty("User-Agent", "Stopar/" + Version.current() + " (Java)");
            int status = connection.getResponseCode();
            if (status >= 300 && status < 400) {
                String location = connection.getHeaderField("Location");
                connection.disconnect();
                URL next = location == null ? null : httpAddress(new URL(current, location).toString());
                if (next == null) {
                    throw new IOException("Bad redirect");
                }
                current = next;
                continue;
            }
            if (status != HttpURLConnection.HTTP_OK) {
                connection.disconnect();
                throw new IOException("HTTP " + status);
            }
            return connection;
        }
        throw new IOException("Too many redirects");
    }

    private static String text(@Nullable Object value) {
        return value instanceof String ? (String) value : "";
    }

    private static boolean isHex(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (Character.digit(text.charAt(i), 16) < 0) {
                return false;
            }
        }
        return true;
    }

    static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString().toUpperCase(Locale.ROOT);
    }

    /** Removes the "came from the internet" stream Windows attaches. */
    private static void unblock(Path path) {
        try {
            Files.deleteIfExists(Paths.get(path.toString() + ":Zone.Identifier"));
        } catch (IOException | RuntimeException e) {
            // not there, or not an NTFS volume
        }
    }

    private static void forget(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException | RuntimeException e) {
            // locked or gone; the next start tries again
        }
    }
}
