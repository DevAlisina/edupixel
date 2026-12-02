# Windows modular distribution (experimental)

The modular workflow builds on the existing CEF 109 and bundled Liberica
runtime pipeline. Only main publishes beta releases after both architecture
matrices pass. The integration branch builds and tests without publishing.
See [release management](../../docs/release-management.md) for the integration
and stable-channel gates.
Both Windows architectures use the same Java 21-compatible updater.

## Layout

```
EduPixel.exe
current.txt
trust.der
versions/<manifest-sha256>/EduPixelLauncher.exe
versions/<manifest-sha256>/edupixel.jar
versions/<manifest-sha256>/lib/    # protocol 3 Java dependencies
versions/<manifest-sha256>/public/
versions/<manifest-sha256>/desktop/
versions/<manifest-sha256>/runtime/
versions/<manifest-sha256>/updater.jar
EduPixel-data/                    # portable only
```

The bootstrap holds an exclusive session lock while the application or updater
runs. New bootstraps pass that lock handle to the launcher so it remains
held even if the bootstrap exits unexpectedly. The launcher prevents further
inheritance; the Java server and updater hold their own data lock. The launcher runs
in-place, without temporary payload extraction.
The per-user Inno Setup installation uses a per-user application
directory at `%LOCALAPPDATA%\Programs\EduPixel`. Installed data resides in
`%LOCALAPPDATA%\EduPixel\data`; diagnostic logs reside in
`%LOCALAPPDATA%\EduPixel\logs`. The launcher moves the legacy experimental
data directory once, only if the destination does not exist. If both exist,
it refuses to overwrite either database. Uninstall retains data and logs.
The uninstaller holds exclusive installation and data handles throughout
removal and refuses to start if either is in use. This protection requires
a new installer; the update protocol does not replace the uninstaller.
Portable installations keep data and logs next to the bootstrap. Uninstall the
previous experimental installation before installing at the new default path.
The old bootstrap is immutable under the update protocol; a trusted installer
is required to obtain bootstrap-specific improvements.

The bundled JVM server and updater also acquire an exclusive school data
lock independently of the installation lock. Installed copies share
`%LOCALAPPDATA%\EduPixel\data.lock`, including during legacy data
migration; portable copies use `EduPixel-data/.edupixel-data.lock`.
The lock file is persistent; the operating system releases the actual lock
when its owner exits. Updated servers refuse to open data while another
updated server or updater holds it. Older binaries do not participate, so
close legacy installations before updating or opening the same data.

## Desktop resources and diagnostics

The shared multi-resolution ICO is embedded in the launcher, bootstrap, CEF
host and Inno Setup. The vector source is retained in `windows/branding`;
the Swing updater uses a PNG derived from the ICO.

The launcher and its CEF windows share the Windows AppUserModelID
`EduPixel.EduPixel`. Their window-level relaunch command and icon point to
`EduPixel.exe` in the installation root, not a version directory. New Start
menu and desktop shortcuts use the same ID; the Updates shortcut remains
separate. Pin EduPixel from a running window. Existing pins made before this
change may need to be unpinned and pinned again. This also works after an
in-place module update with an existing bootstrap; an update does not rewrite
old installer shortcuts. A standalone CEF host retains its independent identity.
On actual Windows desktops, verify grouping, pinning from either running window,
and relaunch after a version directory has been removed.

The main CEF window opens maximized using the Windows work area; report popups retain their
normal sizing. The locally launched CEF host monitors the launcher process
and requests window closure if that process exits unexpectedly, with a
bounded termination fallback. A standalone host without a parent switch
remains available for remote-client use.

Launcher output (including server stdout/stderr) is appended to UTF-8 logs
with a 2 MiB rotation threshold and three retained backups. The on-screen
log is bounded independently. The Logs button opens the diagnostic directory.
The updater uses four rotating 2 MiB log files. CEF warning/error logs are
rotated before each browser launch with three retained previous sessions;
the active CEF session log can grow until that session closes. Logs stay local
and are never submitted automatically.

## Update protocol

Manifest formats 2 and 3 record architecture, a monotonically increasing sequence,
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
It does not automatically roll back application databases. See Recovery below.

Format 1 experimental installations require a fresh installation of format 2;
their original updater cannot parse the new inventory. Preserve the data folder.
Offline bundles use the `.epupdate` extension. They can contain all modules or
only the modules absent from a specified previous manifest. Legacy clients read `channel.epmeta` from
`desktop-experimental`, frozen at the migration bridge. The bridge and newer
clients use `desktop-experimental-v3`, with fallback to the legacy channel
only when the bridge receives a 404. Format 3 declares the module count
explicitly and permits signed changes to the module layout. The first format 3
release separates the thin backend JAR and Java dependencies into independent
modules (eight in total). This ZIP contains both architectures' signed
manifests and signatures. The verified even sequence identifies the versioned
beta release from which all modules are downloaded; the channel is not an asset
store.

Configure the repository Actions secret `EDUPIXEL_UPDATE_PRIVATE_KEY` with a
dedicated Ed25519 PEM key. Beta builds fail if the signing key is absent. The
synthetic regression fixture is signed with an independent ephemeral key and
only applied to the CI test copy after building and testing the installer.
It is not published as an update for real installations. Never commit or upload
private keys.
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
rejection. Installer, portable, full offline update and module assets are uploaded
separately for each architecture. Intermediate build artifacts expire after
three days. CEF archives are verified on every build, but extracted only on
an exact host cache miss. Native cache keys include the build scripts and
toolchain fingerprints rather than unrelated workflow instructions.
The incremental fixture reuses unchanged module archives only after matching
the file inventory, compressed size and SHA-256; its manifest is signed separately.

The Windows CI matrix also applies the signed fixture to the actual Inno Setup
installation, verifies the database hash, photo and backup, launches the
updated application, verifies Start menu shortcuts and checks that uninstall
does not change school data. Portable regression tests additionally reject
an incomplete offline bundle, a held session lock and recovery without
explicit confirmation. These tests use synthetic data and an ephemeral
fixture signing key.

### Compatibility gate

The hosted Windows Server 2022 runners exercise both architectures, not
the Windows 7, 10 or 11 desktop editions. Before stable publication, record
installation, server and CEF startup, previous-beta update, offline update,
recovery and uninstall/data retention on actual supported desktop systems:

| OS | Required evidence |
| --- | --- |
| Windows 7 SP1 x86 and x64 | Manual test on each available architecture |
| Windows 10 x64 | Manual test |
| Windows 11 x64 | Manual test |

Use a disposable installation and synthetic school records. Record OS build,
architecture, source/target release and pass/fail results; do not claim
legacy desktop compatibility from the hosted CI result alone.

## Beta releases

The workflow run number N defines version `0.1.N-beta` and signed sequence
`2*N`. Odd sequences are reserved for the isolated CI fixture. The installer
uses numeric version `0.1.N`. After both architecture smoke jobs succeed, a
serialized publication job verifies signatures and archive hashes, creates
`desktop-v0.1.N-beta` with the installers, full offline updates and module
assets, and only then replaces the single channel metadata asset. A newer
channel cannot be overwritten by an older run. The online client never mixes
modules from different versions. Replacing the channel asset can cause a
brief unavailable period; retry the check after publication completes.

From the second published beta onward, the publisher also creates a small
signed offline patch from the preceding channel manifest. The full offline
bundle remains available to installations that skipped a beta or have damaged
files. Versioned assets are never overwritten. If publication fails after the
versioned release is created, retry the publication job with the same tested
artifacts. The publisher verifies the existing tag commit and complete asset
inventory (including server-reported SHA-256 and length) before advancing the
channel. Metadata and incremental patch archives are deterministic. If the
channel asset is missing, publication recovers its baseline from signed
versioned metadata; an older run cannot recover over a newer published beta.
Mismatched releases fail closed and require investigation. Retain versioned
releases while clients may still be downloading from them. The channel release
must permit asset replacement, while versioned releases can be immutable.

This is the beta channel only. Stable channel policy, production key rotation,
bootstrap migration and automatic database rollback are not implemented.

## Update interaction

The launcher starts a read-only background check using the bundled Java runtime.
The Updates button is marked when a newer signed beta is available. A failed
check does not block the server. The manual updater verifies the target and
local inventory before displaying the version, acquisition size and a conservative
free-space estimate. The user confirms before staging starts. Transfer progress
is based on verified inventory lengths; verification, extraction and activation
have separate status messages. Interrupted online transfers retry up to three
attempts within the current session, using validated HTTP range responses when
available and restarting the module if the server returns a full response.
Partial archives are removed on cancellation or final failure. Cancellation is
cooperative; the atomic activation step is not interrupted. Offline packages
missing required modules are rejected before staging. On successful update,
the updater offers to reopen EduPixel with a helper that waits for the bootstrap
to exit and release the session lock. Manual reopening remains a fallback.
No automatic rollback of application data is attempted.

## Recovery

Before activation, the updater creates a verified local snapshot of an existing
school database using SQLite `VACUUM INTO` and `PRAGMA integrity_check`, and
copies the student photos. Before an update, free-space estimates include
the staged installation, the database and WAL, SQLite working space, and
student photos; space is checked again before creating the snapshot. A backup
failure aborts activation. Backups are
stored under the school data directory in `update-backups/backup-*/`, with
`school.db`, `data/student-photos/`, `data/user-avatars/` and `data/teacher-avatars/` when present, and `versions.txt` identifying
the source and target manifests. The two latest completed automatic backups
are retained after successful updates; keep independent backups on separate
storage as well. These files contain sensitive school data. They are never
uploaded or included in distribution artifacts.

The normal updater runs under the bootstrap's exclusive session lock. With
EduPixel closed, activation flushes new files and the temporary version
pointer before atomically replacing `current.txt`. Failed activation leaves
the old pointer intact. A subsequent update removes abandoned staging
directories, partial downloads and temporary pointers. This reduces exposure
to interrupted updates but is not a guarantee against hardware failure or
loss of filesystem metadata during a power outage.

If startup fails after an update, close EduPixel and its server. Preserve the
current data directory, including any SQLite WAL files and photos, separately
before attempting recovery. If the previous release is compatible with the
current database schema, an administrator can run the following from a
PowerShell prompt in the installation directory:

```powershell
$id = (Get-Content .\current.txt -Raw).Trim()
& ".\versions\$id\runtime\bin\java.exe" -jar ".\versions\$id\updater.jar" (Get-Location).Path --recover-previous --confirm-data-compatible
```

The command acquires the session lock and verifies the retained release's
signed manifest, architecture and file inventory before changing the version
pointer. It does not restore, overwrite or migrate data. If schemas are not
compatible, an administrator must first preserve current data and arrange
a reviewed restoration from the relevant backup; never overwrite newer
school records automatically. If current metadata or the updater itself is
unusable, preserve the data directory and reinstall from a trusted installer,
then restore data only if necessary. The bootstrap is still unchanged.

An update applied by an older updater cannot retroactively create these
backups. Make a separate data backup before first upgrading from a version
without recovery support. The new protection takes effect on subsequent
updates.

## Smart offline updates (alpha)

Open Offline update > Export update request to save a local JSON inventory.
The browser page at https://devalisina.github.io/edupixel/ reads the request
locally, verifies the target manifest, and builds an ordinary signed-inventory
`.epupdate` with only the required modules. See `web/offline-update/README.md`
for the request contract. GitHub Pages must use GitHub Actions as its source;
run the Offline update page workflow once after enabling Pages. The workflow
uses `web/offline-update` on main as the website source and mirrors both channels
into the static deployment artifact with shared content-addressed archives,
without committing binaries.
