# SI SIX Patcher

On-device APK patcher for Samsung Internet (`com.sec.android.app.sbrowser` / `com.sec.android.app.sbrowser.beta`) on unrooted non-Samsung Android devices.

## Features
- Unlocks Samsung Internet Extensions (`SIX`) on non-Samsung devices (`SixStatus`, `SixGlobalConfigFetcher`, drops `--use-ged-feature`).
- Enables 1-click Chrome Web Store extension installation (`--enable-download-webstore`).
- Automatically applies Desktop User-Agent on `chromewebstore.google.com` and `chrome.google.com/webstore` while keeping Mobile UA on other sites.
- Enables the **Get more Add-ons** button in Add-ons without requiring Galaxy Store, offering:
  - Direct **Chrome Web Store** launcher
  - Local `.crx` / `.zip` extension installer (re-packs `.zip` extensions into ECDSA-signed CRX3)
- Re-signs patched APKs using a persistent per-device PKCS#12 key (`files/signing.p12`) so future Samsung Internet updates can be patched and installed over existing data without uninstalling.

## Usage
1. Install `si-six-patcher.apk` on your Android device.
2. Tap **1. Vá bản đang cài** (or **2. Chọn file .apk từ bộ nhớ** for a downloaded update APK).
3. Tap **3. Cài đặt APK đã vá**.
4. Open Samsung Internet → **Menu** → **Add-ons** → **Get more Add-ons**.

## Building from Source
Requires JDK 11+, `r8.jar` (`D8`), `apksig.jar`, `apktool.jar`, and `uber-apk-signer.jar`. Update tool paths at the top of `build.ps1` and run:
```powershell
.\build.ps1
```

## Disclaimer
This is an independent open-source tool. It does not include or distribute any Samsung APKs, proprietary binaries, or copyrighted assets. Users patch APKs already obtained on their own device for personal interoperability. Not affiliated with Samsung Electronics or Google.
