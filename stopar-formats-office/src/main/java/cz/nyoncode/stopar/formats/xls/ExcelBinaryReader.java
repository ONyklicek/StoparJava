package cz.nyoncode.stopar.formats.xls;

import cz.nyoncode.stopar.core.annotation.ThreadSafe;
import cz.nyoncode.stopar.core.extract.BlockSink;
import cz.nyoncode.stopar.core.extract.DocumentReader;
import cz.nyoncode.stopar.core.extract.ExtractionFailedException;
import cz.nyoncode.stopar.core.extract.ReadContext;
import cz.nyoncode.stopar.core.io.RandomInput;
import cz.nyoncode.stopar.core.util.Texts;
import cz.nyoncode.stopar.formats.cellformat.CellFormatter;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Excel 97-2003 workbooks. Every cell with something in it, sheet by sheet, as {@code List1!B7}, showing
 * what the cell shows: an amount with its format, a date as a date, and for a formula the value it last
 * came to. The formula itself is not read.
 */
@ThreadSafe
public final class ExcelBinaryReader implements DocumentReader {

    static final String DAMAGED = "Sešit Excelu je poškozený nebo v neobvyklém formátu.";

    private static final Set<String> EXTENSIONS = Collections.unmodifiableSet(
            new LinkedHashSet<>(Arrays.asList(".xls", ".xlt")));

    @Override
    public String id() {
        return "xls";
    }

    @Override
    public Set<String> extensions() {
        return EXTENSIONS;
    }

    @Override
    public boolean hasBinaryFallback(String extension) {
        return true;
    }

    @Override
    public void read(String extension, RandomInput input, ReadContext context, BlockSink sink) throws IOException {
        BiffWorkbook workbook;
        try {
            workbook = BiffWorkbook.open(input);
        } catch (ExtractionFailedException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new ExtractionFailedException(DAMAGED, e);
        }

        // Czech whoever is running the application; see Czech.
        CellFormatter formatter = new CellFormatter(workbook.date1904());

        for (BiffWorkbook.Sheet sheet : workbook.sheets()) {
            context.token().throwIfCancelled();
            List<BiffWorkbook.Cell> cells;
            try {
                cells = workbook.cells(sheet, formatter);
            } catch (IOException | RuntimeException e) {
                throw new ExtractionFailedException(DAMAGED, e);
            }
            for (BiffWorkbook.Cell cell : cells) {
                if (Texts.hasText(cell.text)) {
                    sink.accept(sheet.name + "!" + reference(cell.row, cell.column), cell.text);
                }
            }
        }
    }

    /** A zero-based row and column in A1 notation. */
    static String reference(int row, int column) {
        StringBuilder name = new StringBuilder();
        int index = column;
        do {
            name.insert(0, (char) ('A' + index % 26));
            index = index / 26 - 1;
        } while (index >= 0);
        return name.append(row + 1).toString();
    }
}
