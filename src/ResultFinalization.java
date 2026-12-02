import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

final class ResultFinalization {
    static final int COMPLETE_ATTENDANCE = 15;

    private ResultFinalization() {}

    static Map<String, Object> finalizeTerm(Connection conn, long enrollmentId, Enums.Term term) throws SQLException {
        var rows = Database.enrollmentResultRows(conn, enrollmentId);
        if (rows.isEmpty()) return null;

        var enrollment = rows.getFirst();
        boolean first = term == Enums.Term.TERM_1;
        String firstStatus = (String) enrollment.get("term1_status");
        String current = (String) enrollment.get(first ? "term1_status" : "term2_status");
        if (!first && "DEPRIVED".equals(firstStatus)) {
            return outcome(enrollmentId, "administrative", null, null);
        }
        if (!first && "REGISTERED".equals(firstStatus)) {
            return outcome(enrollmentId, "incomplete", "TERM_1_PENDING", current);
        }
        if ("ABSENT".equals(current) || "TRANSFERRED_OUT".equals(current)) {
            return outcome(enrollmentId, "administrative", null, current);
        }
        var missingDays = missingClassDays(enrollment, first);
        if (missingDays != null) {
            var response = outcome(enrollmentId, "incomplete", missingDays[0], current);
            response.put("error", missingDays[1]);
            return response;
        }
        if (!first && requiresReview(rows, true)) {
            return outcome(enrollmentId, "incomplete", "TERM_1_PENDING", current);
        }
        String scoreField = first ? "term1_score" : "term2_score";
        boolean empty = rows.stream().allMatch(row -> row.get(scoreField) == null);
        if (enrollment.get("subject_id") == null || !empty && rows.stream().anyMatch(row ->
            (first || ((Number) enrollment.get("annual_exception")).intValue()==0) && row.get("term1_score") == null || (!first && row.get("term2_score") == null))) {
            return outcome(enrollmentId, "incomplete", "MISSING_GRADES", current);
        }
        var missing = new ArrayList<String>();
        addMissingAttendance(missing, enrollment, "term1", "چهار و نیم ماهه");
        if (!first) addMissingAttendance(missing, enrollment, "term2", "سالانه");
        if (!missing.isEmpty()) {
            var response = outcome(enrollmentId, "incomplete", "MISSING_ATTENDANCE", current);
            response.put("error", "در بخش حاضری همین شاگرد این موارد را ثبت و ذخیره کنید: "
                + String.join("؛ ", missing) + ". اگر تعداد روز صفر است، ۰ وارد کنید.");
            return response;
        }

        boolean deprived = isDeprived(enrollment, first);
        for (String prefix : first ? List.of("term1") : List.of("term1", "term2")) {
            if (((Number) enrollment.get(prefix + "_attendance_exception")).intValue()==1) continue;
            if (enrollment.get(prefix + "_instructional_days") instanceof Number expected) {
                long remaining = expected.longValue();
                for (String field : List.of("present", "absent", "sick", "leave")) {
                    remaining -= ((Number) enrollment.get(prefix + "_" + field)).longValue();
                    if (remaining < 0) break;
                }
                if (remaining != 0) {
                    var response = outcome(enrollmentId, "incomplete", "ATTENDANCE_TOTAL_MISMATCH", current);
                    String label = prefix.equals("term1") ? "چهار و نیم ماهه" : "سالانه";
                    response.put("error", "جمع حاضری " + label + " را به " + expected + " روز اصلاح کنید.");
                    return response;
                }
            }
        }

        String calculated;
        if (deprived) calculated = "DEPRIVED";
        else if (empty) calculated = "EXCUSED";
        else if (first) {
            calculated = EnrollmentResult.calculateFirstTermDecision(rows).name();
        } else {
            calculated = EnrollmentResult.calculateAnnualDecision(enrollmentId, rows, false);
        }
        String signature = signature(rows, first);
        if (calculated.equals(current) && signature.equals(enrollment.get(first ? "term1_result_signature" : "term2_result_signature"))
            && (!first || "DEPRIVED".equals(calculated) || enrollment.get("term2_status") != null)) {
            return outcome(enrollmentId, "already_finalized", null, calculated);
        }

        if (first) {
            Database.execute(conn, """
                UPDATE enrollments
                SET term1_status = ?, term1_result_signature = ?,
                    term2_status = CASE WHEN ? = 'DEPRIVED' THEN NULL ELSE COALESCE(term2_status, 'REGISTERED') END,
                    term2_result_signature = CASE WHEN ? = 'DEPRIVED' THEN NULL ELSE term2_result_signature END,
                    updated_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now')
                WHERE id = ?
                """, calculated, signature, calculated, calculated, enrollmentId);
        } else {
            Database.execute(conn, """
                UPDATE enrollments
                SET term2_status = ?, term2_result_signature = ?, updated_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now')
                WHERE id = ?
                """, calculated, signature, enrollmentId);
        }
        return outcome(enrollmentId, "finalized", null, calculated);
    }

    private static String[] missingClassDays(Map<String, Object> enrollment, boolean first) {
        for (String prefix : first ? List.of("term1") : List.of("term1", "term2")) {
            boolean term1 = prefix.equals("term1");
            String label = term1 ? "چهار و نیم ماهه" : "سالانه";
            String code = term1 ? "TERM_1" : "TERM_2";
            if (enrollment.get(prefix + "_instructional_days") == null)
                return new String[]{"MISSING_" + code + "_INSTRUCTIONAL_DAYS", "ابتدا ایام تعلیمی " + label + " صنف را تعیین کنید."};
            if (enrollment.get(term1 ? "term1_deprivation_days" : "deprivation_days") == null)
                return new String[]{"MISSING_" + code + "_DEPRIVATION_DAYS", "ابتدا ایام محرومی " + label + " صنف را تعیین کنید."};
        }
        return null;
    }

    private static boolean isDeprived(Map<String, Object> enrollment, boolean first) {
        long threshold = ((Number) enrollment.get(first ? "term1_deprivation_days" : "deprivation_days")).longValue();
        long firstAbsent = ((Number) enrollment.get("term1_absent")).longValue();
        return firstAbsent >= threshold || !first
            && ((Number) enrollment.get("term2_absent")).longValue() >= threshold - firstAbsent;
    }

    static boolean requiresReview(List<Map<String, Object>> rows, boolean first) {
        String prefix = first ? "term1" : "term2";
        var enrollment = rows.getFirst();
        String status = (String) enrollment.get(prefix + "_status");
        if (status == null || List.of("REGISTERED", "ABSENT", "TRANSFERRED_OUT").contains(status)) {
            return false;
        }
        Object saved = enrollment.get(prefix + "_result_signature");
        // Legacy saved decisions remain readable; configured decisions must be reviewed if settings are cleared.
        if (missingClassDays(enrollment, first) != null && saved != null) return true;
        if (enrollment.get(first ? "term1_deprivation_days" : "deprivation_days") instanceof Number
                && isDeprived(enrollment, first) != "DEPRIVED".equals(status)) return true;
        // Legacy decisions have no input snapshot. Preserve their saved status until an operator recalculates.
        return saved != null && !saved.equals(signature(rows, first));
    }

    private static String signature(List<Map<String, Object>> rows, boolean first) {
        var values = new ArrayList<Object>();
        var enrollment = rows.getFirst();
        for (String term : first ? List.of("term1") : List.of("term1", "term2")) {
            if (((Number) enrollment.get(term + "_attendance_exception")).intValue()==1) values.add("exception");
            for (String field : List.of("present", "absent", "sick", "leave", "attendance_mask", "instructional_days")) {
                values.add(enrollment.get(term + "_" + field));
            }
        }
        if (!first && ((Number) enrollment.get("annual_exception")).intValue()==1) values.add("annual100");
        if (!first) {
            values.add(enrollment.get("deprivation_days"));
            values.add(enrollment.get("term1_status"));
        }
        // A change in display order alone does not affect the result.
        rows.stream().sorted(java.util.Comparator.comparingLong(row ->
            row.get("subject_id") instanceof Number id ? id.longValue() : 0)).forEach(row -> {
                values.add(row.get("subject_id"));
                values.add(row.get("term1_score"));
                if (!first) values.add(row.get("term2_score"));
            });
        try {
            var digest = java.security.MessageDigest.getInstance("SHA-256");
            return java.util.HexFormat.of().formatHex(digest.digest(
                MiniJson.stringify(values).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static void addMissingAttendance(List<String> missing, Map<String, Object> enrollment,
                                             String prefix, String period) {
        var fields = List.of("present", "absent", "sick", "leave");
        var labels = List.of("حاضر", "غیرحاضر", "مریض", "رخصت");
        int mask = ((Number) enrollment.get(prefix + "_attendance_mask")).intValue();
        var missingFields = new ArrayList<String>();
        for (int i = 0; i < fields.size(); i++) {
            var days = enrollment.get(prefix + "_" + fields.get(i));
            // In older records, positive counts were entered; unmarked zeroes may be defaults.
            if (!(days instanceof Number count) || (count.longValue() <= 0 && (mask & (1 << i)) == 0)) {
                missingFields.add(labels.get(i));
            }
        }
        if (!missingFields.isEmpty()) missing.add(period + " (" + String.join("، ", missingFields) + ")");
    }

    private static Map<String, Object> outcome(long id, String status, String reason, String result) {
        var outcome = new java.util.LinkedHashMap<String, Object>();
        outcome.put("enrollment_id", id);
        outcome.put("status", status);
        outcome.put("reason", reason);
        outcome.put("result_code", result);
        if (reason != null) {
            outcome.put("error", switch (reason) {
                case "TERM_1_PENDING" -> "ابتدا نتیجهٔ چهار و نیم ماهه را قطعی کنید.";
                case "MISSING_GRADES" -> "نمرات همهٔ درس‌های صنف باید تکمیل باشد.";
                default -> "هر چهار مقدار حاضری دوره‌های لازم را ثبت کنید.";
            });
        }
        return outcome;
    }
}
