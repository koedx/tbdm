# Target devices

## Primary: Keefe Score 7T tablet
- MediaTek MT8168, 4 x Cortex-A53, 32-bit userspace only (`armeabi-v7a`), Android 10 (API 29), about 1.9 GiB RAM, low-RAM device, no Google services.
- Storage-constrained. Internet is intermittent (throttled Bluetooth PAN).
- No on-device builds. APKs are built in GitHub Actions and installed over the tablet's loopback adb (`adb -s emulator-5554 install -r <apk>`).

## Other devices
- The app must work on Android 11 (API 30) and later, and on any device from API 29 up.
- Where behaviour differs by version, the spec names both paths:
  - Storage access: legacy storage on API 29, All files access on API 30+ (`09-storage.md`).
  - Long downloads: foreground service (`dataSync`) on all API levels for now; the user-initiated data transfer job on API 34+ is deferred (`08-downloads.md`, D-023).
  - Notifications: runtime notification permission on API 33+.
- The app has no native code, so one APK runs on every ABI.
