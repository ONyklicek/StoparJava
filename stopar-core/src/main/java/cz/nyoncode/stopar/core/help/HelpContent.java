package cz.nyoncode.stopar.core.help;

import cz.nyoncode.stopar.core.annotation.Immutable;
import cz.nyoncode.stopar.core.util.Lists;

import java.util.List;

/**
 * The text of the built-in help, kept as data rather than as markup so the regex cheat sheet in the
 * search bar and the regex chapter of the help window are provably the same list.
 */
public final class HelpContent {

    /** One row of a reference table in the help. */
    @Immutable
    public static final class Row {
        private final String term;
        private final String meaning;
        private final String example;

        public Row(String term, String meaning) {
            this(term, meaning, "");
        }

        public Row(String term, String meaning, String example) {
            this.term = term;
            this.meaning = meaning;
            this.example = example;
        }

        public String term() {
            return term;
        }

        public String meaning() {
            return meaning;
        }

        public String example() {
            return example;
        }
    }

    /** Wildcards. Must not drift from what {@code ExpressionMatcher.isWildcard} does. */
    public static final List<Row> WILDCARDS = Lists.of(
            new Row("*", "libovolný počet znaků, klidně žádný", "faktura*2026 najde faktura č. 14/2026"),
            new Row("%", "totéž co hvězdička – zvyk z účetních programů", "%AM018116% najde AM018116 kdekoli"),
            new Row("?", "právě jeden libovolný znak", "AM01811? najde AM018116 i AM018119"));

    public static final List<Row> REGEX_SYNTAX = Lists.of(
            new Row(".", "libovolný jeden znak", "k.t najde kat i kot"),
            new Row("\\d", "číslice 0-9", "\\d{4} najde 2026"),
            new Row("\\w", "písmeno, číslice nebo podtržítko"),
            new Row("\\s", "mezera, tabulátor, konec řádku"),
            new Row("[abc]", "kterýkoli ze znaků v závorce", "[Ff]aktura"),
            new Row("[^abc]", "jakýkoli znak kromě uvedených"),
            new Row("[a-z]", "rozsah znaků", "[A-Z]{2} najde dvě velká písmena"),
            new Row("*", "to před tím nemusí být vůbec, nebo klidně vícekrát", "ab*c najde ac, abc, abbc"),
            new Row("+", "to před tím musí být aspoň jednou", "\\d+ najde libovolné číslo"),
            new Row("?", "to před tím může, ale nemusí být", "č\\.? najde č i č."),
            new Row("{3}", "přesně tři opakování", "\\d{3}"),
            new Row("{2,5}", "dvě až pět opakování", "\\d{2,5}"),
            new Row("|", "nebo", "faktura|objednávka"),
            new Row("( )", "skupina", "(ne)?platná"),
            new Row("\\b", "hranice slova", "\\bkód\\b"),
            new Row("^", "začátek textu"),
            new Row("$", "konec textu"),
            new Row("\\.", "doslovná tečka – zpětné lomítko zruší zvláštní význam znaku", "soubor\\.pdf"));

    public static final List<Row> REGEX_EXAMPLES = Lists.of(
            new Row("\\d{4}/\\d{1,3}", "číslo zakázky ve tvaru 2026/14"),
            new Row("faktura\\s*č\\.?\\s*\\d+", "faktura č. 120 i faktura c 120"),
            new Row("\\b\\d{3}\\s?\\d{3}\\s?\\d{3}\\b", "telefonní číslo se skupinami po třech"),
            new Row("(smlouv|dodatk)\\w*", "smlouva, smlouvy, dodatek, dodatku"),
            new Row("\\d+[,.]\\d{2}\\s?(Kč|CZK)", "částka v korunách"));

    public static final List<Row> FORMATS = Lists.of(
            new Row(".docx .docm .dotx", "Word – včetně záhlaví, zápatí, poznámek pod čarou, vysvětlivek a komentářů", "Odstavec 12"),
            new Row(".doc .dot", "Word ve starším formátu", "Odstavec 12"),
            new Row(".xlsx .xlsm .xltx", "Excel – hodnoty v buňkách i vzorce", "List1!C14"),
            new Row(".xls .xlt", "Excel ve starším formátu – hodnoty v buňkách", "List1!B7"),
            new Row(".pptx .pptm .ppsx", "PowerPoint – snímky i poznámky přednášejícího", "Snímek 4"),
            new Row(".pdf", "PDF, ve kterém jde text označit myší", "Strana 3"),
            new Row(".rtf", "Rich Text z Wordu i z WordPadu", "Řádek 12"),
            new Row(".odt .ods .odp", "Dokumenty z LibreOffice a OpenOffice", "Odstavec 12"),
            new Row(".txt .csv .tsv .log .md .json .sql", "Textové soubory; poradí si i se starší českou diakritikou", "Řádek 12"),
            new Row(".php .js .css .py .java …", "Zdrojové soubory webů a programů", "Řádek 12"),
            new Row(".ini .yml .conf .config .env", "Soubory s nastavením", "Řádek 12"),
            new Row(".htm .html .svg .aspx", "Webové stránky a šablony; hledá se v textu, značky se vynechají", "Řádek 12"),
            new Row(".xml .xsd .xslt .config .csproj .wsdl .isdoc a další XML", "Datové a konfigurační XML tak, jak je zapsané: hodnoty, atributy i názvy elementů; náhled ukáže skutečné řádky souboru barevně", "Řádek 12"),
            new Row("bez přípony", "Soubory jako Dockerfile, Makefile nebo LICENSE, pokud v nich je text", "Řádek 12"),
            new Row(".eml", "Uložený e-mail", "Řádek 12"),
            new Row(".zip", "Obsah archivu i názvy souborů v něm, pokud si to zapnete; co uvnitř přečíst nejde — soubor na heslo nebo archiv v archivu — skončí mezi nepřečtenými", "[zip] soubor.docx → Odstavec 5"),
            new Row(".ppt .pps .msg .xlsb", "Starší a neobvyklé formáty; text se z nich vytáhne jen zhruba", "Hrubé prohledání"),
            new Row("cokoli dalšího", "Do souboru se Stopař podívá i tak: pokud je uvnitř text, prohledá ho. Výkresy a obrázky text uvnitř nemají, ty se hledají podle názvu", "Řádek 12"));

    public static final List<Row> SHORTCUTS = Lists.of(
            new Row("Enter", "spustí hledání"),
            new Row("Esc", "zastaví probíhající hledání"),
            new Row("F1", "otevře tuto nápovědu"),
            new Row("Ctrl+F", "skočí do pole s hledaným výrazem"),
            new Row("F3 / Shift+F3", "další / předchozí výskyt v náhledu"),
            new Row("Ctrl+P", "otevře náhled v samostatném okně"),
            new Row("Ctrl+L", "otevře vybraný soubor ve čtečce logů"),
            new Row("Dvojklik na řádek", "otevře soubor"),
            new Row("Pravé tlačítko", "otevře soubor či složku, zkopíruje cestu nebo náhled"),
            new Row("Kliknutí na hlavičku", "seřadí podle sloupce"),
            new Row("Přetažení složky do okna", "vyplní cestu; přetáhnout jich jde i několik najednou"));

    private HelpContent() {
    }
}
