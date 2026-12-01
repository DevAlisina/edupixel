"""Test the exact distributable JAR, including SQLite and the public assets."""
import json
from http.cookiejar import CookieJar
from pathlib import Path
import queue
import sqlite3
import subprocess
import sys
import tempfile
import threading
from urllib.error import HTTPError
from urllib.request import HTTPCookieProcessor, Request, build_opener, urlopen
import zipfile


def test_enrollment_remarks(base):
    client = build_opener(HTTPCookieProcessor(CookieJar()))

    def request(path, method="GET", payload=None, status=200):
        body = None if payload is None else json.dumps(payload).encode("utf-8")
        req = Request(base + "/api/" + path, data=body, method=method,
                      headers={"Content-Type": "application/json"})
        try:
            with client.open(req, timeout=10) as response:
                assert response.status == status, response.status
                return json.load(response)
        except HTTPError as error:
            assert error.code == status, (error.code, error.read())
            return None

    request("auth/login", "POST", {"username": "admin", "password": "admin"})
    request("auth/password", "POST", {"password": "Smoke-test-remarks-123"})
    year = request("academic-years", "POST", {
        "name": "Test year", "start_date": "2026-03-21", "end_date": "2026-12-20",
    }, 201)
    classroom = request("classes", "POST", {
        "name": "Test class", "grade_level": "12", "section_group": "A",
        "academic_year_id": year["id"],
    }, 201)
    student = request("students", "POST", {
        "first_name": "Test", "father_name": "Parent", "asas_number": "99999",
    }, 201)
    enrollment = request("enrollments", "POST", {
        "membership_id": student["membership_id"], "class_id": classroom["id"],
    }, 201)
    assert (enrollment["term1_remarks"], enrollment["term2_remarks"]) == ("", "")
    path = f'enrollments/{enrollment["id"]}'
    first, second = "ملاحظه نخست", "ملاحظه دوم"
    updated = request(path, "PATCH", {"term1_remarks": first, "term2_remarks": second})
    assert (updated["term1_remarks"], updated["term2_remarks"]) == (first, second)
    request(path, "PATCH", {"term1_remarks": "x" * 121}, 400)
    request(path, "PATCH", {"term2_remarks": 123}, 400)
    request(path, "PATCH", {"term2_remarks": "line\nline"}, 400)
    report = request(f'classes/{classroom["id"]}/reports?term=TERM_2&layout=three-years')
    row = report["enrollments"][0]
    assert (row["term1_remarks"], row["term2_remarks"]) == (first, second)
    request(path, "PATCH", {"term2_remarks": None})
    row = request(path)
    assert (row["term1_remarks"], row["term2_remarks"]) == (first, "")
    request(path + "/status", "PATCH", {"term1_remarks": "ignored"})
    assert request(path)["term1_remarks"] == first
    student2 = request("students", "POST", {
        "first_name": "Another", "father_name": "Parent", "asas_number": "99998",
    }, 201)
    created = request("enrollments", "POST", {
        "membership_id": student2["membership_id"], "class_id": classroom["id"], "term2_remarks": second,
    }, 201)
    assert (created["term1_remarks"], created["term2_remarks"]) == ("", second)
    print("Optional enrollment remarks, separation, validation, clearing and report payload verified.")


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
            with urlopen(base + "/branding/edupixel.png", timeout=10) as response:
                assert response.headers.get_content_type() == "image/png"
                assert response.read(8) == b"\x89PNG\r\n\x1a\n"
            with urlopen(base + "/api/auth/school-name", timeout=10) as response:
                school = json.load(response)
                assert set(school) == {"school_name"} and school["school_name"]
            try:
                urlopen(base + "/api/school-settings", timeout=10)
                raise AssertionError("School settings must remain authenticated")
            except HTTPError as error:
                assert error.code == 401
            test_enrollment_remarks(base)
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
