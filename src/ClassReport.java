import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Map;

final class ClassReport {
    private ClassReport() {}

    static Map<String, Object> grade12Statistics(long classId, boolean all) throws SQLException {
        try (var conn = Database.connect()) {
            conn.setAutoCommit(false);
            var selected = Database.queryList(conn, """
                SELECT c.id, c.name, c.academic_year_id, ay.name AS academic_year_name,
                       ay.start_date, ay.end_date, c.head_teacher, t.full_name AS homeroom_teacher_name
                FROM classes c JOIN academic_years ay ON ay.id = c.academic_year_id
                LEFT JOIN teachers t ON t.id = c.homeroom_teacher_id
                WHERE c.id = ? AND c.grade_level = '12'
                """, classId);
            if (selected.isEmpty()) return null;
            var classroom = selected.getFirst();
            var classes = all ? Database.queryList(conn, """
                SELECT c.id, c.name, c.head_teacher, t.full_name AS homeroom_teacher_name
                FROM classes c LEFT JOIN teachers t ON t.id = c.homeroom_teacher_id
                WHERE c.academic_year_id = ? AND c.grade_level = '12'
                ORDER BY c.section_group COLLATE NOCASE, c.name, c.id
                """, classroom.get("academic_year_id")) : selected;
            var statistics = new ArrayList<Map<String, Object>>();
            boolean needsReview = false;
            for (var row : classes) {
                var enrollments = Database.queryList(conn,
                    "SELECT id FROM enrollments WHERE class_id = ?", row.get("id"));
                int examined = 0, graduated = 0, repeated = 0, deprived = 0;
                for (var enrollment : enrollments) {
                    long id = ((Number) enrollment.get("id")).longValue();
                    var report = EnrollmentResult.calculate(id, Database.enrollmentResultRows(conn, id), Enums.Term.TERM_2);
                    var exam = (Map<?, ?>) report.get("term_2");
                    var summary = (Map<?, ?>) report.get("summary");
                    if (((Number) exam.get("graded_subject_count")).intValue() > 0) examined++;
                    var decision = (String) summary.get("result_code");
                    if ("PROMOTED".equals(decision)) graduated++;
                    if ("REPEAT_CLASS".equals(decision)) repeated++;
                    if ("DEPRIVED".equals(decision) || "TRANSFERRED_OUT".equals(decision)) deprived++;
                    needsReview |= Boolean.TRUE.equals(report.get("term_1_needs_review"))
                        || Boolean.TRUE.equals(report.get("term_2_needs_review"));
                }
                var stats = new java.util.LinkedHashMap<>(row);
                stats.put("enrolled", enrollments.size());
                stats.put("examined", examined);
                stats.put("graduated", graduated);
                stats.put("repeated", repeated);
                stats.put("deprived", deprived);
                statistics.add(stats);
            }
            if (all && classes.stream().map(row -> row.get("head_teacher")).distinct().count() > 1) {
                classroom = new java.util.LinkedHashMap<>(classroom);
                classroom.put("head_teacher", "");
            }
            var settings = Database.queryList(conn, Database.SCHOOL_SETTINGS_QUERY).getFirst();
            conn.commit();
            return Map.of("classroom", classroom, "settings", settings, "statistics", statistics,
                "needs_review", needsReview, "term", Enums.Term.TERM_2.name());
        }
    }

    static Map<String, Object> load(long classId, Enums.Term term, String layout) throws SQLException {
        try (var conn = Database.connect()) {
            conn.setAutoCommit(false);
            var classes = Database.queryList(conn, """
                SELECT c.*, ay.name AS academic_year_name, ay.start_date, ay.end_date, t.full_name AS homeroom_teacher_name
                FROM classes c JOIN academic_years ay ON ay.id = c.academic_year_id
                LEFT JOIN teachers t ON t.id = c.homeroom_teacher_id
                WHERE c.id = ?
                """, classId);
            if (classes.isEmpty()) return null;
            var classroom = classes.getFirst();
            String gradeLevel = String.valueOf(classroom.get("grade_level"));
            boolean history = ("three-years".equals(layout) || "review".equals(layout)) && "12".equals(String.valueOf(classroom.get("grade_level")));
            var subjects = Database.queryList(conn, """
                SELECT s.id AS subject_id, s.name AS subject_name, t.full_name AS teacher_name
                FROM class_subjects cs JOIN subjects s ON s.id = cs.subject_id
                LEFT JOIN teachers t ON t.id = cs.teacher_id
                WHERE cs.class_id = ? ORDER BY cs.sort_order, cs.id
                """, classId);
            var enrollments = Database.queryList(conn, """
                SELECT e.*, s.first_name, s.last_name, s.father_name, s.grandfather_name,
                       m.student_id, m.asas_number, s.electronic_tazkira_number, s.last_name_en, s.paper_tazkira_number, s.paper_tazkira_volume, s.paper_tazkira_page, s.paper_tazkira_record, s.first_name_en, s.father_name_en,
                       s.photo_path, s.birth_date, s.permanent_residence
                FROM enrollments e JOIN student_memberships m ON m.id = e.membership_id JOIN students s ON s.id = m.student_id
                WHERE e.class_id = ? ORDER BY s.first_name, s.last_name, e.id
                """, classId);
            for (var enrollment : enrollments) {
                long id = ((Number) enrollment.get("id")).longValue();
                enrollment.put("report", EnrollmentResult.calculate(id, Database.enrollmentResultRows(conn, id), term));
                if ("review".equals(layout) && java.util.Set.of("10","11").contains(gradeLevel)) {
                    var previous = Database.queryList(conn, """
                        SELECT c.name FROM enrollments e JOIN classes c ON c.id=e.class_id
                        JOIN academic_years ay ON ay.id=c.academic_year_id
                        WHERE e.membership_id=? AND ay.start_date<?
                        ORDER BY ay.start_date DESC, e.id DESC LIMIT 1
                        """, enrollment.get("membership_id"), classroom.get("start_date"));
                    if (!previous.isEmpty()) enrollment.put("previous_class", previous.getFirst().get("name"));
                }
                if (history) {
                    var prior = new java.util.LinkedHashMap<String, Map<String, Object>>();
                    String before = (String) classroom.get("start_date");
                    for (String grade : java.util.List.of("11", "10")) {
                        var records = Database.queryList(conn, """
                            SELECT e.*, ay.name AS academic_year_name, ay.start_date,
                                   c.term1_instructional_days, c.term2_instructional_days
                            FROM enrollments e JOIN classes c ON c.id=e.class_id
                            JOIN academic_years ay ON ay.id=c.academic_year_id
                            WHERE e.membership_id=? AND c.grade_level=? AND ay.start_date<?
                            ORDER BY ay.start_date DESC, e.id DESC LIMIT 1
                            """, enrollment.get("membership_id"), grade, before);
                        if (records.isEmpty()) continue;
                        var record = records.getFirst();
                        long previousId = ((Number) record.get("id")).longValue();
                        record.put("report", EnrollmentResult.calculate(previousId,
                            Database.enrollmentResultRows(conn, previousId), Enums.Term.TERM_2));
                        prior.put(grade, record);
                        before = (String) record.get("start_date");
                    }
                    enrollment.put("history", prior);
                }
            }
            var settings = Database.queryList(conn, Database.SCHOOL_SETTINGS_QUERY);
            conn.commit();
            return Map.of("classroom", classes.getFirst(), "subjects", subjects, "enrollments", enrollments,
                "settings", settings.getFirst(), "term", term.name());
        }
    }
}
