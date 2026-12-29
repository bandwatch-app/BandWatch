# BandWatch — Engineering & AI Handoff Context

> **For the next AI assistant (Antigravity / Claude / etc.):** Read `AGENTS.md` for how to work here, then this file, so you have the full project history, user preferences, design constraints, and exact setup without asking the user to repeat themselves.

## Current Release
- **App:** BandWatch (`com.bandwatch.signal`)
- **Version:** `v2.7.3` (`versionCode = 44`)
- **Stack:** Kotlin 2.0.21, AGP 8.6.1, Gradle 8.8, Jetpack Compose BOM `2024.10.01`, `minSdk = 29`, `compileSdk = 35`, `targetSdk = 35`.
- **Target GitHub Repo:** `https://github.com/bandwatch-app/BandWatch`. Keep personal details, employer names and private links out of this repo.

## User Design Preferences & Strict Constraints (Do NOT Regress)
1. **Pure AMOLED Minimalist UI (`#000000`):**
   - Clean, high-contrast typography without cluttered cards or wasted vertical space.
   - Flat typographic top status ribbon (no glowing/boxed pills on non-interactive tags like `5G NSA` or `EN-DC`, and **no `• HH:mm:ss` timestamp** on the right side).
   - **Minimalist grounded bottom dock & Tools sheet (`ToolsSheet.kt`):** never bring back the multi-row boxed button wall on the dashboard. The upper canvas is pure RF telemetry. Below a single hairline sits a borderless 4-column quick-action row (`Spectrum`, `CellMapper`, `Copy GPS`, generic `Tower Note`) over a slim 3-button dock (`Log Tower`, `Wake 5G`, `Tools`). Secondary field tools (`Driving Mode`, `Tower Log`, `Mini Window`) and Samsung menus (`Band Combos *#0011#`, `Band Select *#2263#`) live cleanly inside the **Tools** bottom sheet.
   - **Dual-SIM switcher (`MinimalSimStrip`):** slim hairline segmented bar (`Auto` | `<SIM> · Data` | `<SIM>`), without chunky Material chips, SIM icons, or repeating the active SIM name inside `Auto`.
   - **Live Wi-Fi stats (`WifiSection.kt`, `WifiMonitor.kt`, `WifiBandLookup.kt`):** shown on the dashboard only while connected to Wi-Fi (0 px when disconnected). Styled to match the cellular blocks: generation (`Wi-Fi 4/5/6/6E/7`), band + channel width (from passive cached `ScanResult`), SSID + link speed (`864 Mbps (ax)`), calibrated 4-bar RSSI + dBm + gradient bar, and `Ch · MHz · IP` with a tap-to-expand `Details` drawer (`TX/RX/PHY/MLO`, `Band/Width/Sec`, `IP/GW`, `BSSID`).
   - **Neighbor cells:** omitted completely when 0 neighbors are reported so empty rows never clutter the screen.
   - **Carrier and PLMN** sit at the right end of the status ribbon, not under the app name.
   - **Mode is only `5G SA` or `5G NSA`.** Do not bring back `SA+` / `NSA+`.
   - **Driving Mode and Tower Log** (`DriveModeScreen.kt`, `TowerLogScreen.kt`, `TowerLogStore.kt`): a tap saves at once, then adds GPS if a fix less than 30 seconds old arrives. Entries label LTE and NR signal separately. The copy and Google Maps buttons stay in Privacy Mode, but the coordinates are hidden. `ScreensTest` draws the screens to `app/build/screens`.
   - **Wake 5G** (`TrafficBurst.kt`) downloads up to 100 MB or 10 seconds from Cloudflare's speed test, always over mobile data, because networks often add mid-band only under load. Lives right on the bottom dock so live progress (`Stop · XX MB · YYYY Mbps`) stays visible while watching bands.
   - **Data session warning** (`DataSession.kt`): a red line under the mode when there's signal but no working mobile data for 4 seconds. It stays quiet on Wi-Fi and for the SIM that doesn't have data.
   - **Band Combos** (`*#0011#`) shows only on Samsung phones, inside the **Tools** sheet on the dashboard and beside **Stop** in the notification. It opens the dialer with `*#0011` and the user taps the last `#`, because Samsung lets only its own apps open that screen. With Shizuku connected, it opens directly, and **Band Select** (`*#2263#`) appears too. Samsung refuses `am start` for these screens, so `SamsungMenuLauncher` uses `WRITE_SECURE_SETTINGS`, granted once through Shizuku, to point the `assistant` setting at Samsung's service menu for 0.6 seconds and calls `SearchManager.launchAssist`. It saves the user's assistant first and always puts it back, also on the next app start after a crash. Only one launch runs at a time, and the service menu must never be saved as the user's assistant. If a launch fails, the dashboard buttons fall back to the dialer, the notification shows the code to dial, and the reason goes in the modem report.
   - **Phone name and network owner:** the status ribbon shows both, such as `cricket • AT&T 310-410`. `NetworkOwner.kt` gets the owner from the PLMN. SIM buttons keep the names from the phone. Other places, such as the Tower Log, show the owner. The logo, carrier name and divider take a subtle brand color. Signal values keep their own quality colors.
   - **Tower ID** (`eNB`, or `gNB` on SA) follows the frequency in the notification (`StatusText.kt`). gNB IDs are 22 bits on Verizon and 24 elsewhere. NSA reports only the 4G tower. AT&T's length is unconfirmed.
   - **Market vendor** (`MarketVendors.kt`): a small line under the mode, such as `Market vendor: Samsung`, plus the Tower Log and its CSV. It comes from the county and network owner through `app/src/main/assets/market_vendors.tsv`, which can be edited by hand: a state row, then the counties that differ. The counties were read off a December 2026 map by u/ArtisticComplaint3 on r/cellmapper, so edges are estimates. Keep the credit to them in Settings, the README and the data file. Counties that rest on a comment or a dot on the map get a `?`. Phones can't read a tower's vendor, so never present it as the connected tower's. It stays in Privacy Mode, without the county name. Its county lookup is offline.
   - **Notification frequency** is in GHz (`2.355 GHz`), except below 1 GHz.
   - **Carrier widths** come from `ServiceState.getCellBandwidths()`, which has no band names. The main cell's card shows them (`5xCA 10+20+10+10+15 MHz`) only when there are two or more. On NSA that is the 4G anchor, never the 5G band, and they are hidden if a width LTE does not allow is mixed in. A single width that LTE allows is the 4G anchor's, so it shows beside that band's name (`AWS-3 • 15 MHz`) when the cell itself has none.
   - **Mini Window** (`PipScreen.kt`) is Android's picture-in-picture, opened from the dashboard's **Tools** sheet. It shows up to two bands, with 5G first, and follows Privacy Mode. Android gives apps no 5G channel width, so it shows the 5G frequency and SINR instead.
   - **Wi-Fi Calling (IWLAN)** shows only when Android's data network type is IWLAN while cellular also works. Do not use Wi-Fi registration for it: phones register over Wi-Fi with Wi-Fi Calling off, which put the label on the wrong SIM before `v2.6.12`. Apps can't read the Wi-Fi Calling setting.
   - **No iOS Field Test metadata block:** User explicitly rejected `RAT`, `Network Capabilities`, duplicate `PLMN`, `Bundle`, and `Bundle Version` rows—do not re-add them.
   - **No signal history chart** and **no persistent status-bar toggle banner** on the main screen (top-right bell icon toggles the status bar monitor).
   - **5-bar RF spectrum logo** (`ic_bandwatch_mark.xml` / `ic_launcher_foreground.xml`) — do not use a heartbeat/EKG waveform or a SignalCheck Pro-like cell tower icon.
2. **Signal & Band Display Rules:**
   - **Calibrated RSRP bars:** `>= -85` = 4, `>= -98` = 3, `>= -108` = 2, `>= -115` = 1, **`< -115` = 0 bars** (cell-edge).
   - **RSRQ / SINR** and **GCI / ECI** stay tucked inside the tap-to-expand carrier drawer (not cluttering or wrapping the main hero card).
   - **Frequency-aware band labels (`RfBandLookup.kt`):**
     - `n77` in `3450–3550 MHz` → **`3.45 GHz DoD`**
     - `n77` in `3700–3980 MHz` → **`3.7 GHz C-Band`**
     - `n41` → **`2.5 GHz EBS / BRS`**
   - **AT&T site badge:** Keep `CarrierSiteClassifier.kt` showing `ATT iDAS`, `ATT SC`, etc. on AT&T's network (`310-410` / `313-100`). In public text call it AT&T only: resellers such as Cricket use the same towers, so don't name them as if they had their own.
   - **Status bar monitor (`SignalMonitorService.kt`):** Must completely remove the notification (`stopForeground(STOP_FOREGROUND_REMOVE)` + `cancel(NOTIFICATION_ID)`) when toggled OFF, and throttle updates cleanly so the icon never freezes on Samsung.
   - **Keep the dashboard compact:** the mode and carrier share one line on NSA as they do on LTE, so don't repeat the bands there. The `RSRQ/SINR` toggle shares each band's last line.
3. **Privacy Mode:**
   - The eye button in the top bar and the switch in **Settings** both toggle it. The eye is crossed out and purple while it is on. No `"PRIVATE"` badge on screen.
   - Hides `PCI`, `TAC`, `eNB`/`gNB`, `Cell ID`/`GCI`/`NCI`, `TA distance`, neighbor PCIs, personal saved **Tower Labels / Notes** (e.g. `"Home Site"`), and Wi-Fi **SSID, BSSID, IP, and Gateway** (while keeping Wi-Fi generation, band/width, channel/MHz, link speed, security, and RSSI visible).
   - **Keep eNB/gNB visible** is a second switch, off by default and shown only in Privacy Mode. It brings back just the tower ID on the dashboard, notification, Driving Mode and Tower Log.
   - Keep the bottom **`Spectrum`** (County Spectrum), **`CellMapper`**, **`Copy GPS`**, and generic **`Tower Note`** buttons visible in Privacy Mode.
4. **County Spectrum Rules:**
   - **Opens with only the current carrier** (`CountySpectrumSheet.kt`, `CarrierSpectrum.kt`): one list of bands for the network owner, lowest frequency first. Other carriers and the map sit behind the small **Compare** and **Map** buttons, both off by default. Compare shows one line of totals per carrier, and tapping a carrier lists its bands. The owner tried a table of every band for every carrier (`v2.6.9`) and found it messy. The owner wants that data within reach but found it cluttered on the main view, so keep it there.
   - **The map covers every state** (`SpectrumMap.kt`, `CountyShapes.kt`): outlines are in `app/src/main/assets/county_shapes`, built by `tools/build_county_shapes.py`. Colors come from the same rows as the county screen, so the two always agree. Connecticut's outlines are its old counties; the FCC data has both those and the newer planning regions.
   - **Every state has holdings and leases** from one builder, `tools/us_spectrum/build.py`, in one format (`StateSpectrum.kt`). A lease adds only the MHz the carrier doesn't already hold. The license holder keeps its MHz too, with a note that it leases them out.
   - **Networks outside the US** get a notice that this is a US-only feature, and no data is loaded.
   - **700 MHz and mmWave are split into phone bands** by frequency (`PhoneBand` in `CarrierSpectrum.kt`). Band 14 is FirstNet's nationwide license (`WQQE234`). It isn't in the license files, so `CarrierSpectrum` adds it to AT&T.
   - **License records number the 700 MHz regions `EAG701` to `EAG706`.** Reading them as 1 to 6 loses AT&T's Band 29 in most of the country.
   - **CellMapper appears once**, as the bottom button. Do not add it back to the carrier cards.
   - **Zero hardcoded national spectrum estimates** and **never show `"X ACTIVE NOW"`** or highlight active bands in County Spectrum (CA combos cannot be read consistently).
   - **Downlink-only main band rows:** Never show upload MHz (`5×5`, `11+11`) on the main band row — display downlink MHz (`5 MHz`, `18 MHz`, `11 MHz`, or `UL only` for uplink-only blocks) and put the full DL + UL paired split inside a **tap-to-expand drill-down**.
   - **All 3,247 U.S. counties supported:** county and city search uses `us_county_index.tsv.gz`. The outlines in the app find the phone's county without a connection, and the FCC's area lookup covers spots just off the coast. Data comes from `spectrum/` on the `fcc-data` branch, then from the copy in `app/src/main/assets/spectrum`.
   - **Android AAPT2 `.gz` asset gotcha (Solved in `v2.3.6`):** `aapt2` automatically decompresses `.gz` files in `assets/` and strips the `.gz` suffix inside the APK (`assets/us_county_index.tsv`, `assets/spectrum/*.json`). Always open bundled assets via `FccSpectrumRepository.openAssetText(context, basePath)` (which tries `basePath` then `$basePath.gz` and auto-detects gzip magic bytes).
5. **Shizuku is optional and only for Pixels and Samsungs (`shizuku/`, back in `v2.6.18` at the owner's request):**
   - Off by default. It adds each 4G and 5G carrier with its width, the 5G band that NSA phones hide, and QCI. Everything else must keep working without it.
   - Samsungs may report the 4G bands without widths, or a 5G carrier with no details. Show `--` for those, and a total only when every carrier has a width. If 5G is on but not listed, the total says it covers 4G only.
   - `ShizukuRadioService` runs as the shell user and uses Android's own `TelephonyCallback`s. Do not go back to parsing `dumpsys` text, which had no stable format and mixed up SIMs (removed in `v2.5.0`).
   - Samsungs stop listing the extra 4G carriers once 5G connects. `RecentCarriers` keeps them, dimmed, for 10 minutes on the same main cell, and never adds them to the total.
   - `ShizukuRadioReader` reads off the main thread for each active subscription, gives up on a connection after 10 seconds, and retries. **Tools → SIM QoS** shows both slots without changing the dashboard's selected SIM.
   - Shizuku must be started again after each reboot. That is a Shizuku limit without root.
   - `ServiceState.getCellBandwidths()` appears only as a tiny footnote under **About BandWatch** in Settings. On a real phone it showed just the LTE anchor's width, so do not feature it or present it as total bandwidth.
6. **Root readings (`root/`):** **Settings → Labs → Read more using root** is off by default, at the owner's request, and the app must work the same without it. It starts an APK entry point through `su`. The root helper uses Android's per-subscription radio callbacks wherever available. It also discovers idle Linux WWAN AT ports and checks which active subscription each one serves. Subscriber identifiers stay inside the root helper and are used only to match each port to a SIM.
   - Supported modems report serving bands via `+QENG="servingcell"`. BandWatch prefers those band readings and keeps additional carriers reported through Android. Shizuku remains an optional fallback and still opens Samsung's service menus.
   - **Tools → SIM QoS** shows AMBR only when a matched modem reports it through `+CGEQOSRDP` (LTE APN AMBR) or `+C5GQOSRDP` (5G session AMBR). AMBR support varies by modem and firmware.
   - The **SIM QoS** row is hidden until a SIM really reports a QCI, 5QI or AMBR. **Band Select** is hidden unless Shizuku is connected. The owner does not want Shizuku or root mentioned outside Labs when they are not in use.
   - **Labs** (`LabsSheet.kt`, opened from Settings) holds both switches and lists what needs nothing extra, Shizuku or root, with its live status. Put new Shizuku or root features there.
   - `ModemReadingCache` asks the modem at most every 15 seconds, or sooner when the SIMs or Android's carriers change. Android's own callbacks are still read every 3 seconds.
7. **Dual-SIM cells:** `TelephonyManager.getAllCellInfo()` can return every SIM's cells. Use the per-SIM callbacks, and pass any `allCellInfo` result through `SimCellSelector.cellsForSim()`.

## Key Files
- `app/src/main/java/com/bandwatch/signal/ui/DashboardScreen.kt` — Main UI, carrier hero cards, Settings sheet.
- `app/src/main/java/com/bandwatch/signal/ui/WifiSection.kt` — Minimalist live Wi-Fi telemetry block and expandable drawer.
- `app/src/main/java/com/bandwatch/signal/ui/ToolsSheet.kt` — Grounded quick-action strip, 3-button bottom dock, and Tools sheet.
- `app/src/main/java/com/bandwatch/signal/data/CellularMonitorRepository.kt` — Telephony callbacks, auto active-data SIM switching, cell polling.
- `app/src/main/java/com/bandwatch/signal/data/WifiMonitor.kt` & `rf/WifiBandLookup.kt` — Live Wi-Fi NetworkCallback + WifiManager reader, 802.11 channel/band/standard/RSSI helpers.
- `app/src/main/java/com/bandwatch/signal/rf/RfBandLookup.kt` — 3GPP LTE/NR lookups, frequency-aware DoD/C-Band/EBS labels, calibrated RSRP bars.
- `app/src/main/java/com/bandwatch/signal/rf/NetworkModeResolver.kt` — 5G SA/NSA/EN-DC mode resolver.
- `app/src/main/java/com/bandwatch/signal/rf/CarrierSiteClassifier.kt` — AT&T small cell & iDAS heuristic classifier.
- `app/src/main/java/com/bandwatch/signal/data/SimCellSelector.kt` — Picks the SIM to monitor and filters cells to it.
- `app/src/main/java/com/bandwatch/signal/service/SignalMonitorService.kt` & `StatusBarIconRenderer.kt` — Foreground status bar icon service.
- `app/src/main/java/com/bandwatch/signal/data/FccSpectrumRepository.kt` — Finds the county and loads its state's spectrum.
- `tools/us_spectrum/` & `.github/workflows/fcc-spectrum-weekly.yml` — Weekly builder of holdings and leases. `tools/build_fcc_county_spectrum.py` downloads the FCC files for it and still builds the old `counties/` data that app versions up to 2.6.8 read.
- `app/src/main/assets/spectrum/*.json.gz` — Bundled holdings and leases (56 files). Refresh them from `spectrum/` on the `fcc-data` branch.

## Build & Test Command
```bash
gradle testDebugUnitTest assembleDebug --no-daemon --console=plain
```
*(Note: `settings.gradle.kts` puts Google's Maven Central mirror first to avoid Maven Central 429s; use preinstalled `gradle` rather than `gradle wrapper`.)*

## Release Workflow
- **Pull requests:** `.github/workflows/pr-build.yml` runs the unit tests for each pull request. It uploads no APK. For one to try on a phone, use `tools/release.sh --test` (see `AGENTS.md`).
- **Release signing:** `tools/sign_release.sh` signs releases with a private key that is never stored on GitHub (alias `bandwatch`). It reads the key from the `RELEASE_SIGNING_KEY` environment variable. Never commit or print the key. If it is lost, installed copies can no longer be updated.
- **Creating the key (once):** needs `keytool`, which comes with any JDK. The password must not contain a colon or spaces.
  ```bash
  read -rsp "New password: " KEY_PASSWORD && export KEY_PASSWORD
  keytool -genkeypair -keystore bandwatch-release.keystore -storetype PKCS12 -storepass:env KEY_PASSWORD \
    -alias bandwatch -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=BandWatch"
  printf '%s:%s' "$KEY_PASSWORD" "$(base64 bandwatch-release.keystore | tr -d '\n')" > bandwatch-signing-key.txt
  ```
  `bandwatch-signing-key.txt` holds both the key and its password. Keep it in private storage with a backup.
- **Old debug key:** `app/debug.keystore` is public. Every release up to `v2.4.0` used it, so it stays only to prove key rotation and to sign debug builds. Never publish an APK signed with it alone.
- **Debug builds:** they install beside the real app as `BandWatch Test` (`com.bandwatch.signal.debug`).
- **GitHub Releases:** run `tools/release.sh` (see `AGENTS.md`). It starts `release-apk.yml`, which puts the unsigned APK on `release-build`, signs that APK locally, pushes it to `signed-release`, and starts `publish-release.yml`, which checks the signature creates the GitHub Release, and removes the APKs of older releases. `signed-release` holds one commit, so old APKs are not in its history either.
- **FCC Weekly Data:** `.github/workflows/fcc-spectrum-weekly.yml` publishes per-county FCC ULS JSON files to the `fcc-data` branch every Monday (and via manual dispatch). `tools/check_fcc_output.py` and `tools/us_spectrum/check.py` block publishing if counties or carriers are missing, a carrier has more MHz than a band holds, or Harris County, Texas doesn't match its hand-checked figures. Runs from any branch other than `main` publish to `fcc-data-preview` instead, so compare that with `fcc-data` before merging a change to the builder. FCC's server sometimes answers 403; re-run the job.
- **Phones that hide the 5G cell:** some phones leave the 5G cell out of the cell list in NSA mode but still give its signal in `SignalStrength`. The app then shows that signal with "Band hidden by phone". **Settings → Copy modem report** gives testers a summary to send back, without location or cell IDs.
