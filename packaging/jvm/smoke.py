"""Test the exact distributable JAR, including SQLite and the public assets."""
import json
from pathlib import Path
import queue
import sqlite3
import subprocess
import sys
import tempfile
import threading
from urllib.request import urlopen
import zipfile


def main():
    jar, assets = (Path(p).resolve() for p in sys.argv[1:])
    with tempfile.TemporaryDirectory(prefix="edupixel-jvm-") as directory:
        root = Path(directory)
        with zipfile.ZipFile(assets) as archive:
            archive.extractall(root)
        data = root / "data"
        process = subprocess.Popen(
            ["java", "-jar", str(jar), str(data), str(root / "public"), "0"],
            stdin=subprocess.PIPE, stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT, text=True, encoding="utf-8", errors="replace",
            cwd=root,
        )
        ready = queue.Queue()

        def read_output():
            for line in process.stdout:
                print(line.rstrip(), flush=True)
                if line.startswith("EDUPIXEL_READY:"):
                    ready.put(line.strip().split(":", 1)[1])
            ready.put(None)

        reader = threading.Thread(target=read_output, daemon=True)
        reader.start()
        try:
            port = ready.get(timeout=90)
            if port is None:
                raise RuntimeError("Server exited before readiness")
            base = f"http://127.0.0.1:{int(port)}"
            with urlopen(base + "/api/health", timeout=10) as response:
                assert json.load(response) == {"status": "ok", "db": "sqlite"}
            with urlopen(base + "/login.html", timeout=10) as response:
                assert response.status == 200 and len(response.read()) > 100
            process.stdin.close()
            if process.wait(timeout=40) != 0:
                raise RuntimeError("Server shutdown failed")
            assert (data / "school.db").is_file()
            with sqlite3.connect(data / "school.db") as db:
                assert db.execute("PRAGMA integrity_check").fetchone()[0] == "ok"
            print("Packaged JAR, HTTP, SQLite and graceful shutdown verified.")
        finally:
            if process.poll() is None:
                process.kill()
                process.wait()
            reader.join(timeout=2)


if __name__ == "__main__":
    main()
