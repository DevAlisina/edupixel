# Windows modular distribution (experimental)

The experimental workflow builds on the existing CEF 109 and bundled Liberica
runtime pipeline. It does not publish releases or modify the stable workflow.
Both Windows architectures use the same Java 21-compatible updater.

## Layout

```
EduPixel.exe
current.txt
trust.der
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
The per-user Inno Setup installation uses a per-user application
directory at `%LOCALAPPDATA%\Programs\EduPixel`. Installed data resides in
`%LOCALAPPDATA%\EduPixel\data`; diagnostic logs reside in
`%LOCALAPPDATA%\EduPixel\logs`. The launcher moves the legacy experimental
data directory once, only if the destination does not exist. If both exist,
it refuses to overwrite either database. Uninstall retains data and logs.
Portable installations keep data and logs next to the bootstrap. Uninstall the
previous experimental installation before installing at the new default path.
The old bootstrap is immutable under the update protocol.

## Desktop resources and diagnostics

The shared multi-resolution ICO is embedded in the launcher, bootstrap, CEF
host and Inno Setup. The vector source is retained in `windows/branding`;
the Swing updater uses a PNG derived from the ICO. The main CEF window
opens maximized using the Windows work area; report popups retain their
normal sizing.

Launcher output (including server stdout/stderr) is appended to UTF-8 logs
with a 2 MiB rotation threshold and three retained backups. The on-screen
log is bounded independently. The Logs button opens the diagnostic directory.
The updater uses four rotating 2 MiB log files. CEF warning/error logs are
rotated before each browser launch with three retained previous sessions;
the active CEF session log can grow until that session closes. Logs stay local
and are never submitted automatically.

## Update protocol

Manifest format 2 records architecture, a monotonically increasing sequence,
SHA-256 and compressed length for every module, and SHA-256, length and path
for each installed file. An Ed25519 signature covers the exact manifest bytes.
The initial distribution contains the trusted public key in DER format.
Updates never replace that key or the bootstrap.

Module ZIPs are content-addressed distribution assets, not an installed cache.
The updater validates the installed files against the signed target inventory
before reusing a module. Unchanged, verified files are hard-linked into the
new release on supported file systems, with a normal copy as a fallback.
The running Java runtime and updater JAR are always copied locally, not
hard-linked. On legacy Windows, an open file handle can prevent deletion or
renaming through any hard link. Isolating these execution dependencies keeps
staging and cleanup independent of the updater process. No extra network
download or persistent archive cache is required.
Only missing, modified or damaged modules are downloaded. Archives are
verified before extraction and discarded afterward. The updater rejects
unexpected paths, missing files and size/hash mismatches and atomically
replaces `current.txt` only after staging succeeds.

The active and immediately preceding release remain available without keeping
duplicate physical copies of unchanged inactive modules on NTFS. Java and
the updater have independent files in each retained release. Release files must
remain immutable: application data, logs and browser profiles must stay outside
the version directories. The updater never modifies a linked file in place.
It does not automatically roll back application databases.

Format 1 experimental installations require a fresh installation of format 2;
their original updater cannot parse the new inventory. Preserve the data folder.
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
one-module update with signature/hash corruption, installed-file corruption,
hard-link verification, locked execution-dependency isolation and replay
rejection. Installer, portable, full offline
update, module assets and small test patch are uploaded separately for each
architecture. Intermediate build artifacts expire after three days.
Artifacts are published only to GitHub Actions. Windows 7 SP1 runtime
verification must still be performed on actual legacy machines.
