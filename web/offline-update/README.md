# EduPixel offline update page (alpha)

The static browser client is maintained on main in this directory. GitHub
Actions deploys it with signed manifests from both desktop beta channels and
one shared pool of content-addressed modules; the legacy feed remains frozen
at the migration bridge. Never commit release binaries or private signing keys.

Requests are UTF-8 JSON containing architecture (x86 or x64), the decimal
sequence as a string, and module fingerprints. Routing depends on capability:

- `edupixel.offline-request.v1` with exactly seven keys and no capability:
  legacy protocol 2 feed at `feed/`.
- v1 with `max_protocol: 3`: migration bridge, protocol 3 feed at `feed/v3/`.
- `edupixel.offline-request.v2` with `max_protocol: 3` and 1–128 module keys:
  protocol 3 feed.

Values are null (missing or invalid installed files) or lowercase SHA-256 of
the sorted signed inventory lines for the module, including LF after each
line. Each line is `module<TAB>hash<TAB>size<TAB>path<LF>`.
Requests are processed locally and never uploaded. The page verifies the
signed target manifest and selected module hashes; the installed updater
independently verifies against its own trust key and actual installed files.

The page produces an ordinary STORE ZIP with `manifest.txt`, `manifest.sig`
and required `<sha256>.zip` entries. It does not re-sign or recompress modules.
Equal/older sequence is not an update. Full offline packages remain available
via release downloads.
