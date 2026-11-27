# Stopař pro Javu 8

**Najde soubor podle toho, co je uvnitř.** Zadáte složku a slovo; Stopař projde celý strom
podsložek a řekne, ve kterých souborech to slovo je — v názvu, nebo přímo v textu smlouvy,
tabulky, prezentace, PDF, e-mailu i archivu ZIP. Bez nainstalovaného Office, bez instalace,
bez připojení k internetu.

Tohle je vydání pro **Javu 8** bez jediné knihovny třetí strany: čtečky Wordu, Excelu, PDF
i ZIP, export do XLSX a celé okno jsou napsané nad samotným JDK. Chováním odpovídá původní
aplikaci v C#/WPF.

## Co umí

- **Hledá v názvech i uvnitř dokumentů** — Word, Excel, PowerPoint, PDF, OpenDocument, RTF,
  textové soubory a zdrojové kódy, e-maily, obsah ZIP archivů.
- **Nerozlišuje háčky a čárky**, pokud nechcete — `skoleni` najde *Školení* i *školení*.
- **Více složek a více výrazů najednou** — soubor musí obsahovat všechny výrazy, nebo stačí kterýkoli.
  Seznam třeba sta názvů jde načíst ze souboru TXT nebo CSV, nebo vložit jako sloupec z Excelu.
- **Hledá i v názvech souborů uvnitř ZIP**, nejen v jejich obsahu.
- **Sestavení dotazu bez psaní značek** — „obsahuje číslo větší než 100 000“, „neobsahuje storno“,
  tvary jako e-mail, IČO nebo číslo zakázky.
- **Ukáže nález v souvislostech.** Odstavec i s okolím, u tabulky výřez s hlavičkou a číslem řádku.
  U textových souborů, XML, JSON, logů, konfigurací a kódu skutečné řádky souboru s čísly a barevnou
  syntaxí; XML nebo JSON uložené na jeden řádek naformátuje.
- **Čtečka logů.** Barevně podle úrovní, výjimky u své chyby, filtr úrovní, hledání, průběžné
  sledování konce souboru (jako `tail -f`). Víceřádkový záznam (chyba s výpisem výjimky) se sbalí
  šipkou u čísla řádku; ↑/↓ přechází po záznamech, ←/→ je sbaluje a rozbaluje, kopíruje se celý záznam.
  Soubor nedrží otevřený, zápis do logu ani jeho rotaci nikdy neblokuje.
- **Když něco nepřečte, řekne to.** Nepřečtené a přeskočené soubory se vypíšou.
- **Výsledky vyexportuje** do CSV nebo XLSX, nebo **nalezené soubory zabalí do ZIP**
  se zachovanou strukturou složek, seznamem nálezů a záznamem o hledání. Z prohledaných archivů
  zabalí jen soubory, které odpovídají, ne celý archiv.
- **Jde spustit i bez okna** z příkazové řádky nebo skriptu.
- **Světlý i tmavý vzhled**, nebo podle systému.

## Co Stopař přečte

| Formát | Co se z něj vytáhne | Kde nález ukáže |
| --- | --- | --- |
| `.docx .docm .dotx` | text včetně záhlaví, zápatí, poznámek a komentářů | Odstavec 12 |
| `.doc .dot` | starší Word | Odstavec 12 |
| `.xlsx .xlsm .xltx` | hodnoty buněk i vzorce, čísla a data v českém tvaru | List1!C14 |
| `.xls .xlt` | hodnoty buněk ve starším Excelu | List1!B7 |
| `.pptx .pptm .ppsx` | snímky i poznámky přednášejícího | Snímek 4 |
| `.pdf` | PDF, ve kterém jde text označit myší | Strana 3 |
| `.odt .ods .odp`, `.rtf` | LibreOffice, OpenOffice, WordPad | Odstavec 12 |
| `.txt .csv .log .md .json`, zdrojové kódy, konfigurace | text v UTF‑8 i starší české kódování | Řádek 12 |
| `.xml .xsd .xslt .config .csproj .wsdl .isdoc` a další XML | hodnoty, atributy i názvy elementů, tak jak jsou zapsané | Řádek 12 |
| `.html .htm .svg` | text stránky bez značek | Řádek 12 |
| `.eml` | uložený e‑mail | Řádek 12 |
| `.zip` | obsah archivu i názvy souborů v něm | [zip] soubor.docx → Odstavec 5 |
| cokoli dalšího | pokud je uvnitř text, prohledá se; jinak se hledá podle názvu | |

## Spuštění

Potřeba je Java 8 nebo novější (ověřeno na Oracle 1.8.0_461).

- **Přenosná verze:** rozbalte `Stopar-…-prenosny.zip` a spusťte `Stopar.cmd` (Windows) nebo
  `Stopar.sh`. Nastavení se ukládá vedle programu, protože vedle leží soubor `Stopar.portable`.
- **Samotný JAR:** `java -jar Stopar.jar`, nebo dvojklik. Nastavení se ukládá do
  `%APPDATA%\Stopar\settings-java.json` (na macOS do `~/Library/Application Support/Stopar`,
  na Linuxu do `~/.config/Stopar`). Pokud tam je nastavení původní aplikace (`settings.json`),
  při prvním spuštění se převezme.
- Na vzdálené ploše nebo ve virtuálu, kde okno zůstává bílé, pomůže `java -jar Stopar.jar --software`.

### Z příkazové řádky

S parametry se okno neotevře a výsledky se vypíšou (jeden soubor na řádek: cesta, počet výskytů,
místo, ukázka, oddělené tabulátorem). Návratový kód je 0, když se něco našlo, 1, když nic, a 2 při chybě.

```sh
java -jar Stopar.jar --slozka S:\Zakazky --hledat smlouva
java -jar Stopar.jar -s S:\Zakazky -s T:\Archiv --seznam nazvy.txt --nazvy --zip --zabalit nalezy.zip
java -jar Stopar.jar -s S:\Zakazky -q "faktura*2026" --obsah --export vysledky.xlsx
java -jar Stopar.jar --napoveda    # všechny volby
java -jar Stopar.jar --log C:\app\server.log   # jen čtečka logů, v okně
```

Aplikace se sama neaktualizuje a nikam se nepřipojuje.

## Pro vývojáře

```sh
./mvnw verify            # překlad s -Werror, kontrola závislostí, všechny testy
./run.sh                 # spuštění ze zdrojů (Windows: run.cmd)
```

Sestavení vyrobí `stopar-app/target/stopar-app-VERSION-standalone.jar` a
`stopar-app/target/stopar-app-VERSION-portable.zip`. Stačí JDK 8, nebo novější JDK — pak se
překládá s `--release 8`, takže API novější Javy se do kódu nedostane.

Verzi určuje tag. Vydání je `git tag v1.2.3 && git push origin v1.2.3`: workflow Release sestaví
verzi 1.2.3 a založí GitHub release s JARem a přenosným ZIPem. V `pom.xml` je jen vývojová verze
(`<revision>`), kterou hlásí lokální sestavení.

| Modul | Co v něm je |
| --- | --- |
| `stopar-core` | vyhledávací jádro: čtení textu, porovnávání, dotazy, okolí nálezu, nastavení, CSV, ZIP nalezených souborů |
| `stopar-formats-office` | OOXML, OpenDocument, ZIP, Word 97 a Excel 97 (vlastní čtečka OLE2) |
| `stopar-reader-pdf` | vlastní čtečka textu z PDF |
| `stopar-export-xlsx` | export do XLSX zapsaný přímo jako SpreadsheetML |
| `stopar-ui-swing` | okno ve Swingu s vlastním vzhledem |
| `stopar-log` | čtečka logů: sledování souboru a její okno |
| `stopar-app` | spuštění, spustitelný JAR a přenosný ZIP |
| `stopar-testkit` | generátory testovacích dokumentů (jen pro testy) |

Podrobnosti o stavbě jsou v [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md), jak se prochází a hledá v [docs/SEARCH.md](docs/SEARCH.md)
a jak se čtou soubory, aby je Stopař neblokoval, v [docs/FILE-READING.md](docs/FILE-READING.md).

---

© Ondřej Nyklíček, nyoncode
