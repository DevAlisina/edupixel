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
# Android cross builds do not need Java's FFM API: EduPixel exports C
# entry points through GraalVM SDK and uses SQLite via JNI.
# Disable the optional hosted foreign feature consistently in both passes.
args=(--shared --target=android-aarch64 --libc=bionic
  -H:+UnlockExperimentalVMOptions -H:-ForeignAPISupport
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
native-image "${args[@]}" -H:+UseCAPCache -H:CAPCacheDir="$PWD/build/android-cap"
