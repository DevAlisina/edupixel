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

## Integration gate

Automated evidence:

- Distribution: run 46296672359 (commit `c291f23`), both architectures passed,
  including uninstall exclusion and interrupted publication recovery.
- Published-release QA: run 46294309097 (commit `221be8d`), real 0.1.4-beta to 0.1.5-beta
  upgrade, signed discovery, recovery and full offline repair passed for x86
  and x64.

Before merging, record the real Windows 7 SP1 x86/x64, Windows 10 x64 and
Windows 11 x64 results from the checklist in
`windows/modular/qa/README.md`. The hosted runner is Windows Server 2022;
it cannot substitute for this evidence. The independent QA workflow also
exercises actual module downloads using the older published updater against
the live signed beta channel. Record its result before integration; physical
interruption behavior and desktop compatibility still require manual evidence.

See [Windows modular distribution](../windows/modular/README.md) for
installation, updates, backup and recovery details.
