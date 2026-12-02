import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

final class AttendanceTotals {
    private static final List<String> FIELDS = List.of("present", "absent", "sick", "leave");

    private AttendanceTotals() {}

    static Number requireDays(Connection conn, long classId, String term) throws SQLException {
        var rows = Database.queryList(conn, "SELECT " + term + "_instructional_days AS days FROM classes WHERE id = ?", classId);
        if (rows.isEmpty()) throw new IllegalArgumentException("صنف یافت نشد.");
        String label = term.equals("term1") ? "چهار و نیم ماهه" : "سالانه";
        if (!(rows.getFirst().get("days") instanceof Number days)) {
            throw new IllegalArgumentException("ابتدا ایام تعلیمی " + label + " را برای صنف تعیین کنید.");
        }
        return days;
    }

    static void validate(Connection conn, long classId, String term, long... counts) throws SQLException {
        Number days = requireDays(conn, classId, term);
        String label = term.equals("term1") ? "چهار و نیم ماهه" : "سالانه";
        long remaining = days.longValue();
        for (long count : counts) {
            if (count < 0 || count > remaining) throw mismatch(label, days);
            remaining -= count;
        }
        if (remaining != 0) throw mismatch(label, days);
    }

    private static IllegalArgumentException mismatch(String label, Number days) {
        return new IllegalArgumentException("جمع روزهای حاضری " + label + " باید برابر با " + days + " روز باشد.");
    }

    static void installTriggers(Connection conn) throws SQLException {
        try (var statement = conn.createStatement()) {
            for (String term : List.of("term1", "term2")) {
                var counts = FIELDS.stream().map(field -> term + "_" + field).toList();
                String mask = term + "_attendance_mask";
                String target = term + "_instructional_days";
                String recorded = "NEW." + mask + " != 0 OR NEW." + String.join(" != 0 OR NEW.", counts) + " != 0";
                String difference = target + " - NEW." + String.join(" - NEW.", counts);
                String invalidCounts = String.join(" OR ", counts.stream()
                    .map(column -> "typeof(NEW." + column + ") <> 'integer' OR NEW." + column + " < 0").toList());
                String changed = String.join(" OR ", java.util.stream.Stream.concat(counts.stream(), java.util.stream.Stream.of(mask,term + "_attendance_exception"))
                    .map(column -> "NEW." + column + " IS NOT OLD." + column).toList());
                for (String event : List.of("INSERT", "UPDATE")) {
                    statement.execute("DROP TRIGGER IF EXISTS attendance_" + term + "_" + event);
                    statement.execute("""
                        CREATE TRIGGER IF NOT EXISTS attendance_%s_%s
                        BEFORE %s ON enrollments
                        WHEN (%s) AND (%s OR (
                            (%s) AND EXISTS (SELECT 1 FROM classes WHERE id = NEW.class_id
                                AND (%s IS NULL OR (NEW.%s_attendance_exception=0 AND (%s <> 0))))
                        ))
                        BEGIN
                            SELECT RAISE(ABORT, 'CHECK constraint failed: جمع روزهای حاضری باید با ایام تعلیمی همان دوره برابر باشد.');
                        END
                        """.formatted(term, event, event, event.equals("INSERT") ? "1" : "NEW.class_id IS NOT OLD.class_id OR " + changed,
                            invalidCounts, recorded, target, term, difference));
                }
                statement.execute("DROP TRIGGER IF EXISTS attendance_" + term + "_class_days");
                // The first configuration can adopt a legacy class; saved valid totals stay consistent.
                statement.execute("""
                    CREATE TRIGGER IF NOT EXISTS attendance_%s_class_days
                    BEFORE UPDATE OF %s ON classes
                    WHEN OLD.%s IS NOT NULL AND NEW.%s IS NOT OLD.%s
                        AND EXISTS (SELECT 1 FROM enrollments WHERE class_id = OLD.id AND %s_attendance_exception=0
                            AND (%s != 0 OR %s != 0) AND (OLD.%s - %s) = 0)
                    BEGIN
                        SELECT RAISE(ABORT, 'CHECK constraint failed: ایام تعلیمی این دوره با حاضری ثبت‌شده پیوند دارد و قابل تغییر نیست.');
                    END
                    """.formatted(term, target, target, target, target, term, mask, String.join(" + ", counts),
                        target, String.join(" - ", counts)));
            }
        }
    }
}
