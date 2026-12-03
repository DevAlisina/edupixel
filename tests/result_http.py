"""Run from any directory with Java and the project's compiled classes available."""
import http.client
from http.cookiejar import CookieJar
import json
import os
from pathlib import Path
import sqlite3
import shutil
import subprocess
import sys
import tempfile
import time
from urllib.error import HTTPError
from urllib.request import Request, build_opener, HTTPCookieProcessor

PROJECT = Path(__file__).resolve().parents[1]
COOKIES = CookieJar()
CLIENT = build_opener(HTTPCookieProcessor(COOKIES))


def request(path, method="GET", body=None, client=CLIENT):
    data = None if body is None else json.dumps(body).encode()
    req = Request("http://127.0.0.1:8080/api/" + path, data=data, method=method,
                  headers={"Content-Type": "application/json"})
    try:
        response = client.open(req, timeout=5)
    except HTTPError as error:
        response = error
    with response:
        assert response.headers.get_content_type() == "application/json"
        return response.code, json.load(response)


def run_cases(db, examples):
    db.executescript("""
        INSERT INTO academic_years(id,name,start_date,end_date) VALUES (1,'Test','2025-01-01','2025-12-31');
        INSERT INTO classes(id,name,grade_level,section_group,academic_year_id,deprivation_days,term1_deprivation_days)
            VALUES (1,'Test','3','A',1,7,28), (2,'Empty','3','B',1,56,28);
        INSERT INTO students(id,first_name,father_name) VALUES (1,'Test','Test');
        INSERT INTO student_memberships(id,student_id,asas_number) VALUES (1,1,'1');
        INSERT INTO enrollments(id,membership_id,class_id) VALUES (1,1,1), (2,1,2);
    """)
    for subject_id, name in enumerate(("ریاضی", "دری", "علوم", "هنر", "تاریخ", "ورزش"), 1):
        db.execute("INSERT INTO subjects(id,name) VALUES (?,?)", (subject_id, name))
        db.execute("INSERT INTO class_subjects(id,class_id,subject_id,sort_order) VALUES (?,1,?,?)",
                   (subject_id, subject_id, 1 if subject_id != 6 else 0))
    db.commit()

    def result():
        db.commit()
        code, response = request("enrollments/1/result")
        assert code == 200, response
        return response

    def enroll(**changes):
        # Restore legacy unconfigured attendance fixtures before the API exercises them.
        # Drop and restore the guard inside the same transaction so requests always see it.
        db.execute("SAVEPOINT legacy_fixture")
        guards = []
        for term in ("term1", "term2"):
            changed_counts = any(f"{term}_{key}" in changes for key in ("present", "absent", "sick", "leave"))
            if changed_counts and db.execute(
                f"SELECT {term}_instructional_days FROM classes WHERE id=1"
            ).fetchone()[0] is None:
                name = f"attendance_{term}_UPDATE"
                guards.append(db.execute("SELECT sql FROM sqlite_schema WHERE name=?", (name,)).fetchone()[0])
                db.execute(f"DROP TRIGGER {name}")
        for key, value in changes.items():
            db.execute(f"UPDATE enrollments SET {key}=? WHERE id=1", (value,))
        for sql in guards:
            db.execute(sql)
        db.execute("RELEASE legacy_fixture")

    def scores(first, second=()):
        db.execute("DELETE FROM grades WHERE term='TERM_2'")
        db.execute("DELETE FROM grades WHERE term='TERM_1'")
        for term, values in (("TERM_1", first), ("TERM_2", second)):
            for subject_id, score in enumerate(values, 1):
                db.execute("INSERT INTO grades(class_subject_id,enrollment_id,class_id,score,term)"
                           " VALUES (?,1,1,?,?)", (subject_id, score, term))

    def expect(response, code, letter):
        assert response["summary"]["result_code"] == code, response
        assert response["summary"]["letter_grade_code"] == letter, response

    def sample(name, response):
        if examples:
            (examples / name).write_text(json.dumps(response, ensure_ascii=False, indent=2) + "\n",
                                         encoding="utf-8")

    assert "instructional_days" not in request("classes/1")[1]
    code, created = request("classes", "POST", {
        "name": "New class", "grade_level": "3", "section_group": "C",
        "academic_year_id": 1, "deprivation_days": 9, "term1_instructional_days": 60,
    })
    assert code == 201 and created["term1_instructional_days"] == 60 and "instructional_days" not in created
    class_path = f"classes/{created['id']}"
    assert created["term1_deprivation_days"] is None and created["term2_instructional_days"] is None
    code, blank_class = request("classes", "POST", {"name":"Unconfigured", "grade_level":"3", "section_group":"D", "academic_year_id":1})
    assert code == 201 and all(blank_class[key] is None for key in ("term1_instructional_days", "term2_instructional_days", "term1_deprivation_days", "deprivation_days"))
    assert request(f"classes/{blank_class['id']}", "DELETE")[0] == 200
    assert request(class_path, "PATCH", {"deprivation_days": 10, "term1_deprivation_days": 12})[1]["term1_instructional_days"] == 60
    assert request(class_path)[1]["term1_deprivation_days"] == 12
    for field in ("term1_deprivation_days", "deprivation_days"):
        for invalid in (-1, 1.5, "invalid"):
            assert request(class_path, "PATCH", {field: invalid})[0] == 400
        assert request(class_path, "PATCH", {field: 0})[1][field] == 0
        assert request(class_path, "PATCH", {field: None})[1][field] is None
    for invalid in (-1, 1.5, "invalid"):
        assert request(class_path, "PATCH", {"term1_instructional_days": invalid})[0] == 400
    assert request(class_path, "PUT", {"term1_instructional_days": 0})[1]["term1_instructional_days"] == 0
    assert request(class_path, "PATCH", {"term1_instructional_days": None})[1]["term1_instructional_days"] is None
    assert request(class_path, "PATCH", {"term1_instructional_days": 2.5})[0] == 400
    assert request(class_path, "PATCH", {"term1_instructional_days": 60, "term2_instructional_days": 0})[0] == 200
    registration = {"class_id": created["id"], "membership_id": 1, "term1_present": 61}
    assert request("enrollments", "POST", registration)[0] == 400
    code, recorded = request("enrollments", "POST", {**registration, "term1_present": 60})
    assert code == 201 and recorded["term1_present"] == 60
    assert request(f"enrollments/{recorded['id']}", "DELETE")[0] == 200

    assert request("enrollments/999/result")[0] == 404
    assert request("enrollments/1/result", "POST")[0] == 405
    assert request("enrollments/1")[0] == 200
    code, empty_class = request("enrollments/2/result")
    assert code == 200 and empty_class["subjects"] == [] and empty_class["summary"]["subject_count"] == 0

    empty = result()
    assert empty["period"] == "TERM_1" and empty["term_2"] is None
    assert empty["summary"]["total_score"] is None and empty["summary"]["average_score"] is None
    expect(empty, None, None)
    assert [row["subject_id"] for row in empty["subjects"]] == [6, 1, 2, 3, 4, 5]
    assert all(s["term1_score"] is None and s["term2_score"] is None and s["final_score"] is None
               for s in empty["subjects"])
    enroll(term1_absent=7)
    expect(result(), None, None)
    enroll(term1_absent=0)

    scores([0])
    zero = result()
    assert zero["summary"]["graded_subject_count"] == 1
    assert zero["summary"]["total_score"] == zero["summary"]["average_score"] == 0
    assert zero["subjects"][1]["term1_score"] == 0
    expect(zero, None, "E")
    enroll(term1_status="EXCUSED")
    expect(result(), "EXCUSED", "E")
    enroll(term1_status="SUCCESSFUL", term2_status="REGISTERED")
    assert result()["period"] == "TERM_1"
    enroll(term2_status=None)
    for value, letter in ((36, "A"), (30, "B"), (24, "C"), (20, "D"), (19.99, "E")):
        scores([value])
        expect(result(), "SUCCESSFUL", letter)
    scores([15, 40])
    expect(result(), "SUCCESSFUL", "E")
    scores([36, 30])
    term1 = result()
    assert term1["summary"]["score_scale"] == 40 and term1["term_2"] is None
    sample("term-1.json", term1)

    grades = {"enrollment_id": 1, "class_subject_id": 3, "term": "TERM_2", "score": 0}
    assert request("grades", "POST", grades)[0] == 400
    grades["class_subject_id"] = 1
    assert request("grades", "POST", grades)[0] == 201
    annual_zero = result()
    assert annual_zero["period"] == "ANNUAL" and annual_zero["term_2"]["average_score"] == 0
    assert annual_zero["subjects"][1]["final_score"] == 36
    assert annual_zero["subjects"][2]["final_score"] is None

    enroll(term1_status="REGISTERED", term2_present=10, term2_absent=8)
    pending = result()
    assert pending["period"] == "TERM_1" and pending["term_2"] is None
    assert all(s["term2_score"] is None and s["final_score"] is None for s in pending["subjects"])
    expect(pending, None, "B")
    enroll(term1_status="SUCCESSFUL", term2_present=0, term2_absent=0)
    assert result()["subjects"][1]["term2_score"] == 0

    for value, letter in ((90, "A"), (75, "B"), (60, "C"), (50, "D"), (49.99, "E")):
        scores([40], [value - 40])
        expect(result(), None, letter)
    scores([16, 30], [23.75, 30.25])
    annual = result()
    assert annual["summary"]["average_score"] == 50 and annual["summary"]["score_scale"] == 100
    assert annual["summary"]["total_score"] == 100 and annual["summary"]["graded_subject_count"] == 2
    assert annual["subjects"][1]["final_score"] == 39.75 and annual["subjects"][2]["final_score"] == 60.25
    assert annual["term_2"]["score_scale"] == 60 and annual["term_2"]["total_score"] == 54
    expect(annual, None, "E")
    sample("annual.json", annual)

    for low_count in (1, 2, 3, 4):
        scores([20] * low_count + [40] * 2, [19] * low_count + [60] * 2)
        response = result()
        assert response["summary"]["average_score"] > 50
        expect(response, None, "E")

    scores([40], [50])
    enroll(term1_absent=3, term2_absent=3, term2_sick=10, term2_leave=10)
    expect(result(), None, "A")
    enroll(term2_status="TRANSFERRED_OUT")
    expect(result(), "TRANSFERRED_OUT", "A")
    enroll(term2_status="EXCUSED")
    expect(result(), "EXCUSED", "A")
    enroll(term2_absent=4)
    expect(result(), "EXCUSED", "A")  # Reading a report never derives deprivation.
    enroll(term2_status="REGISTERED")
    expect(result(), None, "A")
    assert request("enrollments/1/status", "PATCH", {"term2_status": "DEPRIVED"})[0] == 400

    scores([])
    enroll(term1_absent=0, term2_absent=0, term2_sick=0, term2_leave=0, term2_status=None)
    assert result()["period"] == "TERM_1"
    enroll(term2_present=1)
    annual_empty = result()
    assert annual_empty["period"] == "ANNUAL" and annual_empty["term_2"]["total_score"] is None
    expect(annual_empty, None, None)
    enroll(term1_status="REGISTERED")
    incomplete = result()
    assert incomplete["period"] == "TERM_1" and incomplete["term_2"] is None
    expect(incomplete, None, None)
    enroll(term1_status="SUCCESSFUL", term2_present=0, term2_status="TRANSFERRED_OUT")
    assert result()["period"] == "ANNUAL"
    expect(result(), "TRANSFERRED_OUT", None)
    enroll(term2_status="EXCUSED")
    assert result()["period"] == "ANNUAL"
    expect(result(), "EXCUSED", None)


    scores(())
    db.commit()

    def save_batch(term, scores):
        return request("grades/batch", "POST", {
            "enrollment_id": 1, "term": term, "scores": scores,
        })

    status, batch = save_batch("TERM_1", {"1": 0})
    assert status == 200 and batch["saved"] == 1
    assert save_batch("TERM_2", {"1": 60, "2": 45})[0] == 409
    assert request("grades?enrollment_id=1&term=TERM_2") == (200, [])

    status, batch = save_batch("TERM_1", {"1": 39.5, "2": 40})
    assert status == 200 and batch["saved"] == 2
    status, batch = save_batch("TERM_2", {"1": 60, "2": 0})
    assert status == 200 and batch["saved"] == 2
    assert save_batch("TERM_2", {"1": 50, "2": 61})[0] == 400
    _, saved = request("grades?enrollment_id=1")
    assert {(g["class_subject_id"], g["term"]): g["score"] for g in saved} == {
        (1, "TERM_1"): 39.5, (2, "TERM_1"): 40,
        (1, "TERM_2"): 60, (2, "TERM_2"): 0,
    }


    attendance = {"term": "TERM_1", "present": 90, "absent": 3, "sick": 1, "leave": 2}
    annual_attendance = {**attendance, "term": "TERM_2", "present": 80, "absent": 4}
    path = "enrollments/1/attendance"
    assert request("enrollments/1/status", "PATCH", {"term1_status": "REGISTERED", "term2_status": None})[0] == 200
    assert request(path, "PATCH", annual_attendance)[0] == 409
    assert request("enrollments/1", "PATCH", {"term2_absent": 9})[0] == 400
    assert request(path, "PATCH", {**attendance, "absent": 1.5})[0] == 400
    assert request(path, "PATCH", {**attendance, "leave": -1})[0] == 400
    assert request(path, "PATCH", attendance)[0] == 400
    assert request(path, "PATCH", {**attendance, "exception": True})[0] == 400
    try:
        db.execute("UPDATE enrollments SET term1_present = 90 WHERE id = 1")
    except sqlite3.IntegrityError:
        db.rollback()
    else:
        raise AssertionError("SQLite accepted attendance without configured instructional days")
    assert request("classes/1", "PATCH", {"term1_instructional_days": 96, "term2_instructional_days": 87})[0] == 200
    for wrong in (89, 91):
        assert request(path, "PATCH", {**attendance, "present": wrong})[0] == 400
    assert request("enrollments/1", "PATCH", {"term1_present": 1.5})[0] == 400
    status, saved = request(path, "PATCH", attendance)
    assert status == 200 and saved["term1_present"] == 90 and saved["term1_absent"] == 3
    assert request("enrollments/1/status", "PATCH", {"term1_status": "SUCCESSFUL"})[0] == 400
    status, saved = request("enrollments/1/status", "PATCH", {"term1_status": "ABSENT"})
    assert status == 200 and saved["term1_present"] == 90
    # Both administrative first-term choices survive finalization and reports.
    status_path = "enrollments/1/status"
    finalize_path = "enrollments/1/result/finalize"
    for manual in ("ABSENT", "TRANSFERRED_OUT"):
        assert request(status_path, "PATCH", {"term1_status": manual})[0] == 200
        decision = request(finalize_path, "POST", {"term": "TERM_1"})[1]
        assert decision["status"] == "administrative" and decision["result_code"] == manual
        assert request("enrollments/1/result")[1]["term_1"]["result_code"] == manual
    assert request(status_path, "PATCH", {"term2_status": "TRANSFERRED_OUT"})[0] == 200
    assert request(finalize_path, "POST", {"term": "TERM_2"})[1]["result_code"] == "TRANSFERRED_OUT"
    # Both statuses remain distinct in individual reports; only the printed counts group them.
    assert request(status_path, "PATCH", {"term1_status": "ABSENT", "term2_status": None})[0] == 200
    assert request(status_path, "PATCH", {"term1_status": "EXCUSED"})[0] == 400
    status, saved = request(path, "PATCH", annual_attendance)
    assert status == 200 and saved["term2_absent"] == 4 and saved["term1_absent"] == 3
    assert result()["summary"]["result_code"] is None
    assert request("enrollments/1/result/finalize", "POST", {"term": "TERM_2"})[1]["reason"] == "MISSING_GRADES"
    assert request("enrollments/1", "PATCH", {"term1_present": 91})[0] == 400
    assert request("classes/1", "PATCH", {"term1_instructional_days": 97})[0] == 409
    try:
        db.execute("UPDATE enrollments SET term1_present = 91 WHERE id = 1")
    except sqlite3.IntegrityError:
        db.rollback()
    else:
        raise AssertionError("SQLite accepted mismatched attendance")
    assert db.execute("SELECT term1_present FROM enrollments WHERE id = 1").fetchone()[0] == 90



    # Complete inputs stay pending until explicitly finalized. Explicit zero counts as recorded.
    scores(())
    db.execute("""
        UPDATE enrollments SET term1_status='REGISTERED', term2_status=NULL,
            term1_attendance_mask=0, term2_attendance_mask=0, term1_present=0, term1_absent=0,
            term1_sick=0, term1_leave=0, term2_present=0, term2_absent=0, term2_sick=0, term2_leave=0 WHERE id=1
    """)
    db.execute("UPDATE classes SET term1_instructional_days=0 WHERE id=1")
    db.execute("INSERT INTO students(id, first_name, father_name) VALUES(2,'Second','Test')")
    db.execute("INSERT INTO student_memberships(id,student_id,asas_number) VALUES (2,2,'2')")
    db.execute("INSERT INTO enrollments(id,membership_id,class_id) VALUES (3,2,1)")
    db.commit()
    all_subjects = {str(i): 40 for i in range(1, 7)}
    finalize = "enrollments/1/result/finalize"
    bulk = "classes/1/results/finalize"
    assert request(finalize, "POST", {"term": "TERM_2"})[1]["reason"] == "TERM_1_PENDING"
    assert request(path, "PATCH", {**attendance, "present": 0, "absent": 0, "sick": 0, "leave": 0})[1]["term1_status"] == "REGISTERED"
    assert save_batch("TERM_1", {"1": 40})[1]["enrollment"]["term1_status"] == "REGISTERED"
    status, saved = save_batch("TERM_1", all_subjects)
    assert status == 200 and saved["enrollment"]["term1_status"] == "REGISTERED"
    assert saved["enrollment"]["term2_status"] is None
    assert result()["summary"]["result_code"] is None
    report = request("classes/1/reports?term=TERM_1")[1]["enrollments"]
    assert next(row for row in report if row["id"] == 1)["report"]["summary"]["result_code"] is None
    assert request("enrollments/1", "PATCH", {"term1_present": 0})[1]["term1_status"] == "REGISTERED"
    grade = request("grades?enrollment_id=1&term=TERM_1")[1][0]
    assert request(f"grades/{grade['id']}", "PATCH", {"score": 40})[0] == 200
    assert request("enrollments/1")[1]["term1_status"] == "REGISTERED"
    assert request("classes/1", "PATCH", {"term1_deprivation_days": None})[0] == 200
    assert request(finalize, "POST", {"term": "TERM_1"})[1]["reason"] == "MISSING_TERM_1_DEPRIVATION_DAYS"
    assert request("classes/1", "PATCH", {"term1_deprivation_days": 28})[0] == 200
    assert request(finalize, "POST", {"term": "TERM_1"})[1]["result_code"] == "SUCCESSFUL"
    assert request("enrollments/1")[1]["term2_status"] == "REGISTERED"
    assert request(finalize, "POST", {"term": "TERM_1"})[1]["status"] == "already_finalized"
    scores(())
    db.commit()
    assert request(finalize, "POST", {"term":"TERM_1"})[1]["result_code"] == "EXCUSED"
    exceptional = {"enrollment_id": 1, "term": "TERM_2", "annual_exception": True,
                   "scores": {key: 95 for key in all_subjects}}
    assert request("grades/batch", "POST", exceptional)[0] == 200
    att = {**annual_attendance, "present": 120, "absent": 0, "exception": True}
    assert request(path, "PATCH", att)[0] == 200
    assert request(path, "PATCH", {**att, "exception": False})[0] == 400
    assert request("classes/1", "PATCH", {"deprivation_days": None})[0] == 200
    assert request(finalize, "POST", {"term":"TERM_2"})[1]["reason"] == "MISSING_TERM_2_DEPRIVATION_DAYS"
    assert request("classes/1", "PATCH", {"deprivation_days": 7})[0] == 200
    assert request(finalize, "POST", {"term":"TERM_2"})[1]["result_code"] == "PROMOTED"
    assert result()["summary"]["average_score"] == 95 and result()["term_2"]["score_scale"] == 100
    assert all(s["term1_score"] is None and s["final_score"] == 95 for s in result()["subjects"])
    assert save_batch("TERM_1", {"1": 0})[0] >= 400
    scores(())
    db.execute("UPDATE enrollments SET annual_exception=0,term2_status='REGISTERED',term2_attendance_exception=0,term2_attendance_mask=0,term2_present=0,term2_absent=0,term2_sick=0,term2_leave=0 WHERE id=1")
    db.commit()
    assert save_batch("TERM_1", {"1":0})[0] == 200
    assert request(finalize, "POST", {"term":"TERM_1"})[1]["reason"] == "MISSING_GRADES"
    assert save_batch("TERM_1", all_subjects)[0] == 200
    assert request(finalize, "POST", {"term":"TERM_1"})[1]["result_code"] == "SUCCESSFUL"
    exams = {key: 60 for key in all_subjects}
    assert save_batch("TERM_2", exams)[1]["enrollment"]["term2_status"] == "REGISTERED"
    assert request(finalize, "POST", {"term": "TERM_2"})[1]["reason"] == "MISSING_ATTENDANCE"
    db.execute("UPDATE classes SET term2_instructional_days=NULL WHERE id=1")
    enroll(term2_present=80, term2_absent=4, term2_sick=1, term2_leave=2)
    db.commit()
    assert request(finalize, "POST", {"term": "TERM_2"})[1]["reason"] == "MISSING_TERM_2_INSTRUCTIONAL_DAYS"
    db.execute("UPDATE classes SET term2_instructional_days=87 WHERE id=1")
    db.commit()
    status, saved = request(path, "PATCH", {**annual_attendance, "absent": 7, "present": 77})
    assert status == 200 and saved["term2_status"] == "REGISTERED"
    assert saved["term1_status"] == "SUCCESSFUL"
    assert result()["summary"]["result_code"] is None
    assert request(finalize, "POST", {"term": "TERM_2"})[1]["result_code"] == "DEPRIVED"
    db.execute("DELETE FROM grades WHERE enrollment_id=1 AND term='TERM_2'")
    db.commit()
    assert request(finalize, "POST", {"term":"TERM_2"})[1]["result_code"] == "DEPRIVED"
    assert save_batch("TERM_2", exams)[0] == 200
    assert request(finalize, "POST", {"term":"TERM_2"})[1]["result_code"] == "DEPRIVED"
    assert result()["summary"]["result_code"] == "DEPRIVED"
    report = request("classes/1/reports?term=TERM_2")[1]["enrollments"]
    assert next(row for row in report if row["id"] == 1)["report"]["summary"]["result_code"] == "DEPRIVED"
    assert request(path, "PATCH", {**annual_attendance, "absent": 0, "present": 84})[1]["term2_status"] == "DEPRIVED"
    assert result()["summary"]["result_code"] == "DEPRIVED"
    assert request(finalize, "POST", {"term": "TERM_2"})[1]["result_code"] == "PROMOTED"
    assert save_batch("TERM_1", {key: 39 for key in all_subjects})[0] == 200
    assert result()["term_1_needs_review"] and result()["term_2_needs_review"]
    assert request(finalize, "POST", {"term": "TERM_2"})[1]["reason"] == "TERM_1_PENDING"
    assert request(finalize, "POST", {"term": "TERM_1"})[1]["status"] == "finalized"
    assert not result()["term_1_needs_review"]
    for low_count, expected in ((1, "CONDITIONAL"), (4, "REPEAT_CLASS")):
        status, saved = save_batch("TERM_2", {key: 0 if int(key) <= low_count else 60 for key in all_subjects})
        assert status == 200 and saved["enrollment"]["term2_status"] != expected
        assert request(finalize, "POST", {"term": "TERM_2"})[1]["result_code"] == expected
    assert save_batch("TERM_2", exams)[1]["enrollment"]["term2_status"] == "REPEAT_CLASS"
    assert request(finalize, "POST", {"term": "TERM_2"})[1]["result_code"] == "PROMOTED"

    # A first-term threshold is independent of the annual threshold and blocks annual processing.
    assert request(path, "PATCH", {**attendance, "present": 0, "absent": 3, "sick": 0, "leave": 0, "exception": True})[0] == 200
    assert request("classes/1", "PATCH", {"term1_deprivation_days": 3})[0] == 200
    assert result()["term_1_needs_review"]
    assert request(finalize, "POST", {"term": "TERM_1"})[1]["result_code"] == "DEPRIVED"
    assert request("enrollments/1")[1]["term2_status"] is None
    assert request(finalize, "POST", {"term": "TERM_1"})[1]["status"] == "already_finalized"
    assert request(finalize, "POST", {"term": "TERM_2"})[1]["status"] == "administrative"
    assert request(bulk, "POST", {"term": "TERM_2"})[1]["outcomes"][0]["status"] == "administrative"
    assert request("enrollments/1/status", "PATCH", {"term2_status": "REGISTERED"})[0] == 400
    assert request(path, "PATCH", annual_attendance)[0] == 409
    assert save_batch("TERM_2", exams)[0] >= 400
    assert request("enrollments/1/result")[1]["summary"]["result_code"] == "DEPRIVED"
    assert next(row for row in request("classes/1/reports?term=TERM_2")[1]["enrollments"] if row["id"] == 1)["report"]["summary"]["result_code"] is None
    scores(())
    db.commit()
    assert request(finalize, "POST", {"term": "TERM_1"})[1]["result_code"] == "DEPRIVED"
    assert request("classes/1", "PATCH", {"term1_deprivation_days": 28})[0] == 200
    assert request(path, "PATCH", {**attendance, "present": 0, "absent": 0, "sick": 0, "leave": 0, "exception": False})[0] == 200
    assert request(finalize, "POST", {"term": "TERM_1"})[1]["result_code"] == "EXCUSED"
    assert request("enrollments/1")[1]["term2_status"] == "REGISTERED"
    assert save_batch("TERM_1", all_subjects)[0] == 200
    assert request(finalize, "POST", {"term": "TERM_1"})[1]["result_code"] == "SUCCESSFUL"
    assert save_batch("TERM_2", exams)[0] == 200

    # Existing complete records can be finalized in bulk; an incomplete record stays untouched.
    enroll(term2_status=None, term1_status="REGISTERED")
    db.commit()
    status, batch = request(bulk, "POST", {"term": "TERM_1"})
    assert status == 200
    assert [(row["enrollment_id"], row["status"]) for row in batch["outcomes"]] == [
        (1, "finalized"), (3, "incomplete"),
    ]
    assert request("enrollments/1")[1]["term2_status"] == "REGISTERED"
    status, batch = request(bulk, "POST", {"term": "TERM_2"})
    assert status == 200 and [row["status"] for row in batch["outcomes"]] == ["finalized", "incomplete"]
    assert request("enrollments/3")[1]["term1_status"] == "REGISTERED"
    assert request("classes/999/results/finalize", "POST", {"term": "TERM_1"})[0] == 404


    # The individual finalization button must accept earlier positive attendance without stored flags.
    db.execute("UPDATE enrollments SET term1_attendance_mask=0 WHERE id=1")
    db.execute("UPDATE classes SET term1_instructional_days=NULL, term2_instructional_days=87 WHERE id=1")
    enroll(term2_status=None, term1_status="REGISTERED", term1_attendance_mask=0,
           term1_present=80, term1_absent=2, term1_sick=1, term1_leave=0)
    db.commit()
    status, incomplete = request(finalize, "POST", {"term": "TERM_1"})
    assert status == 409 and incomplete["reason"] == "MISSING_TERM_1_INSTRUCTIONAL_DAYS"
    assert request("classes/1", "PATCH", {"term1_instructional_days": 84})[0] == 200
    status, incomplete = request(finalize, "POST", {"term": "TERM_1"})
    assert status == 409 and incomplete["reason"] == "MISSING_ATTENDANCE"
    assert "چهار و نیم ماهه (رخصت)" in incomplete["error"] and "سالانه" not in incomplete["error"]
    enroll(term1_leave=1)
    db.commit()
    status, finalized = request(finalize, "POST", {"term": "TERM_1"})
    assert status == 200 and finalized["status"] == "finalized"
    # Clear this fixture before the access tests use a different class-day total.
    db.execute("UPDATE enrollments SET term1_attendance_mask=0,term1_present=0,term1_absent=0,term1_sick=0,term1_leave=0 WHERE id=1")


    db.executescript("""
        INSERT INTO teachers(id, full_name) VALUES (1, 'Subject teacher'), (2, 'Homeroom teacher');
        UPDATE class_subjects SET teacher_id=1 WHERE id=1;
        UPDATE classes SET homeroom_teacher_id=2 WHERE id=1;
        UPDATE enrollments SET term1_status='REGISTERED', term2_status=NULL WHERE id=1;
    """)
    db.commit()
    assert request("classes/1/reports")[0] == 400
    assert request("classes/1/reports?term=invalid")[0] == 400
    assert request("classes/999/reports?term=TERM_1")[0] == 404
    for term in ("TERM_1", "TERM_2"):
        status, class_report = request(f"classes/1/reports?term={term}")
        assert status == 200 and class_report["term"] == term
        assert class_report["classroom"]["homeroom_teacher_name"] == "Homeroom teacher"
        assert next(s for s in class_report["subjects"] if s["subject_id"] == 1)["teacher_name"] == "Subject teacher"
        reports = {en["id"]: en["report"] for en in class_report["enrollments"]}
        record = next(s for s in reports[1]["subjects"] if s["subject_id"] == 1)
        assert record["term2_score"] == (60 if term == "TERM_2" else None)
        assert reports[3]["summary"]["total_score"] is None
    assert request("enrollments/1/result")[1]["period"] == "TERM_1"
    assert request("classes/2/reports?term=TERM_2")[1]["subjects"] == []


    # Class signatories are independent; only the principal belongs to school settings.
    settings = request("school-settings")[1]
    staff = {
        "committee_member_1": "عضو اول", "committee_member_2": "عضو دوم",
        "committee_member_3": "عضو سوم", "head_teacher": "سرمعلم",
        "academic_director": "مدیر تدریسی",
    }
    required = {key: settings[key] for key in ("school_name", "province", "education_office")}
    status, saved = request("school-settings", "PUT", {**required, "principal": " آمر مکتب "})
    assert status == 200 and saved["principal"] == "آمر مکتب"
    assert all(key not in saved for key in staff)
    assert request("school-settings", "PUT", required)[1] == saved
    assert request("school-settings", "PUT", {**required, "principal": "name\nsecond line"})[0] == 400
    assert request("classes/1", "PATCH", staff)[0] == 200
    assert request("classes/2", "PATCH", {"head_teacher": "سرمعلم دوم"})[0] == 200
    for term in ("TERM_1", "TERM_2"):
        first = request(f"classes/1/reports?term={term}")[1]
        second = request(f"classes/2/reports?term={term}")[1]
        assert all(first["classroom"][key] == value for key, value in staff.items())
        assert second["classroom"]["head_teacher"] == "سرمعلم دوم"
        assert first["settings"]["principal"] == second["settings"]["principal"] == "آمر مکتب"
    assert request("school-settings", "PUT", {**required, "principal": ""})[1]["principal"] == ""

    # The selected interface persists on the server and unknown IDs are rejected.
    status, ui = request("ui-settings")
    assert status == 200 and ui["default"] == "modern"
    assert {item["id"] for item in ui["templates"]} == {"modern", "classic"}
    assert request("ui-settings", "PUT", {"template": "invalid"})[0] == 400
    try:
        assert request("ui-settings", "PUT", {"template": "classic"})[1]["template"] == "classic"
        with CLIENT.open("http://127.0.0.1:8080/", timeout=5) as response:
            assert b"/workspace.js" in response.read()
        assert request("ui-settings", "PUT", {"template": "modern"})[1]["template"] == "modern"
        with CLIENT.open("http://127.0.0.1:8080/", timeout=5) as response:
            html = response.read()
            assert b"/modern-data.js" in html
        for asset, mime in (("overlay-scrollbar.css", "text/css"),
                            ("overlay-scrollbar.js", "text/javascript"),
                            ("modern-scrollbars.js", "text/javascript")):
            assert f"/{asset}".encode() in html
            with CLIENT.open(f"http://127.0.0.1:8080/{asset}", timeout=5) as response:
                assert response.status == 200 and response.headers.get_content_type() == mime
                assert response.read() == (PROJECT / "public" / asset).read_bytes()
        with CLIENT.open("http://127.0.0.1:8080/classic.html", timeout=5) as response:
            assert b"/workspace.js" in response.read()
    finally:
        request("ui-settings", "PUT", {"template": ui["template"]})


def authenticate_admin():
    assert request("classes")[0] == 401
    login = request("auth/login", "POST", {"username": "admin", "password": "admin"})
    assert login[0] == 200 and login[1]["is_admin"] and login[1]["must_change_password"]
    assert request("classes")[0] == 403
    new_password = "new-admin-test-password"
    assert request("auth/password", "POST", {"password": new_password})[0] == 200
    assert request("auth/session")[1]["must_change_password"] is False
    assert request("auth/password", "POST", {"password": "another-admin-password"})[0] == 400
    assert request("auth/password", "POST", {
        "current_password": "admin", "password": "another-admin-password",
    }) == (403, {"error": "رمز فعلی درست نیست."})
    assert request("auth/logout", "POST")[0] == 200
    assert request("auth/login", "POST", {"username": "admin", "password": "admin"})[0] == 401
    assert request("auth/login", "POST", {"username": "admin", "password": new_password})[0] == 200
    with CLIENT.open("http://127.0.0.1:8080/pdf-export.js", timeout=5) as response:
        assert response.status == 200
        assert response.headers.get_content_type() == "text/javascript"
        assert b"bindPdfExport" in response.read()



def run_access_cases(db):
    teacher_client = build_opener(HTTPCookieProcessor(CookieJar()))

    def teacher(path, method="GET", body=None):
        return request(path, method, body, client=teacher_client)

    code, user = request("users", "POST", {"username": "teacher-test", "password": "teacher-test-password"})
    assert code == 201 and user["is_admin"] == 0 and "password_hash" not in user
    credentials = {"username": "teacher-test", "password": "teacher-test-password"}
    assert teacher("auth/login", "POST", credentials)[0] == 401
    code, linked = request("teachers", "POST", {"full_name": "Teacher Test", "user_id": user["id"]})
    assert code == 201
    db.execute("UPDATE class_subjects SET teacher_id = ? WHERE id = 1", (linked["id"],))
    db.execute("INSERT INTO students(id,first_name,father_name) VALUES (999,'Outside','Test')")
    db.execute("INSERT INTO student_memberships(id,student_id,asas_number) VALUES (999,999,'999')")
    db.execute("INSERT INTO enrollments(id,membership_id,class_id) VALUES (999,999,2)")
    db.execute("INSERT INTO academic_years(id,name,start_date,end_date) VALUES (2,'Other year','2026-01-01','2026-12-31')")
    db.execute("UPDATE classes SET academic_year_id = 2 WHERE id = 2")
    db.commit()
    assert teacher("auth/login", "POST", credentials)[1]["teacher_id"] == linked["id"]
    assert [row["id"] for row in teacher("classes")[1]] == [1]
    assert teacher("classes?academic_year_id=1")[1] == teacher("classes")[1]
    assert teacher("students?q=Outside")[1] == []
    assert teacher("students?asas_number=999")[1] == []
    assert teacher("enrollments?class_id=2")[1] == []
    assert teacher("class-subjects?class_id=2")[1] == []
    visible = teacher("students")[1]
    assert teacher("students?count=1")[1] == {"total": len(visible)}
    assert teacher("students?limit=1")[1] == {"total": len(visible), "rows": visible[:1]}
    assert teacher("students?q=Outside&count=1")[1] == {"total": 0}
    assert teacher("enrollments?student_ids=1,999")[1] == teacher("enrollments?student_id=1")[1]
    for path in ("enrollments", "class-subjects"):
        assert teacher(path + "?count=1")[1] == {"total": len(teacher(path)[1])}
        assert teacher(path + "?class_id=2&count=1")[1] == {"total": 0}
    assert teacher("grades?class_id=2")[1] == []
    assert teacher("classes/1/reports?term=TERM_1")[0] == 200
    assert teacher("enrollments/1/result")[0] == 200
    db.execute("INSERT INTO student_memberships(id,student_id,asas_number,superseded_at) VALUES (998,1,'hidden-record','2025-01-01')")
    db.execute("INSERT INTO enrollments(id,membership_id,class_id) VALUES (998,998,2)")
    db.commit()
    code, record = teacher("students/1/record?membership_id=1")
    assert code == 200 and {r["id"] for r in record["registrations"]} == {1}
    assert record["membership"]["id"] == 1 and record["newer_memberships"] == []
    assert teacher("students/1/record?membership_id=998")[0] == 403
    assert teacher("students/1/record")[0] == 400
    with teacher_client.open("http://127.0.0.1:8080/reports/student-record.html?student_id=1&membership_id=1") as response:
        assert response.status == 200
    try:
        teacher_client.open("http://127.0.0.1:8080/reports/student-record.html?student_id=999&membership_id=999")
        raise AssertionError("Out-of-scope record page was accessible")
    except HTTPError as error:
        assert error.code == 403
    try:
        teacher_client.open("http://127.0.0.1:8080/reports/student-record.html?student_id=1&membership_id=998")
        raise AssertionError("Out-of-scope membership record page was accessible")
    except HTTPError as error:
        assert error.code == 403
    db.execute("DELETE FROM enrollments WHERE id=998")
    db.execute("DELETE FROM student_memberships WHERE id=998")
    db.commit()
    for path in ("classes/2", "classes/2/reports?term=TERM_2", "enrollments/999",
                 "enrollments/999/result", "students/999", "students/999/photo", "students/999/record", "users", "teachers"):
        assert teacher(path)[0] == 403, path
    for path, method in (("students", "POST"), ("students/1", "PATCH"),
                         ("students/1/photo", "DELETE"), ("classes/1", "DELETE"),
                         ("enrollments", "POST"), ("enrollments/1", "PATCH"),
                         ("enrollments/1/attendance", "PUT"), ("classes/1/results/finalize", "POST")):
        assert teacher(path, method, {})[0] == 403, path

    marks = {"enrollment_id": 1, "class_subject_id": 1, "term": "TERM_1", "score": 38}
    assert teacher("grades", "POST", {**marks, "enrollment_id": 999})[0] == 403
    assert teacher("grades", "POST", {**marks, "class_subject_id": 2})[0] == 403
    code, grade = teacher("grades", "POST", marks)
    assert code == 201
    grade_path = f"grades/{grade['id']}"
    assert teacher(grade_path, "PATCH", {"enrollment_id": 999})[0] == 403
    assert teacher(grade_path, "PATCH", {"score": 37})[0] == 200
    assert teacher(grade_path, "DELETE")[0] == 403
    assert teacher("grades/batch", "POST", {
        "enrollment_id": 1, "term": "TERM_1", "scores": {"1": 36, "2": 35},
    })[0] == 403
    assert teacher(grade_path)[1]["score"] == 37
    assert teacher("grades/batch", "POST", {
        "enrollment_id": 1, "term": "TERM_1", "scores": {"1": 36},
    })[0] == 200

    first = {"term": "TERM_1", "present": 90, "absent": 2, "sick": 1, "leave": 0}
    second = {**first, "term": "TERM_2", "present": 82, "absent": 3, "leave": 1}
    for path in ("enrollments/2/attendance", "enrollments/999/attendance"):
        assert teacher(path, "PATCH", first)[0] == 403
    assert request("classes/1", "PATCH", {"term1_instructional_days": 93})[0] == 200
    assert request("classes/2", "PATCH", {"term1_instructional_days": 93})[0] == 200
    assert teacher("enrollments/1/attendance", "PATCH", {**first, "present": 91})[0] == 400
    code, attendance = teacher("enrollments/1/attendance", "PATCH", first)
    assert code == 200 and attendance["term1_present"] == 90 and attendance["term1_attendance_mask"] == 15
    db.execute("UPDATE enrollments SET term1_status = 'SUCCESSFUL' WHERE id = 1")
    db.commit()
    code, attendance = teacher("enrollments/1/attendance", "PATCH", second)
    assert code == 200 and attendance["term2_present"] == 82 and attendance["term1_present"] == 90
    assert request("enrollments/2/attendance", "PATCH", first)[0] == 200

    # The same permission follows a homeroom assignment, even without a subject assignment.
    db.execute("UPDATE class_subjects SET teacher_id = NULL WHERE id = 1")
    db.execute("UPDATE classes SET homeroom_teacher_id = ? WHERE id = 1", (linked["id"],))
    db.commit()
    assert teacher("enrollments/1/attendance", "PATCH", first)[0] == 200

    with teacher_client.open("http://127.0.0.1:8080/pdf-export.js", timeout=5) as response:
        assert response.status == 200
        assert response.headers.get_content_type() == "text/javascript"
    for path in ("/reports/result-lists.html?class_id=2&term=TERM_1", "/transcript/?enrollment_id=999"):
        try:
            teacher_client.open("http://127.0.0.1:8080" + path, timeout=5)
        except HTTPError as error:
            assert error.code == 403, path
        else:
            raise AssertionError(path)
    assert teacher("auth/logout", "POST")[0] == 200
    assert teacher("auth/session")[0] == 401
    assert teacher("auth/login", "POST", credentials)[0] == 200
    assert request(f"users/{user['id']}", "PATCH", {"is_active": False})[0] == 200
    assert teacher("classes")[0] == 401


def run_membership_cases(db):
    person = {"first_name": "Archive", "father_name": "Test", "asas_number": "000-old",
              "admission_type": "TRANSFER_IN", "admission_year": 1400,
              "paper_tazkira_number": "00123", "last_name_en": "Archive"}
    code, student = request("students", "POST", person)
    assert code == 201, student
    sid, old = student["id"], student["membership_id"]
    assert student["paper_tazkira_number"] == "00123"
    assert request(f"students/{sid}", "PATCH", {"asas_number": "silent-rewrite"})[0] == 400
    code, old_enrollment = request("enrollments", "POST", {"membership_id": old, "class_id": 1})
    assert code == 201, old_enrollment
    eid = old_enrollment["id"]
    assert request(f"students/{sid}/dismiss", "POST", {"membership_id": old})[1]["is_dismissed"] == 1
    assert request(f"enrollments/{eid}")[1]["asas_number"] == "000-old"
    assert request(f"students/{sid}/readmit", "POST", {"asas_number": "1"})[0] == 409
    assert request(f"students/{sid}")[1]["membership_id"] == old
    code, restored = request(f"students/{sid}/readmit", "POST", {
        "membership_id": old, "asas_number": "000-new", "admission_year": 1405
    })
    assert code == 200, restored
    new = restored["membership_id"]
    assert new != old and restored["id"] == sid and restored["admission_type"] == "READMISSION"
    assert restored["is_dismissed"] == 0 and len(restored["memberships"]) == 2
    assert restored["memberships"][1]["asas_number"] == "000-old"
    assert restored["memberships"][1]["is_dismissed"] == 1
    assert restored["memberships"][1]["superseded_at"]
    assert request("students?asas_number=000-old")[1][0]["id"] == sid
    assert request("enrollments", "POST", {"membership_id": old, "class_id": 2})[0] == 400
    code, fresh = request("enrollments", "POST", {"membership_id": new, "class_id": 1})
    assert code == 201, fresh
    assert request(f"enrollments/{eid}", "PATCH", {"membership_id": new})[0] == 400
    assert request(f"enrollments/{eid}")[1]["asas_number"] == "000-old"
    assert request(f"enrollments/{fresh['id']}")[1]["asas_number"] == "000-new"
    report = request("classes/1/reports?term=TERM_1")[1]["enrollments"]
    assert {row["id"]: row["asas_number"] for row in report}[eid] == "000-old"
    assert {row["id"]: row["asas_number"] for row in report}[fresh["id"]] == "000-new"
    assert request("students/bulk", "POST", {"students": [
        {"first_name": "Bulk", "father_name": "Test", "asas_number": "000-old"}
    ], "class_id": 2})[0] == 400
    code, bulk = request("students/bulk", "POST", {"students": [
        {"first_name": "Bulk", "father_name": "Test", "asas_number": "000-bulk",
         "admission_type": "PLACEMENT", "admission_grade": "3"}
    ], "class_id": 2})
    assert code == 201 and bulk["enrolled_count"] == 1
    bulk_student = request("students?asas_number=000-bulk")[1][0]
    assert request(f"enrollments?membership_id={bulk_student['membership_id']}")[1][0]["class_id"] == 2
    # Finalized years with different curricula within one membership, plus an archived membership.
    db.executescript("""
        INSERT INTO academic_years(id,name,start_date,end_date) VALUES
            (901,'Record first','2023-04-01','2023-12-01'), (902,'Record second','2024-04-01','2024-12-01'),
            (903,'Record third','2025-04-01','2025-12-01');
        INSERT INTO classes(id,name,grade_level,section_group,academic_year_id,deprivation_days,term1_deprivation_days,
                            term1_instructional_days,term2_instructional_days)
            VALUES (901,'Grade 4 A','4','A',901,56,28,0,0), (902,'Grade 5 B','5','B',902,56,28,0,0), (903,'Grade 6 A','6','A',903,56,28,0,0);
        INSERT INTO class_subjects(id,class_id,subject_id,sort_order) VALUES
            (901,901,1,1),(902,901,2,2),(903,902,2,1),(904,902,3,2),(905,903,3,1),(906,903,4,2);
    """)
    for enrollment_id, membership, class_id, subjects, marks in (
        (901, old, 901, (901, 902), ((40, 60), (30, 50))),
        (902, new, 902, (903, 904), ((20, 40), (30, 40))),
        (903, new, 903, (905, 906), ((40, 60), (30, 50))),
    ):
        db.execute("INSERT INTO enrollments(id,membership_id,class_id,term1_attendance_mask,term2_attendance_mask) VALUES (?,?,?,15,15)",
                   (enrollment_id, membership, class_id))
        for subject, (first, _) in zip(subjects, marks):
            db.execute("INSERT INTO grades(enrollment_id,class_id,class_subject_id,term,score) VALUES (?,?,?,'TERM_1',?)",
                       (enrollment_id, class_id, subject, first))
        db.commit()
        assert request(f"enrollments/{enrollment_id}/result/finalize", "POST", {"term":"TERM_1"})[1]["status"] == "finalized"
        for subject, (_, second) in zip(subjects, marks):
            db.execute("INSERT INTO grades(enrollment_id,class_id,class_subject_id,term,score) VALUES (?,?,?,'TERM_2',?)",
                       (enrollment_id, class_id, subject, second))
        db.commit()
        assert request(f"enrollments/{enrollment_id}/result/finalize", "POST", {"term":"TERM_2"})[1]["status"] == "finalized"
    old_path = f"students/{sid}/record?membership_id={old}"
    new_path = f"students/{sid}/record?membership_id={new}"
    code, archived = request(old_path)
    assert code == 200 and archived["membership"]["id"] == old
    assert archived["membership"]["asas_number"] == "000-old"
    assert archived["membership"]["is_dismissed"] == 1
    assert [m["asas_number"] for m in archived["newer_memberships"]] == ["000-new"]
    assert [subject["id"] for subject in archived["subjects"]] == [1,2]
    assert [r["id"] for r in archived["results"]] == [901]
    assert archived["results"][0]["scores"] == {"1":100,"2":80}
    code, record = request(new_path)
    assert code == 200 and record["membership"]["id"] == new
    assert record["membership"]["asas_number"] == "000-new"
    assert record["membership"]["is_dismissed"] == 0 and record["newer_memberships"] == []
    assert all(r["membership_id"] == new for r in record["registrations"])
    assert [subject["id"] for subject in record["subjects"]] == [2,3,4]
    first, second = record["results"]
    assert [first["id"], second["id"]] == [902,903]
    assert first["scores"] == {"2":60,"3":70} and second["scores"] == {"3":100,"4":80}
    assert first["average_score"] == 65 and second["average_score"] == 90
    assert first["letter_grade_code"] == "C" and second["letter_grade_code"] == "A"
    assert first["total_score"] == 130 and second["total_score"] == 180 and second["present"] == 0
    assert request(f"students/999999/record?membership_id={new}")[0] == 404
    assert request(f"students/{sid}/record?membership_id=1")[0] == 404
    assert request(f"students/{sid}/record")[0] == 400
    assert request(new_path, "POST", {})[0] == 405
    db.execute("UPDATE grades SET score=39 WHERE enrollment_id=902 AND class_subject_id=903 AND term='TERM_2'")
    db.commit()
    stale = request(new_path)[1]
    assert [r["id"] for r in stale["results"]] == [903]
    assert [s["id"] for s in stale["subjects"]] == [3,4]
    assert request(old_path)[1]["results"] == archived["results"]
    print("PASS: student record isolates memberships and preserves unique curricula and individual result calculations")
    assert not db.execute("PRAGMA foreign_key_check").fetchall()
    # Dismissal must never rewrite admission metadata, even without registrations.
    code, manual = request("students", "POST", {
        "first_name": "Manual", "father_name": "Test", "asas_number": "manual-old",
        "admission_year": 1400, "admission_grade": "3", "admission_section": "A"
    })
    assert code == 201, manual
    mid, sid = manual["membership_id"], manual["id"]
    code, dismissed = request(f"students/{sid}/dismiss", "POST", {
        "membership_id": mid, "admission_year": 1401,
        "admission_grade": "4", "admission_section": "B"
    })
    assert code == 200 and dismissed["is_dismissed"] == 1
    assert (dismissed["admission_year"], dismissed["admission_grade"], dismissed["admission_section"]) == (1400, "3", "A")
    code, readmitted = request(f"students/{sid}/readmit", "POST", {
        "membership_id": mid, "asas_number": "manual-new", "admission_year": 1405,
        "admission_grade": "8", "admission_section": "C"
    })
    assert code == 200 and readmitted["is_dismissed"] == 0
    assert (readmitted["admission_year"], readmitted["admission_grade"], readmitted["admission_section"]) == (1405, "8", "C")
    previous = readmitted["memberships"][1]
    assert (previous["admission_year"], previous["admission_grade"], previous["admission_section"]) == (1400, "3", "A")
    print("PASS: membership history, dismissal, atomic readmission, historical reports, and bulk import")


def run_pagination_cases(db):
    ids = range(10000, 10120)
    db.executemany("INSERT INTO students(id,first_name,father_name) VALUES (?,'Pagination fixture','Test')",
                   ((i,) for i in ids))
    db.executemany("INSERT INTO student_memberships(id,student_id,asas_number) VALUES (?,?,?)",
                   ((i, i, f"page-{i}") for i in ids))
    db.executemany("INSERT INTO enrollments(id,membership_id,class_id) VALUES (?,?,1)",
                   ((i, i) for i in ids))
    db.commit()
    base = "students?q=Pagination"
    legacy = request(base)[1]
    assert len(legacy) == 120
    assert request(base + "&count=1")[1] == {"total": 120}
    for offset in (0, 50, 100, 150):
        code, page = request(base + f"&limit=50&offset={offset}")
        assert code == 200 and page == {"total": 120, "rows": legacy[offset:offset + 50]}
    for query in ("limit=0", "limit=101", "offset=-1"):
        assert request("students?" + query)[0] == 400
    selected = [10000, 10050, 10119]
    path = "enrollments?student_ids=" + ",".join(map(str, selected))
    assert [r["student_id"] for r in request(path)[1]] == selected
    assert request(path + "&count=1")[1] == {"total": 3}
    assert request(path + "&class_id=2")[1] == []
    assert request("enrollments?student_ids=" + ",".join(map(str, ids)))[0] == 400
    for path in ("students", "enrollments", "class-subjects"):
        assert request(path + "?count=1")[1] == {"total": len(request(path)[1])}
    print("PASS: bounded student pages, scoped histories, filtered counts, legacy responses and invalid limits")


def main():
    examples = Path(sys.argv[1]).resolve() if len(sys.argv) == 2 else None
    if examples:
        examples.mkdir(parents=True, exist_ok=True)
    classpath = os.pathsep.join((str(PROJECT / "out"), str(PROJECT / "lib" / "*")))
    with tempfile.TemporaryDirectory() as directory:
        shutil.copytree(PROJECT / "public", Path(directory) / "public")
        with (Path(directory) / "server.log").open("w+") as log:
            server = subprocess.Popen(["java", "-cp", classpath, "Main"], cwd=directory,
                                      stdout=log, stderr=log)
            try:
                for _ in range(100):
                    if server.poll() is not None:
                        break
                    try:
                        if (Path(directory) / "school.db").exists() and request("health")[0] == 200:
                            break
                    except (OSError, http.client.HTTPException):
                        pass
                    time.sleep(0.05)
                else:
                    raise RuntimeError("Server did not become ready")
                if server.poll() is not None:
                    log.seek(0)
                    raise RuntimeError(log.read())
                with sqlite3.connect(Path(directory) / "school.db") as db:
                    authenticate_admin()
                    run_cases(db, examples)
                    run_access_cases(db)
                    run_membership_cases(db)
                    run_pagination_cases(db)
            finally:
                server.terminate()
                server.wait(timeout=5)
    print("PASS: HTTP methods, JSON, empty data & zero scores, both periods, score boundaries,"
          " grade mappings, attendance thresholds, administrative precedence, grade-write guard, class instructional days, pending term masking, atomic grade batches, guarded attendance, manual individual and class-wide finalization, explicit-period class reports, bootstrap login, teacher scope, grade authorization, and attendance total constraints")


if __name__ == "__main__":
    main()
