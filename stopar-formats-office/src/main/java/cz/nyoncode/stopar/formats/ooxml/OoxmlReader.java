package cz.nyoncode.stopar.formats.ooxml;

import cz.nyoncode.stopar.core.annotation.ThreadSafe;
import cz.nyoncode.stopar.core.extract.BlockSink;
import cz.nyoncode.stopar.core.extract.DocumentReader;
import cz.nyoncode.stopar.core.extract.ReadContext;
import cz.nyoncode.stopar.core.io.RandomInput;
import cz.nyoncode.stopar.core.io.ZipArchive;
import cz.nyoncode.stopar.formats.support.Containers;
import cz.nyoncode.stopar.formats.support.Guard;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Word, Excel and PowerPoint in the Office Open XML packaging. A package is a ZIP archive of XML parts;
 * nothing is held whole, every part is walked as it is unpacked.
 */
@ThreadSafe
public final class OoxmlReader implements DocumentReader {

    static final Set<String> WORD = extensions(".docx", ".docm", ".dotx", ".dotm");
    static final Set<String> EXCEL = extensions(".xlsx", ".xlsm", ".xltx", ".xltm");
    static final Set<String> POWER_POINT = extensions(".pptx", ".pptm", ".ppsx", ".potx", ".potm");

    private static final Set<String> ALL;

    static {
        Set<String> all = new LinkedHashSet<>();
        all.addAll(WORD);
        all.addAll(EXCEL);
        all.addAll(POWER_POINT);
        ALL = Collections.unmodifiableSet(all);
    }

    private static Set<String> extensions(String... extensions) {
        return Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(extensions)));
    }

    @Override
    public String id() {
        return "ooxml";
    }

    @Override
    public Set<String> extensions() {
        return ALL;
    }

    @Override
    public void read(String extension, RandomInput input, ReadContext context, BlockSink sink) throws IOException {
        Guard.run(Containers.DAMAGED, sink, guarded -> {
            ZipArchive zip = Containers.open(input);
            if (WORD.contains(extension)) {
                WordDocument.read(zip, context, guarded);
            } else if (EXCEL.contains(extension)) {
                Workbook.read(zip, context, guarded);
            } else {
                Presentation.read(zip, context, guarded);
            }
        });
    }
}
