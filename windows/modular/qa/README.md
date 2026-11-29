# Published release quality assurance

The independent Windows published release QA workflow tests actual beta release
artifacts with the installed updater and original trust key. It requires no
private signing key and does not publish or alter a release.

Use adjacent published beta numbers and run both x86 and x64. The automatic
initial test uses 0.1.4-beta to 0.1.5-beta. Manual runs can select another
adjacent pair with a published incremental patch.

The workflow tests the old installer, launcher/server/CEF lifecycle, signed
online channel discovery and actual module downloads from the live beta feed,
real incremental offline patch, database SHA-256,
photo retention, verified backup, explicit application recovery, full offline
repair of a damaged backend, updated launcher and uninstall data retention.

The online check uses the previously installed release's original updater JAR
and bundled JVM. A small QA-only Java adapter invokes its existing planning
and online application methods; no production classes are rebuilt or replaced.
The current signed channel determines the online target, independently of the
selected offline patch target. Choose a source older than the live channel
that requires at least one module download. Both architectures verify actual
module bytes against the plan, the activated manifest, the unchanged database
and trust hashes, data backups, application startup and recovery. This tests
the real online update engine, not manual interaction with its Swing dialogs.

Hosted Windows Server 2022 results are not certification of desktop Windows.
Before a stable release, record the following manual checks using disposable synthetic
data on each supported OS: Windows 7 SP1 x86/x64, Windows 10 x64 and Windows
11 x64. Test installation, local server and desktop UI, online availability
and actual online download, offline patch/full update, preserved records,
recovery and uninstallation. Record OS build, source and target release,
architecture, observed result and deviations. Actual power interruption
cannot be certified by a simulated failed activation in CI.
