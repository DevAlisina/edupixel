"""Run the fat JAR or native DLL on Windows and verify TAP IPv4 mDNS responses."""
import hashlib
import http.cookiejar
import json
import os
from pathlib import Path
import queue
import secrets
import socket
import struct
import sys
import subprocess
import tempfile
import threading
import time
import traceback
from urllib.request import build_opener, HTTPCookieProcessor, ProxyHandler, Request
import zipfile

TAP_IP = "192.0.2.10"
LOG = Path("diagnostics").resolve()
ART = Path("build/test-jvm").resolve()
NATIVE_ART = Path("build/test-native").resolve()


def dns_name(data, pos):
    labels = []
    end = None
    visited = set()
    while True:
        if pos in visited or pos >= len(data):
            raise ValueError("Invalid DNS name")
        visited.add(pos)
        size = data[pos]
        pos += 1
        if size == 0:
            return ".".join(labels).lower(), end if end is not None else pos
        if size & 0xc0 == 0xc0:
            if end is None:
                end = pos + 1
            pos = ((size & 0x3f) << 8) | data[pos]
        elif size <= 63:
            labels.append(data[pos:pos+size].decode("ascii", errors="replace"))
            pos += size
        else:
            raise ValueError("Invalid DNS label")


def dns_records(data):
    _, flags, qd, an, ns, ar = struct.unpack_from("!6H", data)
    if not flags & 0x8000:
        return []
    pos = 12
    for _ in range(qd):
        _, pos = dns_name(data, pos)
        pos += 4
    result = []
    for _ in range(an + ns + ar):
        name, pos = dns_name(data, pos)
        typ, cls, ttl, size = struct.unpack_from("!HHIH", data, pos)
        pos += 10
        if pos + size > len(data):
            raise ValueError("Truncated record")
        if ttl and cls & 0x7fff == 1:
            if typ == 1 and size == 4:
                result.append({"type": "A", "name": name, "ip": socket.inet_ntoa(data[pos:pos+4])})
            elif typ == 33 and size >= 7:
                _, _, port = struct.unpack_from("!HHH", data, pos)
                target, _ = dns_name(data, pos + 6)
                result.append({"type": "SRV", "name": name, "target": target, "port": port})
        pos += size
    return result


def read_capture(path, control=None):
    """Decode Ethernet/IPv4/UDP from little-endian Pktmon pcapng."""
    interfaces = []
    records = []
    packets = 0
    control_packets = 0
    captured_frames = 0
    link_types = set()
    with path.open("rb") as f:
        while header := f.read(8):
            typ, length = struct.unpack("<II", header)
            if length < 12 or length > 16 * 1024 * 1024:
                raise ValueError("Invalid pcapng block")
            body = f.read(length - 12)
            if len(body) != length - 12 or f.read(4) != struct.pack("<I", length):
                raise ValueError("Truncated pcapng block")
            if typ == 0x0a0d0d0a:
                if body[:4] != b"\x4d\x3c\x2b\x1a":
                    raise ValueError("Unexpected pcapng byte order")
                interfaces.clear()
            elif typ == 1:
                interfaces.append(struct.unpack_from("<H", body)[0])
            elif typ == 6:
                idx, _, _, caplen, _ = struct.unpack_from("<5I", body)
                captured_frames += 1
                linktype = interfaces[idx]
                link_types.add(linktype)
                frame = body[20:20+caplen]
                # Pktmon may expose Ethernet or raw IP at different stack layers.
                if linktype == 1:
                    if len(frame) < 42 or frame[12:14] != b"\x08\x00":
                        continue
                    ip = frame[14:]
                elif linktype in (101, 228):
                    ip = frame
                else:
                    continue
                if len(ip) < 28:
                    continue
                if ip[0] >> 4 != 4 or ip[9] != 17 or ip[12:16] != socket.inet_aton(TAP_IP) or ip[16:20] != socket.inet_aton("224.0.0.251"):
                    continue
                off = (ip[0] & 15) * 4
                if len(ip) < off + 8:
                    continue
                src, dest, size, _ = struct.unpack_from("!4H", ip, off)
                if dest != 5353 or size < 20 or len(ip) < off + size:
                    continue
                payload = ip[off+8:off+size]
                if control is not None and payload == control:
                    control_packets += 1
                    continue
                if src != 5353:
                    continue
                packets += 1
                try:
                    records.extend(dns_records(payload))
                except (ValueError, IndexError, struct.error):
                    continue
    return {"tap_multicast_packets": packets, "dns_records": records,
            "control_packets": control_packets, "captured_frames": captured_frames,
            "link_types": sorted(link_types)}


def pktmon(*args):
    subprocess.run(["pktmon", *args], check=True)


def send_control(payload):
    """Independent Winsock sender; explicitly select the test adapter, no JmDNS."""
    group = "224.0.0.251"
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM, socket.IPPROTO_UDP) as sender:
        sender.bind((TAP_IP, 0))
        sender.setsockopt(socket.IPPROTO_IP, socket.IP_MULTICAST_IF, socket.inet_aton(TAP_IP))
        sender.setsockopt(socket.IPPROTO_IP, socket.IP_MULTICAST_TTL, 255)
        sender.setsockopt(socket.IPPROTO_IP, socket.IP_MULTICAST_LOOP, 1)
        result = {"source_port": sender.getsockname()[1], "sent": 0}
        for _ in range(3):
            result["sent"] += int(sender.sendto(payload, (group, 5353)) == len(payload))
            time.sleep(0.25)
        return result


def capture_control(result, payload):
    """Repeat the original NIC-only capture, then compare with the wider capture."""
    pktmon("start", "--capture", "--comp", "nics", "--pkt-size", "0",
           "--file-name", str(LOG / "control-nics.etl"), "--file-size", "16")
    try:
        try:
            result["control_nics_send"] = send_control(payload)
        except OSError as error:
            result["control_nics_send"] = {"error": str(error)}
        time.sleep(2)
    finally:
        pktmon("stop")
    pktmon("etl2pcap", str(LOG / "control-nics.etl"), "--out", str(LOG / "control-nics.pcapng"))
    result["control_nics_capture"] = read_capture(LOG / "control-nics.pcapng", payload)
    print("NIC-only control:", json.dumps(result["control_nics_capture"]), flush=True)


def main(result, native=False):
    artifact = NATIVE_ART if native else ART
    if (artifact / "SOURCE_COMMIT").read_text().strip() != os.environ["GITHUB_SHA"]:
        raise RuntimeError("Unexpected artifact commit")
    if native:
        provenance = json.loads((artifact / "BUILD_PROVENANCE.json").read_text(encoding="utf-8"))
        checksums = provenance["sha256"]
        if "edupixel.dll" not in checksums:
            raise RuntimeError("Native DLL missing from build provenance")
        result["native_build_provenance"] = provenance
        entries = checksums.items()
    else:
        entries = ((name.lstrip("*"), digest) for digest, name in
                   (line.split(maxsplit=1) for line in (ART / "SHA256SUMS").read_text().splitlines()))
    for name, digest in entries:
        with (artifact / name).open("rb") as source:
            if hashlib.file_digest(source, "sha256").hexdigest() != digest:
                raise RuntimeError("Artifact checksum mismatch: " + name)
    if not native:
        subprocess.run(["java", "-version"], check=True)
    with tempfile.TemporaryDirectory(prefix="edupixel-mdns-", ignore_cleanup_errors=True) as tmp:
        root = Path(tmp)
        if native:
            command = [sys.executable, "-u", str(Path(__file__).with_name("native_host.py").resolve()),
                       str(artifact), str(root / "data")]
        else:
            with zipfile.ZipFile(ART / "edupixel-public.zip") as z:
                z.extractall(root)
            command = ["java", "-jar", str(ART / "edupixel.jar"),
                       str(root / "data"), str(root / "public"), "0"]
        # Filter to multicast traffic from/to the test TAP IPv4, with no VPN connection.
        pktmon("filter", "remove")
        pktmon("filter", "add", "EduPixelMDNS", "-i", TAP_IP, "224.0.0.251", "-t", "UDP", "-p", "5353")
        # Unique, valid DNS query; never confuse it with an EduPixel announcement.
        label = ("edupixel-control-" + secrets.token_hex(6)).encode("ascii")
        payload = struct.pack("!6H", 0, 0, 1, 0, 0, 0) + bytes([len(label)]) + label + b"\x05local\x00" + struct.pack("!HH", 1, 1)
        result["control_name"] = label.decode() + ".local"
        capture_control(result, payload)
        with (LOG / "pktmon-components.txt").open("w", encoding="utf-8") as log:
            subprocess.run(["pktmon", "list", "--all"], stdout=log, stderr=subprocess.STDOUT, check=True)
        pktmon("start", "--capture", "--comp", "all", "--pkt-size", "0", "--file-name", str(LOG / "mdns.etl"), "--file-size", "16")
        process = None
        reader = None
        try:
            try:
                result["control_all_send"] = send_control(payload)
            except OSError as error:
                result["control_all_send"] = {"error": str(error)}
            env = os.environ.copy()
            env.pop("EDUPIXEL_BIND", None)
            ready = queue.Queue()
            with (LOG / ("native.log" if native else "java.log")).open("w", encoding="utf-8") as log:
                process = subprocess.Popen(
                    command,
                    cwd=root, env=env, stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                    stderr=subprocess.STDOUT, text=True, encoding="utf-8", errors="replace",
                )
                def read():
                    for line in process.stdout:
                        log.write(line)
                        log.flush()
                        print(line.rstrip(), flush=True)
                        if line.startswith("EDUPIXEL_READY:"):
                            ready.put(int(line.split(":")[1]))
                    ready.put(None)
                reader = threading.Thread(target=read, daemon=True)
                reader.start()
                try:
                    port = ready.get(timeout=90)
                    if port is None:
                        raise RuntimeError("EduPixel exited before readiness; see application log")
                    result["port"] = port
                    base = f"http://127.0.0.1:{port}"
                    opener = build_opener(ProxyHandler({}), HTTPCookieProcessor(http.cookiejar.CookieJar()))
                    def api(path, data=None):
                        req = Request(base + path, data=None if data is None else json.dumps(data).encode(),
                                      headers={"Content-Type": "application/json"})
                        with opener.open(req, timeout=10) as resp:
                            return json.load(resp)
                    api("/api/auth/login", {"username": "admin", "password": "admin"})
                    api("/api/auth/password", {"password": secrets.token_urlsafe(24)})
                    for _ in range(15):
                        settings = api("/api/technical-settings")
                        result["settings"] = settings
                        ep = [e for e in settings["mdns_runtime"]["endpoints"] if e["address"] == TAP_IP]
                        if any(e["state"] == "announced" for e in ep):
                            break
                        time.sleep(2)
                    print("mDNS runtime:", json.dumps(settings, ensure_ascii=False))
                    time.sleep(3)
                finally:
                    # Stop capture before shutdown so goodbye packets cannot count as publication.
                    try:
                        with (LOG / "pktmon-counters.txt").open("w", encoding="utf-8") as counters:
                            subprocess.run(["pktmon", "counters"], stdout=counters, stderr=subprocess.STDOUT, check=False)
                        pktmon("stop")
                    finally:
                        if process.poll() is None:
                            process.stdin.close()
                            try:
                                process.wait(timeout=30)
                            except subprocess.TimeoutExpired:
                                process.kill()
                                process.wait()
                        reader.join(timeout=5)
        finally:
            if process is None:
                pktmon("stop")
            elif process.poll() is None:
                process.kill()
                process.wait()
            if (LOG / "mdns.etl").exists():
                pktmon("etl2pcap", str(LOG / "mdns.etl"), "--out", str(LOG / "mdns.pcapng"))
                result.update(read_capture(LOG / "mdns.pcapng", payload))
    settings = result["settings"]
    if not settings["all_interfaces"] or settings["mdns_name"] != "edupixel":
        raise RuntimeError("Unexpected default settings")
    if not any(e["address"] == TAP_IP and e["state"] == "announced" and e["hostname"].lower() == "edupixel.local"
               for e in settings["mdns_runtime"]["endpoints"]):
        raise RuntimeError("JmDNS did not announce edupixel.local on TAP")
    records = result["dns_records"]
    if not any(r["type"] == "A" and r["name"] == "edupixel.local" and r["ip"] == TAP_IP for r in records):
        if result["control_packets"] == 0 and result["control_nics_capture"]["control_packets"] == 0:
            result["status"] = "inconclusive"
            raise RuntimeError("No matching A response; independent multicast control was not captured either")
        raise RuntimeError("Independent capture control worked, but no matching multicast A response captured on TAP")
    if not any(r["type"] == "SRV" and r["name"] == "edupixel._http._tcp.local" and r["target"] == "edupixel.local"
               and r["port"] == result["port"] for r in records):
        raise RuntimeError("No matching multicast HTTP SRV response captured on TAP")


if __name__ == "__main__":
    native = "--native" in sys.argv[1:]
    result = {"mode": "native-x64" if native else "jvm", "status": "failed", "source_commit": os.environ.get("GITHUB_SHA"), "tap_ip": TAP_IP}
    try:
        main(result, native)
        result["status"] = "passed"
    except Exception:
        result["error"] = traceback.format_exc()
        raise
    finally:
        (LOG / "result.json").write_text(json.dumps(result, indent=2, ensure_ascii=False), encoding="utf-8")
        print(json.dumps(result, indent=2, ensure_ascii=False))
