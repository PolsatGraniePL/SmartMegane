# Smart Mégane

Smart Mégane to dopasowany do konkretnego auta, pasywny kokpit na Androida. Odczytuje ramki z magistrali CAN dostępnej przez złącze OBD-II w Renault Mégane II Grandtour z 2006 r. (1.5 dCi K9K, 105 KM / 77 kW, manualna skrzynia 6-biegowa) i wyświetla telemetrię na Samsungu Galaxy S24 FE. Telefon jest zamontowany poziomo przed kierowcą, pod stałym kątem. Kokpit ma się mieścić także w lewej połowie ekranu obok Map Google.

Ten README jest też przekazaniem kontekstu dla kolejnych czatów. Opisuje stan kodu odczytany 30.11.2026, decyzje z rozmowy, obserwacje z samochodu i otwarte kwestie. Mapowania implementacji należy sprawdzać w `SignalDefinitions.specs`, a zachowanie w kodzie i testach. Przykładowe odczyty z auta opisują konkretne nagrania. Kierowca korzysta z fabrycznych wskaźników jako podstawowego źródła informacji. Sugestie biegu i kolory nachylenia są pomocniczymi wskazaniami aplikacji.

- [Uruchomienie i sprzęt](#uruchomienie-i-sprzęt)
- [Kokpit i obsługa](#kokpit-i-obsługa)
- [Architektura i płynność](#architektura-i-płynność)
- [Protokół i mapa CAN](#protokół-i-mapa-can)
- [Biegi, kierownica i poziomica](#biegi-kierownica-i-poziomica)
- [Podróże i zapis danych](#podróże-i-zapis-danych)
- [Emulator](#emulator)
- [Historia decyzji i dalsza praca](#historia-decyzji-i-dalsza-praca)

## Uruchomienie i sprzęt

### Android

- Jeden moduł `app`. Pakiet i `applicationId` to `pl.polsatgranie.smartmegane`, etykieta launchera to **Smart Mégane**.
- Kotlin 2.1.0, Compose/Material 3, coroutines, AndroidX Lifecycle/ViewModel i `usb-serial-for-android` 3.7.3. Wersje są w [katalogu Gradle](gradle/libs.versions.toml).
- Android SDK 35, `minSdk = 26`, `targetSdk = 35`, AGP 8.13.2, Gradle Wrapper 8.13. Konfiguracja demona wskazuje JDK 21, a kod kompiluje się do targetu JVM 11.
- Otwórz projekt w Android Studio, zsynchronizuj Gradle i wybierz emulator albo telefon. `local.properties` wskazuje lokalny SDK i jest ustawieniem danej maszyny.

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug
```

Na macOS/Linux odpowiednikiem jest `./gradlew testDebugUnitTest assembleDebug`. Wynikowy APK znajduje się w `app/build/outputs/apk/debug/app-debug.apk`. Testy JVM są w `app/src/test`, a test instrumentalny w `app/src/androidTest`. Przebiegi historycznych testów i buildów zostały zgłoszone w czacie. Zmiana tego README sama w sobie nie potwierdza zachowania na aucie.

### USB i CAN

Właściciel używa **Waveshare USB-CAN-A, model A / SKU 23635**. Adapter łączy z samochodem przez OBD-II i z Galaxy przez USB w trybie hosta. Ustawienia dla zestawu z rozmowy:

| Parametr | Wartość |
| --- | --- |
| Tryb adaptera | Silent / listen-only |
| Ramka CAN | Standard, 11-bitowy identyfikator |
| Format na USB | Fixed 20 Bytes |
| Bitrate CAN | 500 kbit/s |
| USB-serial | 2 000 000 baud, 8N1 |
| Terminacja adaptera | Dodatkowe 120 Ω wyłączone w zestawie właściciela |
| Windows, dawny skrypt | `COM7` na komputerze użytym do pomiarów |

Aplikacja czyta strumień USB. Parametry CAN i tryb nasłuchu ustawia się na adapterze. To odbiór rozgłaszanych ramek Renault, bez zapytań o standardowe PID-y OBD-II i bez nadawania do CAN. [Dokumentacja Waveshare USB-CAN-A](https://www.waveshare.com/wiki/USB-CAN-A) · [Model 23635 u dostawcy](https://kamami.pl/automatyka/1182967-waveshare-23635-usb-to-can-adapter-model-a-stm32-chip-solution-multiple-working-modes-multi-system-compatible-5906623427093.html)

Podłącz adapter podczas otwartej aplikacji i zaakceptuj zgodę USB. Zielona kropka oznacza otwarty port USB, więc może pozostać zielona także wtedy, gdy samochód przestał wysyłać CAN. Przy rozłączonym USB dotknięcie kropki pozwala ponowić połączenie. Autopodłączenie szuka obsługiwanego urządzenia z `VID 0x1A86 / PID 0x7523`. Ręczna próba szuka pierwszego urządzenia obsługiwanego przez bibliotekę. `UsbSerialDataSource` obserwuje wpięcie i wypięcie, prosi o zgodę i otwiera port po odpowiedzi. Poprzedni błąd wymagał wyjścia i wejścia do aplikacji po zgodzie. Dla tej ścieżki istotny jest callback systemowy z modyfikowalnym `PendingIntent` oraz sprawdzenie ID urządzenia i `UsbManager.hasPermission()`.

## Kokpit i obsługa

### Układ i styl

Kokpit ma jedną wspólną powierzchnię z ciemnym tłem o subtelnej głębi. Preferencja właściciela to prostota znana z cyfrowych liczników Tesli/BYD: duża cyfra prędkości i małe szare `km/h`, bez imitacji analogowych zegarów i bez trzech obramowanych paneli. Wczesne szkice pokazywały rozmieszczenie, a nie oczekiwane kolory czy kształty 1:1. Priorytety to czytelność w małym oknie, mało napisów, rozpoznawalne ikony i krótkie animacje.

- **Góra** – jedna listwa z kierunkowskazami i światłami. W prawym górnym rogu jest lokalna godzina telefonu w stylu temperatury i przebiegu. Poświata kierunkowskazów podąża za krawędziami i fazą sygnału CAN.
- **Lewa krawędź** – płaski pionowy pasek RPM przewija się pod stałym znacznikiem. Zielony zakres jest na dole, żółty wskazuje zakres zmiany biegu, czerwony jest u góry. Przy pasku widać szacowany aktualny bieg i osobną strzałkę zmiany.
- **Dół** – temperatura zewnętrzna po lewej, przebieg po prawej, pod nimi paliwo, kropka USB i temperatura płynu. **Samochód** pokazuje liczby paliwa i temperatury na paskach przy zachowaniu ich szerokości.
- **Kontrolki** – wyśrodkowane i oddzielone od przebiegu. Czerwone i ostrzegawcze żółte mają odpowiednią poświatę krawędzi. Awaryjne mają własną ikonę wśród kontrolek, gdy oba kierunkowskazy są aktywne. Odryglowanie bierze stan zamków z CAN, również wtedy, gdy samochód sam rygluje drzwi po ruszeniu.
- **Auto od góry** – sylwetka konkretnego Grandtoura: długa kabina, relingi, rozpoznawalne kombi, ograniczone detale maski i przedniej szyby. Punktem odniesienia były rzut techniczny z czterech stron i zdjęcie ciemnego Mégane z przodu pod kątem. Drzwi i klapa są animowane, grafika przewiduje też stan szyb. Dawne warianty wyglądały zbyt owalnie lub miały przesadzone lampy i romb.
- **Okno** – `sensorLandscape`, `resizeableActivity`, edge-to-edge i chowane paski systemowe. `FLAG_KEEP_SCREEN_ON` zapobiega automatycznemu wygaszaniu ekranu, gdy aktywność jest widoczna.

Początkowy katalog kontrolek obejmował STOP, ciśnienie oleju, przegrzanie, układ hamulcowy, ręczny, ładowanie, airbag, serwis, silnik/wtrysk/emisje, ABS, ESP/ASR, rezerwę, świece żarowe i pas kierowcy. Do listy doszły usterka elektroniki, dezaktywacja airbagu pasażera, polecenie ogrzewania tylnej szyby, zamki i awaryjne. Część to pola modelu bez potwierdzonego źródła CAN. Dotyczy to STOP, oleju, awarii układu hamulcowego, ładowania, ogólnej usterki airbagu, przeglądu, awarii silnika/ABS/ESP, świec, szyb i fabrycznej rezerwy. Pole `serviceStatusRaw` pozostaje diagnostyczne. Oszacowany poziom paliwa ma czerwony pasek przy `≤6 l`. Przegrzanie jest wyliczane od `110°C`, a kolor paska płynu zmienia się od `105°C`.

**Wycieraczki:** niebieska kontrolka pojawia się przy aktywnym trybie z `35D` oraz świeżym pomiarze co najmniej 450 RPM. Przy zgaszonym silniku surowy kod `35D` nadal widać w diagnostyce. Kod `6` obejmuje pojedyncze przetarcie i wolny bieg.

### Zakładki i manetka

| Zakładka | Widok środkowy |
| --- | --- |
| **Auto** (dawniej „Automat”) | Domyślna. Automatycznie zmienia samochód na prędkościomierz. Po podróży może przez 15 s pokazać podsumowanie. |
| **Samochód** (dawniej „Auto”) | Rzut samochodu również w ruchu, ze wskaźnikami skrętu i nachylenia przy dostępnych danych. Precyzyjne poziomy na dolnych paskach i liczba RPM przy tarczy. |
| **Prędkość** | Prędkościomierz także na postoju. |
| **Paliwo** | Szacunkowy poziom, zasięg, zużyte paliwo oraz chwilowe i średnie spalanie. W opcji **Ustaw stan zbiornika** dotknij skali w miejscu odpowiadającym wskazówce auta lub wybierz pełne tankowanie. |
| **Podróż** | Bieżący czas, dystans, czasy jazdy i postoju oraz statystyki z dostępnych odczytów. |
| **Historia** | Lokalna lista z datami i ekranem szczegółów. Przydatna także po odłączeniu USB. |
| **Diagnostyka** | Ukryta. Pokazuje stan USB, pola API, estymację biegu i RPM, nachylenie i telefon, podróż oraz zdekodowane sygnały z czasami próbek. Etykiety i znane stany są po polsku, a identyfikatory techniczne zostają jako odniesienie. To podgląd ostatniego stanu sygnałów, bez historii każdej surowej ramki. |

Zakładki przewija się poziomym gestem w karuzeli. Przejście jest animowane. Nazwa aktualnej zakładki i sąsiednie nazwy pokazują się na około 1,8 s nad dolną telemetrią. Górna listwa, lewa taśma i dolna telemetria pozostają na miejscu.

Przyciski komputera pokładowego to `60D b7.bit0` i `b7.bit1`. Kod łączy je w jeden logiczny przycisk i liczy zbocza naciśnięcia do 420 ms ciszy. **1×** przechodzi dalej, **2×** wstecz, **3×** wysyła systemowy intent rozpoznawania mowy, **5×** otwiera Mapy Google z `FLAG_ACTIVITY_LAUNCH_ADJACENT`, **10×** odsłania Diagnostykę, która znika po opuszczeniu. Split-screen został sprawdzony przez właściciela na Samsungu. Skrót głosowy uruchamiał wyszukiwanie Google zamiast Gemini. Aktualny `MainActivity` używa `RecognizerIntent.ACTION_VOICE_SEARCH_HANDS_FREE`, więc integracja z Gemini pozostaje otwarta.

### Co dokładnie przełącza AUTO

`AutoDisplayAdvisor` wybiera licznik przy świeżej prędkości powyżej **0,15 km/h**, także przy toczeniu. Toczenie poniżej 1 km/h jest wyświetlane jako `<1`, a od 1 km/h licznik pokazuje pełne wartości po zaokrągleniu. Po około **300 ms** świeżych odczytów postoju środek łagodnie przechodzi na samochód. Brak ważnego odczytu przerywa potwierdzanie postoju, zachowuje widok i pokazuje kreskę na liczniku. Zerwanie sesji USB resetuje selektor.

## Architektura i płynność

Kod aplikacji znajduje się pod [`app/src/main/java/pl/polsatgranie/smartmegane`](app/src/main/java/pl/polsatgranie/smartmegane). Warstwy są zorganizowane według pierwotnego podziału z rozmowy:

1. **Strumień i parser.** `data/serial/UsbSerialDataSource` odczytuje porcje bajtów na `Dispatchers.IO`. `data/can/WaveshareFrameParser` składa rekordy USB i zwraca `CanFrame` (`id`, `dlc`, dane, czas monotoniczny).
2. **Dekodowanie i API.** `domain/signal/SignalDefinitions` mapuje ramki na klucze. `SignalMapper` aktualizuje `SignalState` z osobnym czasem odczytu dla każdego sygnału. `data/vehicle/VehicleSignalAdapter` buduje typowane `VehicleState` z polami typu `isFrontLeftDoorOpen`, `isBrakePedalPressed`. `LiveVehicleStateStabilizer` filtruje przejścia, `VehicleStateDeriver` określa stan zasilania, a moduły domenowe wyliczają bieg, zakres RPM, wybór AUTO, nachylenie i statystyki podróży.
3. **Prezentacja.** `MainViewModel` spina źródła i udostępnia `StateFlow`. `MainActivity` zbiera go z uwzględnieniem cyklu życia, `ui/CockpitScreen` renderuje dane, a `ui/InstrumentSymbols` zawiera symbole. `PlaceholderVehicleTelemetry` służy do podglądu i neutralnego stanu początkowego.

`VehicleStateDeriver` rozróżnia `OFF` (brak ramek przez ponad 1500 ms), `CAN_AWAKE` (magistrala aktywna), `IGNITION_ON` (zapłon) i `ENGINE_RUNNING` (bit pracy silnika lub ważny odczyt `≥450 RPM`). Sylwetka samochodu jest rysowana bez kolorowej poświaty. Poświaty kontrolek i kierunkowskazów należą do tła kokpitu.

Parser i mapper obrabiają porcje danych bezpośrednio po odczycie USB. Próbka otrzymuje monotoniczny czas odebrania porcji. Typowany stan jest publikowany co około 16 ms podczas połączenia. Diagnostyka i ekran podróży mają osobny, rzadszy rytm publikacji.

| Sygnał lub zdarzenie | Obecne podejście |
| --- | --- |
| Świeżość | Adapter sprawdza wiek każdej próbki. Prędkość ma limit 250 ms. Przebieg korzysta z ostatniego odczytu. |
| Prędkość | Ważne wartości z `354`, w tym zero, trafiają do licznika. Ramka z wartością `FFFF` unieważnia ostatni odczyt. |
| Skręt | Grafika używa następnej ważnej próbki kąta kierownicy bez sprężyny. Wygasa po utracie świeżości sygnału. |
| Drzwi, ręczny i inne filtrowane bity przed rozruchem | Dwie kolejne zgodne obserwacje o różnych czasach próbek. Po rozpoznaniu `RPM ≥450` aktualizują się bez tego warunku. Kolejna publikacja tego samego czasu nie może zamienić potwierdzonej wartości na domyślne `false`/`OFF`. |

Pomiary właściciela wskazywały, że sniffer pokazywał RPM i skręt bardzo płynnie, czasem przed fabryczną wskazówką, a GUI skakało. Podczas hamowania widać było fałszywe zero i chwilowe przełączenia na auto. Przed odpaleniem migały drzwi, ręczny albo wycieraczki. W potwierdzonym nagraniu przy samym zapłonie `5C5` wysyłało ok. 10 Hz, a wszystkie 150 ramek w 15 s miały payload `44 03 F0 0A 06 D0 00 1F`. `60D` też nadawało ok. 10 Hz, `b0` było stałe, zmieniał się `b5` temperatury. To istotna przesłanka na rzecz badania stanu i świeżości w aplikacji przed wymyślaniem osobnego dekodowania dla zapłonu. Próba ograniczenia wycieraczek bitem `35D b0.bit7` została cofnięta, bo istnieją poprawne próbki bez tego bitu.

## Protokół i mapa CAN

### Rekord USB Waveshare Fixed 20 Bytes

Indeksy w poniższym opisie są liczone od zera. Kolejność bajtów identyfikatora w rekordzie USB jest niezależna od kolejności bajtów pól w payloadzie CAN.

| Bajty rekordu | Znaczenie |
| --- | --- |
| 0–1 | Nagłówek `AA 55` |
| 2 | Typ pakietu danych `01` |
| 3 | Typ CAN, `01` standard albo `02` extended |
| 4 | Format, `01` dane albo `02` RTR |
| 5–8 | CAN ID little-endian, maska `0x7FF` dla standard lub `0x1FFFFFFF` dla extended |
| 9 | DLC `0..8` |
| 10–17 | Dane, istotne jest pierwsze `DLC` bajtów |
| 18 | Pole zarezerwowane |
| 19 | Suma bajtów 2–18 modulo 256 |

Parser buforuje niepełną końcówkę paczki, po błędzie przesuwa się o bajt i szuka poprawnego rekordu. Poprawne RTR konsumuje w całości i pomija w wyniku. `CanFrame.data` ma osiem bajtów, długość logiczną wyznacza DLC. Host znakuje czas odczytu USB, więc kilka próbek z tej samej porcji może mieć ten sam czas w ms. [Specyfikacja konwersji Waveshare](https://www.waveshare.com/wiki/Secondary_Development_Serial_Conversion_Definition_of_CAN_Protocol)

Pierwszy Pythonowy sniffer brał z nagłówka `AA 55` rzekome ID z bajtów 3–6 jako big-endian, maskował `0x7FF`, obcinał za duży DLC do 8 i nie walidował sumy. Mógł pokazywać sensownie zmieniające się dane, bo w poprawnie zsynchronizowanym strumieniu DLC i początek payloadu miały już właściwe offsety i zmiany mogły się powtarzać pod błędnym ID. Dla rzeczywistych identyfikatorów i offsetów obowiązuje poprawiony parser oraz jego testy, nie wyniki starej etykiety ID.

### Źródła kanoniczne

Jedno źródło CAN na jedną wartość semantyczną. Repliki można porównywać w logach. Zmiana źródła wymaga dowodu z tego samochodu i aktualizacji testów. `bN` oznacza bajt **payloadu CAN**, `bit0` to najmłodszy bit, `BE16` to dwa bajty big-endian. „Raw” oznacza pole techniczne bez potwierdzonej skali lub pełnego znaczenia.

| ID | Mapa w projekcie |
| --- | --- |
| `0C2` | Kąt kierownicy `b0–1`, `(BE16 − 0x8000) × 0,1°`. Prędkość kątowa raw `b2–3`, `BE16 − 0x8000`. Warunki ważności `b4 & 0x10`, kąt różny od `0xFFFF`. `b4` ma też licznik w dolnym nibble i flagę rozruchu `0x80`. `b5` jest polem sumy oglądanym diagnostycznie. |
| `161` | Żądanie momentu kierowcy `b0 × 2 − 100` Nm. Dodatkowe raw `b1`, `b2`, `b4`. |
| `181` | RPM `BE16(b0–1) / 8`, z ważnością `b7.bit1`. Gaz `b2`, zakres roboczy `0x10..0xE0` liniowo przeliczany na 0–100%. Hamulec `b5.bit0`, sprzęgło `b5.bit3`. Pozostałe pola stanu/analogowe raw w `specs`. |
| `1F9`, `215`, `244` | `1F9` i `215` mają odczyty diagnostyczne stanu. `244` ma przycisk ASR/ESP `b3.bit0` oraz echo `b5.bit4` i impuls zwolnienia `b5.bit3`. |
| `284`, `285` | Prędkości par kół A/B: prawa `BE16(b0–1)`, lewa `BE16(b2–3)`, skala `0,005 km/h`, `FFFF` odrzucane. `b6` licznik, `b7` suma z dodaniem odpowiednio `0x86` i `0x87` do sumy `b0–6` modulo 256. Nie przypisuj osi A/B do przodu lub tyłu bez pomiaru. |
| `2A0` | Wzdłużne `b0 − 200`, poprzeczne `BE16(b1–2) − 32767`, yaw `BE16(b3–4) − 32767`. To nadal wartości raw. Dwa pola 16-bit odrzucają `0x7FFF`. |
| `354` | Prędkość `BE16(b0–1) × 0,01 km/h`, nieważna przy `0xFFFF`. `b6.bit4` nie warunkuje odczytu. Dystans od startu `BE16(b2–3) × 0,1 m`, ASR/ESP wyłączone `b4.bit6`. |
| `35D` | Wycieraczki `(b2 & 0xE0) >> 5`: `0` OFF, `1` czasowe, `6` pojedyncze/wolne (API `LOW`), `7` szybkie. Praca silnika `b5.bit0`, polecenie ogrzewania tylnej szyby `(b0 & 0x06) == 0x06`. Sieć zegarów, wakeup i przejście w `specs`. |
| `551` | Płyn `b0 − 40°C`, licznik zużytego paliwa `b1 / 12500` L, pola diagnostyczne `b3` i `b5`. |
| `5C5` | **Ręczny `b0.bit2 / 0x04`**. Przebieg: 20 bitów od bitu 12 ramki, licząc od MSB, czyli dolny nibble `b1` oraz `b2` i `b3`. Dodatkowo zbiorcze światła, przejście i status serwisu raw. |
| `5FD` | Licznik minut w 24 bitach od bitu 20 (od MSB) i pole przejścia. Przebieg z pierwszych 20 bitów był obserwowany w logach jako replika. |
| `60D` | Nadwozie, światła, zamki, zapłon, temperatura zewnętrzna, wsteczny i przyciski. Szczegóły poniżej. |
| `625`, `645`, `651`, `715` | `625` raw czujnika/statusu nadwozia. `645` stan zegarów `b0.bit6`, jasność `b1` z odrzuceniem `0xFF`. `651` airbag pasażera wyłączony `b0.bit1`, rozruch układu `b0.bit3`, ostrzeżenie o pasie kierowcy `b1.bit0`. `715` ma raw statusu przebiegu `b3`. |
| `500`, `505`, `511`, `581`, `5E4` | Nieinterpretowane pola rozruchowe/diagnostyczne, oglądane jako raw. Szczegóły są w `SignalDefinitions.specs`. |

Rozkład pól `60D` w bajtach payloadu.

| Bajt | Maska / wartość |
| --- | --- |
| `b0` | `80` klapa, `40` drzwi prawe tylne, `20` lewe tylne, `10` prawe przednie, `08` lewe przednie, `04` pozycyjne, `02` mijania |
| `b1` | `40` prawy kierunkowskaz, `20` lewy, `08` drogowe/mignięcie, `04` zapłon RUN, `02` akcesoria, `01` przednie przeciwmgielne |
| `b2` | `10` drzwi zaryglowane, `08` klapa zaryglowana, `04` tylne przeciwmgielne, `(b2 & 0xC0) == 0xC0` usterka elektroniki |
| `b4` | Temperatura zewnętrzna `b4 − 40°C` |
| `b6` | Wsteczny `0x10` przy `(b6 & 0x0F) == 0x01` |
| `b7` | `01` przycisk komputera w górę, `02` w dół |

### Pomiary, repliki i pochodzenie

- W pierwszych logach z tego auta odczytano ok. `799,7 RPM` (zakres `794–806`) z `181`, duplikat w `1F9 b2–3 / 8`, `+15,6°` z `0C2`, `58–59°C` z `551 b0 − 40` i z `60D b5 − 40`, `258 058 km` z `5FD`, `5C5` i `715`, oraz `0,00 km/h` z `354` na postoju.
- Do odtworzenia pierwszych parametrów z testów można użyć payloadów `181: 19 00 10 22 33 09 44 02` (800 RPM i oba pedały), `354: 04 D2 00 7B 40 00 00 00` (12,34 km/h), `0C2: 80 9C 80 0A 10 00` (+15,6°) i `551: 62 26 6A 80 FF 72 00 26` (58°C i `0x72` w polu diagnostycznym `b5`). Są to wektory testowe warstwy CAN, bez nagłówka i sumy rekordu USB. [SignalDefinitionsTest.kt](app/src/test/java/pl/polsatgranie/smartmegane/domain/signal/SignalDefinitionsTest.kt)
- Pierwotny kandydat ręcznego `5C5 b0.bit3` ustąpił potwierdzonemu `b0.bit2`. Stan pedału hamulca pochodzi z `181 b5.bit0`. Dekoder wcześniej odrzucał prędkość, gdy w `354` był ustawiony `b6.bit4`. W pomiarach Clio III ten bit opisano jako stan hamulca, co pasuje do objawu w Mégane. Kopie RPM `1F9`, prędkości `645`, temperatury `60D b5`, przebiegu `5FD`/`715`, pedałów `35D`, wstecznego `215` i świateł `625` pozostają poza ścieżką wartości kanonicznych. [Pomiary CAN Renault Clio III](https://x0r.fr/blog/39)
- Do kolejnych integracji właściciel przysyłał `renault_megane2_can_complete_analysis.xlsx` i `renault_megane2_can_complete_analysis_marked.xlsx`. Skoroszyty były załącznikami, a ich zawartość nie jest śledzona w repozytorium. Gdy nowe zadanie zależy od konkretnego wiersza arkusza, otwórz go ponownie. Zestawienie w README dokumentuje mapę z kodu oraz fakty podane w rozmowie.
- Blog x0r był punktem odniesienia dla kilku rozkładów ramki, np. prędkości, przebiegu, pedałów i temperatur. Zawiera pomiary **Clio III**, a lokalnie potwierdzony ręczny i zamki mają pierwszeństwo. [Pomiary CAN Renault Clio III](https://x0r.fr/blog/39)
- Cel pierwotnego workflow sniffingu to lokalny zapis i porównywanie logów w powtarzalnych scenariuszach, z prośbami do właściciela o pojedyncze akcje. Taki interaktywny sniffer/replay nie jest w repozytorium. Do dalszych pomiarów zapisuj pełne próbki i ich czasy, stan auta przed akcją, samą akcję i powrót do stanu wyjściowego. Rozdzielaj sesje bez zapłonu, z zapłonem i z uruchomionym silnikiem. Porównuj liczniki, sumy i bity przejść z bitami odpowiadającymi rzeczywistym akcjom. W zadaniach ruchowych kierowca skupia się na jeździe, a analiza następuje z nagrania.

## Biegi, kierownica i poziomica

### Bieg rzeczywisty, zalecany i zakres obrotów

Dla 1–6 obecnie nie ma w CAN potwierdzonego odczytu wybranego biegu. `GearAdvisor` rozróżnia **szacowany aktualny** (`GearEstimate`) i **zalecany** (`preferredGear`). Porównuje stosunek prędkości do RPM z profilem `MeganeIiK9kTl4001Profile`. Dla kolejnych biegów model przyjmuje `8,34 / 15,96 / 23,50 / 31,88 / 40,73 / 48,70 km/h` przy 1000 RPM i `240 Nm` jako punkt odniesienia obciążenia. Dopasowanie wykorzystuje świeżość próbki, pedały, czas stabilizacji i pewność estymacji. Sugestia uwzględnia przewidywane RPM na innych biegach, żądanie momentu, gaz i zmianę prędkości. Strzałka wymaga utrzymania zalecenia i odpowiedniej pewności. Przy wciśniętym sprzęgle lub niepewnym przełożeniu preferowany bieg i strzałka mogą zachowywać się inaczej niż estymata.

Na kokpicie duża liczba oznacza **szacowany aktualny bieg**. Strzałka z małą liczbą wskazuje zalecany kierunek i docelowy bieg. Wsteczny daje **`R`** z bitu CAN. Przy rozłączonym sprzęgle i niewystarczającej pewności estymator może ukryć numer. Przełożenia, opony, obciążenie i pochylenie wpływają na dokładność estymacji i zalecenia.

Przy spokojnej jeździe żółta strefa zaczyna się około **1800–2000 RPM** na biegach 2–5. Próg rośnie wraz z zapotrzebowaniem na moment i gdy po zmianie kolejne przełożenie zostawiłoby zbyt niskie obroty. Przy 1900 RPM przejście z 1. na 2. oznacza około 990 RPM po zmianie, a z 4. na 5. około 1490 RPM przy tej samej prędkości. Czerwony zakres zaczyna się od **4000 RPM**. Renault podaje maksymalny moment **240 Nm przy 2000 RPM** oraz maksymalną moc przy **4000 RPM**. [Karta techniczna Renault Mégane 1.5 dCi 105, s. 10](https://cache.pressmailing.net/content/a7254dcf-8591-42d9-8cb1-2798ef4ba4c7/Renault_f_ges.pdf#page=10)

Zmiana progu korzysta z bieżącego obciążenia i przewidywanych obrotów po zmianie. Historia przejazdów przechowuje łączne zużycie i średnie obroty. Ocena spalania poszczególnych biegów wymaga próbek z porównywalnych odcinków z zapisanym biegiem, prędkością, obciążeniem i nachyleniem.

### Kąt skrętu

`VehicleStatusSymbol` rysuje skręt przednich kół i wskazówki toru z przodu i z tyłu na podstawie `0C2`. Umowne `±576°` kierownicy odpowiada w grafice `±32°` skrętu kół. Kolor zwiększa widoczność wraz ze skrętem. W **Samochód** prowadnice są widoczne przy dostępnym sygnale. W **Auto** przy widocznej sylwetce zmiana kąta o co najmniej `0,5°` aktywuje je na ok. 5 s. Pasek prędkości podczas jazdy nie pokazuje tych prowadnic.

### Montaż i poziomica

`PhoneOrientationDataSource` używa `TYPE_GAME_ROTATION_VECTOR`, z `TYPE_ROTATION_VECTOR` jako alternatywą sprzętową. API publikuje azymut, pitch, roll i odchyłki względne po wygładzeniu. Zerowanie baseline dla wartości względnych dotyczy API telefonu. Poziomica parkingowa ma osobny punkt odniesienia dla uchwytu użytkownika:

| Oś auta | Android w obecnym poziomym uchwycie | Przeliczenie |
| --- | --- | --- |
| Wzdłuż, przód–tył | `roll = −45°` na poziomym podłożu | `vehiclePitch = roll + 45°` |
| W poprzek, lewo–prawo | `pitch = 0°` na poziomym podłożu | `vehicleRoll = pitch` |

Właściciel początkowo opisywał pozycję jako fizyczne `X = −45°`, `Y = 0°`. Odczyt aplikacji pokazał, że osie Androida były odwrotnie przypisane. Aktualny kod zamienia właściwe osie, ma odczyty ze znakiem i nie ucina kąta na `±20°`. Podjazd i poprzeczne pochylenie są osobnymi wielkościami. Zastosowany znak „przód wyżej” jest założeniem modelu do sprawdzenia przy innym montażu. Statystyki podróży korzystają z tej samej konwersji wzdłużnej.

Górna linia pokazuje oś poprzeczną, prawa wzdłużną. Są proste, statyczne, blisko samochodu, z szarymi liczbami odsuniętymi od linii. Górny pasek ma symetryczne końce 12–88% nakładki. Kolor linii zależy od wartości bezwzględnej kąta danej osi: zielony `<5°`, bursztynowy `≥5° i <15°`, czerwony `≥15°`. Progi 3°/7° zostały odrzucone jako zbyt czułe. Intencją właściciela było szybkie rozpoznanie „płasko / większy spadek / duży spadek”. API zachowuje status ręcznego i sugestię pierwszego/wstecznego, ale linie odnoszą się do samego nachylenia. Montaż, wibracje i przyspieszenie wpływają na odczyt telefonu, szczególnie w ruchu.

## Podróże i zapis danych

- `TripTracker` uruchamia sesję przy `ENGINE_RUNNING`. Po ok. 2,2 s utrzymania stanu bez pracy silnika ją kończy, a przy rozłączeniu/awarii USB ViewModel wywołuje `finishNow`. Do historii trafia sesja trwająca co najmniej 20 s **lub** z dystansem co najmniej 0,03 km. AUTO pokazuje ostatnie podsumowanie przez 15 s od czasu zakończenia. Kiedyś podsumowanie nie było podłączone do AUTO albo ścieżka utraty USB nie domykała sesji.
- Dystans jest całką prędkości po czasie podczas pracy silnika, z ograniczeniem skoku czasu do 2 s. Próg statystyki ruchu to 1 km/h. Pole CAN `distanceSinceStartMeters` jest odczytywane osobno w API. Historia zawiera datę startu i końca, czas jazdy/postoju, dystans, średnią/z ruchu/maksymalną prędkość, RPM, temperatury, stan paliwa start/koniec, zużycie, gaz, zdarzenia dynamiczne, ekstremalne pochylenia i przebieg start/koniec. `TripHistoryRepository` zapisuje JSON w `SharedPreferences` (`trip_history`, `trips`), do 250 najnowszych przejazdów.
- `551 b1 / 12500` L to cykliczny licznik. `TripTracker` liczy różnicę dla nowego czasu próbki, obsługuje zawinięcie co `256 / 12500` L i filtruje chwilowe L/h. Średnia w L/100 km jest wyliczana od 0,03 km, a chwilowe L/100 km od 5 km/h. Właściciel zgłosił średnią `0,0 L/100 km` po ok. 6 minutach jazdy. Skala użyta w kodzie pochodzi z pomiarów Clio III. Jej dokładność, ciągłość licznika i wartości po rozruchu wymagają potwierdzenia na tym Mégane. [Pomiary CAN Renault Clio III](https://x0r.fr/blog/39)
- Czujnik paliwa jest połączony przewodem z zestawem wskaźników, który wylicza poziom i rezerwę. AiM wymienia też kanał poziomu paliwa w profilu CAN dla Clio III i Mégane II, z dostępnością zależną od wariantu. W oznaczonym nagraniu z tego auta marker E44 ma `551 b5 = 0x7A` (122) przy wskazówce tuż pod połową. Dawna skala `122 / 255` daje 47,8%. To jeden punkt odniesienia. Rozstrzygający będzie zapis przed i po tankowaniu, w obu przypadkach od chwili przed włączeniem zapłonu. [Instrukcja serwisowa Renault, rozdział 83A](https://cargeek.live/docs/Renault_MEGANE_II_FullElectrical_ManualService.pdf) · [AiM Renault CAN 1.04](https://www.aim-sportline.com/download/ecu/stock/renault/RenaultClio3_2006-2012%2BMegane2_2002-2010_104_eng.pdf)
- Aplikacja zapisuje szacunek wybrany przez dotknięcie skali w zakładce **Paliwo** i odejmuje zarejestrowane zużycie z `551 b1`. Granica czerwonej strefy odpowiada około **6 l**, środek **30 l**, a skrót **Do pełna** ustawia **60 l**. Przy 6 l lub mniej pojawia się pompa z ostrzeżeniami i podpis **Szacowana rezerwa**. Po tankowaniu zaktualizuj położenie fabrycznej wskazówki. Skala w aplikacji przybliża położenie, a zasięg korzysta ze średniego spalania bieżącej podróży. [Instrukcja serwisowa Renault, rozdział 83A-30](https://cargeek.live/docs/Renault_MEGANE_II_FullElectrical_ManualService.pdf#page=109)
- `LastVehicleSnapshotRepository` zapisuje w `SharedPreferences` (`last_vehicle_snapshot`) temperatury, przebieg, dostępny licznik wieku i własny szacunek paliwa. Ostatnie dostępne odczyty są widoczne po rozłączeniu i ponownym otwarciu aplikacji. Wcześniejszy zapis paliwa z niepotwierdzonego pola CAN jest pomijany.

## Emulator

W poprzednich pracach używano `Medium_Phone_API_35` („Medium Phone API 35”). Fizyczny profil AVD to `1080 × 2400`, `420 dpi`, domyślnie pion. W Windows jego plik `config.ini` znajdował się w `%USERPROFILE%\.android\avd\Medium_Phone.avd`. `390 × 360 dp` w `CockpitPreview` służy do podglądu małego okna użytkowego obok mapy. Dawniej używano małego ekranu emulatora do imitowania połowy ekranu. Override wyświetlacza Androida można sprawdzić i usunąć niezależnie od fizycznych parametrów AVD.

W zgłoszonym problemie logo Google zajmowało cały ekran, a po starcie pulpit był niemal kwadratowy z pasami. ADB odczytało `Physical size: 1080x2400` i `Override size: 1170x1080`, a po restarcie również `display_size_forced=1170,1080`. To potwierdzona przyczyna kształtu pulpitu. W pliku AVD pojawiał się `emulator.dev.xr.glasses_display=monocular_right`, ale usunięcie wpisu XR okazało się niewystarczające. Jeżeli problem wróci, zacznij od sprawdzenia aktywnego urządzenia:

```powershell
adb devices
adb -s emulator-5554 shell wm size
adb -s emulator-5554 shell wm density
adb -s emulator-5554 shell settings get global display_size_forced
```

`emulator-5554` wstaw zgodnie z wynikiem `adb devices`. Przy aktywnym niechcianym override można użyć `adb -s emulator-5554 shell wm size reset`. Gdy pozostaje w bazie, w poprzedniej sesji usunięto `adb -s emulator-5554 shell settings delete global display_size_forced` i ponownie sprawdzono rozmiar. `wm density reset` ma sens przy wymuszonej gęstości. Ostatni uruchomiony system po resecie zgłosił ustawienia fizyczne. Zwykły restart użytkownika wcześniej odtwarzał override, a późniejszy samodzielny cold boot nie pojawił się w ADB, więc trwałości ostatniej próby **nie potwierdzono**. Po zmianie sprawdź `wm size` i klucz globalny ponownie po uruchomieniu z Android Studio. Przy nawrocie zanotuj profil i sposób bootowania oraz porównaj stan przed i po starcie. Nie ma podstaw, by usuwać dane AVD z powodu tego objawu.

## Historia decyzji i dalsza praca

### Skrót całej ewolucji

1. Działające USB i surowe ramki → typowane API wypełnione początkowo wartościami demonstracyjnymi → minimalistyczny kokpit. Wspólny ekran wygrał z trzema panelami. Poglądowe szkice pokazywały czytelny podział na aplikację i mapę oraz zmianę środkowego wskazania. Ustalono animacje, krawędziowe poświaty i samochód reagujący na drzwi.
2. Pomiary i skoroszyty → naprawa formatu Fixed 20 Bytes → wprowadzenie pojedynczych źródeł sygnałów, rzeczywistych ikon, wskazań skrętu, wstecznego `R` i temperatury zewnętrznej. Do modelu auta dochodziły cechy Grandtoura, a przód był upraszczany po uwagach właściciela.
3. Kłopoty z ponownym wejściem po zgodzie USB → obsługa callbacku i wpinania w otwartej aplikacji. Karuzela i gesty z manetki rozszerzyły kokpit o Paliwo, Podróż, Historię i Diagnostykę. Dodano cztery stany zasilania pojazdu, ryglowanie z potwierdzonych bitów i własną ikonę awaryjnych.
4. Sweet spot → próba anty-zgaśnięcia → taśma oceny zakresu RPM. Telefon i odczyty CAN dały prowadnice, poziomicę i statystyki pochylenia. Zmieniono kalibrację osi z `pitch/roll` na `roll/pitch`, usunięto limit kąta i wyśrodkowano górną linię. Przywrócono podsumowanie AUTO oraz wyłączono automatyczne wygaszenie.
5. Jazdy próbne ujawniły skoki RPM i skrętu, fałszywe zera przy hamowaniu oraz miganie kontrolek bez uruchomionego silnika. Wdrożono paczkowe przetwarzanie, niezależny rytm UI, stabilizację, histerezę AUTO, zapis offline i krótsze animacje. Ostatnie poprawki zachowały stan wycieraczek w diagnostyce, całkowicie schowały ich ikonę i zachowały widok AUTO przy ciszy CAN. Po nich zgłoszono niezależny problem rozmiaru emulatora.

### Jak weryfikować następne zmiany

- **Prędkość przy hamowaniu.** Na wspólnej osi czasu porównaj payload `354`, stan hamulca, czas próbki, precyzyjną prędkość i `AutoDisplayMode`. Odtwórz hamowanie do zera, toczenie około 2 km/h i przerwę w danych.
- **Nadwozie przed rozruchem.** Użyj stabilnego nagrania z `60D`, `5C5` i `35D` oraz testów `VehicleSignalAdapterTest` i `LiveVehicleStateStabilizerTest`. Jeśli kontrolki migają, sprawdź reset sesji, ważność próbek i aktualizacje UI.
- **Wskazania biegu i podróży.** Do sprawdzania strzałek zapisuj prędkość, RPM, sprzęgło, estymację biegu, cel i pewność. Do spalania zapisuj kolejne próbki `551 b1`, także zawinięcie licznika. Historii trasy nie utożsamiaj z odczytem fabrycznego przebiegu ani z rejestrem CAN.
- **Urządzenie i wygląd.** W emulatorze sprawdzaj całą szerokość i małe okno. Na Galaxy sprawdź USB po pierwszej zgodzie przy otwartej aplikacji. Zmiana strony obrotu telefonu wymaga ponownego pomiaru w uchwycie. Polecenia manetki sprawdzaj w tym samym scenariuszu co split-screen i powrót z map.
- **Testy.** `WaveshareFrameParserTest` sprawdza podział transmisji, checksum, resynchronizację i RTR. `SignalDefinitionsTest` sprawdza mapy i pojedyncze źródła, a `VehicleSignalAdapterTest` świeżość i stan API. Testy domenowe obejmują biegi, RPM, AUTO, kąty i podróż. Nagranie z auta jest potrzebne do oceny zmian zachowania w czasie oraz do uzupełnienia nieznanych kontrolek i szyb.

### Co warto dodać

1. Rejestrator i odtwarzacz ramek CAN z czasem, eksportem CSV oraz krótkimi oznaczeniami zdarzeń. Ułatwi odtwarzanie hamowania, skrętu i rozruchu na emulatorze.
2. Historia tankowań i szacowany zasięg z kilku poprzednich podróży. Dane od pełnego do pełnego pozwolą porównać sumę licznika zużycia z ilością zatankowaną na stacji.
3. Automatyczna jasność kokpitu na podstawie potwierdzonego sygnału podświetlenia `645 b1`. Można też rozszerzyć diagnostykę o wykres prędkości poszczególnych kół po potwierdzeniu orientacji osi.
4. Doładowanie i fabryczna rezerwa po potwierdzeniu źródła w aucie. Doładowanie wymaga pomiaru ciśnienia dolotu i odniesienia do atmosferycznego. Rezerwa wymaga odczytu stanu fabrycznych zegarów.

## Materiały zewnętrzne i licencje

Wybrane ścieżki ikon samochodowych pochodzą z Pictogrammers Material Design Icons 7.4.47, na Apache 2.0. Szczegóły i źródło są w [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). Repozytorium nie wskazuje osobnego pliku licencji całej aplikacji. Zdjęcia, szkice i zrzuty z czatu były odniesieniem wizualnym. Kokpit i samochód są rysowane w kodzie Compose.
