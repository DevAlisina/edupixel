# EduPixel Android host

The Android project was imported from DevAlisina/edupixel-test-android. The Android-specific Kotlin, Compose, WebView, JNA and Gradle configuration remain here. Shared Java and web sources remain at the repository root. Compiled native binaries and duplicate web assets are not checked in.

## CI

The central prerelease calls android-native first, then android-app. The APK job downloads the exact same-run ARM64 archive, validates its SOURCE_COMMIT and SHA256SUMS, and stages it under app/build/generated/edupixel. Gradle packages the native library and web assets from there. The APK is checked against the staged bytes and signed with a debug key; unit tests and lint are mandatory.

For local builds, from the repository root run:

```sh
bash android/scripts/stage-native.sh /path/to/edupixel-android-arm64.tar.gz <source-commit>
cd android
gradle testDebugUnitTest lintDebug assembleDebug
```

Use Gradle 9.3.1, JDK 21 and Android SDK 36.1. Prepare android/debug.keystore with the standard Android debug alias/password before a local build.

For installable updates, configure the optional repository Actions secret ANDROID_DEBUG_KEYSTORE_BASE64 with the existing debug keystore (standard alias androiddebugkey and password android). Without it, CI generates an ephemeral key, so builds may not upgrade previous APKs in place. The application ID is unchanged. This is an experimental debug APK, not a Play Store release. Device testing is still required.

The old repository is left intact. AI Studio screenshots and documentation exports, duplicate public assets, and the precompiled .so are not imported.
