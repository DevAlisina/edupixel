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

## Native PDF export

The report and transcript main frames at the configured origin expose
`window.EduPixel.pdf.export({ pageSize, orientation, suggestedFileName })`.
Supported paper sizes are A3, A4, A5 and Letter; orientation is
`portrait` or `landscape`. The filename is a suggestion only. CEF presents
its native save dialog before calling `PrintToPDF`; JavaScript cannot select
a destination path. The Promise resolves to `{status: "saved"}` or
`{status: "cancelled"}` and rejects on failures. Dialog cancellation,
navigation, renderer termination and concurrent requests are handled by
the bridge. Other pages and child frames do not receive the binding.

The report UI keeps the existing print action. The separate PDF action is
visible only when the native bridge is available and follows the same
report readiness and review checks.

Run `node --test tests/pdf_export.test.js` to check the JavaScript contract
and print controls. The Windows modular workflow exercises the native
bridge and argument validation on both architectures using a disposable
loopback server. Manual Windows 7 verification should include saving and
cancelling an A4 landscape report, an A4 portrait report, and an A5
transcript; verify their page counts, dimensions, Farsi fonts and borders,
including a report opened in a popup. No school data is needed for the test.

## Desktop host contract (v1)

The modern web UI can run in an ordinary browser without this API. A host
implementation exposes a versioned, transport-neutral JavaScript interface:

```js
const host = window.EduPixel?.host;
if (host?.version === 1) {
  const session = await host.connect({
    version: 1,
    onCommand(id) { /* dispatch an application-owned command ID */ },
    onSearch({query, scope, limit}) { return []; }
  });
  const rendered = await session.update({
    profile: {name: "Name", username: "user", visible: true},
    menus: [{id: "test", label: "Test", items: [{id: "test.run", label: "Run"}]}],
    searchEnabled: true,
    searchScopes: [{id: "all", label: "All"}]
  });
  // Hide the in-page profile only when rendered.profile === true.
  await session.disconnect();
}
```

- Version 1 supports one asynchronous connection per document. Unsupported
  versions reject; failure or absence of the host must retain browser UI.
- Both host and session advertise capability flags (profile, menu, search,
  windowFrame). update accepts partial snapshots and resolves to booleans
  for the visible profile, menu and search. Unavailable capabilities should
  report false. disconnect restores ordinary window chrome.
- Commands are opaque application IDs, never arbitrary JavaScript. Search
  callbacks return an array of {id, label, detail} (or a Promise thereof);
  search input and scope are supplied by the host. The web app owns access
  checks, navigation, data and actions. A host must render strings as text.
- An optional theme of "light" or "dark" overrides the system appearance.
  The host reserves its occupied height in the CSS custom property
  --edupixel-host-inset-top on the document root, in CSS pixels.
- The Windows implementation uses a bundled, host-owned shell
  in a separate CEF child browser, independent of the content browser.
  Win32 owns the top-level window, resize hit testing, maximized work area
  and clipping of shell popups. The content's native HTML modal stays in its
  own document; ordinary shell commands are blocked while it is open.
  Window controls remain independent. The classic template is not an adapter
  and retains ordinary window chrome. Report and popup bindings are separate.
- To implement another host, implement this contract; the modern template
  does not call or depend on the CEF-specific IPC function.

The Windows bridge smoke test exercises negotiation, profile/search rendering,
disconnect, and the existing PDF checks. Manual checks: narrow/wide layouts,
system light/dark, search scopes, menu test commands, dragging, double-click,
resize, minimize, maximize/restore, close, login/logout and classic fallback.

The optional `host.preferences.get("theme")` and
`host.preferences.set("theme", value)` methods return Promises. Values are
`system`, `light`, or `dark`. Windows stores only this preference under the
current user's EduPixel Desktop registry key; it does not persist the web
session. Other hosts may omit the optional interface; the template uses
localStorage in an ordinary browser. The resolved light/dark palette is
sent in the existing update snapshot.

The modern template uses a central proportional design scale of 0.85 for
fine-pointer devices, leaving touch devices and print templates unchanged.
