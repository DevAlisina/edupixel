#!/usr/bin/env bash
# Experimental source port: exact LabsJDK + upstream OpenJDK Mobile changes.
set -euo pipefail
: "${JAVA_HOME:?}" "${ANDROID_NDK_HOME:?}" "${RUNNER_TEMP:?}"
jdk_ref=jvmci-25.6-b29
mobile_base=9186cc7310c0cca2fca776031280f08d84e43b74
mobile_port=e680e51b4cd166a9da1cb325758482f0f9485978
mobile_fix_parent=dd64c46e5fdef075c404c9beeef50793d546f48d
mobile_fix=a4899b4917c8bc6a9726d38a35ae79ee0f4364aa
graal_ref=db58d6521e3030e12eb3a26bfb1a92f0123c6de9
work="$RUNNER_TEMP/android-toolchain"
mkdir -p "$work"
jdk="$work/jdk"
graal="$work/graal"
bin="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin"
cc="$bin/aarch64-linux-android32-clang"
cxx="$bin/aarch64-linux-android32-clang++"
ar="$bin/llvm-ar"
nm="$bin/llvm-nm"
for tool in "$cc" "$cxx" "$ar" "$nm" "$bin/llvm-strip" \
    "$bin/llvm-objcopy" "$bin/llvm-objdump" "$bin/llvm-cxxfilt"; do
  test -x "$tool"
done

# Do not silently combine different Java/GraalVM releases.
java -version 2>&1 | grep -F '25.0.5.1'
native-image --version 2>&1 | grep -F '25.6.5.1'

git clone --depth=1 --branch "$jdk_ref" https://github.com/graalvm/labs-openjdk.git "$jdk"
git -C "$jdk" fetch --no-tags --depth=1 https://github.com/openjdk/mobile.git \
  "$mobile_base" "$mobile_port" "$mobile_fix_parent" "$mobile_fix"
# The JDK 25-era mobile delta plus the later Android static-library fix.
# Apply only build/native source changes to the matching LabsJDK release.
# Conflicts are an explicit porting failure, not permission to use JDK 27 binaries.
git -C "$jdk" diff --binary "$mobile_base" "$mobile_port" -- make src > "$work/mobile-port.patch"
git -C "$jdk" diff --binary "$mobile_fix_parent" "$mobile_fix" -- make src > "$work/mobile-static.patch"
# Keep the LabsJDK headless X11 logic and add the upstream mobile targets.
# Android has no native AWT printing/fontconfig backend in OpenJDK Mobile.
# macOS-only native code is irrelevant to this Android build.
git -C "$jdk" apply --3way --index \
  --exclude=make/autoconf/libraries.m4 \
  --exclude=src/java.base/macosx/native/libjava/java_props_macosx.c \
  "$work/mobile-port.patch"
python3 - "$jdk/make/autoconf/libraries.m4" <<'PY'
import pathlib, sys
p = pathlib.Path(sys.argv[1])
s = p.read_text()
old = '     test "x$ENABLE_HEADLESS_ONLY" = xtrue; then'
new = ('     test "x$OPENJDK_TARGET_OS" = xandroid ||\n'
       '     test "x$OPENJDK_TARGET_OS" = xios ||\n' + old)
assert s.count(old) == 1, "Unexpected LabsJDK X11 configuration"
s = s.replace(old, new, 1)
# Mobile's java.desktop build excludes AwtLibraries.gmk and
# ClientLibraries.gmk for Android. Do not probe Linux desktop headers
# in the Android NDK sysroot.
anchor = '  # A custom hook may have set this already'
assert s.count(anchor) == 1, "Unexpected LabsJDK library dependency configuration"
s = s.replace(anchor, '''  if test "x$OPENJDK_TARGET_OS" = xandroid; then
    NEEDS_LIB_CUPS=false
    NEEDS_LIB_FONTCONFIG=false
  fi

''' + anchor, 1)
p.write_text(s)
PY
git -C "$jdk" add make/autoconf/libraries.m4
for patch in "$work/mobile-static.patch"; do
  test -s "$patch"
  if ! git -C "$jdk" apply --3way --index --exclude=src/hotspot/share/utilities/forbiddenFunctions.hpp "$patch"; then
    echo "::error::Upstream Android port requires a manual backport to $jdk_ref: $patch"
    git -C "$jdk" status --short
    exit 1
  fi
done

# Backport upstream Bionic guards without replacing JDK 25 macro signatures.
python3 - "$jdk/src/hotspot/share/utilities/forbiddenFunctions.hpp" <<'PY'
import pathlib, sys
p = pathlib.Path(sys.argv[1])
s = p.read_text()
def replace_once(old, new):
    global s
    if s.count(old) != 1:
        raise SystemExit("Unexpected forbiddenFunctions.hpp context: " + old)
    s = s.replace(old, new, 1)
replace_once('#else\n#include "forbiddenFunctions_posix.hpp"',
             '#elif !defined(__BIONIC__)\n#include "forbiddenFunctions_posix.hpp"')
replace_once('FORBID_IMPORTED_NORETURN_C_FUNCTION(void exit(int)',
             '#if !defined(__BIONIC__)\nFORBID_IMPORTED_NORETURN_C_FUNCTION(void exit(int)')
replace_once('#endif // SHARE_UTILITIES_FORBIDDENFUNCTIONS_HPP',
             '#endif // !defined(__BIONIC__)\n#endif // SHARE_UTILITIES_FORBIDDENFUNCTIONS_HPP')
p.write_text(s)
PY
git -C "$jdk" add src/hotspot/share/utilities/forbiddenFunctions.hpp

# LabsJDK 25 uses pipe2(O_CLOEXEC) when HAVE_PIPE2 is set. Bionic exposes
# the declaration only with GNU extensions enabled before any header.
# Preserve atomic close-on-exec rather than introducing a pipe/fcntl race.
python3 - "$jdk/src/java.base/unix/native/libjava/ProcessImpl_md.c" <<'PY'
import pathlib, sys
p = pathlib.Path(sys.argv[1])
s = p.read_text()
anchor = '#undef  _LARGEFILE64_SOURCE'
assert s.count(anchor) == 1, "Unexpected ProcessImpl_md.c header"
guard = '''#if defined(__ANDROID__) && !defined(_GNU_SOURCE)
#define _GNU_SOURCE 1
#endif

'''
p.write_text(s.replace(anchor, guard + anchor, 1))
PY
git -C "$jdk" add src/java.base/unix/native/libjava/ProcessImpl_md.c

# The LabsJDK bundled-zlib configuration enables these POSIX header
# macros for Linux/macOS/AIX, but omits Android. Bionic provides both.
python3 - "$jdk/make/autoconf/lib-bundled.m4" <<'PY'
import pathlib, sys
p = pathlib.Path(sys.argv[1])
s = p.read_text()
old = '''    if test "x$OPENJDK_TARGET_OS" = xmacosx -o "x$OPENJDK_TARGET_OS" = xaix -o "x$OPENJDK_TARGET_OS" = xlinux; then
        LIBZ_CFLAGS="$LIBZ_CFLAGS -DHAVE_UNISTD_H=1 -DHAVE_STDARG_H=1"'''
new = old.replace('= xlinux; then', '= xlinux -o "x$OPENJDK_TARGET_OS" = xandroid; then')
assert s.count(old) == 1, "Unexpected bundled zlib configuration"
p.write_text(s.replace(old, new, 1))
PY
git -C "$jdk" add make/autoconf/lib-bundled.m4
git -C "$jdk" diff --cached --check

# Fail early if the selected NDK cannot declare and link pipe2.
printf '%s\n' '#define _GNU_SOURCE 1' '#include <unistd.h>' '#include <fcntl.h>' \
  'int main(void) { int fd[2]; return pipe2(fd, O_CLOEXEC); }' \
  | "$cc" -x c -Werror=implicit-function-declaration -o "$work/pipe2-probe" -

# Cross-compile native JDK archives; never use a Linux/glibc JDK archive.
(
  cd "$jdk"
  # OpenJDK ignores most tool overrides from the environment; pass them
  # as configure command-line variables, keeping BUILD_* tools native.
  bash configure \
    --build=x86_64-pc-linux-gnu \
    --openjdk-target=aarch64-linux-android \
    --with-toolchain-type=clang \
    --with-toolchain-path="$bin" \
    --with-sysroot="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/sysroot" \
    --with-boot-jdk="$JAVA_HOME" \
    --with-jvm-variants=server \
    --with-debug-level=release \
    --with-native-debug-symbols=none \
    --enable-headless-only \
    --with-zlib=bundled \
    --disable-warnings-as-errors \
    CC="$cc" CXX="$cxx" AR="$ar" NM="$nm" \
    STRIP="$bin/llvm-strip" OBJCOPY="$bin/llvm-objcopy" \
    OBJDUMP="$bin/llvm-objdump" CXXFILT="$bin/llvm-cxxfilt"
  make JOBS="$(nproc)" LOG=info static-libs-graal-image
)
jdk_libs="$JAVA_HOME/lib/static/android-aarch64/bionic"
svm_libs="$JAVA_HOME/lib/svm/clibraries/android-aarch64/bionic"
mkdir -p "$jdk_libs" "$svm_libs"
find "$jdk/build" -type f -path '*/images/static-libs-graal/lib/*.a' -exec cp -v {} "$jdk_libs/" \;
for name in java nio net; do test -s "$jdk_libs/lib$name.a"; done

# Native Image uses its own libjvm implementation, not the HotSpot libjvm.
git init "$graal"
git -C "$graal" fetch --depth=1 https://github.com/oracle/graal.git "$graal_ref"
git -C "$graal" checkout --detach FETCH_HEAD
svm="$graal/substratevm/src"
helper="$svm/com.oracle.svm.native.libchelper"
jvm="$svm/com.oracle.svm.native.jvm.posix/src"
flags=(-fPIC -O2 -D_LITTLE_ENDIAN -ffunction-sections -fdata-sections -fvisibility=hidden -D_FORTIFY_SOURCE=0)
mkdir -p "$work/obj"
for file in "$helper"/src/*.c; do
  "$cc" "${flags[@]}" -I"$helper/include" -c "$file" -o "$work/obj/$(basename "$file" .c).o"
done
"$ar" rcs "$svm_libs/liblibchelper.a" "$work"/obj/*.o
cp -a "$helper/include/." "$svm_libs/"
"$cc" "${flags[@]}" -D_GNU_SOURCE -I"$JAVA_HOME/include" -I"$JAVA_HOME/include/linux" \
  -c "$jvm/JvmFuncs.c" -o "$work/JvmFuncs.o"

# Follow the upstream mx fallback strategy: unresolved JVM_* calls are fatal.
# No dummy success implementations. Generate from target archives, not host archives.
"$nm" --undefined-only "$jdk_libs"/*.a > "$work/jdk-undefined.txt"
"$nm" --defined-only "$work/JvmFuncs.o" > "$work/jvm-defined.txt"
python3 - "$work" <<'PY'
import pathlib, re, sys
p = pathlib.Path(sys.argv[1])
def names(path):
    return set(re.findall(r"\bJVM_[A-Za-z0-9_]+$", path.read_text(), re.M))
required = names(p / "jdk-undefined.txt")
defined = names(p / "jvm-defined.txt")
if not required or not defined:
    raise SystemExit("Cannot derive JVM symbols from target archives")
with (p / "JvmFuncsFallbacks.c").open("w") as out:
    out.write('#include <stdlib.h>\n#include <stdio.h>\n')
    for name in sorted(required - defined):
        out.write(f'__attribute__((visibility("default"))) void {name}(void) '
                  f'{{ fputs("{name}: unimplemented\\n", stderr); abort(); }}\n')
PY
"$cc" "${flags[@]}" -c "$work/JvmFuncsFallbacks.c" -o "$work/JvmFuncsFallbacks.o"
"$ar" rcs "$svm_libs/libjvm.a" "$work/JvmFuncs.o" "$work/JvmFuncsFallbacks.o"

# GraalVM 25.6's StaticLibrarySymbolsBuildTask (manifest format 4)
# requires sidecar manifests for its static JNI libraries. Re-create the
# symbol list from the Android archives, never from the host object code.
# For JDK dependency records, use the matching release's host manifest
# (logical Java library relationships, not host system libraries).
python3 - "$nm" "$JAVA_HOME" "$jdk_libs" "$svm_libs" <<'PY'
import pathlib, subprocess, sys

nm = sys.argv[1]
home, jdk_dir, svm_dir = map(pathlib.Path, sys.argv[2:])
host_dir = home / "lib/static/linux-amd64/glibc"
archives = sorted(jdk_dir.glob("*.a")) + sorted(svm_dir.glob("*.a"))
available = {p.stem[3:] for p in archives}
common = ("JNI_OnLoad_", "JNI_OnUnload_", "Java_")
java_prefixes = ("JDK_", "JNU_", "jio_", "GetStringPlatformChars",
                 "getErrorString", "getEncodingFromLangID", "getJavaIDFromLangID")

for archive in archives:
    name = archive.stem[3:]
    prefixes = common
    if name == "java":
        prefixes += java_prefixes
    elif name == "jvm":
        prefixes += ("JVM_", "jio_")
    output = subprocess.check_output([nm, "-g", "--defined-only", str(archive)], text=True)
    symbols = set()
    for line in output.splitlines():
        fields = line.split()
        if len(fields) >= 2 and fields[-2] in ("T", "W") and fields[-1].startswith(prefixes):
            symbols.add(fields[-1])

    # These are implemented/exported by Native Image itself (upstream mx).
    if name == "java":
        symbols.update(("jio_fprintf", "jio_snprintf"))
    elif name == "jvm":
        if not any(symbol.startswith("JVM_") for symbol in symbols):
            raise SystemExit("No JVM ABI symbols found in " + str(archive))
        symbols.update(("JNI_CreateJavaVM", "JNI_GetCreatedJavaVMs", "JNI_GetDefaultJavaVMInitArgs"))

    dependencies = set()
    if archive.parent == jdk_dir:
        host_manifest = host_dir / (archive.name + ".symbols")
        if host_manifest.is_file():
            for line in host_manifest.read_text().splitlines():
                if line.startswith("dependency:"):
                    dep = line.removeprefix("dependency:")
                    if dep in available and dep != name:
                        dependencies.add(dep)
        elif symbols:
            # Some distributions place metadata only next to their dynamic
            # libraries. Derive the same logical dependency names from DT_NEEDED.
            candidates = [home / "lib" / (archive.stem + ".so"),
                          home / "lib/server" / (archive.stem + ".so")]
            dynamic = next((p for p in candidates if p.is_file()), None)
            if dynamic is None:
                raise SystemExit("Missing matching-release JDK dependency metadata: " + str(host_manifest))
            import re
            readelf = str(pathlib.Path(nm).with_name("llvm-readelf"))
            dynamic_info = subprocess.check_output([readelf, "-d", str(dynamic)], text=True)
            for dependency in re.findall(r"Shared library: \[lib([^\]]+)\.so\]", dynamic_info):
                if dependency in available and dependency != name:
                    dependencies.add(dependency)

    manifest = archive.with_name(archive.name + ".symbols")
    manifest.write_text("".join("dependency:" + dep + "\n" for dep in sorted(dependencies)) +
                        "".join(symbol + "\n" for symbol in sorted(symbols)))
    print(f"{manifest.name}: {len(symbols)} symbols, {len(dependencies)} dependencies")
PY

# Verify architecture for every archive member before linking.
for archive in "$jdk_libs"/*.a "$svm_libs"/*.a; do
  report=$("$bin/llvm-readelf" -h "$archive")
  grep -q 'Machine:.*AArch64' <<<"$report"
  if grep 'Machine:' <<<"$report" | grep -v 'AArch64'; then
    echo "::error::Non-AArch64 object in $archive"
    exit 1
  fi
done
printf '%s\n' "LabsJDK=$jdk_ref" "Mobile=$mobile_port" "MobileFix=$mobile_fix" "Graal=$graal_ref" "AndroidAPI=32" > "$work/source-versions.txt"
