# EduPixel portable Windows launchers

Experimental Windows 7 SP1+ x86 and x64 native GUI launchers, derived from the same C++ source. Both retain the port (default 80), Start, Stop, Open in browser, Wi-Fi URL and log.

| Build | Embedded runtime | Release asset |
| --- | --- | --- |
| x86 (32-bit) | BellSoft Liberica JRE 21.0.13.1+5 i586 | EduPixel-Portable-Win32.exe |
| x64 (64-bit) | BellSoft Liberica JRE 25.0.5.1+5 amd64 | EduPixel-Portable-Win64.exe |

Each single EXE embeds the exact same Java 21 fat JAR, public web directory and the appropriate official portable JRE ZIP contents. No GraalVM DLL, installed Java or runtime network download is needed.

At first Start the launcher extracts its payload to a unique temporary directory. The persistent data directory remains `EduPixel-data` next to the EXE, compatible with the earlier portable launcher. Keep this directory and back it up before upgrading. The application starts through `Main.start(data, assets, port)`; private redirected pipes receive the ready signal and logs. Stop closes the input pipe so the Java bridge calls `Main.stop()`; a stuck child is terminated after 30 seconds. The temporary payload is removed on normal launcher close.

Both workflow calls consume the tested JVM artifact of the same run, verify SOURCE_COMMIT and SHA-256, check the PE machine type of the launcher, java.exe and JVM DLLs, and verify the embedded payload. The x86 runtime hash is pinned; the x64 runtime hash is obtained from the exact official BellSoft release asset metadata and verified before extraction. Version selection is pinned to avoid silent updates. Both launchers are smoke-tested on Windows Server 2022; Windows 7 SP1 itself still needs real-machine/VM testing and required OS updates. Windows 7 is out of security support; avoid exposing an installation to the public Internet.

BellSoft runtime releases and supported configurations:
- https://github.com/bell-sw/Liberica/releases/tag/21.0.13.1%2B5
- https://github.com/bell-sw/Liberica/releases/tag/25.0.5.1%2B5
- https://bell-sw.com/pages/supported-configurations/

Run **EduPixel experimental prerelease** from Actions > Run workflow, or push to main. Both builds run in parallel after the Fat JAR succeeds and publish via the central workflow.
