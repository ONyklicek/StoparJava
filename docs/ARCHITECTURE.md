# Architektura

## Moduly

```
stopar-parent (pom)
├── stopar-core            čisté JDK — jádro, čtení textu, dotazy, nastavení, SPI
├── stopar-testkit         generátory testovacích dokumentů (jen test scope)
├── stopar-formats-office  DocumentReader: OOXML, ODF, ZIP, .doc, .xls
├── stopar-reader-pdf      DocumentReader: PDF
├── stopar-export-xlsx     ResultWriter: .xlsx
├── stopar-ui-swing        Swing okno a vlastní vzhled
├── stopar-log             LogReader: čtečka logů (LogFollower a její okno)
└── stopar-app             Main, spustitelný JAR, přenosný ZIP
```

Cílová platforma je Java 8. Moduly nejsou JPMS moduly a vše běží na class path; hranice drží Maven.

* **Žádná knihovna třetí strany za běhu.** Maven Enforcer (`bannedDependencies`) nepustí do
  compile/runtime scope nic mimo `cz.nyoncode.stopar:*`. JUnit je jen v test scope.
* **Jádro jen z JDK.** `ModuleIsolationTest` prochází importy jádra a pustí jen balíčky JDK.
* **Formát = modul.** Čtečky se registrují souborem `META-INF/services/cz.nyoncode.stopar.core.extract.DocumentReader`
  a hledají se přes `ServiceLoader`. Spustitelný JAR má sloučené service soubory v
  `stopar-app/src/standalone/resources`.

### Rozhraní

| Rozhraní | K čemu | Implementace |
| --- | --- | --- |
| `DocumentReader` | soubor → posloupnost bloků `(umístění, text)` | `TextReaders` (jádro), office, pdf |
| `ResultWriter` | export tabulky nálezů | `CsvResultWriter` (jádro), `XlsxResultWriter` |
| `LogReader` (UI) | čtečka logů, kterou hlavní okno nabízí | `SwingLogReader` (stopar-log) |

Hlavní okno čtečku logů nezná přímo: najde ji přes `LogReaders` (`ServiceLoader`, soubor
`META-INF/services/cz.nyoncode.stopar.ui.log.LogReader`). Bez modulu `stopar-log` se tlačítka čtečky
nezobrazí a `--log` skončí hlášením.

## Tok dat

```
složky ─► FolderWalk (až 8 vláken, atributy z výpisu složky)
                │
                ▼  fronta bez zámku, nejvýš ~10 000 čekajících souborů
                │
                ▼  vlákna (MaxDegreeOfParallelism), hledají už během procházení
         Extractors.extract ─► BlockSink ─► TextMatcher ─► FileResult (Occurrence + BlockIndex)
                                                     │
                     okno (fronta + Timer 200 ms) ◄──┘
                                                     │
            náhled: Context.read / Sheets.read (znovu čte soubor podle BlockIndex)
```

* **Procházení a hledání běží zároveň** ([SEARCH.md](SEARCH.md)). Na síťovém disku s miliony
  souborů přijdou první nálezy hned a paměť nezávisí na velikosti stromu. Velikost, data i příznak
  skrytý/systémový bere `FolderWalk` z výpisu složky (`Files.walkFileTree` s hloubkou 1), takže se
  na soubor neptá znovu — na síti je každý takový dotaz cesta tam a zpět. Složka se přečte celá
  a zavře dřív, než se otevře cokoli pod ní. Ukazatel průběhu zná celkový počet až po projití stromu.
* **Soubory se neblokují** ([FILE-READING.md](FILE-READING.md)). `FileInput` soubor otevře, přečte
  a zavře; velký čte po 8MB kusech, každý s vlastním otevřením, a pozná, když se soubor mezi kusy změnil.
* **Zahřátí při startu** ([SEARCH.md](SEARCH.md#zahřátí-při-startu)). `Warmup` od úvodní obrazovky
  až 2 s čte vzorové dokumenty, aby první hledání neběželo na nezkompilovaném kódu; skončí, když začne
  hledání.
* **Bloky se posílají, ne vracejí.** Java nemá generátory, čtečky proto volají `BlockSink`.
  Pořadí bloků je pro stejný soubor vždy stejné — náhled se k bloku vrací podle jeho čísla.
* **Zrušení** jde přes `CancellationToken` a `CancelledException`, kontroluje se u každého bloku.
  Čtečky ho nechávají projít; náhled ho používá i k ukončení čtení, když má, co potřebuje.
* **Časový limit výrazu** (5 s na blok) hlídá obal textu `Regexes.Deadline` — Java regulárním
  výrazům limit dát neumí, ale čtou vstup po znacích.
* **Unicode.** Výrazy běží s `UNICODE_CHARACTER_CLASS`, aby `\w` a `\b` znaly česká písmena.
  Bílé znaky se posuzují jako v .NET (včetně pevné mezery, kterou se dělí tisíce).

Podrobně:

* [SEARCH.md](SEARCH.md) — procházení složek, fronta, vlákna, průběh a měření.
* [FILE-READING.md](FILE-READING.md) — čtení souborů bez blokování, kusy, zamčené soubory, náhled.

## Rozdíly proti původní aplikaci

* Soubor nastavení se jmenuje `settings-java.json`; při prvním spuštění se převezme `settings.json`.
* Aplikace se neaktualizuje a nečte politiku z registru.
* U `.xls` se čtou jen hodnoty buněk, ne text vzorců.
* Nalezené soubory jde zabalit do ZIP (`ResultArchive`).
* Kopírování do schránky nejde v Javě vyřadit z historie schránky Windows.
* Výřez listu (`Sheets`) skončí čtení, jakmile skončí list s nálezem — původní verze četla dál
  a u sešitů s více listy mohla přijít o hlavičku.
