# Windows 7 multicast compatibility probe

Diagnostic program, not an installer or a production change. Close EduPixel and
any other test instance before running. Extract the artifact to a writable local
folder and double-click `run-probes.cmd`. The Winsock probe targets Windows 7 SP1
and later on x86/x64. The Java Native Image probe is x64 only and uses the same
NIK 25 and IPv4 / CPU compatibility options as EduPixel. If it cannot launch,
the console log will help identify why.

Optionally run `run-probes.cmd "C:\path\to\java.exe"` with a Java 21+ JVM on
the same machine. The bundled JAR does not need EduPixel or external libraries.
The script detects an installed JVM if no path is given. Run the individual
executables/JAR directly from Command Prompt for repeatable tests, for example:

```bat
winsock-x64.exe winsock-report.txt
native\java-native-probe.exe java-native-report.txt
"C:\path\to\java.exe" -Djava.net.preferIPv4Stack=true -jar multicast-probe.jar java-jvm-report.txt
```

No admin rights normally required. No firewall, driver, adapter or OS settings
are changed. The probes join 224.0.0.251 on UDP 5353 and send a single unique
valid local DNS A query per successful case; no service is advertised.
A local-loopback result is not proof of delivery to another device.

## Interpret reports

* Compare IPv4 and ifIndex for the **same address and bind mode**.
* Native Winsock uses independent sockets for IP/IP, index/IP and index/index
  (outgoing interface / membership) for wildcard and exact local-IP binds.
* The Java probe compares setInterface(address) and setNetworkInterface(iface).
  The latter matches JmDNS; both APIs may map to the same underlying code.
* If Winsock IP works but Java fails, investigate Java's selection/encoding.
* If IPv4 fails but index succeeds, prefer a targeted Windows socket fallback.
* If both fail, inspect adapter state and IPv4 validity before changing code.
* If only wildcard binding works, investigate JmDNS's Windows bind strategy.
* WSA 10049 = address not valid in this context; 10048 = address already in use.
* Copy all reports and console logs for analysis (they contain local network
  addresses and adapter names; redact if sharing publicly).

Compiler and runtime provenance: see corresponding GitHub Actions run.
