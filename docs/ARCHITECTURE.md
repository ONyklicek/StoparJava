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

## Tok dat

```
složky ─► SearchEngine.enumerate ─► seznam souborů (determinovaný průběh)
                │
                ▼  vlákna (MaxDegreeOfParallelism)
         Extractors.extract ─► BlockSink ─► TextMatcher ─► FileResult (Occurrence + BlockIndex)
                                                     │
                     okno (fronta + Timer 200 ms) ◄──┘
                                                     │
            náhled: Context.read / Sheets.read (znovu čte soubor podle BlockIndex)
```

* **Bloky se posílají, ne vracejí.** Java nemá generátory, čtečky proto volají `BlockSink`.
  Pořadí bloků je pro stejný soubor vždy stejné — náhled se k bloku vrací podle jeho čísla.
* **Zrušení** jde přes `CancellationToken` a `CancelledException`, kontroluje se u každého bloku.
  Čtečky ho nechávají projít; náhled ho používá i k ukončení čtení, když má, co potřebuje.
* **Časový limit výrazu** (5 s na blok) hlídá obal textu `Regexes.Deadline` — Java regulárním
  výrazům limit dát neumí, ale čtou vstup po znacích.
* **Unicode.** Výrazy běží s `UNICODE_CHARACTER_CLASS`, aby `\w` a `\b` znaly česká písmena.
  Bílé znaky se posuzují jako v .NET (včetně pevné mezery, kterou se dělí tisíce).

## Rozdíly proti původní aplikaci

* Soubor nastavení se jmenuje `settings-java.json`; při prvním spuštění se převezme `settings.json`.
* Aplikace se neaktualizuje a nečte politiku z registru.
* U `.xls` se čtou jen hodnoty buněk, ne text vzorců.
* Nalezené soubory jde zabalit do ZIP (`ResultArchive`).
* Kopírování do schránky nejde v Javě vyřadit z historie schránky Windows.
* Výřez listu (`Sheets`) skončí čtení, jakmile skončí list s nálezem — původní verze četla dál
  a u sešitů s více listy mohla přijít o hlavičku.
