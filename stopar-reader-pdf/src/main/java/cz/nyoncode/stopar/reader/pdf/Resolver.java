package cz.nyoncode.stopar.reader.pdf;

import cz.nyoncode.stopar.core.annotation.Nullable;

/** Follows indirect references. Anything that is not a reference comes back unchanged. */
@FunctionalInterface
interface Resolver {

    /** A resolver for objects that cannot contain references, such as a parsed CMap. */
    Resolver DIRECT = object -> object instanceof PdfRef ? null : object;

    /** The object itself, or what the reference points to; {@code null} when it points nowhere. */
    @Nullable Object resolve(@Nullable Object object);
}
