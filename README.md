# EduPixel offline update page (alpha)

Static browser client for the existing signed modular desktop beta protocol.
Deployment uses the repository's Offline update page workflow (GitHub Pages
source: GitHub Actions). The workflow mirrors only the current published
beta's signed manifests and content-addressed module archives into the Pages
artifact to avoid cross-origin download restrictions. Never commit release
binaries or private signing keys to this branch.

The request format is UTF-8 JSON with schema `edupixel.offline-request.v1`,
architecture `x86` or `x64`, decimal sequence as a string, and exactly seven
module keys. Values are null (missing or invalid installed files) or lowercase
SHA-256 of the sorted signed inventory lines for the module, including LF
after each line. Each line is `module<TAB>hash<TAB>size<TAB>path<LF>`.
The request is processed locally and never uploaded. The page verifies the
signed target manifest and selected module hashes; the installed updater
independently verifies against its own trust key and actual files.

The page produces an ordinary STORE ZIP with `manifest.txt`,
`manifest.sig` and required `<sha256>.zip` entries. It does not re-sign or
recompress modules. Equal/older sequence is not an update. The full
offline package remains available via release downloads.
