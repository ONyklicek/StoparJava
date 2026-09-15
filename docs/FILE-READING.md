# Čtení souborů

Stopař čte cizí soubory: rozepsané smlouvy, logy, do kterých právě zapisuje server, databáze účetnictví.
Zásada je stejná jako u Notepad++: **soubor se otevře, přečte a zavře.** Mezi čteními, během hledání
výrazu ani během čekání na cokoli jiného nezůstává otevřený.

Týká se to hledání, náhledu i balení nalezených souborů do ZIP. Procházení složek popisuje
[SEARCH.md](SEARCH.md).

## Proč

Na Windows brání otevřený soubor jiným programům, i když ho Stopař jen čte:

* program, který si soubor otevírá bez sdílení, dostane „soubor je používán jiným procesem“,
* rotace logu stylem „smazat a vytvořit znovu“ selže nebo čeká (zejména na síťovém disku, kde neplatí
  POSIXové mazání),
* složku se čteným souborem nejde přejmenovat ani smazat, a to bez ohledu na sdílení.

Dříve `FileInput` držel jeden `FileChannel` po celou dobu extrakce. Text se čte po řádcích a na každém
řádku hned běží výraz, takže u 200 MB logu nebo pomalého dotazu byl soubor otevřený desítky sekund.

## `FileInput`

`cz.nyoncode.stopar.core.io.FileInput` je jediné místo, kudy jádro čte obsah souborů uživatele.
Implementuje `RandomInput` (čtení na libovolné pozici), takže ZIP, OLE2 i PDF nad ním pracují stejně
jako nad polem v paměti.

### Otevření se sdílením

Kanál se otevírá přes `FileChannel.open(path, READ)`. NIO na Windows otevírá s
`FILE_SHARE_READ | FILE_SHARE_WRITE | FILE_SHARE_DELETE`, takže ani během samotného čtení nikomu nebrání:
logger dál zapisuje, soubor jde přejmenovat i smazat. `FileInputStream` a `RandomAccessFile` sdílení
mazání nepovolují, proto se nepoužívají (hlídá `ConventionsTest`, viz níže).

### Malý soubor: jedno otevření

Soubor do `PIECE` bajtů se přečte celý už v konstruktoru a kanál se zavře dřív, než začne extrakce.
Pokud se soubor mezi zjištěním velikosti a čtením zkrátil, délka je to, co se opravdu přečetlo.

### Velký soubor: kusy

Větší soubor se čte po kusech velikosti `PIECE`. Každý kus si soubor otevře a zavře sám. V paměti je
vždy jen jedno okno; čtení mimo okno načte nový kus.

```
PIECE = max(1 MB, min(8 MB, Runtime.maxMemory() / 64))
```

* **8 MB** proto, že na síťovém disku je každé otevření a zavření cesta po síti. Log o 200 MB je
  25 otevření místo 200 u 1MB kusů.
* **maxMemory / 64**: každé vlákno hledání drží nejvýš jeden kus; při 16 vláknech tak kusy nezaberou
  víc než čtvrtinu haldy. Pod 512 MB haldy se kusy zmenšují, nejméně na 1 MB.
* První kus se přečte už v konstruktoru, protože většina čteček začíná od začátku souboru.
* `read` vrací nejvýš to, co je v okně; větší požadavek si `readFully` poskládá z dalších kusů.

### Soubor změněný mezi kusy

Mezi dvěma kusy mohl někdo soubor zkrátit, přepsat nebo nahradit jiným. Aby se nepřečetla směs dvou
souborů, každé další otevření ověřuje, že jde pořád o stejný soubor:

1. **Velikost.** Je-li soubor kratší než při prvním otevření, byl zkrácen nebo nahrazen.
2. **Šev** (`SEAM` = 64 bajtů). Kus se čte o 64 bajtů dřív, než je potřeba. Navazuje-li na aktuální
   okno (čtení popořadě), těch 64 bajtů už Stopař zná a musí se shodovat. Nestojí to žádné čtení navíc.
3. **Začátek souboru.** Skočí-li čtení jinam (PDF, ZIP), porovná se prvních 64 bajtů souboru s tím, co
   bylo při prvním otevření. Stojí to jedno malé čtení.

Log, do kterého se jen připisuje, projde: starší bajty se nemění a nová data za původní délkou se
nečtou (délka se zafixuje při otevření). Při neshodě `FileInput` vyhodí `FileSystemException` s důvodem
`FileInput.CHANGED` a uživatel uvidí „Soubor se během čtení změnil.“

### Změřeno

Hledání v obsahu, řetězec, který v souborech není (čte se všechno). Lokální SSD, 16 vláken.

| sada | původní (jeden handle) | kusy 1 MB | kusy 8 MB (současné) |
| --- | --- | --- | --- |
| 3 000 malých souborů | 3 000 otevření / 22 260 čtení | 3 000 / 3 000 | 3 000 / 3 000 |
| 4 logy po 64 MB | 4 / 32 776 | 260 / 260 | 36 / 36 |
| 3 ZIP po 73 MB | 3 / 18 006 | 228 / 228 | 39 / 45 |
| 2 PDF po 80 MB | 2 / 30 020 | 340 / 340 | 48 / 72 |

Čas je u všech tří variant stejný v rámci šumu; na lokálním disku rozhoduje procesor (výraz, rozbor
formátů). Rozdíl v počtu přístupů se projeví na síťovém disku. Čtečky ZIP a PDF čtou soubor převážně
popořadě, kusy se tedy nenačítají opakovaně.

## Zamčený soubor v jakémkoli jazyce Windows

Java kód chyby Windows nezveřejní; `FileSystemException` nese jen text a ten je v jazyce systému.
Anglické „used by another process“ tak na české instalaci nikdy nesedělo a uživatel viděl obecné
„Soubor se nepodařilo přečíst.“

`cz.nyoncode.stopar.core.io.WindowsErrors` si texty zjistí od Windows samotných, líně při první chybě,
která potřebuje vysvětlit. Na dočasném souboru vyvolá obě chyby:

| chyba | jak se vyvolá | kdy nastává ve skutečnosti |
| --- | --- | --- |
| sharing violation (32) | `Files.delete` souboru otevřeného přes `FileInputStream` (ten nesdílí mazání) | program má soubor otevřený bez sdílení |
| lock violation (33) | čtení rozsahu, který jiný handle zamkl přes `FileChannel.lock` | Outlook, Access, účetní databáze zamykají části souborů |

`SearchEngine.describe` se ptá nejdřív `WindowsErrors.system().isHeldByAnotherProgram(e)`, a to i
v příčinách výjimky (čtečka může `IOException` zabalit). Texty se porovnávají bez koncových mezer,
konců řádků a teček. Anglické kontroly zůstávají jako záloha pro případ, že se texty zjistit nepodaří.
Mimo Windows třída nic nepozná a na žádný soubor nesahá.

Název delší než 255 znaků se hlásí jako „Cesta je příliš dlouhá.“ podle délky, ne podle textu chyby.

## Náhled

Náhled (`Context.read`, `Sheets.read`) čte soubor znovu přes `FileInput`, až do bloku s nálezem
a kousek za něj. Obě metody mají varianty s `CancellationToken`:

* token jde do `ReadContext` a kontroluje se u každého bloku,
* zastavené čtení vrací `Surroundings.NONE` / `null`, nikdy rozečtenou část — ta by se jinak uložila do
  mezipaměti jako celé okolí nálezu,
* čtení se zastaveným tokenem soubor vůbec neotevře.

`PreviewController` zastaví čtení pro panel, když se výběr přesune na jiný nález (pokud nejde o stejný
klíč), a čtení pro samostatné okno při každém novém požadavku, zavření okna a ukončení. Výsledky
zastavených čtení se zahodí. Rychlé projíždění šipkami přes velké logy tak nečte každý z nich až
k nálezu.

## Balení do ZIP

`ResultArchive` čte soubory také přes `FileInput(...).stream()`, takže velký soubor není otevřený po
celou dobu komprese. Změní-li se soubor během balení, v archivu zůstane přečtená část a seznam
přeskočených souborů to uvede.

## Co hlídají testy

| test | co ověřuje |
| --- | --- |
| `FileInputTest` | celé načtení malého souboru, kusy přes hranice a na přeskáčku, rostoucí log, zkrácený soubor, soubor nahrazený větším (šev i začátek) |
| `FileInputTest` (jen Windows) | uprostřed čtení jde log přejmenovat, smazat a vytvořit znovu, zapisovat do něj a přejmenovat složku |
| `WindowsErrorsTest` | české texty, zabalené příčiny, žádné falešné poplachy, dlouhý název |
| `WindowsErrorsTest` (jen Windows) | skutečná sharing violation a skutečně zamčený soubor během hledání |
| `ContextTest`, `SheetSliceTest` | zastavené čtení náhledu vrací nic, i když se zastaví až za nálezem |
| `ConventionsTest` | jádro neotevírá soubory přes `FileInputStream`, `FileReader`, `RandomAccessFile`, `ZipFile`, `JarFile`, `FileChannel.open`, `Files.newInputStream`, `newByteChannel`, `newBufferedReader` ani `lines`; výjimku mají jen `FileInput` a `WindowsErrors` |

Testy jen pro Windows se na jiných systémech přeskočí a běží v CI na `windows-latest`. Tamní runner je
anglický, takže české texty chyb ověřují jen testy s texty předanými ručně.
