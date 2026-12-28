# AIOStreams Arc

Instrukcje dotyczą całego forka. Rozmawiaj z użytkownikiem po polsku. W kodzie i commitach zachowaj angielski styl projektu.

## Repozytorium i zakres

- Fork na GitHubie to [tomfle18/AIOStreams](https://github.com/tomfle18/AIOStreams), remote `origin`. Źródłem aktualizacji jest [Viren070/AIOStreams](https://github.com/Viren070/AIOStreams), remote `upstream`.
- Pracuj i commituj na `dev`. Pozostaw `main` bez zmian. Przed edycją sprawdź `git status -sb`, `git branch --show-current` i `git remote -v`. Zachowaj cudze zmiany. Dodawaj do commitu tylko pliki z zadania.
- Przy aktualizacji porównaj zmiany upstream z poprawkami Arc. Sprawdź zwłaszcza API Media3, konfigurację Gradle, identyfikator aplikacji, podpis, ABI i workflow. Po pushu porównaj SHA lokalnego HEAD i `origin/dev`.
- Celem Arc jest zgodność trudnych formatów w aplikacji Android TV. Oddzielaj aplikację od dodatku i serwera AIOStreams. Bez wyraźnego zlecenia nie zmieniaj pobierania, buforowania, cache, MPV, sterowania, interfejsu ani wyboru źródeł. Nie wymieniaj całej biblioteki Media3 na fork Nuvio.
- Preferuj małe poprawki aktywne tylko dla rozpoznanego przypadku. Ogranicz kopiowanie próbek, alokacje i logowanie w gorącej ścieżce. Nie dodawaj pracy przy każdym fragmencie pobieranych danych.

## Mapa kodu

Ścieżki względem `packages/android/`, chyba że zaznaczono inaczej.

- `app/build.gradle.kts` określa tożsamość aplikacji, kanał aktualizacji, warianty i podpis. `app/src/main/kotlin/io/github/viren070/aiostreams/Playback.kt` wybiera silnik. Tryb auto może przełączyć ExoPlayer na MPV. Potwierdź faktyczny silnik w logach.
- `../web/` zawiera interfejs dołączany do APK. `playback/` zawiera wspólne interfejsy odtwarzania. `mpv/` to oddzielny silnik.
- [exoplayer/ARC.md](packages/android/exoplayer/ARC.md) opisuje port z [NuvioTV-Fork](https://github.com/ysosrs123/NuvioTV-Fork/tree/e216dcd2f30cd4832ef4e10c3d34b2be364f1e44). Zachowaj informacje o pochodzeniu, `LICENSE-Arc` i nagłówki AndroidX.
- W `exoplayer/src/main/kotlin/io/github/viren070/aiostreams/exoplayer/` sprawdź `ExoEngine.kt`, `audio/Renderers.kt`, `extractor/Extractors.kt`, `extractor/Matroska*.kt`, `video/DolbyVisionTrack.kt` i `compat/`. Odpowiednik Java w `src/main/java/.../compat/avi/` czyta AVI OpenDML. Kod natywny jest w `exoplayer/src/main/cpp/`, w tym `dolby_vision.c` i `dovi_guard.cpp`.
- Zakres portu obejmuje AVI z wieloma segmentami, indeksy i przewijanie, spakowane klatki B, korektę czasu prezentacji, podział ramek AC-3/DTS, wykrywanie przeplotu, błędnie oznaczony DV5, kolory warstwy bazowej DV7/8, walidację RPU i warunkową obsługę metadanych HDR10/HDR10+. TrueHD i DTS-HD korzystają z mechanizmów AIOStreams.
- Kod Kotlin i natywny walidują RPU. Przy zmianach sprawdź oba na wspólnych danych z `exoplayer/src/test/resources/dovi/`. Zachowaj ochronę przed uszkodzonymi danymi przed wywołaniem libdovi.

## Homatics i zgodność instalacji

- Docelowy Homatics Box R 4K Plus (SEI804HM, urządzenie YYJ) miał Androida 14, API 34 i wyłącznie ABI `armeabi-v7a,armeabi`. Sprawdź ponownie po aktualizacji firmware. APK dla tego urządzenia buduj jako **armeabi-v7a**.
- Nazwa to **AIOStreams Arc**, release applicationId to `io.github.tomfle18.aiostreams.arc`. Oryginał `io.github.viren070.aiostreams` ma działać obok. Zachowaj źródłowy namespace i nazwy JNI. Debug ma sufiks `.debug`. Nie kieruj aktualizacji Arc do wydań podpisanych przez upstream.
- `compat/FormatVideoRenderer.kt` preferuje `c2.android.mpeg4.decoder` przed `c2.amlogic.mpeg4.decoder` tylko na YYJ/API 34 dla niezabezpieczonego MPEG-4 Part 2 do 960×576 i 30 fps. Zachowaj sprzętową alternatywę. Nie rozszerzaj wyjątku na inne formaty bez pomiarów.
- Historyczny punkt odniesienia z `3f19deb` na próbkach Xvid z klatkami B to 295/300 klatek dla AC-3, 300/300 dla DTS i 224/225 dla PAL. Wcześniej było odpowiednio 259, 259 i 181. To wyniki konkretnych próbek.

## Budowanie i podpis

1. Sprawdź [Android Check](.github/workflows/android-check.yml), [README Android](packages/android/README.md), `packages/android/gradle/libs.versions.toml` i `packages/android/version.txt`. Wersja bazowa Arc to 0.23.0, Media3 1.11.1. Aktualne wersje odczytuj z repozytorium.
2. Preferuj GitHub Actions **Android Check** na `dev`. Push uruchamia go dla ścieżek zdefiniowanych w workflow. Sprawdź status i SHA uruchomienia w repozytorium forka. Artefakt `aiostreams-android-unsigned` wymaga lokalnego podpisania. Nie publikuj wydania bez zlecenia.
3. Przy lokalnym buildzie odwzoruj workflow. Potrzebne są Node 24, pnpm, JDK 21, Android SDK, przypięte NDK i CMake, Rust z targetem Android ARMv7, cargo-ndk i cargo-about. Z katalogu głównego wykonaj poniższe polecenia PowerShell po przygotowaniu środowiska.

```powershell
pnpm install --frozen-lockfile --filter "@aiostreams/web..."
if ($LASTEXITCODE) { throw "pnpm install" }
$env:LEAVE_OUT = "webgpu-player,wasm"
pnpm -F @aiostreams/web build:standalone
if ($LASTEXITCODE) { throw "web build" }
$code = [long][Math]::Floor(([DateTimeOffset]::UtcNow.ToUnixTimeSeconds() - 1704067200) / 60)
Push-Location packages/android
try {
    .\gradlew.bat :app:assembleRelease "-Paiostreams.homatics=true" "-Paiostreams.compressLibs=true" "-Paiostreams.versionCode=$code"
    if ($LASTEXITCODE) { throw "Android build" }
} finally { Pop-Location }
```

4. Sprawdź `packages/android/app/build/outputs/apk/release/`. Używaj dotychczasowego klucza `$HOME\.android\aiostreams-arc.p12`, alias `arc`. Hasło chroni Windows DPAPI w sąsiednim pliku `aiostreams-arc.p12.dpapi`. Wymaga odpowiedniego profilu Windows. Nie zakładaj, że skopiowanie obu plików na inny komputer wystarczy. Nie generuj zastępczego klucza. Nie zapisuj sekretów w repozytorium, logach ani argumentach poleceń.
5. Podpisuj lokalnie narzędziem `apksigner`. Zweryfikuj `apksigner verify --verbose --print-certs` oraz `aapt2 dump badging`. SHA-256 certyfikatu Arc to `0edacafbf3c8a277ea984fd950f1cd12f01fcd1d785bee08e90313f7dfd9d860`. Sprawdź podpis v2/v3, pakiet, rosnący versionCode, ABI, aktywność Leanback i biblioteki natywne. Podaj użytkownikowi bezpośrednią ścieżkę do podpisanego `AIOStreams-Arc-<wersja>-Homatics-armeabi-v7a.apk` i sumę SHA-256 pliku. APK i pliki podpisu pozostaw poza Git.

## Testy i diagnostyka

- Uruchom odpowiednie testy z `packages/android/exoplayer/src/test/`. Historycznie na urządzeniu przeszło 117 testów JUnit i 27 przypadków natywnego walidatora. Samo `assembleRelease` ich nie uruchamia. Raportuj oddzielnie kompilację, testy, instalację i wyniki rzeczywistego odtwarzania.
- Zacznij od `adb devices -l`. Używaj `adb -s <serial>` i sprawdź model, API oraz `getprop ro.product.cpu.abilist`. Przed aktualizacją sprawdź podpis i wersję. Użyj `install --no-incremental -r`, zachowaj dane. Porównaj lokalny SHA-256 z `sha256sum` pliku wskazanego przez `pm path io.github.tomfle18.aiostreams.arc`. Nie usuwaj aplikacji ani danych w celu obejścia konfliktu podpisu.
- Gdy użytkownik obsługuje pilot lub prosi o sprawdzenie logów, ogranicz się do odczytu. Nie przerywaj seansu. Przy problemie ze streamem sprawdź konkretną wersję, nazwę addonu, rozmiar, godzinę i pozycję wznowienia. Kafelek „Kontynuuj oglądanie” może otworzyć inną zapamiętaną wersję.
- Zbieraj logcat od razu. Ustal bieżący PID przez `pidof` i UID przez `dumpsys package`. PID zmienia się po restarcie. Używaj `logcat -d --pid=<PID>` lub `logcat -d --uid=<UID>`. Sprawdź `stream-cache`, błędy HTTP i Range, wyjątki Media3, inicjalizację kodeków, wyjście audio i ewentualne przejście na MPV. Ukrywaj adresy streamów, nagłówki, tokeny i cookies.
- Porównaj `dumpsys media_session`, `dumpsys media.metrics`, `dumpsys SurfaceFlinger` i `dumpsys media.audio_flinger`. Powiąż wpisy z właściwym pakietem i czasem. Sam stan PLAYING lub czarny zrzut ADB przy HDR nie przesądza o obrazie na TV. Potwierdź postęp klatek i obserwację użytkownika.
- Logcat rotuje. Prywatne `files/logs/app.log` oraz `app.1.log` obsługuje moduł `logs`. Release nie pozwala na `run-as`. Na TV opcja kopiowania diagnostyki może być ukryta. Nie wysyłaj raportu na serwer bez zgody.
- Sporadyczny problem startu EXSITE pozostał niewyjaśniony. Udana próba nie wyklucza wcześniejszego błędu. Przy kolejnym zgłoszeniu najpierw zachowaj dowody z nieudanej próby. Nie dodawaj stałej diagnostyki ani zmian sieciowych bez zlecenia.
