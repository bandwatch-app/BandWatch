# BandWatch — Android 4G/5G Cellular Band & SA/NSA Monitor

A minimalist, pure-AMOLED Android 4G LTE / 5G NR signal and band monitor (API 29–35, no root required) built with Kotlin & Jetpack Compose.

## Features
- **Live 4G LTE & 5G NR Band Detection**: Combines Android `CellIdentityLte`/`CellIdentityNr` with 3GPP TS 36.101 (EARFCN) and TS 38.101 (NR-ARFCN) frequency lookups, including frequency-aware labels (`3.45 GHz DoD` vs. `3.7 GHz C-Band` for `n77`, `2.5 GHz EBS / BRS` for `n41`).
- **5G Standalone (SA) vs. Non-Standalone (NSA / EN-DC)**: Distinguishes **5G SA**, **5G SA+**, **5G NSA**, **5G NSA+**, **4G LTE+**, **4G LTE**, **3G**, and **2G** using `TelephonyDisplayInfo` and serving cell lists.
- **Carrier Widths (Experimental)**: Settings shows the channel width of each carrier Android reports, without band names. No root or helper app needed; support varies by phone.
- **Real Per-County FCC ULS Spectrum Holdings**: Resolves your live 5-digit U.S. County FIPS via the FCC Census Area API and displays real carrier spectrum holdings (Verizon, AT&T, T-Mobile, Dish) built from official FCC ULS bulk license databases—bundled on-device for all 56 U.S. states & territories (776 KB compressed) with automatic updates from the weekly `fcc-data` branch.
- **AT&T / Cricket Small Cell & iDAS Detection**: Heuristic site classification (`ATT iDAS`, `ATT SC`, `ATT DAS`, `ATT Femto`, `ATT Metro`) based on AT&T/Cricket eNB/TAC patterns.
- **Dual-SIM Auto-Detection**: Automatically follows your active mobile data SIM when switching SIMs, with optional manual SIM pinning.
- **Status Bar Signal Monitor**: Optional monochrome stacked status bar icon (`n77` / `-104`) toggled right from the top bar.
- **Privacy Mode**: One-tap toggle in Settings to hide location-identifying RF fields (`PCI`, `TAC`, `eNB`/`gNB`, `Cell ID`, `TA`, neighbor PCIs) for safe screenshot sharing.
- **CellMapper Integration**: Quick links to locate your area/tower on CellMapper.

## Download
Download the latest APK from [GitHub Releases](https://github.com/bandwatch-app/BandWatch/releases/latest).

## Build from Source
```bash
gradle testDebugUnitTest assembleDebug --no-daemon --console=plain
```
The compiled debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

## FCC Data Pipeline
`.github/workflows/fcc-spectrum-weekly.yml` runs [`tools/build_fcc_county_spectrum.py`](tools/build_fcc_county_spectrum.py) weekly to parse official public-domain FCC ULS bulk license files (`l_market.zip`, `l_cell.zip`, `l_mdsitfs.zip`) and publish per-state county JSON files to the `fcc-data` branch.

## Permissions
- **Precise Location (`ACCESS_FINE_LOCATION`) & System Location ON**: Required by Android to expose cell IDs, EARFCN/NR-ARFCN, and bands.
- **Phone State (`READ_PHONE_STATE`)**: Required for `TelephonyDisplayInfo` (SA/NSA detection) and Dual-SIM switching.
- **Notifications (`POST_NOTIFICATIONS`)**: Optional; used only when the status bar signal monitor is enabled.
- **Internet (`INTERNET`)**: Used on-demand only when opening County Spectrum (FCC Census Area API + optional `fcc-data` refresh).
