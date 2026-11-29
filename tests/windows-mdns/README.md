# Windows 11 TAP mDNS diagnostic
This experimental branch changes the default network settings for a fresh database
only; existing saved settings remain unchanged. Explicit EDUPIXEL_BIND=127.0.0.1
keeps the server local. Do not merge the test defaults without reviewing their
network exposure implications.

The branch push starts the independent Windows 11 ARM64 test. It uses the same
fat JAR workflow as releases, installs the signed native OpenVPN TAP driver, and
configures an isolated test interface (192.0.2.10/24, no gateway or VPN tunnel).
The test verifies the exact artifact digest, starts the JAR with a fresh temporary
database, checks JmDNS state and captures UDP/5353 with Windows Packet Monitor.
It fails if the TAP address does not publish edupixel.local A and HTTP SRV records.
This is local packet evidence, not a test of discovery by a separate LAN host
or of GraalVM native images, x64 Windows, or Windows 7.

The diagnostics artifact includes OS, adapter and installation information,
Java logs, a filtered packet capture and result.json if the JAR test is reached.
No release is created by this workflow. Use Re-run jobs to repeat the same commit.
