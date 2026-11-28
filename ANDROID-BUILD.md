# Experimental Android build

The workflow runs the JVM lifecycle test, then attempts a direct GraalVM Native Image Android ARM64 build using NDK r28c (API 28). No Gluon. Upstream GraalVM does not document a supported Android NDK cross-compilation workflow; the target, libc and compiler options are experimental and may fail. AWT/ImageIO and SQLite JNI also require Android-specific validation. No Linux fallback is published. ELF checks are not a device runtime test. No native build was run locally. A successful build publishes a prerelease on main only.

Official references: https://github.com/graalvm/setup-graalvm and https://www.graalvm.org/jdk25.6/reference-manual/native-image/guides/build-native-shared-library/

## Vendored SQLite dependency

The original SQLite JDBC JAR is stored as two binary parts due to the upload request size limit. Run `bash scripts/restore-dependencies.sh` before compiling locally. The script reconstructs the original JAR and verifies its SHA-256; CI runs this automatically in both build jobs.
