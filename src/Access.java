import java.sql.SQLException;

final class Access {
    private Access() {}

    static String classes(Auth.Account user) {
        if (user.admin()) return "SELECT id FROM classes";
        long teacher = user.teacherId();
        return "SELECT id FROM classes WHERE homeroom_teacher_id = " + teacher
            + " UNION SELECT class_id FROM class_subjects WHERE teacher_id = " + teacher;
    }

    static String enrollments(Auth.Account user) {
        return "SELECT id FROM enrollments WHERE class_id IN (" + classes(user) + ")";
    }

    static String students(Auth.Account user) {
        return "SELECT student_id FROM student_memberships WHERE id IN (" + memberships(user) + ")";
    }

    static String memberships(Auth.Account user) {
        return "SELECT membership_id FROM enrollments WHERE class_id IN (" + classes(user) + ")";
    }

    static String years(Auth.Account user) {
        return "SELECT academic_year_id FROM classes WHERE id IN (" + classes(user) + ")";
    }

    static boolean contains(String query, long id) throws SQLException {
        return Database.queryOne("SELECT 1 WHERE ? IN (" + query + ")", id) != null;
    }

    static void grade(Auth.Account user, long enrollment, long subject) throws SQLException {
        if (user.admin()) return;
        var allowed = Database.queryOne("""
            SELECT 1 FROM enrollments e JOIN classes c ON c.id = e.class_id
            JOIN class_subjects cs ON cs.class_id = c.id
            WHERE e.id = ? AND cs.id = ? AND (cs.teacher_id = ? OR c.homeroom_teacher_id = ?)
            """, enrollment, subject, user.teacherId(), user.teacherId());
        if (allowed == null) throw new Denied();
    }

    static final class Denied extends RuntimeException {}
}
