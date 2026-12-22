# mushaf-core — state (22 Dec 2026)

## Shape (mirrors sho)
- `mushaf-core/` — data + logic, no UI, no Android. One entry point:
  `api::handle_api(&store, method, path, body) -> (status, Vec<u8>)`.
- `mushaf-core-jni/` — thin JNI wrapper. Java: `com.mushaf.reader.core.MushafCore`
  `open(root) / call(h, method, path, body) / close(h) / version()`.
  Stale handles answer `{"status":0,"error":"closed"}` (live-handle registry).
- `android/so-probe/` — probe APK (assets: quran_uthmani.txt, surah_pages.json).

## Endpoints (all verified against the real 372 MB asset tree)
GET /api/health · /api/state · /api/surahs · /api/adhkar · /api/stories
GET /api/quran/{surah} · /api/tafsir/{surah} · /api/pages · /api/page/{n} · /api/ayah/{s}/{a}
GET /api/prayers?lat&lon&tz&y&m&d&now · /api/hijri?y&m&d
GET /api/imsakiya?city&method&off&tz&y&m&d&now · /api/imsakiya/cities · /api/ramadan?y&m&d
POST /api/tasmee/align  body = "expected\n---\nheard"

## Equivalence proofs (Rust vs the app's own Kotlin, run in a JVM)
- prayers raw(): 24 dates x 6 times, identical to 6 decimals (DST included).
- hijri: 4750 days (2023-06-01..2036-06-01) identical, fallback path included.
- clock() formatting + rawAngles: 11 clock values + 8 method/date rows identical.
- tasmee WordMatch: 18 cases / 131 lines identical (status, heard, reached, mismatch, cost, norm).

## Build
    cd ~/mushaf/rust
    export PATH=$HOME/.cargo/bin:$PATH
    cargo build --release --target aarch64-linux-android -p mushaf-core-jni
    cargo build --release --target x86_64-linux-android -p mushaf-core-jni
    cp target/{aarch64,x86_64}-linux-android/release/libmushaf_core_jni.so android/so-probe/jniLibs/{arm64-v8a,x86_64}/
    bash android/so-probe/build.sh
NDK 27.0.12077973 at ~/tools/sdk/ndk/. Linkers in `.cargo/config.toml` (CI deletes it, uses env).

## Data location decision (parent approved)
Core owns the small data files (~7 MB: quran text, boxes, tafsir, stories, adhkar),
unpacked once to filesDir. Page images (261 MB) stay in the APK, displayed by Kotlin.

## Next
1. Push this tree + workflow, run `mushaf-core-so-load` again: the probe now also checks
   prayers (fajr 5:15), hijri (1448), imsakiya, tasmee (correct:2).
2. Rewire the Kotlin shell: MainActivity/Data/AyahBoxes/Prayers/Imsakiya/Ramadan/Tasmi3
   read through `MushafCore.call` instead of assets + local objects. Screens unchanged.
3. First-run asset unpack (filesDir/data) inside the existing splash.
