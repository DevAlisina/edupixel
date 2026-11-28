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
classpath="build/classes:$(printf '%s:' lib/*.jar)"
classpath="${classpath%:}"
args=(--shared --target=android-aarch64 --libc=bionic
  -H:+UnlockExperimentalVMOptions "-H:CCompilerPath=$cc"
  "-H:CLibraryPath=$jdk,$svm" "-H:CCompilerOption=-I$svm"
  -cp "$classpath" -o dist/arm64-v8a/libedupixel)

# Generate target-specific C layout probes, run them with the Android target
# compiler and userspace emulation, then feed their actual output to Native Image.
native-image "${args[@]}" -H:+ExitAfterQueryCodeGeneration -H:QueryCodeDir="$PWD/build/android-queries"
shopt -s nullglob
queries=(build/android-queries/*.c)
(( ${#queries[@]} > 0 ))
for source in "${queries[@]}"; do
  name=$(basename "$source" .c)
  "$cc" -static -D_GNU_SOURCE -I"$svm" -I"$JAVA_HOME/include" -I"$JAVA_HOME/include/linux" \
    "$source" -o "build/android-queries/$name" -ldl -lm
  qemu-aarch64 "build/android-queries/$name" > "build/android-cap/$name.cap"
  test -s "build/android-cap/$name.cap"
done
native-image "${args[@]}" -H:+UseCAPCache -H:CAPCacheDir="$PWD/build/android-cap"
