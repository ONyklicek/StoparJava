package cz.nyoncode.stopar.ui.dialog;

import cz.nyoncode.stopar.core.annotation.Immutable;
import cz.nyoncode.stopar.core.help.HelpContent;
import cz.nyoncode.stopar.core.help.HelpContent.Row;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The text of the help window, chapter by chapter, as data. The reference tables come from
 * {@link HelpContent}, which is also what the regex cheat sheet reads, so the two cannot drift.
 * Paragraphs use the markup of {@link Wrapping#parse}.
 */
final class HelpDocument {

    enum Kind {
        PARAGRAPH, SUBHEADING, TABLE, ABOUT
    }

    @Immutable
    static final class Block {
        final Kind kind;
        final String text;
        final List<Row> rows;

        private Block(Kind kind, String text, List<Row> rows) {
            this.kind = kind;
            this.text = text;
            this.rows = rows;
        }
    }

    @Immutable
    static final class Section {
        final HelpChapters.Chapter chapter;
        final List<Block> blocks;

        Section(HelpChapters.Chapter chapter, List<Block> blocks) {
            this.chapter = chapter;
            this.blocks = Collections.unmodifiableList(blocks);
        }
    }

    static final String SITE = "https://nyoncode.cz";

    private HelpDocument() {
    }

    private static Block p(String markup) {
        return new Block(Kind.PARAGRAPH, markup, Collections.<Row>emptyList());
    }

    private static Block sub(String text) {
        return new Block(Kind.SUBHEADING, text, Collections.<Row>emptyList());
    }

    private static Block table(List<Row> rows) {
        return new Block(Kind.TABLE, "", rows);
    }

    private static Block table(Row... rows) {
        return table(Collections.unmodifiableList(Arrays.asList(rows)));
    }

    /** "verze 1.0.0 · přenosná verze". Which copy this is decides where the settings live. */
    static String aboutVersion(String version, boolean portable) {
        return "verze " + version + (portable ? " · přenosná verze" : "");
    }

    static List<Section> sections() {
        List<Section> sections = new ArrayList<>();
        for (HelpChapters.Chapter chapter : HelpChapters.ALL) {
            sections.add(new Section(chapter, blocks(chapter.id)));
        }
        return Collections.unmodifiableList(sections);
    }

    private static List<Block> blocks(String id) {
        switch (id) {
            case "start":
                return Arrays.asList(
                        p("Stopař prohledá celý strom složek pod zadanou cestou a najde zadaný řetězec buď v názvech "
                                + "souborů, nebo přímo uvnitř dokumentů. Word, Excel, PowerPoint, PDF i textové soubory "
                                + "čte bez nainstalovaného Office."),
                        p("**1.** Zadejte složku – napište cestu, vyberte ji tlačítkem Procházet, vyberte z historie, "
                                + "nebo složku přetáhněte myší do okna.\n\n"
                                + "**2.** Zvolte režim: Soubory, Obsah, nebo Obojí.\n\n"
                                + "**3.** Napište hledaný výraz a stiskněte Enter. Během hledání se tlačítko Hledat změní "
                                + "na Zastavit; zastavení funguje okamžitě a už nalezené výsledky zůstanou."),
                        sub("Víc složek najednou"),
                        p("Tlačítkem Přidat složku můžete zadat druhé i třetí místo – třeba dvě síťová úložiště nebo "
                                + "loňský a letošní archiv. Prohledají se všechna naráz a výsledky jsou v jedné tabulce; "
                                + "ve sloupci Cesta je vidět, odkud který soubor je. Do okna můžete přetáhnout i několik "
                                + "složek současně. Pokud některé z úložišť není dostupné, Stopař to řekne a prohledá zbylá."),
                        sub("Víc hledaných výrazů"),
                        p("Tlačítkem Přidat výraz můžete hledat víc věcí zároveň – například faktura, 2026 a příjmení. "
                                + "Pak si vyberte, jestli má soubor obsahovat všechny výrazy, nebo stačí kterýkoli z nich. "
                                + "Při volbě „všechny výrazy“ nemusí být slova pohromadě: hledá se, jestli je má soubor "
                                + "v sobě, klidně každé na jiné stránce."),
                        p("Delší seznam – třeba sto názvů souborů – zadáte tlačítkem „Seznam výrazů…“: otevře se pole, "
                                + "do kterého seznam napíšete nebo vložíte, jeden výraz na řádek, nebo ho načtete ze souboru "
                                + "TXT či CSV (bere se první sloupec). Stejně tak můžete do pole pro "
                                + "hledaný výraz vložit sloupec zkopírovaný z Excelu: každý řádek se stane jedním výrazem. "
                                + "U seznamu se přepne na „kterýkoli z nich“. Dlouhý seznam se v okně posouvá, takže "
                                + "výsledky zůstanou vidět; „Odebrat všechny“ ho zase smaže."),
                        p("Nastavení, historie složek, motiv i rozměry okna se ukládají při zavření a příště se obnoví. "
                                + "Hledaný výraz se záměrně neukládá."),
                        p("Nastavení leží v souboru `%APPDATA%\\Stopar\\settings-java.json`. Pokud je vedle programu "
                                + "soubor `Stopar.portable`, jde o přenosnou verzi: nastavení se pak ukládá hned vedle "
                                + "programu a celou složku jde přenést třeba na flash disku."));
            case "modes":
                return Arrays.asList(
                        p("Přepínač nad hledaným výrazem rozhoduje o tom, jestli se soubory vůbec otevírají. To je "
                                + "hlavní důvod rozdílu v rychlosti."),
                        table(new Row("Soubory", "Hledá jen v názvech souborů a složek; obsah se vůbec neotevírá.",
                                        "Nejrychlejší, tisíce souborů za sekundu"),
                                new Row("Obsah", "Hledá jen uvnitř dokumentů, název souboru se ignoruje.",
                                        "Rychlost podle disku, řádově stovky souborů za sekundu"),
                                new Row("Obojí", "Názvy i obsah zároveň; ve sloupci Umístění je vidět, kde se shoda našla.",
                                        "Přibližně jako režim Obsah")),
                        sub("Zástupné znaky"),
                        p("Fungují ve všech třech režimech, pokud není zapnutý regulární výraz."),
                        table(HelpContent.WILDCARDS),
                        p("Hvězdička na začátku nebo na konci výrazu nic nemění – hledá se text uvnitř dokumentu nebo "
                                + "názvu, takže `*AM018116*` najde totéž co `AM018116`."),
                        p("V režimu Soubory je navíc výraz bez hvězdičky na kraji maskou celého názvu: "
                                + "`faktura*2026*.pdf` najde jen soubory, které začínají slovem faktura a končí na .pdf, "
                                + "kdežto `faktura*` jen ty, které tím slovem začínají."),
                        p("Zástupný znak nepřechází na další řádek a hledá se jím i mezi slovy. Potřebujete-li najít "
                                + "hvězdičku nebo procento jako obyčejný znak – třeba `sazba 21 %` – zapněte Regulární "
                                + "výraz, kde tyhle znaky masku netvoří."),
                        p("Režim Soubory prohledává všechny soubory bez ohledu na příponu, takže se dá hledat i .dwg "
                                + "nebo .jpg. Režimy Obsah a Obojí se omezují na formáty, které Stopař umí přečíst, "
                                + "případně na přípony zadané ve filtru."),
                        p("Přepnutí režimu nesmaže už zobrazené výsledky – projeví se až při dalším hledání."));
            case "options":
                return Arrays.asList(
                        table(new Row("Rozlišovat velikost písmen", "Zapnuto rozliší Faktura od faktura."),
                                new Row("Celé slovo", "Najde jen samostatné slovo, ne část delšího.", "kód nenajde kódování"),
                                new Row("Regulární výraz", "Hledaný výraz se čte jako vzor, ne doslova.",
                                        "viz kapitola Regulární výrazy"),
                                new Row("Ignorovat diakritiku", "Hledá bez ohledu na háčky a čárky.", "Zakazka najde Zákazka"),
                                new Row("Včetně podsložek", "Vypnuto prohledá jen zadanou složku."),
                                new Row("Prohledávat i ZIP", "Podívá se i dovnitř archivů ZIP. V režimu Soubory "
                                        + "hledá v názvech souborů uložených v archivu."),
                                new Row("Přípony", "Prázdné pole znamená všechny typy, které Stopař umí přečíst.",
                                        "docx;xlsx;pdf"),
                                new Row("Vynechat složky", "Složky, které se mají přeskočit.", "obj;bin;node_modules"),
                                new Row("Max. MB", "Soubory nad tuto velikost se do obsahu nečtou.", "výchozí 200"),
                                new Row("Souběžně", "Kolik souborů Stopař čte najednou. Vyšší číslo pomůže jen tehdy, "
                                        + "když stíhá disk i síť.")),
                        p("V režimu Soubory je volba „Max. MB“ zašedlá – týká se čtení obsahu, které se v tomto "
                                + "režimu neprovádí. „Prohledávat i ZIP“ v něm přečte jen seznam souborů v archivu, "
                                + "nic se nerozbaluje."));
            case "regex":
                return Arrays.asList(
                        p("Regulární výraz je vzor, který popisuje tvar hledaného textu místo jeho přesného znění. "
                                + "Zapíná se zaškrtnutím „Regulární výraz“; bez něj se všechny znaky hledají doslova."),
                        p("Chybný výraz se ohlásí červeně přímo pod polem, ještě než hledání začne. Pokud si nejste "
                                + "jistí zápisem, otevřete tlačítkem „Sestavit výraz“ skládačku, ve které výraz poskládáte "
                                + "z hotových dílků a rovnou uvidíte, co najde."),
                        sub("Stavební kameny"),
                        table(HelpContent.REGEX_SYNTAX),
                        sub("Hotové vzory"),
                        table(HelpContent.REGEX_EXAMPLES),
                        p("Kombinace s ostatními přepínači: „Ignorovat diakritiku“ funguje i pro regulární výrazy – vzor "
                                + "i text se před porovnáním zbaví háčků a čárek, takže `z[aá]kazka` není potřeba. "
                                + "„Celé slovo“ obalí celý výraz hranicemi slova. Zástupné znaky `*`, `%` a `?` v tomto "
                                + "režimu ztrácejí význam masky: hvězdička a otazník se chovají jako operátory opakování "
                                + "a procento je obyčejný znak."));
            case "locations":
                return Arrays.asList(
                        p("Sloupec Umístění říká, na kterém místě dokumentu shoda leží. Zápis se liší podle typu souboru."),
                        table(new Row("List1!C14", "buňka C14 na listu List1"),
                                new Row("List1!C14 (vzorec)", "shoda je ve vzorci, ne ve zobrazené hodnotě"),
                                new Row("Odstavec 12", "dvanáctý odstavec dokumentu Wordu"),
                                new Row("Záhlaví 2, Zápatí 1", "text v záhlaví nebo zápatí"),
                                new Row("Komentář 3", "text v komentáři"),
                                new Row("Snímek 4", "čtvrtý snímek prezentace"),
                                new Row("Poznámky ke snímku 4", "poznámky přednášejícího"),
                                new Row("Strana 3", "třetí strana PDF"),
                                new Row("Řádek 12", "dvanáctý řádek textového souboru"),
                                new Row("Název souboru", "shoda je v názvu, ne uvnitř dokumentu"),
                                new Row("Název složky", "shoda je v názvu některé nadřazené složky"),
                                new Row("[zip] smlouva.docx → Odstavec 5", "nález uvnitř souboru v archivu"),
                                new Row("Hrubé prohledání", "text ze staršího formátu; přesné místo v dokumentu určit nelze")),
                        p("Ve sloupci Náhled je okolí nálezu s hledaným výrazem zvýrazněným tučně a podbarveně. "
                                + "Kliknutím na řádek se v pravém (nebo dolním) panelu vypíšou všechny nálezy v daném "
                                + "souboru, ne jen ten první."));
            case "formats":
                return Arrays.asList(
                        table(HelpContent.FORMATS),
                        p("Starší sešity Excelu (.xls) se prohledávají jen v hodnotách buněk; vzorce se v nich "
                                + "nehledají. U novějších .xlsx se hledá v hodnotách i ve vzorcích."),
                        p("Dokument, který má někdo právě otevřený ve Wordu nebo Excelu, jde prohledat také – Stopař ho "
                                + "pouze čte a nijak do něj nezasahuje. Pomocné soubory, které si Office vytváří vedle "
                                + "dokumentu, se přeskakují."));
            case "results":
                return Arrays.asList(
                        p("Jeden řádek je jeden soubor. Sloupec Nálezů ukazuje celkový počet shod v souboru, i když se "
                                + "do náhledu vejde jen prvních padesát."),
                        p("Kliknutím na hlavičku se řadí podle libovolného sloupce. Datumy se řadí chronologicky "
                                + "a velikost podle skutečného počtu bajtů, ne podle textu."),
                        p("Pole „Filtrovat výsledky“ zužuje už nalezené řádky podle názvu, složky, umístění i náhledu. "
                                + "Disk se přitom neprochází znovu, takže je to okamžité."),
                        p("Dvojklik otevře soubor v přiřazené aplikaci. Pravé tlačítko nabídne navíc otevření složky "
                                + "s vybraným souborem a zkopírování cesty nebo náhledu. Pokud soubor mezitím z disku "
                                + "zmizel, Stopař to oznámí nenápadnou hláškou a nic neotevře."),
                        sub("Náhled textových souborů"),
                        p("U textových, konfiguračních a datových souborů – XML, JSON, logy, .properties, YAML, SQL, "
                                + "zdrojové kódy – ukazuje náhled skutečné řádky souboru s čísly a odsazením, barevně podle "
                                + "druhu (značky, klíče, hodnoty, komentáře, úrovně logu). Velmi dlouhý řádek, typicky "
                                + "XML nebo JSON export uložený na jeden řádek, se v náhledu naformátuje do přehledného "
                                + "výřezu kolem nálezu."),
                        sub("Čtečka logů"),
                        p("Tlačítko „Čtečka logů“ pod náhledem (nebo Ctrl+L, nebo pravé tlačítko na řádku) otevře "
                                + "soubor v samostatném okně: barevně podle úrovně, výjimky a výpisy zásobníku patří ke své "
                                + "chybě, chyby a varování mají podbarvený celý řádek. Zaškrtávátka nahoře nechají zobrazit "
                                + "jen vybrané úrovně (dvojklik = jen tato úroveň), pole Hledat označí a projde výskyty, "
                                + "„Jen odpovídající řádky“ skryje ostatní."),
                        p("Okno soubor průběžně sleduje: každou půlvteřinu se podívá, jestli přibyly řádky, a ukáže je. "
                                + "Dokud je zobrazení dole, posouvá se s koncem souboru; posunete-li se nahoru, zůstane "
                                + "stát. Soubor přitom nedrží otevřený – otevře ho jen na okamžik dočtení nových bajtů – takže "
                                + "program, který do logu píše, ani rotace logu nejsou nijak omezené. Zkrácený nebo nově "
                                + "vytvořený soubor čtečka pozná a načte znovu. Z velkého souboru se načte posledních 32 MB."),
                        p("Čtečku jde spustit i samostatně: tlačítkem „Čtečka logů…“ v dolní liště, nebo příkazem "
                                + "`java -jar Stopar.jar --log C:\\app\\server.log`."),
                        p("Okno se přizpůsobuje své šířce. V širokém okně je panel s nálezy vpravo vedle tabulky, "
                                + "v užším se přesune pod ni a v nejužším se navíc sbalí rozšířené filtry a skryjí méně "
                                + "důležité sloupce."));
            case "export":
                return Arrays.asList(
                        p("Tlačítka CSV a XLSX uloží to, co je právě v tabulce vidět – tedy včetně zúžení polem "
                                + "„Filtrovat výsledky“ a v pořadí, ve kterém je tabulka seřazená."),
                        p("Zaškrtnutí „Exportovat všechny nálezy“ přepne z jednoho řádku na soubor na jeden řádek "
                                + "na každý nález."),
                        p("CSV je připravené pro český Excel – po otevření je rovnou rozdělené do sloupců a s háčky "
                                + "a čárkami. V náhledu je nalezený výraz vyznačen znaky «…»."),
                        p("Zaškrtnutí „Bez textu z dokumentů“ vynechá sloupec Náhled – v souboru pak zůstanou jen cesty, "
                                + "počty a umístění nálezů. Po uložení Stopař v pruhu napíše, která z obou možností to byla."),
                        sub("Zabalit do ZIP"),
                        p("Tlačítko „Zabalit do ZIP“ vedle CSV a XLSX zabalí samotné nalezené soubory do jednoho archivu. "
                                + "Každý soubor si v něm ponechá své místo vůči prohledávané složce, takže dvě stejně "
                                + "pojmenované smlouvy ze dvou různých podsložek zůstanou dvěma soubory. Při hledání ve více "
                                + "složkách dostane každá v archivu vlastní složku."),
                        p("Z prohledaného archivu ZIP se nebalí celý archiv, ale jen soubory v něm, které hledání "
                                + "odpovídají – rozbalené do složky „název archivu (zip)“. Celý se zabalí jen archiv, který "
                                + "odpovídá sám svým názvem."),
                        p("V archivu je vždy i `zaznam-hledani.txt`: kdy se hledalo, ve kterých složkách, jaké výrazy "
                                + "a s jakými volbami, a u každého zabaleného souboru, odkud pochází."),
                        p("Na přání se do archivu přiloží i seznam nálezů `nalezy.csv`. Soubor, který mezitím zmizel "
                                + "nebo nejde přečíst, se do archivu nedostane – Stopař to ale vždycky řekne, nevynechá "
                                + "ho potichu. Archiv se zapisuje nejdřív pod dočasným názvem, takže přerušené balení "
                                + "nenechá na disku polovičatý soubor."));
            case "privacy":
                return Arrays.asList(
                        p("Stopař si nikam nezapisuje, co jste hledali, ani co našel: hledaný výraz ani výsledky se "
                                + "neukládají, nikam se nic neodesílá a do prohledávaných souborů se jen nahlíží – nikdy "
                                + "se do nich nezapisuje. Žádný protokol na disk nevzniká."),
                        p("Zůstávají tři místa, kudy obsah může odejít:"),
                        p("**Historie složek.** Cesty k prohledaným složkám se ukládají do nastavení, a už samotný název "
                                + "složky leckdy prozradí, o koho jde. Zaškrtnutím „Nepamatovat si složky“ se ukládat "
                                + "přestanou; tlačítko „Vymazat historii“ smaže i to, co je uložené z dřívějška.\n\n"
                                + "**Export.** Uložený soubor CSV nebo XLSX odnáší ukázky textu z dokumentů mimo chráněné "
                                + "úložiště. Volba „Bez textu z dokumentů“ zapíše jen cesty a počty. Archiv ZIP obsahuje "
                                + "nalezené soubory a záznam o tom, co a kde se hledalo, takže s ním zacházejte stejně opatrně jako s originály.\n\n"
                                + "**Schránka.** Zkopírovanou cestu nebo náhled si Windows mohou uložit do historie schránky "
                                + "(Win+V) a synchronizovat do cloudu. Java neumí zkopírovaný text z historie schránky "
                                + "vyloučit, takže to Stopař v této verzi nedělá. Pokud historii schránky používáte, "
                                + "kopírujte citlivé nálezy s rozmyslem, případně historii vypněte v nastavení Windows."),
                        p("Nastavení se záměrně nešifruje – heslo k němu by muselo ležet hned vedle. Jediná spolehlivá "
                                + "ochrana je citlivé údaje si nezapisovat, a přesně to dělají volby výše."));
            case "errors":
                return Arrays.asList(
                        p("Chyba jednoho souboru nikdy hledání neukončí. Nepřečtené soubory se spočítají do jantarového "
                                + "tlačítka „Chyby (N)“ vedle stavového řádku; kliknutím se rozbalí seznam s cestou "
                                + "a důvodem."),
                        p("Složka, do které nemáte přístup, se zapíše mezi chyby a hledání pokračuje dál. Zástupci "
                                + "složek odkazující jinam se přeskakují, aby hledání na síťovém disku nechodilo dokola."),
                        table(new Row("Skenované PDF", "PDF, které vzniklo naskenováním, je obrázek – text v něm není "
                                        + "a najít ho nejde."),
                                new Row("Zaheslované dokumenty", "Stopař se hesla neptá a dokument přeskočí — i když je "
                                        + "zamčený uvnitř archivu. Vždycky to napíše mezi nepřečtené soubory, aby se to "
                                        + "nedalo splést s „nic nenalezeno“."),
                                new Row(".xlsb", "Neobvyklý formát Excelu; text se z něj vytáhne jen zhruba."),
                                new Row("Vzorce v .xls", "Ve starším formátu Excelu se hledá jen v hodnotách buněk, "
                                        + "ve vzorcích ne."),
                                new Row("Datum v .xlsx", "V novějším Excelu se datum ukládá jako číslo, takže hledat ho "
                                        + "jako text nemusí vyjít."),
                                new Row("Nahrazování textu", "Stopař pouze hledá, upravovat soubory neumí."),
                                new Row("Indexace", "Každé hledání jde na disk znovu, žádný index se nedrží.")));
            case "keys":
                return Collections.singletonList(table(HelpContent.SHORTCUTS));
            case "about":
                return Arrays.asList(
                        new Block(Kind.ABOUT, "", Collections.<Row>emptyList()),
                        p("Stopař hledá i tam, kam Průzkumník Windows nedohlédne: uvnitř dokumentů, v archivech "
                                + "i v souborech, které někdo právě upravuje. Nic nemění a nikam nic neodesílá – pouze "
                                + "čte a ukazuje, co našel."));
            default:
                return Collections.emptyList();
        }
    }
}
