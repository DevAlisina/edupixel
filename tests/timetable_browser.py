"""Exercise the timetable UI against the real Java server and SQLite database."""
import json
import os
from pathlib import Path
import shutil
import sqlite3
import subprocess
import tempfile
import time
from urllib.request import urlopen
from playwright.sync_api import sync_playwright, expect

ROOT = Path(__file__).resolve().parents[1]
ARTIFACT = ROOT / "build" / "timetable-browser"
ARTIFACT.mkdir(parents=True, exist_ok=True)

def main():
    with tempfile.TemporaryDirectory() as tmp:
        path = Path(tmp)
        shutil.copytree(ROOT / "public", path / "public")
        cp = os.pathsep.join([str(ROOT / "build/classes"), str(ROOT / "lib/*")])
        with (ARTIFACT / "server.log").open("w") as log:
            server = subprocess.Popen(["java", "-cp", cp, "Main"], cwd=path, stdout=log, stderr=log)
            try:
                for _ in range(150):
                    try:
                        with urlopen("http://127.0.0.1:8080/api/health", timeout=1):
                            break
                    except OSError:
                        if server.poll() is not None:
                            raise RuntimeError("server exited")
                        time.sleep(.1)
                else:
                    raise RuntimeError("server did not start")
                with sync_playwright() as p:
                    browser = p.chromium.launch()
                    ctx = browser.new_context(base_url="http://127.0.0.1:8080", viewport={"width":1280,"height":800})
                    api = ctx.request
                    def post(url, body):
                        r = api.post("/api/" + url, data=body)
                        assert r.ok, (url, r.status, r.text())
                        return r.json()
                    post("auth/login", {"username":"admin","password":"admin"})
                    post("auth/password", {"password":"timetable-test-password"})
                    with sqlite3.connect(path / "school.db") as db:
                        db.executescript("""
                            INSERT INTO academic_years(id,name,start_date,end_date) VALUES(1,'1406','2027-03-21','2027-12-20');
                            INSERT INTO classes(id,name,grade_level,section_group,academic_year_id) VALUES(1,'Nine A','9','A',1),(2,'Nine B','9','B',1);
                            INSERT INTO teachers(id,full_name) VALUES(1,'Teacher A'),(2,'Teacher B');
                            INSERT INTO subjects(id,name) VALUES(1,'Mathematics');
                        """)
                    draft = api.get("/api/timetables/1").json()["draft"]
                    draft["periods"] = [2,2,2,2,2,2]
                    draft["curriculum"] = [{"grade":"9","subject_id":1,"hours":2}]
                    draft["qualifications"] = [{"teacher_id":t,"subject_id":1,"grade":"9"} for t in (1,2)]
                    draft["entries"] = [{"class_id":1,"subject_id":1,"teacher_id":1,"day":0,"period":0,"locked":True}]
                    post("timetables/1", {"revision":0,"draft":draft})
                    page = ctx.new_page()
                    errors = []
                    page.on("pageerror", lambda error: errors.append(str(error)))
                    try:
                        page.goto("/modern.html#timetable")
                        expect(page.locator("#timetableContent")).to_contain_text("نصاب هفتگی پایه‌ها", timeout=20000)
                        page.locator("#timetableGenerate").click()
                        expect(page.locator("#timetableStatus")).to_contain_text("تمام محدودیت‌های سخت رعایت شده‌اند.", timeout=45000)
                        expect(page.locator("#timetablePublish")).to_be_enabled()
                        expect(page.locator(".ui-matrix")).to_be_visible()
                        page.screenshot(path=str(ARTIFACT / "class-desktop.png"), full_page=True)
                        page.get_by_role("switch", name="برنامه اساتید").click()
                        expect(page.locator(".ui-matrix thead tr")).to_have_count(2)
                        page.screenshot(path=str(ARTIFACT / "staff-desktop.png"), full_page=True)
                        page.get_by_role("switch", name="برنامه صنف‌ها").click()
                        page.locator(".ui-matrix-cell").first.click()
                        expect(page.locator("#timetableEditModal")).to_be_visible()
                        expect(page.get_by_text("قفل زمان مستقل از استاد")).to_be_visible()
                        page.locator("#timetableEditCancel").click()
                        page.on("dialog", lambda dialog: dialog.accept())
                        page.locator("#timetablePublish").click()
                        expect(page.locator("#timetableStatus")).to_contain_text("برنامه زمانی تأیید و اعمال شد.", timeout=15000)
                        # Re-enter the route after publication and render the read-only view.
                        page.reload()
                        page.get_by_role("switch", name="برنامه تأییدشده").click(timeout=15000)
                        expect(page.get_by_role("button", name="چاپ برنامه")).to_be_visible()
                        with ctx.expect_page() as popup:
                            page.get_by_role("button", name="چاپ برنامه").click()
                        printed = popup.value
                        expect(printed.locator("body")).to_have_attribute("data-preview-state", "ready", timeout=15000)
                        expect(printed.locator("#printButton")).to_be_enabled()
                        printed.screenshot(path=str(ARTIFACT / "print-preview.png"))
                        printed.close()
                        page.set_viewport_size({"width":360,"height":800})
                        page.get_by_role("switch", name="برنامه اساتید").click()
                        expect(page.locator(".ui-matrix-scroll")).to_be_visible()
                        assert page.locator(".ui-matrix-scroll").evaluate("(el) => el.scrollWidth > el.clientWidth")
                        page.screenshot(path=str(ARTIFACT / "staff-mobile.png"), full_page=True)
                        assert not errors, errors
                    finally:
                        (ARTIFACT / "browser-errors.json").write_text(json.dumps(errors, ensure_ascii=False))
                        page.close()
                        browser.close()
            finally:
                server.terminate()
                server.wait(timeout=10)
    print("PASS timetable UI, generation, editing, publication, printing and mobile scrolling")

if __name__ == "__main__":
    main()
