import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class StudentRecord {
    private StudentRecord() {}

    static Map<String, Object> load(long studentId, long membershipId, Auth.Account account) throws SQLException {
        try (var conn = Database.connect()) {
            conn.setAutoCommit(false);
            String studentScope = account.admin() ? "" : " AND id IN (" + Access.students(account) + ")";
            var students = Database.queryList(conn, "SELECT * FROM students WHERE id=?" + studentScope, studentId);
            if (students.isEmpty()) return null;

            String membershipScope = account.admin() ? "" : " AND id IN (" + Access.memberships(account) + ")";
            var memberships = Database.queryList(conn,
                "SELECT * FROM student_memberships WHERE student_id=? AND id=?" + membershipScope, studentId, membershipId);
            if (memberships.isEmpty()) return null;
            var newerMemberships = Database.queryList(conn,
                "SELECT asas_number, admission_grade FROM student_memberships WHERE student_id=? AND id>?"
                    + membershipScope + " ORDER BY id", studentId, membershipId);
            var registrations = Database.queryList(conn, """
                SELECT e.id, e.membership_id, c.grade_level, y.start_date, y.end_date
                FROM enrollments e
                JOIN classes c ON c.id=e.class_id
                JOIN academic_years y ON y.id=c.academic_year_id
                WHERE e.membership_id=? AND e.id IN (
                """ + Access.enrollments(account) + ") ORDER BY y.start_date, e.id", membershipId);

            var results = new ArrayList<Map<String, Object>>();
            var subjects = new LinkedHashMap<Object, Object>();
            for (var registration : registrations) {
                long id = ((Number) registration.get("id")).longValue();
                var rows = Database.enrollmentResultRows(conn, id);
                var enrollment = rows.getFirst();
                boolean firstDeprived = "DEPRIVED".equals(enrollment.get("term1_status"));
                var report = EnrollmentResult.calculate(id, rows,
                    firstDeprived ? Enums.Term.TERM_1 : Enums.Term.TERM_2);
                var summary = (Map<?, ?>) report.get("summary");
                if (summary.get("result_code") == null || Boolean.TRUE.equals(report.get("term_1_needs_review"))
                    || (!firstDeprived && Boolean.TRUE.equals(report.get("term_2_needs_review")))) continue;

                var scores = new LinkedHashMap<String, Object>();
                for (var row : (List<?>) report.get("subjects")) {
                    var subject = (Map<?, ?>) row;
                    Object subjectId = subject.get("subject_id");
                    subjects.putIfAbsent(subjectId, subject.get("subject_name"));
                    scores.put(subjectId.toString(), firstDeprived ? null : subject.get("final_score"));
                }

                var result = new LinkedHashMap<>(registration);
                result.put("scores", scores);
                result.put("result_code", summary.get("result_code"));
                result.put("letter_grade_code", firstDeprived ? null : summary.get("letter_grade_code"));
                result.put("total_score", firstDeprived ? null : summary.get("total_score"));
                result.put("average_score", firstDeprived ? null : summary.get("average_score"));
                result.put("instructional_days", sum(enrollment.get("term1_instructional_days"),
                    enrollment.get("term2_instructional_days")));
                var fields = List.of("present", "absent", "sick", "leave");
                for (int i = 0; i < fields.size(); i++) {
                    String field = fields.get(i);
                    result.put(field, firstDeprived ? null : sum(attendance(enrollment, "term1", field, i),
                        attendance(enrollment, "term2", field, i)));
                }
                results.add(result);
            }
            conn.commit();
            return Map.of("student", students.getFirst(), "membership", memberships.getFirst(),
                "newer_memberships", newerMemberships,
                "registrations", registrations, "subjects", subjects.entrySet().stream()
                    .map(entry -> Map.of("id", entry.getKey(), "name", entry.getValue())).toList(),
                "results", results);
        }
    }

    private static Object attendance(Map<String, Object> row, String term, String field, int bit) {
        var count = (Number) row.get(term + "_" + field);
        int mask = ((Number) row.get(term + "_attendance_mask")).intValue();
        return count.longValue() > 0 || (mask & (1 << bit)) != 0 ? count : null;
    }

    private static Long sum(Object first, Object second) {
        return first instanceof Number a && second instanceof Number b ? a.longValue() + b.longValue() : null;
    }
}
