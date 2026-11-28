#!/usr/bin/env bash
set -euo pipefail
: "${JAVA_HOME:?}" "${ANDROID_NDK_HOME:?}"
bin="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin"
cc="$bin/aarch64-linux-android32-clang"
svm="$JAVA_HOME/lib/svm/clibraries/android-aarch64/bionic"
jdk="$JAVA_HOME/lib/static/android-aarch64/bionic"
mkdir -p build/classes build/android-queries build/android-cap dist/arm64-v8a
# Use the installed GraalVM SDK modules, not Java SE's --release API
# snapshot (which excludes GraalVM-specific C entry point types).
"$JAVA_HOME/bin/java" --describe-module org.graalvm.nativeimage
"$JAVA_HOME/bin/java" --describe-module org.graalvm.word
"$JAVA_HOME/bin/javac" --source 25 --target 25 \
  --add-modules org.graalvm.nativeimage,org.graalvm.word \
  -cp 'lib/*' -d build/classes src/*.java native/*.java
# SQLite JDBC's hosted Native Image feature selects resources using the
# build JVM's OS/architecture. Use a target-only copy of the verified JAR,
# with the same fixed resource for the hosted feature and runtime loader.
sqlite_jar=lib/sqlite-jdbc-3.50.3.0.jar
sqlite_work=build/android-sqlite
mkdir -p "$sqlite_work/src/org/sqlite/util" "$sqlite_work/classes"
cat > "$sqlite_work/src/org/sqlite/util/LibraryLoaderUtil.java" <<'JAVA'
// Android target-specific implementation of Xerial SQLite JDBC's resource API.
package org.sqlite.util;

import org.sqlite.SQLiteJDBCLoader;

public class LibraryLoaderUtil {
    public static final String NATIVE_LIB_BASE_NAME = "sqlitejdbc";

    public static String getNativeLibResourcePath() {
        return "/org/sqlite/native/Linux-Android/aarch64";
    }

    public static String getNativeLibName() {
        return "libsqlitejdbc.so";
    }

    public static boolean hasNativeLib(String path, String libraryName) {
        return SQLiteJDBCLoader.class.getResource(path + "/" + libraryName) != null;
    }
}
JAVA
"$JAVA_HOME/bin/javac" --release 8 -cp "$sqlite_jar" -d "$sqlite_work/classes" \
  "$sqlite_work/src/org/sqlite/util/LibraryLoaderUtil.java"
python3 - "$sqlite_jar" "$sqlite_work" <<'PY'
import pathlib
import sys
import zipfile

source, work = map(pathlib.Path, sys.argv[1:])
prefix = "org/sqlite/native/"
target = prefix + "Linux-Android/aarch64/libsqlitejdbc.so"
helper = "org/sqlite/util/LibraryLoaderUtil.class"
with zipfile.ZipFile(source) as original:
    candidates = (target, prefix + "Linux-Android/arm64-v8a/libsqlitejdbc.so")
    native = next((name for name in candidates if name in original.namelist()), None)
    if native is None:
        raise SystemExit("SQLite JDBC JAR lacks its Android ARM64 native library")
    payload = original.read(native)
    (work / "libsqlitejdbc.so").write_bytes(payload)
    if helper not in original.namelist():
        raise SystemExit("Unexpected SQLite JDBC resource helper layout")
    if any(name.endswith("/" + helper) for name in original.namelist()):
        raise SystemExit("Unexpected version-specific SQLite JDBC resource helper")
    with zipfile.ZipFile(work / "sqlite-jdbc-android.jar", "w", zipfile.ZIP_DEFLATED) as out:
        for info in original.infolist():
            if info.filename.startswith(prefix):
                continue
            if info.filename == helper:
                out.writestr(info, (work / "classes" / helper).read_bytes())
            else:
                out.writestr(info, original.read(info))
        out.writestr(target, payload)
PY
sqlite_elf=$("$bin/llvm-readelf" -h -d "$sqlite_work/libsqlitejdbc.so")
grep -E 'Machine:.*AArch64' <<<"$sqlite_elf"
grep -F 'Shared library: [libc.so]' <<<"$sqlite_elf"
if grep -Eq 'libc\.so\.6|libpthread\.so\.0|ld-linux' <<<"$sqlite_elf"; then
  echo "::error::SQLite JNI is not an Android/Bionic library"
  exit 1
fi
echo "Verified SQLite JDBC 3.50.3.0 native dependency for Android ARM64/Bionic"
sha256sum "$sqlite_work/libsqlitejdbc.so"

classpath="build/classes:$sqlite_work/sqlite-jdbc-android.jar"
for jar in lib/*.jar; do
  [[ "$jar" == "$sqlite_jar" ]] && continue
  classpath="$classpath:$jar"
done
# Android cross builds do not need Java's FFM API: EduPixel exports C
# entry points through GraalVM SDK and uses SQLite via JNI.
# Disable the optional hosted foreign feature consistently in both passes.
# The Android toolchain does not provide GraalVM's Linux cgroup library
# (libsvm_container). Disable hosted container support in both passes so
# runtime CPU/memory detection does not reference its unavailable symbols.
args=(--shared --target=android-aarch64 --libc=bionic
  -H:+UnlockExperimentalVMOptions -H:-ForeignAPISupport -H:-UseContainerSupport
  -H:+ReportExceptionStackTraces "-H:CCompilerPath=$cc"
  "-H:CLibraryPath=$jdk,$svm" "-H:CCompilerOption=-I$svm"
  -cp "$classpath" -o dist/arm64-v8a/libedupixel)

# Generate target-specific C layout probes, run them with the Android target
# compiler and userspace emulation, then feed their actual output to Native Image.
# Native Image deliberately exits with status 1 after emitting C query code.
# Accept only that documented marker and fresh probe output, not real failures.
shopt -s nullglob
rm -f -- build/android-queries/*.c build/android-cap/*.cap
query_log=build/android-queries/native-image.log
query_status=0
native-image "${args[@]}" -H:+ExitAfterQueryCodeGeneration -H:QueryCodeDir="$PWD/build/android-queries" >"$query_log" 2>&1 || query_status=$?
cat "$query_log"
if (( query_status != 0 )); then
  if (( query_status != 1 )) || ! grep -Fq 'Info: Exiting image generation because of -H:+ExitAfterQueryCodeGeneration' "$query_log"; then
    exit "$query_status"
  fi
fi
queries=(build/android-queries/*.c)
if (( ${#queries[@]} == 0 )); then
  echo 'Native Image generated no target C queries' >&2
  exit 1
fi
for source in "${queries[@]}"; do
  name=$(basename "$source" .c)
  echo "Compiling target C query: $name"
  "$cc" -static -D_GNU_SOURCE -I"$svm" -I"$JAVA_HOME/include" -I"$JAVA_HOME/include/linux" \
    "$source" -o "build/android-queries/$name" -ldl -lm
  cap="build/android-cap/$name.cap"
  echo "Running target C query: $name"
  qemu-aarch64 "build/android-queries/$name" > "$cap"
  # Empty directive groups legitimately emit no properties. Keep their empty
  # cache files, but reject missing results if the generated C expects output.
  if [[ ! -s "$cap" ]]; then
    if grep -Eq 'NativeCodeInfo:' "$source"; then
      echo "Target query $name produced no expected C layout properties" >&2
      exit 1
    fi
    echo "Target query $name has no C layout properties (valid empty cache)"
  fi
done
# Unlike an executable, an ELF shared library may otherwise link with
# unresolved strong symbols. Pass the strict flag through the compiler
# driver to LLD; Android's loader must not discover missing symbols later.
native-image "${args[@]}" -H:+UseCAPCache -H:CAPCacheDir="$PWD/build/android-cap" \
  -H:NativeLinkerOption=-Xlinker -H:NativeLinkerOption=--no-undefined

# Guard against regressions in the Android runtime configuration, including
# weak or externally provided container references that could evade LLD.
undefined=$("$bin/llvm-nm" --dynamic --undefined-only dist/arm64-v8a/libedupixel.so)
if grep -E '(^|[[:space:]])svm_container_' <<<"$undefined"; then
  echo "::error::Unexpected GraalVM container symbols in Android library"
  exit 1
fi
