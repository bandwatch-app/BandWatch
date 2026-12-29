# BandWatch

**See which 4G and 5G bands your Android phone is really using.** No root needed, no ads, no account.

[**Download the latest APK**](https://github.com/bandwatch-app/BandWatch/releases/latest/download/BandWatch.apk) · [Release notes](https://github.com/bandwatch-app/BandWatch/releases)

Requires Android 10 or newer. Your phone may ask you to allow installs from your browser.

## What it does
- **Live band and signal:** shows your current LTE or 5G band and signal strength, with clear labels such as `3.7 GHz C-Band`, `3.45 GHz DoD` and `2.5 GHz EBS / BRS`.
- **Real 5G status:** tells apart 5G standalone (SA), 5G non-standalone (NSA) and LTE, instead of relying on the icon your carrier shows.
- **Tower details:** PCI, TAC, eNB/gNB, cell ID, neighbor cells and timing advance, where your phone reports them.
- **County spectrum:** lists the bands your current carrier (Verizon, AT&T, T-Mobile or EchoStar) can use in any of 3,247 U.S. counties and county equivalents, built from FCC license and lease records. Tap **Compare** for the other carriers, then a carrier for its bands, or **Map** for the whole state. U.S. networks only.
- **Market vendor:** shows who makes most of the cell site radios in your area for your carrier (Ericsson, Nokia or Samsung). It's approximate, and also goes in the Tower Log. Based on a map by [u/ArtisticComplaint3](https://www.reddit.com/user/ArtisticComplaint3/) on [r/cellmapper](https://www.reddit.com/r/cellmapper/).
- **Samsung shortcut:** on Galaxy phones, a button starts the `*#0011#` network screen, which shows the real band combos. With Shizuku it opens in one tap, and a second button opens the `*#2263#` band selection menu. Bands turned off there stay off until you choose **Automatic** in that menu.
- **Dual SIM:** follows the SIM you use for data, or stays on the one you pick.
- **Status bar monitor:** an optional icon that keeps your band and signal in view while you use other apps.
- **AT&T site types:** a best guess at whether you are on a small cell or an indoor system.
- **Driving Mode:** large band and signal for a phone on a car mount, with one big **Log Tower** button.
- **Mini Window:** live band, signal and width in a floating window over your other apps.
- **Shizuku on Pixels and Samsungs (optional):** names each band in use, with its width and QCI. Samsungs can leave some of it out. Needs Android 12 or newer.
- **Root (optional, experimental):** on phones that are already rooted, a switch in **Settings → Labs** reads bands and QCI without Shizuku. It adds AMBR on the few phones whose modem reports it. Off by default.
- **SIM QoS:** shows the QCI or 5QI of each SIM. It appears in Tools only when Shizuku or root is on and the phone reports one.
- **Labs:** a list in Settings of what needs nothing extra, what needs Shizuku and what needs root, and what is working on your phone right now.
- **Tower Log:** each entry saves the time, GPS spot, maps link, carrier, bands, signal and eNB/gNB. Save or share it as a CSV.
- **Live Wi-Fi stats:** when connected to Wi-Fi, shows the generation (`Wi-Fi 4/5/6/6E/7`), band and channel width, SSID, link speed, RSSI, channel, frequency and IP, with TX/RX, security, gateway and BSSID inside an expandable drawer.
- **Tower notes and CellMapper links:** label the towers you know and look up the rest.
- **Privacy Mode:** hides cell, location and Wi-Fi identifiers (SSID, BSSID and IP) so you can share screenshots. Tap the eye at the top to switch it.

## Privacy
Signal readings and your Tower Log stay on your phone unless you export or share them. BandWatch goes online when you open County Spectrum, to refresh FCC data and, if the maps in the app can't place you, to look up your county, when you follow a link such as CellMapper, or when you tap **Wake 5G**, which downloads up to 100 MB from Cloudflare's speed test over mobile data.

| Permission | Why |
|---|---|
| Precise location | Android requires it before an app can read cell IDs and bands |
| Phone state | 5G SA/NSA detection and dual-SIM switching |
| Notifications | Only for the optional status bar monitor |
| Internet | County lookup and FCC data |

## Good to know
- What you see depends on what your phone's modem reports, so some fields can be blank on some models.
- Site types are estimates, and spectrum holdings show what a carrier is licensed for, not what a tower is using.
- BandWatch is an independent project and is not affiliated with any carrier, the FCC or CellMapper.

## Build from source
Built with Kotlin and Jetpack Compose. You need JDK 17, Gradle 8.8 and the Android SDK.

```bash
gradle testDebugUnitTest assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. It installs beside the release version as **BandWatch Test**.

The county data is rebuilt every week from public FCC license files by [`tools/us_spectrum`](tools/us_spectrum) and published to the [`fcc-data`](https://github.com/bandwatch-app/BandWatch/tree/fcc-data) branch.

The county map outlines come from the US Census Bureau through [us-atlas](https://github.com/topojson/us-atlas) (ISC License, Copyright 2013-2019 Michael Bostock).
