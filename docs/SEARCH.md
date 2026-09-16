# Procházení a hledání

Jak Stopař projde strom složek a prohledá nalezené soubory. Čtení obsahu jednotlivých souborů popisuje
[FILE-READING.md](FILE-READING.md).

## Přehled

```
kořenové složky
      │
      ▼
FolderWalk ── až 8 vláken, každé vypisuje jednu složku (walkFileTree, hloubka 1)
      │        atributy souborů bere z výpisu složky
      │
      ▼  fronta bez zámku, soubory po celých složkách, čeká nejvýš ~10 000
      │
SearchEngine ── MaxDegreeOfParallelism vláken (výchozí min(16, 2 × jádra))
      │         inspect: název → obsah (FileInput + Extractors) → název složky
      ▼
SearchListener ── resultFound / errorFound / progressChanged → okno
```

Procházení a hledání běží **zároveň**. Dřív se nejdřív prošel celý strom do seznamu a teprve pak se
hledalo; kvůli tomu na síťovém disku s miliony souborů trvalo minuty, než přišel první výsledek,
a seznam cest zabral stovky MB.

## `FolderWalk`

`cz.nyoncode.stopar.core.search.FolderWalk` (package-private, používá ho jen `SearchEngine`).

### Atributy z výpisu složky

Výpis složky na Windows (`FindFirstFile` / `FindNextFile`) obsahuje u každého souboru velikost, data
i atributy skrytý a systémový. `Files.walkFileTree` je předá visitoru tak, jak přišly
(`BasicFileAttributesHolder` ve `FileTreeWalker`); na Windows jde o `WindowsFileAttributes`, které jsou
zároveň `DosFileAttributes`.

Dřív se na každý soubor kód ptal znovu, a to třikrát: `Files.readAttributes` při procházení,
`DosFileAttributes` kvůli skrytým souborům a znovu `Files.readAttributes` v `inspect`. U každé podsložky
ještě dvakrát (reparse point, skrytá). Na síťovém disku je každý takový dotaz cesta tam a zpět
a mezipaměť klienta SMB je malá a krátkodobá (desítky položek, sekundy); dotaz z `inspect` přicházel až
po dokončení procházení, kdy už dávno vypršela.

Teď:

* `FolderWalk.sort` rozhoduje jen z atributů výpisu: složka, junction (`isDirectory && isOther`),
  symbolický odkaz, obyčejný soubor, skrytý/systémový (přetypování na `DosFileAttributes`, dotaz jen jako
  záloha, kdyby atributy DOS nebyly).
* `inspect` dostane atributy s cestou (`FolderWalk.Found`) a použije je pro velikost a data. Jen
  u symbolického odkazu se ptá znovu, protože atributy výpisu popisují odkaz, ne cíl.

Mimo Windows výpis atributy nenese a `walkFileTree` si je na každou položku zjistí (`lstat`), což je na
lokálním disku levné. Skrytý soubor tam znamená tečku na začátku názvu.

### Složky se neblokují

Každá složka se vypíše přes `Files.walkFileTree(folder, noneOf(FileVisitOption.class), 1, visitor)`.
`walkFileTree` otevírá `DirectoryStream` v try-with-resources, takže se složka zavře i při chybě
a zrušení. Soubory a podsložky se nejdřív posbírají do seznamů a **teprve po zavření složky** se
podsložky zařadí k vypsání a soubory předají hledání. Čekání na místo ve frontě tedy nikdy nedrží
složku otevřenou a podsložka se otevírá až po zavření nadřazené.

Najednou je otevřeno nejvýš tolik složek, kolik je vláken procházení, každá jen po dobu výpisu.
Výpis obrovské složky na síťovém disku může trvat sekundy a po tu dobu složku nejde přejmenovat;
stejně se chová Průzkumník i dialog Otevřít.

### Víc vláken

Výpis složky na síťovém disku je skoro celý čekání na síť. `SearchEngine` spouští
`min(MAX_WALKERS = 8, MaxDegreeOfParallelism)` vláken procházení. Složky k vypsání jsou v
`LinkedBlockingDeque`, bere se zepředu a podsložky se přidávají dopředu, takže procházení jde nejdřív do
hloubky jako dřív. Počitadlo `unfinished` drží složky ve frontě a rozpracované; na nule jsou všechny
soubory předané a nastaví se `over`.

Složka, jejíž výpis selhal uprostřed, se nahlásí; už vypsané soubory se prohledají, podsložky ne.
Neexistující kořenová složka se nahlásí hned na začátku.

### Omezená fronta souborů

Soubory čekají v `ConcurrentLinkedQueue`, počet drží `AtomicInteger waiting`.

* Vlákno procházení předá **celou složku najednou** (`addAll`), jakmile čeká méně než `WAITING`
  (10 000) souborů. Jinak počká (`parkNanos` od 100 µs, zdvojnásobuje se až na 10 ms). Paměť je tak
  nejvýš zhruba `WAITING` plus jedna složka na vlákno, ať je strom jakkoli velký.
* Vlákno hledání bere soubory po jednom (`next`). Když je fronta prázdná a procházení neskončilo, čeká.
  Obě strany se **budí signálem** (`handover.notifyAll`): vlákno hledání, jakmile přibude složka souborů
  nebo procházení skončí, vlákno procházení, jakmile počet čekajících klesne pod limit. Pro jistotu se
  obě podívají nejpozději po 50 ms. Krátké pauzy (`parkNanos`) se nepoužívají: na Windows trvá i ta
  nejkratší nejméně jeden tik časovače, až 15,6 ms. `next` vrací `null`, když je procházení u konce a fronta prázdná, nebo po zrušení. Příznak
  `over` se čte **před** vybráním fronty, aby se nepřehlédl soubor přidaný na poslední chvíli.

Fronta bez zámku byla v měření proti `ArrayBlockingQueue` o něco rychlejší (medián 4,7 s proti 4,9 s),
rozdíl je ale na hranici šumu.

### Ukončení

`SearchEngine` nejdřív počká na vlákna hledání a pak zavolá `FolderWalk.close()`, které nastaví
`stopped` a počká na vlákna procházení. Kdyby vlákna hledání skončila chybou (`Error`), procházení
čekající na místo ve frontě se tím uvolní a běh nezůstane viset. Zrušení (`CancellationToken`) ukončí
obě strany u další složky, souboru nebo bloku.

## `SearchEngine`

* `run` sestaví matcher, spustí `FolderWalk` a vlákna hledání a vrátí `SearchSummary`
  (`filesScanned` = prohledané soubory).
* **Limit velikosti** se kontroluje dvakrát: podle velikosti z výpisu v `inspect` a znovu podle skutečné
  délky po otevření v `matchContent`. NTFS totiž u souboru otevřeného pro zápis aktualizuje položku ve
  složce líně, takže log, do kterého server píše, může mít ve výpisu mnohem menší velikost.
* V tabulce výsledků se u takového logu může ukázat starší velikost; obsah se čte vždy skutečný.
* Pořadí výsledků odpovídá tomu, jak je vlákna dokončí; tabulka si je řadí sama.
* Soubor se otvírá přes `new FileInput(path, extractors.readsThrough(přípona))`: soubor bez vlastní
  čtečky se čte jen od začátku (viz [FILE-READING.md](FILE-READING.md)).

## Hledání výrazu

`ExpressionMatcher` hledá v každém bloku (řádek, odstavec, buňka, strana). U velkých dokumentů je to
většina času, proto má zkratky; `FastPathsTest` je všechny porovnává s dlouhou cestou.

### Prostý text bez regulárního výrazu

Dotaz bez regulárního výrazu, bez zástupných znaků a bez znaků mimo BMP se hledá přímo:

* s ohledem na velikost písmen `String.indexOf`,
* bez ohledu na ni skokem mezi kandidáty na první znak. Pro první znak dotazu se jednou spočítají
  všechny znaky, které mu bez ohledu na velikost odpovídají (pro `k` jsou to `k`, `K` a znak Kelvin
  U+212A), a mezi jejich výskyty se skáče přes `String.indexOf(char)`, který Java zpracovává po celých
  slovech paměti. Každý kandidát si drží vlastní další pozici, takže se žádný úsek textu neprochází
  dvakrát. Kandidátů nad čtyři (vzácné) je zpět po znacích. Porovnání znaků je v obou případech
  `q == c || q == toLowerCase(toUpperCase(c))`, kde `q` je znak dotazu už převedený stejně. Přesně tak porovnávají uzly `SliceU` a `SingleU` v `java.util.regex.Pattern`
  (ověřeno ve zdrojích JDK), takže pozice nálezů jsou stejné jako přes `Pattern` s
  `CASE_INSENSITIVE | UNICODE_CASE`.

Hledání „celé slovo“ výraz dál používá kvůli hranicím slov, ale spustí ho jen na bloku, který hledaný
text obsahuje.

### Odstranění diakritiky (`Folding`)

* Řetězec jen z ASCII se vrací beze změny a mapa pozic je identita (žádné `int[]`).
* Písmena pod U+0250 (latinka včetně češtiny) jdou z předpočítané tabulky; `Normalizer` se volá jen pro
  ostatní znaky. Výstup jde do `char[]`, ne po znacích do `StringBuilder`.
* `Folding.foldedText` převede jen text bez mapy. U prostého textu se mapa pozic staví až pro blok,
  ve kterém se něco našlo — tedy skoro nikdy.

### Kódování textu

Jestli je začátek souboru platné UTF-8, se pozná přímo z bajtů (`TextDecoding.isUtf8`) podle pravidel
přísného dekodéru JDK: žádné delší zápisy, než je potřeba, žádné surrogate znaky, nic nad U+10FFFF
a žádná sekvence useknutá koncem. Dřív se 64 kB dekódovalo do znaků, jen aby se zjistilo, že to jde,
a byla to asi pětina času hledání ve složce malých textových souborů.

### PDF

* Kontrola zdvojeně vykreslených znaků porovnávala každý znak s 32 posledními. Leží-li znak aspoň
  o toleranci vpravo od nejpravějšího z nich, duplikát to být nemůže; text psaný zleva doprava se tak
  vyřeší jedním porovnáním. Maximum se drží přesně a přepočítá se, jen když z okna vypadne.
* `Math.hypot` (přes `StrictMath`) je nahrazené `sqrt(x*x + y*y)`; matice stránky se přetečení ani
  neblíží.

## Zahřátí při startu

Stopař se většinou spustí na jedno hledání a zavře, takže každé hledání by běželo na kódu, který JIT
ještě nezkompiloval. První hledání v čerstvé JVM bylo 3–4× pomalejší než zahřáté (3 000 smíšených
dokumentů 2,9 s proti 0,87 s).

`Warmup` (modul `stopar-app`):

* spustí se hned po otevření úvodní obrazovky ve vlastním vlákně s `MIN_PRIORITY`; úvodní obrazovka ani
  okno na něj nečekají,
* nejvýš 2 s čte v paměti 12 malých vzorových dokumentů (txt, html, eml, rtf, docx, xlsx, pptx, odt,
  doc, xls, pdf, zip) a střídá pět hledání: prostý text s diakritikou i bez ní, velikost písmen,
  zástupný znak, regulární výraz, celé slovo,
* skončí po 2 s, nebo jakmile začne hledání (`MainWindow.onSearchStarting` → `CancellationToken`);
  zastavení se kontroluje u každého bloku,
* běží v jednom vlákně: se čtyřmi vlákny bylo první hledání pomalejší, protože soupeří s vlákny
  kompilátoru JIT.

Vzorové dokumenty jsou v `stopar-app/src/main/resources/cz/nyoncode/stopar/app/warmup/` (148 kB,
v JARu asi 63 kB, `.gitattributes` je chrání před převodem konců řádků). Vytváří je
`WarmupSamples` z testkitu (v testovacích zdrojích, testkit za běhu k dispozici není); `WarmupTest`
hlídá, že se shodují bajt po bajtu.

První hledání v čerstvé JVM, medián ze 3 spuštění, podle toho, kdy po startu uživatel klikne na Hledat:

| sada | bez zahřívání | po 3 s | po 0,5 s | ihned |
| --- | --- | --- | --- | --- |
| 3 000 smíšených | 3,1 s | 0,93 s | 1,9 s | 3,0 s |
| 1 500 docx + 1 500 xlsx | 3,3 s | 1,7 s | 2,4 s | 3,1 s |
| 2 PDF 160 MB | 2,7 s | 2,4 s | 3,4 s | 2,9 s |
| 4 logy 256 MB | 0,75 s | 0,73 s | 0,84 s | 0,89 s |

Hledání spuštěné do půl sekundy po startu může být u PDF a logů o 0,1–0,6 s pomalejší: kompilátor ještě
dokončuje, co zadalo zahřívání. Čekat na zahřátí na úvodní obrazovce se neosvědčilo — okno by se
otevřelo o 1–2 s později a u PDF a logů by to stálo víc, než ušetří.

## Průběh

`ScanProgress(phase, processed, total, currentFile)`:

| fáze | kdy | `total` | okno ukazuje |
| --- | --- | --- | --- |
| `ENUMERATING` | strom se ještě prochází, hledá se zároveň | dosud nalezené soubory | „Hledám… prohledáno 12 345 z dosud nalezených 48 000“, neurčitý ukazatel |
| `SEARCHING` | strom je prošlý | všechny soubory | „Hledám…“ a procenta |
| `FINISHED` / `CANCELLED` | konec | všechny nalezené | souhrn |

Průběh posílají vlákna hledání po každém souboru a vlákna procházení po každé složce. Okno si nejnovější
stav vyzvedává časovačem, takže počet událostí nevadí. Čísla se píší s mezerami po tisících (`%,d`
v české lokalizaci).

## Změřeno

### Proti verzi 0.1.0

Hledání v obsahu, řetězec, který v souborech není (čte se všechno); lokální SSD. „První hledání“ je
v čerstvé JVM bez zahřívání, „zahřáté“ je medián kol po zahřátí.

| sada | první hledání 0.1.0 → teď | zahřáté 0.1.0 → teď |
| --- | --- | --- |
| 200 000 malých textů | 5,9 → 3,8 s | 5,3 → 3,6 s |
| 4 logy po 64 MB | 1,5 → 0,62 s | 1,23 → 0,44 s |
| 1 500 docx + 1 500 xlsx | 3,5 → 2,8 s | 1,87 → 1,26 s |
| 2 PDF po 80 MB | 3,4 → 2,3 s | 2,9 → 2,0 s |
| 3 000 smíšených | 2,0 → 1,85 s | 0,54 → 0,33 s |
| 3 ZIP po 73 MB | 1,25 → 0,85 s | 0,94 → 0,50 s |
| 600 binárních souborů, 2 GB, názvy i obsah | 19 → 34 ms (SSD), 2,3 → 0,42 s (simulovaný SMB, sdílené 1 Gbit/s) | |

### `FolderWalk`

Srovnání verze před `FolderWalk` a po něm. Každá hodnota je rozsah ze 4 střídaných běhů, dotaz
`zakazka`, 1 % souborů odpovídá.

### Lokální SSD, 200 000 souborů v 800 složkách

| | před | po |
| --- | --- | --- |
| názvy: první výsledek | 1,0–1,5 s | 3–6 ms |
| názvy: celkem | 1,37–1,86 s | 0,47–0,53 s |
| obsah: první výsledek | 1,2–1,6 s | 11–34 ms |
| obsah: celkem | 6,5–7,3 s | 5,5–5,9 s |
| nejmenší halda, se kterou hledání v názvech doběhne | spadne i s 96 MB (`OutOfMemoryError`) | projde s 48 MB, špička 19 MB |

### Simulovaný síťový disk, 10 000 souborů ve 200 složkách, 1 ms na cestu po síti

| | před | po |
| --- | --- | --- |
| názvy: cesty po síti | 30 842 | 423 |
| názvy: celkem | 27,7 s | 0,24–0,30 s |
| obsah: cesty po síti | 50 842 | 20 423 |
| obsah: celkem | 28,3–28,7 s | 1,8 s |
| první výsledek | 26–27 s | 56–123 ms |

Podíl jednotlivých částí:

| vlákna procházení | názvy lokálně | názvy na síti | obsah na síti |
| --- | --- | --- | --- |
| 1 | 1,26–1,32 s | 0,84 s | 2,2 s |
| 2 | 1,1–1,2 s | 0,52 s | 1,9 s |
| 4 | 0,57 s | 0,33 s | 1,76 s |
| 8 | 0,46–0,55 s | 0,25 s | 1,78 s |

U obsahu rozhodují otevření a čtení souborů (2 cesty po síti na soubor), počet vláken procházení tam
nehraje roli. Lokálně se čas obsahu mezi běhy liší až o 30 %, menší rozdíly v tabulkách jsou šum.

### Nastavení JVM

Spouštěče (`run.cmd`, `run.sh`, přenosné `Stopar.cmd` a `Stopar.sh`) předávají `-XX:+UseParallelGC`.
Java 8 tento sběr paměti používá sama, novější Java má ve výchozím stavu G1, který hledání stojí
5–20 % navíc. Při dvojkliku na JAR se parametr neuplatní. Zkoušený `-XX:TieredStopAtLevel=1` (jen rychlý
kompilátor) je zamítnutý: PDF zpomalil z 2,5 s na 6,3 s.

### Jak se měřilo

* Stromy vygenerované programem: `oddeleniN/projektM/`, soubory `zaznam-N.txt`, každý stý
  `zakazka-N.txt` s textem „zakazka 4471“.
* Samostatné JVM pro každou variantu, `-Xmx4g`, jedno zahřívací kolo. Paměť jako špička obsazení haldy
  (`MemoryPoolMXBean`) a zkouška s malým `-Xmx`.
* Binární soubory: náhodná data s příponami jpg, png, mp4, exe, dll, dwg. Simulace sítě navíc zdržuje
  čtení podle přenesených bajtů na **jednom sdíleném** spojení 1 Gbit/s; první verze simulace dávala
  každému vláknu vlastní šířku pásma a regresi s celým čtením binárních souborů neukázala.
* **Síťový disk je simulace**, ne SMB. Náhradní `FileSystemProvider`
  (`-Djava.nio.file.spi.DefaultFileSystemProvider`) obaluje výchozí souborový systém a každou operaci,
  která je na SMB cestou po síti, zdrží o 1 ms a započítá: dotaz na atributy, otevření souboru nebo
  výpisu, čtení, každých 256 položek výpisu. Položky výpisu nesou atributy jako na Windows
  (`BasicFileAttributesHolder`, `DosFileAttributes`) a `os.name` je nastavené na Windows, aby kód šel
  stejnou cestou jako tam. Skutečný klient SMB má krátkou mezipaměť atributů, takže verze před
  `FolderWalk` by na malých složkách dopadla o něco lépe; počet cest po síti na soubor ale model
  ukazuje věrně.
* Měřicí program není součástí repozitáře.

## Co hlídají testy

| test | co ověřuje |
| --- | --- |
| `FolderWalkTest` | každý soubor přesně jednou při 8 vláknech procházení |
| | procházení se zastaví na limitu fronty, když nikdo nebere soubory, a po odebrání dojde do konce |
| | `close()` uvolní procházení čekající na místo; zrušení ukončí `next()` i vlákna |
| | neexistující kořenová složka se nahlásí a procházení hned skončí |
| | hledání běží už během procházení a na konci `processed == total` |
| `FastPathsTest` | `Folding` (text i mapa) proti původní implementaci pro všech 65 536 znaků BMP; přímé hledání proti `Pattern` pro záludné dvojice (ſ, K, İ, ß, sigma, digrafy) a přes 400 000 dvojic znaků |
| `WarmupTest` | vzorky v aplikaci = generátor; každý vzorek přečte jeho čtečka; zahřívání dodrží limit a po začátku hledání skončí do 0,5 s |
| `FolderWalkTest` (jen Windows) | při pozastaveném procházení jdou všechny prošlé složky přejmenovat, tedy nic nezůstalo otevřené |
| `HiddenAndExcludedTest`, `SearchEngineTest`, `MultipleSourcesTest` a další | skryté a vyloučené položky, zrušení, více kořenových složek, průběh — beze změny, nad novým procházením |
