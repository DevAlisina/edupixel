#!/usr/bin/env bash
set -euo pipefail
mkdir -p build/modular/native
flags=(-std=c++17 -O2 -Wall -Wextra -static -static-libgcc -static-libstdc++ -mwindows -Wl,--major-subsystem-version,6,--minor-subsystem-version,1,--no-insert-timestamp)
"${TRIPLET}-windres" -I windows/branding windows/branding/EduPixel.rc -O coff -o build/modular/icon.o
"${TRIPLET}-windres" -I windows/branding windows/branding/EduPixelLauncher.rc -O coff -o build/modular/launcher.o
"${TRIPLET}-g++-posix" "${flags[@]}" -DEDUPIXEL_DESKTOP -DEDUPIXEL_MODULAR windows/portable/launcher.cpp build/modular/launcher.o -o build/modular/native/EduPixelLauncher.exe -liphlpapi -lws2_32 -lshell32 -lgdi32 -lole32 -lpropsys -lshlwapi -lcomctl32 -luuid
"${TRIPLET}-g++-posix" "${flags[@]}" windows/modular/bootstrap.cpp build/modular/icon.o -o build/modular/native/EduPixel.exe -lshell32
python3 scripts/build-cache.py record build/modular/native build/modular/native-provenance.json "$BUILD_KEY"
