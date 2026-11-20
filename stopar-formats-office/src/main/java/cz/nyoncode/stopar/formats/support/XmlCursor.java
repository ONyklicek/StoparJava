package cz.nyoncode.stopar.formats.support;

import cz.nyoncode.stopar.core.annotation.NotThreadSafe;
import cz.nyoncode.stopar.core.annotation.Nullable;

import javax.xml.XMLConstants;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.BufferedInputStream;
import java.io.Closeable;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * A forward-only walk over an XML part that reports the nodes the way .NET's {@code XmlReader}
 * reported them to the original readers: elements with their depth, and text — but only text that
 * counts. A run of white space between two elements is not text there unless an
 * {@code xml:space="preserve"} is in force, and the readers were written against exactly that.
 *
 * <p>Secure by construction: a document type declaration ends the walk as malformed, external
 * entities are switched off and nothing is ever resolved.
 */
@NotThreadSafe
public final class XmlCursor implements Closeable {

    /** No more nodes. */
    public static final int DONE = 0;
    /** An element opens; {@link #localName()} and {@link #depth()} describe it. */
    public static final int START = 1;
    /** An element closes; an empty element reports {@link #START} and then this at once. */
    public static final int END = 2;
    /** Text, CDATA or significant white space; {@link #text()} holds it. */
    public static final int TEXT = 3;

    private static final String XML_NAMESPACE = "http://www.w3.org/XML/1998/namespace";

    // The factory is configured once per thread: XMLInputFactory promises nothing about being
    // shared, and the readers are called from several worker threads at once.
    private static final ThreadLocal<XMLInputFactory> FACTORY = new ThreadLocal<XMLInputFactory>() {
        @Override
        protected XMLInputFactory initialValue() {
            return newFactory();
        }
    };

    private final TrackedStream input;
    private final XMLStreamReader reader;
    private boolean[] preserve = new boolean[16];
    private int level;
    private int depth;
    private String localName = "";
    private String text = "";

    private XmlCursor(TrackedStream input, XMLStreamReader reader) {
        this.input = input;
        this.reader = reader;
    }

    private static XMLInputFactory newFactory() {
        XMLInputFactory factory = XMLInputFactory.newInstance();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, Boolean.FALSE);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, Boolean.FALSE);
        factory.setProperty(XMLInputFactory.IS_NAMESPACE_AWARE, Boolean.TRUE);
        // One text node is one event, as it was for XmlReader: entity references and split buffers
        // would otherwise cut a word in two.
        factory.setProperty(XMLInputFactory.IS_COALESCING, Boolean.TRUE);
        // Broken parts are expected and handled; the parser must not write about them to the console.
        factory.setXMLReporter((message, errorType, relatedInformation, location) -> {
        });
        factory.setXMLResolver((publicId, systemId, baseUri, namespace) -> {
            throw new XMLStreamException("External entities are not resolved");
        });
        try {
            factory.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        } catch (IllegalArgumentException e) {
            // an implementation without the property; DTDs are refused below anyway
        }
        return factory;
    }

    /**
     * Starts a walk over a part. The stream is closed together with the cursor.
     *
     * @throws MalformedXmlException when not even the XML declaration can be read
     * @throws IOException           when the stream itself fails
     */
    public static XmlCursor open(InputStream part) throws IOException, MalformedXmlException {
        return open(part, MAX_PART_BYTES);
    }

    /** @param maxBytes the most the part may unpack to before reading it is given up */
    static XmlCursor open(InputStream part, long maxBytes) throws IOException, MalformedXmlException {
        TrackedStream tracked = new TrackedStream(part, maxBytes);
        try {
            // The characters are decoded here rather than by the parser: the JDK's parser prints every
            // broken byte sequence to the console, and a damaged document is no reason for that. A broken
            // sequence becomes a replacement character, so the words around it can still be found.
            BufferedInputStream buffered = new BufferedInputStream(tracked, 8192);
            Charset charset = detect(buffered);
            CharsetDecoder decoder = charset.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPLACE)
                    .onUnmappableCharacter(CodingErrorAction.REPLACE);
            Reader reader = new InputStreamReader(buffered, decoder);
            return new XmlCursor(tracked, FACTORY.get().createXMLStreamReader(reader));
        } catch (XMLStreamException | RuntimeException e) {
            IOException failure = tracked.failure;
            tracked.close();
            if (failure != null) {
                throw failure;
            }
            throw new MalformedXmlException(e);
        } catch (IOException | MalformedXmlException e) {
            tracked.close();
            throw e;
        }
    }

    /**
     * The encoding of a part: the byte-order mark, then the XML declaration, then UTF-8. The mark is
     * consumed, as a parser reading characters would otherwise take it for content before the root.
     */
    private static Charset detect(BufferedInputStream in) throws IOException, MalformedXmlException {
        in.mark(512);
        byte[] head = new byte[512];
        int length = 0;
        while (length < head.length) {
            int n = in.read(head, length, head.length - length);
            if (n <= 0) {
                break;
            }
            length += n;
        }
        in.reset();

        if (length >= 3 && (head[0] & 0xFF) == 0xEF && (head[1] & 0xFF) == 0xBB && (head[2] & 0xFF) == 0xBF) {
            skip(in, 3);
            return StandardCharsets.UTF_8;
        }
        if (length >= 2 && (head[0] & 0xFF) == 0xFF && (head[1] & 0xFF) == 0xFE) {
            skip(in, 2);
            return StandardCharsets.UTF_16LE;
        }
        if (length >= 2 && (head[0] & 0xFF) == 0xFE && (head[1] & 0xFF) == 0xFF) {
            skip(in, 2);
            return StandardCharsets.UTF_16BE;
        }
        if (length >= 4 && head[0] == '<' && head[1] == 0 && head[2] == '?' && head[3] == 0) {
            return StandardCharsets.UTF_16LE;
        }
        if (length >= 4 && head[0] == 0 && head[1] == '<' && head[2] == 0 && head[3] == '?') {
            return StandardCharsets.UTF_16BE;
        }

        String start = new String(head, 0, length, StandardCharsets.ISO_8859_1);
        if (!start.startsWith("<?xml")) {
            return StandardCharsets.UTF_8;
        }
        int end = start.indexOf("?>");
        String declaration = end < 0 ? start : start.substring(0, end);
        int at = declaration.indexOf("encoding");
        if (at < 0) {
            return StandardCharsets.UTF_8;
        }
        int open = at + "encoding".length();
        while (open < declaration.length() && declaration.charAt(open) != '"' && declaration.charAt(open) != '\'') {
            open++;
        }
        if (open >= declaration.length()) {
            return StandardCharsets.UTF_8;
        }
        int close = declaration.indexOf(declaration.charAt(open), open + 1);
        if (close < 0) {
            throw new MalformedXmlException("Unterminated encoding declaration");
        }
        String name = declaration.substring(open + 1, close).trim();
        try {
            Charset charset = Charset.forName(name);
            // A declaration saying UTF-16 over bytes without a mark is little-endian, as Windows writes it.
            return charset.name().equals("UTF-16") ? StandardCharsets.UTF_16LE : charset;
        } catch (RuntimeException e) {
            throw new MalformedXmlException("Unsupported encoding " + name);
        }
    }

    private static void skip(InputStream in, int bytes) throws IOException {
        for (int i = 0; i < bytes; i++) {
            if (in.read() < 0) {
                return;
            }
        }
    }

    /**
     * Moves to the next node that matters: {@link #START}, {@link #END}, {@link #TEXT} or {@link #DONE}.
     *
     * @throws MalformedXmlException when the part stops being well-formed XML or declares a DTD
     * @throws IOException           when the stream underneath fails, typically damaged compressed data
     */
    public int next() throws IOException, MalformedXmlException {
        try {
            while (reader.hasNext()) {
                int event = reader.next();
                switch (event) {
                    case XMLStreamConstants.START_ELEMENT:
                        return start();
                    case XMLStreamConstants.END_ELEMENT:
                        level--;
                        depth = level;
                        localName = reader.getLocalName();
                        return END;
                    case XMLStreamConstants.CHARACTERS:
                    case XMLStreamConstants.SPACE:
                        if (level == 0) {
                            continue;
                        }
                        text = reader.getText();
                        if (isXmlWhiteSpace(text) && !preserve[level - 1]) {
                            continue;
                        }
                        return TEXT;
                    case XMLStreamConstants.CDATA:
                        if (level == 0) {
                            continue;
                        }
                        text = reader.getText();
                        return TEXT;
                    case XMLStreamConstants.DTD:
                        // DtdProcessing.Prohibit: a DTD is where entity bombs and external entities live.
                        throw new MalformedXmlException("A document type declaration is not allowed");
                    default:
                        continue;
                }
            }
            return DONE;
        } catch (XMLStreamException | RuntimeException e) {
            if (input.failure != null) {
                throw input.failure;
            }
            throw new MalformedXmlException(e);
        }
    }

    private int start() {
        localName = reader.getLocalName();
        depth = level;
        boolean inherited = level > 0 && preserve[level - 1];
        String space = reader.getAttributeValue(XML_NAMESPACE, "space");
        if (space != null) {
            inherited = "preserve".equals(space) || (!"default".equals(space) && inherited);
        }
        if (level >= preserve.length) {
            preserve = Arrays.copyOf(preserve, preserve.length * 2);
        }
        preserve[level] = inherited;
        level++;
        return START;
    }

    private static boolean isXmlWhiteSpace(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c != ' ' && c != '\t' && c != '\r' && c != '\n') {
                return false;
            }
        }
        return true;
    }

    /** The local name of the element that just opened or closed. */
    public String localName() {
        return localName;
    }

    /** How many elements enclose the current one: 0 for the root, as XmlReader counted it. */
    public int depth() {
        return depth;
    }

    /** The text of the current {@link #TEXT} node. */
    public String text() {
        return text;
    }

    /** An attribute without a namespace, by name, on the element that just opened. */
    public @Nullable String attribute(String name) {
        int count = reader.getAttributeCount();
        for (int i = 0; i < count; i++) {
            String namespace = reader.getAttributeNamespace(i);
            if ((namespace == null || namespace.isEmpty()) && name.equals(reader.getAttributeLocalName(i))) {
                return reader.getAttributeValue(i);
            }
        }
        return null;
    }

    /** An attribute in a namespace, on the element that just opened. */
    public @Nullable String attribute(String namespace, String name) {
        int count = reader.getAttributeCount();
        for (int i = 0; i < count; i++) {
            if (namespace.equals(reader.getAttributeNamespace(i)) && name.equals(reader.getAttributeLocalName(i))) {
                return reader.getAttributeValue(i);
            }
        }
        return null;
    }

    @Override
    public void close() throws IOException {
        try {
            reader.close();
        } catch (XMLStreamException e) {
            // closing a reader over a stream that is closed next anyway
        } finally {
            input.close();
        }
    }

    /** Remembers whether the bytes underneath failed, which the parser would otherwise hide inside its own exception. */
    /**
     * The most one XML part of a document may unpack to. The file size limit is about the file on disk;
     * a one-megabyte DOCX can unpack into gigabytes of one paragraph, built to take the memory of every
     * search thread at once. No real document part comes near this.
     */
    static final long MAX_PART_BYTES = 256L * 1024 * 1024;

    private static final class TrackedStream extends FilterInputStream {
        private @Nullable IOException failure;
        private long count;
        private final long max;

        TrackedStream(InputStream in, long max) {
            super(in);
            this.max = max;
        }

        private void counted(long n) throws IOException {
            count += n;
            if (count > max) {
                IOException tooBig = new IOException("Část dokumentu je po rozbalení větší než "
                        + Math.max(1, max >> 20) + " MB, dokument je poškozený nebo podvržený.");
                failure = tooBig;
                throw tooBig;
            }
        }

        @Override
        public int read() throws IOException {
            try {
                int b = super.read();
                if (b >= 0) {
                    counted(1);
                }
                return b;
            } catch (IOException e) {
                failure = e;
                throw e;
            }
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            try {
                int n = super.read(b, off, len);
                if (n > 0) {
                    counted(n);
                }
                return n;
            } catch (IOException e) {
                failure = e;
                throw e;
            }
        }

        @Override
        public long skip(long n) throws IOException {
            try {
                return super.skip(n);
            } catch (IOException e) {
                failure = e;
                throw e;
            }
        }
    }
}
