# EduPixel Desktop Host (experimental)
 
A reusable windowed CEF 109 host, independent of the Java backend. The host
accepts an explicit --edupixel-url=http://127.0.0.1:PORT (or a configured
HTTP(S) server in a future standalone client). Its executable doubles as
CEF's subprocess executable. It uses the standard multiprocess sandbox,
native windows, and no browser toolbars or remote debugging. Same-origin
report popups are supported; external navigation and network resources are
blocked by the request handlers. This is not a substitute for a patched
browser or a comprehensive network isolation boundary.

CEF 109 is a frozen compatibility target for Windows 7 SP1, not a secure
general-purpose browser. Only use with trusted EduPixel servers, preferably
over a trusted LAN or HTTPS. Never expose real school data to the public
Internet through this legacy build. The existing server authentication is
unchanged. No installer or generic browsing feature is provided.

Build with CMake and MSVC using the matching official CEF minimal package
for x86 or x64. See the branch-specific official CEF 5414 sources:
https://github.com/chromiumembedded/cef/tree/5414
https://cef-builds.spotifycdn.com/index.html

This branch builds the same Java 21 Fat JAR as main, existing architecture-
specific Liberica runtimes, and the separately compiled CEF host. The
portable launcher extracts the host alongside the runtime. Open UI launches
it only after the backend is ready. Closing the browser does not stop the
server; stopping/closing the launcher requests browser shutdown first.
The standalone CEF host artifact can later be reused by a serverless client.

CI verifies vendor archive checksums (historical official SHA-1, plus
recorded SHA-256), architecture, content hashes, backend lifecycle, and CEF
navigation to the login page. The Windows Server runner cannot prove Win7
compatibility. On real Win7 SP1 x86/x64, use a temporary test database,
exercise login, reports, print, resize, close/reopen, stop/restart, and
verify no browser processes remain. No release is published by this workflow.
