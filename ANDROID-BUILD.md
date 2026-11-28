# Experimental Android build

The JVM test and application bytecode target Java 25. GraalVM Community Edition 25.6.5.1 is based on OpenJDK 25.0.5.1. The SDK tooling still uses Java 21 independently.

The Android ARM64/Bionic build targets API 32 (Android 12L or later) with NDK r28c. It builds libraries from official source rather than downloading third-party Android archives or using Gluon. No repository URL or checksum variables are required.

The workflow attempts a source backport of OpenJDK Mobile's Android port and static-library fix onto the exact LabsJDK release, builds JDK static archives, compiles the matching GraalVM SubstrateVM C sources and generates target-specific C layout probes. It aborts on a backport conflict or build failure. This is an experimental port, not an upstream-supported turnkey toolchain; a successful end-to-end build has not yet been demonstrated. The source pins are in `scripts/build-android-toolchain.sh`.

The native build uses the real Bionic target. It never publishes a Linux ARM64 substitute. The workflow checks ELF architecture, Bionic linkage and exported entry points before creating a prerelease on main. The checks are not a substitute for running the library on an Android device. In particular, SQLite JNI and AWT/ImageIO require further runtime validation. No native build is run locally.

## Official upstream sources
- https://www.graalvm.org/release-notes/25.6/
- https://github.com/graalvm/labs-openjdk/releases/tag/jvmci-25.6-b29
- https://github.com/openjdk/mobile/commit/a4899b4917c8bc6a9726d38a35ae79ee0f4364aa
- https://github.com/openjdk/mobile/blob/master/doc/building.md
- https://github.com/oracle/graal/tree/graal-25.6.5.1/substratevm
- https://github.com/graalvm/setup-graalvm

## Vendored SQLite dependency

Run `bash scripts/restore-dependencies.sh` before compiling locally. It reconstructs the original SQLite JDBC JAR from its two committed parts and verifies the SHA-256. CI runs it automatically.
