# EduPixel release management

## Integration

The modular Windows distribution is integrated through a reviewed pull request
into main. The existing Android, Linux, native Windows and standalone portable
outputs remain independent of the modular distribution.

The modular workflow retains its filename and GitHub Actions run-number
sequence. Both main and the integration branch can build and run the full
distribution checks. Only main can advance the published beta channel after
integration. A failed architecture or test blocks publication. The standalone
published-release QA workflow never publishes releases and can be repeated
against existing assets.

## Beta channel (existing clients)

- Existing installations keep reading `desktop-experimental/channel.epmeta`.
- Releases continue to use `desktop-v0.1.N-beta`; signed sequence is `2*N`.
- Odd sequences remain reserved for isolated local test fixtures.
- The exact workflow filename and run-number continuity matter. If the
  workflow is ever replaced, explicitly migrate the monotonically increasing
  sequence without resetting it.
- Versioned signed manifests, module assets and installers are immutable.
  Only channel metadata advances, after testing both architectures.
- Retry interrupted publication using the same tested artifacts. An existing
  published release is reused only if its tag commit, asset inventory, lengths
  and SHA-256 digests match. A missing channel asset is recovered from signed
  versioned metadata without overwriting a newer published beta.
- Keep the existing public trust key and signing secret. Do not expose the
  secret or change the key without a designed trust migration.
- Non-main builds generate a disposable Ed25519 key per architecture and do
  not access the publication secret. Their installers and offline packages are
  isolated test artifacts, not upgrades for existing published installations.
- Configure the GitHub Actions environment `desktop-beta-signing` to allow
  deployments from main only. Move the existing
  `EDUPIXEL_UPDATE_PRIVATE_KEY` secret into that environment, then remove the
  repository-level copy. The public key and existing beta trust remain
  unchanged. Keep `desktop-build-test` free of publication credentials.
  Until the environment restriction and secret migration are configured,
  the branch condition prevents normal test builds from using the secret
  but does not protect a repository-scoped secret from an edited workflow.
- Release notes must distinguish tested Windows editions from supported targets.

## Protocol 3 migration

The bridge publishes the seven-module protocol 2 inventory to
`desktop-experimental`. Its updater verifies both protocol 2 and protocol 3.
It checks `desktop-experimental-v3/channel.epmeta` first and falls back to the
old feed only on HTTP 404 while the installed manifest is protocol 2. A
signature failure must never trigger a fallback. Once protocol 3 is installed,
updates cannot downgrade the protocol. Explicit recovery remains separate.

Protocol 3 adds a decimal module count on the fourth line, followed by that
many module declarations and the existing tab-separated file inventory. Names
are unique, bounded ASCII identifiers; destination paths are validated
independently of module names. Existing execution-dependency copy rules apply
by path, even when modules are regrouped.

The bridge exports compatible v1 offline requests with an extra
`max_protocol: 3` capability field. Installed protocol 3 exports v2 requests.
Do not publish the new feed until an old updater has installed the signed bridge
on both architectures, and the new release builder, online updater and offline
page have passed migration tests. Freeze and retain the old channel at the
bridge release; keep its signed metadata and all required assets available.

The shared JVM build now produces an additional `edupixel-jvm-thin` artifact
from the same compiled classes. Existing portable and standalone consumers
continue to receive `edupixel-jvm` unchanged. The bridge stages the fat
JAR; protocol 3 stages the thin artifact and adds a separate dependencies
module. The legacy channel is pinned to the tested bridge commit
`cf7e0f6a23aac18a26114c1d3a763185b48a1ddc`; the publisher rejects a different
bridge tag or incompatible manifest and only updates the new channel.
Both feeds retain the global versioned beta sequence and identical trust key.
The first v3 patch is based on the signed bridge; later patches are based on
the previous v3 beta. The Pages workflow uses main as its canonical source,
serves legacy manifests at `feed/` and modern manifests at `feed/v3/`,
and shares module archives across both.

After the first v3 release, validate a real pre-bridge installation by
updating to the frozen bridge, reopening the updater, then updating to v3.
For published-release QA, use the bridge as the source installer and the
first v3 release as the target on both architectures. Preserve the old
channel, its release assets and trust key indefinitely while v2 clients
remain supported.

## Stable channel (not yet enabled)

A stable release is a deliberately qualified release, not an automatic
publication from a successful build. Before enabling stable distribution:

1. Complete the desktop compatibility gate and actual online download checks.
2. Review the security limitations of the legacy Windows and CEF runtime.
   Keep legacy browsing local; do not present unsupported components as a
   securely maintained general-purpose browser.
3. Define a signed stable-channel identifier and monotonic stable sequence.
   The present updater derives beta asset URLs from the sequence; do not
   rename those assets or redirect existing beta clients to a new protocol.
4. Implement and test an explicit opt-in migration for existing beta users,
   or a documented trusted fresh installation for stable users. No silent
   channel switch, rollback or trust-key replacement.
5. Establish stable signing/key recovery and release approval procedures.
6. Publish stable only when its own signed-feed, installation, upgrade,
   recovery and data-retention checks pass on both architectures.

Stable version naming will be finalized with its feed contract. Do not label
a beta asset as stable merely to change its display name.

## Beta integration gate

Automated evidence:

- Distribution: run 46296672359 (commit `c291f23`), both architectures passed,
  including uninstall exclusion and interrupted publication recovery.
- Published-release QA: run 46297972414 (commit `a2789e2`), real signed
  online upgrades from 0.1.4-beta to 0.1.6-beta passed for x86 and x64.
  Only the desktop-host module was downloaded (383,039 and 412,610 bytes,
  respectively). Offline 0.1.4-beta to 0.1.5-beta, recovery, full repair,
  backup and data retention also passed.

Beta integration requires successful automated distribution and published-release
QA on both architectures, review of the signed feed contract, and a restricted
signing environment. The repository owner confirmed main-only signing, removal
of the repository-level secret, and successful complete testing on Windows 7
x64. The owner also reported successful x86 portable startup on Windows 7 x64
(WOW64), not an x86 operating system or x86 update test. Exact desktop build
and release numbers were not recorded.

The owner approved beta integration with the remaining desktop compatibility
checks deferred to the stable qualification gate. Windows 7 SP1 x86 and
Windows 10/11 desktop compatibility remain unqualified. The hosted runner is
Windows Server 2022; its results cannot substitute for real desktop evidence.
Complete the manual checklist in `windows/modular/qa/README.md` before a stable
release, including physical interruption behavior. Retain a secure backup of
the original signing key outside GitHub.

See [Windows modular distribution](../windows/modular/README.md) for
installation, updates, backup and recovery details.
