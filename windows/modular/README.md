# Windows modular distribution (experimental)

The experimental workflow builds on the existing CEF 109 and bundled Liberica
runtime pipeline. It does not publish releases or modify the stable workflow.
Both Windows architectures use the same Java 21-compatible updater.

## Layout

```
EduPixel.exe
current.txt
trust.der
modules/<sha256>.zip
versions/<manifest-sha256>/EduPixelLauncher.exe
versions/<manifest-sha256>/edupixel.jar
versions/<manifest-sha256>/public/
versions/<manifest-sha256>/desktop/
versions/<manifest-sha256>/runtime/
versions/<manifest-sha256>/updater.jar
EduPixel-data/                    # portable only
```

The bootstrap holds an exclusive session lock while the application or updater
runs. The launcher runs in-place, without temporary payload extraction.
The per-user Inno Setup installation uses a separate experimental application
directory and stores data in `%LOCALAPPDATA%\EduPixel-experimental-data`.
Uninstall removes the application but leaves that data directory intact.

## Update protocol

The manifest has a versioned format, architecture, monotonically increasing
sequence and a fixed module inventory, with SHA-256 and compressed length for
each module. An Ed25519 signature covers the exact manifest bytes. The initial
distribution contains the trusted public key in DER format. Updates never
replace that key or the bootstrap; changing either requires a new installer.

ZIP modules are content-addressed. The updater validates existing cached
archives before reuse, fetches only missing or invalid modules, extracts the
complete verified release to a staging directory and atomically replaces
`current.txt` only after all required files exist. It retains the preceding
release and its modules and attempts to clean up older releases after activation.
This uses additional disk space in exchange for small downloads and safe
activation. It does not automatically roll back application databases.

Offline bundles use the `.epupdate` extension. They can contain all modules or
only the modules absent from a specified previous manifest. The online client
uses the architecture-specific manifest and content-addressed assets of the
reserved `desktop-experimental` release channel. The channel is intentionally
not published by this workflow.

For cross-run testing, configure the repository Actions secret
`EDUPIXEL_UPDATE_PRIVATE_KEY` with a dedicated Ed25519 PEM key. Without this
secret, CI generates a new ephemeral key for each architecture and run; only
same-run fixture updates are trusted. Never commit or upload private keys.
The initial installer is the trust bootstrap and must be distributed through
a trusted channel. Authenticode signing of EduPixel's own binaries and
production key management are separate release requirements.

## CI

The matrix builds x86/x64 launcher and CEF artifacts, reuses verified compiler
outputs and archives via caches, assembles packages, tests the actual server
and CEF lifecycle, compiles the pinned verified Inno Setup distribution,
tests silent installation and uninstallation, and exercises a signed
one-module update with signature/hash corruption and replay rejection.
Artifacts are published only to GitHub Actions. Windows 7 SP1 runtime
verification must still be performed on actual legacy machines.
