package cz.nyoncode.stopar.reader.pdf;

import cz.nyoncode.stopar.core.annotation.NotThreadSafe;

/**
 * Builds objects out of tokens: arrays, dictionaries and, in the file structure, indirect
 * references. Anything that is not part of an object comes back as its {@link Keyword}, which is
 * how a content stream hands over its operators.
 */
@NotThreadSafe
final class ObjectParser {

    /** Arrays and dictionaries nested deeper than this are not a document, they are an attack. */
    static final int MAX_DEPTH = 64;

    final Lexer lexer;
    private final boolean references;

    /**
     * @param references whether {@code 12 0 R} is read as a reference; content streams have no
     *                   references and skip the look-ahead
     */
    ObjectParser(Lexer lexer, boolean references) {
        this.lexer = lexer;
        this.references = references;
    }

    ObjectParser(Source source, boolean references) {
        this(new Lexer(source), references);
    }

    /** The next object, or a keyword, or {@link Keyword#EOF}. */
    Object next() {
        return object(lexer.next(), 0);
    }

    private Object object(Object token, int depth) {
        if (token == Keyword.ARRAY_START) {
            return array(depth + 1);
        }
        if (token == Keyword.DICT_START) {
            return dict(depth + 1);
        }
        if (token instanceof Keyword) {
            Keyword keyword = (Keyword) token;
            if (keyword.is("true")) {
                return Boolean.TRUE;
            }
            if (keyword.is("false")) {
                return Boolean.FALSE;
            }
            if (keyword.is("null")) {
                return PdfNull.INSTANCE;
            }
            return keyword;
        }
        if (references && token instanceof Long) {
            return maybeReference((Long) token);
        }
        return token;
    }

    private Object maybeReference(Long number) {
        long n = number;
        if (n < 0 || n > Integer.MAX_VALUE) {
            return number;
        }
        Source source = lexer.source;
        long saved = source.position();
        Object generation = lexer.next();
        if (generation instanceof Long && (Long) generation >= 0 && (Long) generation <= 65535) {
            Object r = lexer.next();
            if (r instanceof Keyword && ((Keyword) r).is("R")) {
                return new PdfRef((int) n, ((Long) generation).intValue());
            }
        }
        source.seek(saved);
        return number;
    }

    private PdfArray array(int depth) {
        if (depth > MAX_DEPTH) {
            throw new PdfSyntaxException("Objects nested too deep");
        }
        PdfArray array = new PdfArray();
        while (true) {
            Object token = lexer.next();
            if (token == Keyword.EOF || token == Keyword.ARRAY_END) {
                return array;
            }
            long start = lexer.tokenStart();
            Object value = object(token, depth);
            if (value instanceof Keyword) {
                if (isStructural((Keyword) value)) {
                    // the array was never closed; leave the keyword for whoever reads next
                    lexer.source.seek(start);
                    return array;
                }
                // junk inside an array is dropped
                continue;
            }
            array.add(value);
        }
    }

    private PdfDict dict(int depth) {
        if (depth > MAX_DEPTH) {
            throw new PdfSyntaxException("Objects nested too deep");
        }
        PdfDict dict = new PdfDict();
        while (true) {
            Object token = lexer.next();
            if (token == Keyword.EOF || token == Keyword.DICT_END) {
                return dict;
            }
            if (!(token instanceof PdfName)) {
                if (token instanceof Keyword && isStructural((Keyword) token)) {
                    lexer.source.seek(lexer.tokenStart());
                    return dict;
                }
                continue;
            }
            String key = ((PdfName) token).value;
            Object valueToken = lexer.next();
            if (valueToken == Keyword.EOF || valueToken == Keyword.DICT_END) {
                return dict;
            }
            long start = lexer.tokenStart();
            Object value = object(valueToken, depth);
            if (value instanceof Keyword) {
                if (isStructural((Keyword) value)) {
                    lexer.source.seek(start);
                    return dict;
                }
                continue;
            }
            if (value != PdfNull.INSTANCE) {
                dict.put(key, value);
            }
        }
    }

    private static boolean isStructural(Keyword keyword) {
        switch (keyword.text) {
            case "obj":
            case "endobj":
            case "stream":
            case "endstream":
            case "xref":
            case "trailer":
            case "startxref":
            case "BI":
            case "ID":
                return true;
            default:
                return false;
        }
    }
}
