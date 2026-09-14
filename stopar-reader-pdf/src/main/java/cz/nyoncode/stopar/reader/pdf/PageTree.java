package cz.nyoncode.stopar.reader.pdf;

import cz.nyoncode.stopar.core.annotation.NotThreadSafe;
import cz.nyoncode.stopar.core.annotation.Nullable;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * Walks the page tree in document order, one page at a time, carrying the inherited
 * {@code /Resources} down. A node referenced twice (a cycle, or a damaged tree listing a page twice)
 * is visited once, and the tree is never followed deeper than {@link #MAX_DEPTH}.
 */
@NotThreadSafe
final class PageTree {

    private static final int MAX_DEPTH = 64;

    /** A page with the resources it has or inherits. */
    static final class Page {
        final PdfDict dict;
        final @Nullable PdfDict resources;

        Page(PdfDict dict, @Nullable PdfDict resources) {
            this.dict = dict;
            this.resources = resources;
        }
    }

    private static final class Frame {
        final PdfArray kids;
        final @Nullable Object resources;
        int index;

        Frame(PdfArray kids, @Nullable Object resources) {
            this.kids = kids;
            this.resources = resources;
        }
    }

    private final PdfFile file;
    private final Deque<Frame> stack = new ArrayDeque<>();
    private final Set<Integer> visited = new HashSet<>();
    private final Set<PdfDict> visitedDirect = Collections.newSetFromMap(new IdentityHashMap<>());

    PageTree(PdfFile file) {
        this.file = file;
        Object root = file.catalogRoot();
        if (root != null) {
            PdfArray start = new PdfArray(1);
            start.add(root);
            stack.push(new Frame(start, null));
        }
    }

    /** The next page, or {@code null} after the last one. */
    @Nullable Page next() {
        while (!stack.isEmpty()) {
            Frame frame = stack.peek();
            if (frame.index >= frame.kids.size()) {
                stack.pop();
                continue;
            }
            Object raw = frame.kids.get(frame.index++);
            if (raw instanceof PdfRef && !visited.add(((PdfRef) raw).number)) {
                continue;
            }
            PdfDict node = PdfObjects.dict(file.resolve(raw));
            if (node == null || (!(raw instanceof PdfRef) && !visitedDirect.add(node))) {
                continue;
            }
            Object resources = node.has("Resources") ? node.get("Resources") : frame.resources;
            PdfArray kids = node.array("Kids", file);
            boolean intermediate = node.isType("Pages") || (!node.isType("Page") && kids != null);
            if (intermediate) {
                if (kids != null && stack.size() < MAX_DEPTH) {
                    stack.push(new Frame(kids, resources));
                }
                continue;
            }
            return new Page(node, PdfObjects.dict(file.resolve(resources)));
        }
        return null;
    }
}
