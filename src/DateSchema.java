import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

final class DateSchema {
    private static final List<String> TIMESTAMP_TABLES =
        List.of("users", "students", "student_memberships", "enrollments", "class_subjects", "grades");
    private static final Pattern LEGACY_DEFAULT = Pattern.compile(
        "datetime\\s*\\(\\s*'now'\\s*\\)", Pattern.CASE_INSENSITIVE);
    private static final String UTC_NOW = "strftime('%Y-%m-%dT%H:%M:%fZ', 'now')";

    private DateSchema() {}

    static void migrate(Connection conn) throws SQLException {
        try (Statement st = conn.createStatement()) {
            // Rebuild only tables with the legacy defaults. Other schema objects keep their names.
            st.execute("PRAGMA foreign_keys = OFF");
            st.execute("PRAGMA legacy_alter_table = ON");
            st.execute("BEGIN IMMEDIATE");
            try {
                for (String table : TIMESTAMP_TABLES) rebuildLegacyTable(st, table);
                ensureCivilDateTriggers(st);
                st.execute("""
                    CREATE TRIGGER IF NOT EXISTS date_schema_class_subjects_teacher_detached
                    AFTER UPDATE OF teacher_id ON class_subjects
                    WHEN OLD.teacher_id IS NOT NULL AND NEW.teacher_id IS NULL
                         AND NEW.updated_at IS OLD.updated_at
                    BEGIN
                        UPDATE class_subjects SET updated_at = %s WHERE id = NEW.id;
                    END
                    """.formatted(UTC_NOW));
                try (ResultSet violations = st.executeQuery("PRAGMA foreign_key_check")) {
                    if (violations.next()) throw new SQLException("Invalid foreign key in " + violations.getString(1));
                }
                st.execute("COMMIT");
            } catch (SQLException | RuntimeException e) {
                st.execute("ROLLBACK");
                throw e;
            }
            st.execute("PRAGMA legacy_alter_table = OFF");
            st.execute("PRAGMA foreign_keys = ON");
        }
    }

    private static void rebuildLegacyTable(Statement st, String table) throws SQLException {
        String schema;
        try (ResultSet rs = st.executeQuery("SELECT sql FROM sqlite_schema WHERE type='table' AND name='" + table + "'")) {
            if (!rs.next()) return;
            schema = rs.getString(1);
        }
        boolean deprivationMigration = table.equals("enrollments")
            && schema.contains("'EXCUSED','ABSENT')");
        boolean transferMigration = table.equals("enrollments")
            && (deprivationMigration || schema.contains("'EXCUSED','ABSENT','DEPRIVED')"));
        if (!LEGACY_DEFAULT.matcher(schema).find() && !transferMigration) return;

        List<String> objects = new ArrayList<>();
        try (ResultSet rs = st.executeQuery("""
            SELECT sql FROM sqlite_schema
            WHERE tbl_name = '%s' AND type IN ('index', 'trigger') AND sql IS NOT NULL
            ORDER BY rowid
            """.formatted(table))) {
            while (rs.next()) objects.add(rs.getString(1));
        }
        List<String> columns = new ArrayList<>();
        List<String> values = new ArrayList<>();
        try (ResultSet rs = st.executeQuery("PRAGMA table_xinfo(" + table + ")")) {
            while (rs.next()) {
                if (rs.getInt("hidden") != 0) continue;
                String name = rs.getString("name");
                String quoted = "\"" + name.replace("\"", "\"\"") + "\"";
                columns.add(quoted);
                String defaultValue = rs.getString("dflt_value");
                boolean legacyTimestamp = (name.equals("created_at") || name.equals("updated_at"))
                    && defaultValue != null && LEGACY_DEFAULT.matcher(defaultValue).matches();
                values.add(legacyTimestamp ? normalizeTimestamp(quoted) : quoted);
            }
        }
        Long sequence = null;
        try (ResultSet rs = st.executeQuery("SELECT seq FROM sqlite_sequence WHERE name='" + table + "'")) {
            if (rs.next()) sequence = rs.getLong(1);
        }

        String replacement = "date_schema_new_" + table;
        String ddl = LEGACY_DEFAULT.matcher(schema).replaceAll(UTC_NOW);
        if (deprivationMigration) {
            ddl = ddl.replace("'EXCUSED','ABSENT')", "'EXCUSED','ABSENT','DEPRIVED')")
                .replace("term1_status != 'REGISTERED' OR term2_status IS NULL",
                    "term1_status NOT IN ('REGISTERED','DEPRIVED') OR term2_status IS NULL");
        }
        if (transferMigration) {
            ddl = ddl.replace("'EXCUSED','ABSENT','DEPRIVED')", "'EXCUSED','ABSENT','DEPRIVED','TRANSFERRED_OUT')");
        }
        st.execute("CREATE TABLE " + replacement + " " + ddl.substring(ddl.indexOf('(')));
        st.execute("INSERT INTO " + replacement + " (" + String.join(", ", columns) + ") SELECT "
            + String.join(", ", values) + " FROM " + table);
        st.execute("DROP TABLE " + table);
        st.execute("ALTER TABLE " + replacement + " RENAME TO " + table);
        st.execute("DELETE FROM sqlite_sequence WHERE name='" + table + "'");
        if (sequence != null) {
            st.execute("INSERT INTO sqlite_sequence(name, seq) VALUES ('" + table + "', " + sequence + ")");
        }
        for (String sql : objects) st.execute(sql);
    }

    private static String normalizeTimestamp(String column) {
        // These columns used datetime('now') in both DEFAULT and application writes.
        // A round trip limits conversion to the exact legacy UTC representation.
        return """
            CASE WHEN length(%1$s) = 19 AND datetime(%1$s, '+0 seconds') = %1$s
                 THEN replace(%1$s, ' ', 'T') || '.000Z' ELSE %1$s END
            """.formatted(column);
    }

    private static String validDate(String column) {
        // The modifier forces normalization of dates like Feb 30.
        // IS returns false on a parse failure, even when date() returns NULL.
        return """
            (typeof(%1$s) = 'text' AND length(%1$s) = 10 AND instr(%1$s, char(0)) = 0
             AND %1$s GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9]'
             AND substr(%1$s, 1, 4) <> '0000' AND date(%1$s, '+0 days') IS %1$s)
            """.formatted(column).strip();
    }

    private static void ensureCivilDateTriggers(Statement st) throws SQLException {
        String birthInvalid = "NEW.birth_date IS NOT NULL AND NOT " + validDate("NEW.birth_date");
        dateTrigger(st, "students", "INSERT", birthInvalid, "birth_date must be a valid YYYY-MM-DD");
        dateTrigger(st, "students", "UPDATE", "NEW.birth_date IS NOT OLD.birth_date AND " + birthInvalid,
            "birth_date must be a valid YYYY-MM-DD");

        String membershipInvalid = "(NEW.admission_date IS NOT NULL AND NOT " + validDate("NEW.admission_date")
            + ") OR (NEW.dismissed_at IS NOT NULL AND NOT " + validDate("NEW.dismissed_at") + ")";
        dateTrigger(st, "student_memberships", "INSERT", membershipInvalid, "Membership dates must be valid YYYY-MM-DD");
        dateTrigger(st, "student_memberships", "UPDATE", membershipInvalid, "Membership dates must be valid YYYY-MM-DD");
        String start = validDate("NEW.start_date");
        String end = validDate("NEW.end_date");
        String reversed = "NEW.end_date < NEW.start_date";
        String message = "Academic year dates must be valid YYYY-MM-DD and end_date must not precede start_date";
        dateTrigger(st, "academic_years", "INSERT",
            "NOT " + start + " OR NOT " + end + " OR " + reversed, message);
        String startChanged = "NEW.start_date IS NOT OLD.start_date";
        String endChanged = "NEW.end_date IS NOT OLD.end_date";
        dateTrigger(st, "academic_years", "UPDATE",
            "(" + startChanged + " AND NOT " + start + ") OR (" + endChanged + " AND NOT " + end + ")"
            + " OR ((" + startChanged + " OR " + endChanged + ") AND " + start + " AND " + end + " AND " + reversed + ")",
            message);
    }

    private static void dateTrigger(Statement st, String table, String event, String condition, String message)
            throws SQLException {
        st.execute("""
            CREATE TRIGGER IF NOT EXISTS date_schema_%s_%s
            BEFORE %s ON %s WHEN %s
            BEGIN
                SELECT RAISE(ABORT, 'civil date: %s');
            END
            """.formatted(table, event.toLowerCase(java.util.Locale.ROOT), event, table, condition, message));
    }
}
