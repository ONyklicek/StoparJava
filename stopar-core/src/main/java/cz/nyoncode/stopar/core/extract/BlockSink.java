package cz.nyoncode.stopar.core.extract;

import cz.nyoncode.stopar.core.model.TextBlock;

import java.util.List;

/**
 * Where a reader hands its blocks, one at a time, in document order. The order has to be the same
 * every time the same file is read: the preview goes back to a block by its number.
 *
 * <p>A sink may throw {@link cz.nyoncode.stopar.core.util.CancelledException} to stop a reader in
 * the middle of a document; readers let it pass through.
 */
@FunctionalInterface
public interface BlockSink {

    void accept(String location, String text);

    /** The same sink with every location prefixed: {@code "[zip] a.docx → "}. */
    default BlockSink prefixed(String prefix) {
        if (prefix.isEmpty()) {
            return this;
        }
        return (location, text) -> accept(prefix + location, text);
    }

    /** A sink collecting into a list, for tests and for small reads. */
    static BlockSink into(List<TextBlock> blocks) {
        return (location, text) -> blocks.add(new TextBlock(location, text));
    }
}
