import java.math.BigDecimal;
import java.math.MathContext;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class EnrollmentResult {
    private EnrollmentResult() {}

    public static Map<String, Object> calculate(long enrollmentId, List<Map<String, Object>> rows) {
        return calculate(enrollmentId, rows, null);
    }

    static Map<String, Object> calculate(long enrollmentId, List<Map<String, Object>> rows, Enums.Term reportTerm) {
        return calculate(enrollmentId, rows, reportTerm, null);
    }

    static String calculateAnnualDecision(long enrollmentId, List<Map<String, Object>> rows, boolean deprived) {
        var result = calculate(enrollmentId, rows, Enums.Term.TERM_2, deprived);
        return (String) ((Map<?, ?>) result.get("summary")).get("result_code");
    }

    private static Map<String, Object> calculate(long enrollmentId, List<Map<String, Object>> rows,
                                                  Enums.Term reportTerm, Boolean deprivationAtFinalization) {
        var enrollment = rows.get(0);
        var term1Status = Enums.Term1Status.valueOf((String) enrollment.get("term1_status"));
        boolean firstDeprived = term1Status == Enums.Term1Status.DEPRIVED;
        boolean term1Finalized = term1Status != Enums.Term1Status.REGISTERED && !firstDeprived;
        var term2Status = Enums.parseEnum(
            Enums.Term2Status.class, (String) enrollment.get("term2_status"), Enums.Term2Status.REGISTERED
        );
        long term2Absent = days(enrollment, "term2_absent");
        var first = new Scores(16);
        var exam = new Scores(0);
        var annual = new Scores(40);
        var subjects = new ArrayList<Map<String, Object>>();

        boolean showExam = !firstDeprived && (reportTerm == Enums.Term.TERM_2 || (reportTerm == null && term1Finalized));
        for (var row : rows) {
            if (row.get("subject_id") == null) continue;
            BigDecimal firstScore = score(row, "term1_score");
            BigDecimal examScore = showExam ? score(row, "term2_score") : null;
            BigDecimal finalScore = examScore == null ? null
                : examScore.add(firstScore == null ? BigDecimal.ZERO : firstScore);
            first.add(firstScore);
            exam.add(examScore);
            annual.add(finalScore);

            var subject = new LinkedHashMap<String, Object>();
            subject.put("subject_id", row.get("subject_id"));
            subject.put("subject_name", row.get("subject_name"));
            subject.put("term1_score", firstScore);
            subject.put("term2_score", examScore);
            subject.put("final_score", finalScore);
            subjects.add(subject);
        }

        boolean isAnnual = reportTerm == Enums.Term.TERM_2 || (reportTerm == null && term1Finalized && (exam.count > 0 || term2Status != Enums.Term2Status.REGISTERED
            || days(enrollment, "term2_attendance_mask") != 0 || term2Absent > 0 || days(enrollment, "term2_present") > 0
            || days(enrollment, "term2_sick") > 0 || days(enrollment, "term2_leave") > 0));
        int subjectCount = subjects.size();
        boolean needsEffort = needsMoreEffort(first);
        var firstResult = term1Status != Enums.Term1Status.REGISTERED ? term1Status : null;
        var firstSummary = summary(first, 40, subjectCount, firstResult,
            firstDeprived ? null : letterGrade(first, needsEffort, 36, 30, 24));
        Map<String, Object> summary;
        if (isAnnual) {
            Enums.Term2Status result = term1Finalized && term2Status != Enums.Term2Status.REGISTERED ? term2Status : null;
            if (deprivationAtFinalization != null) result = annualResult(annual, deprivationAtFinalization);
            summary = summary(annual, 100, subjectCount, result, annualGrade(annual, result));
        } else {
            summary = firstSummary;
        }

        var response = new LinkedHashMap<String, Object>();
        response.put("enrollment_id", enrollmentId);
        response.put("period", isAnnual ? "ANNUAL" : "TERM_1");
        response.put("summary", summary);
        response.put("term_1", firstSummary);
        response.put("term_2", isAnnual ? statistics(exam, days(enrollment,"annual_exception")==1 ? 100 : 60, subjectCount) : null);
        response.put("term_1_needs_review", ResultFinalization.requiresReview(rows, true));
        response.put("term_2_needs_review", ResultFinalization.requiresReview(rows, false));
        response.put("subjects", subjects);
        return response;
    }

    static Enums.Term1Status calculateFirstTermDecision(List<Map<String, Object>> rows) {
        var first = new Scores(16);
        for (var row : rows) first.add(score(row, "term1_score"));
        return needsMoreEffort(first) ? Enums.Term1Status.NEEDS_MORE_EFFORT : Enums.Term1Status.SUCCESSFUL;
    }

    private static boolean needsMoreEffort(Scores scores) {
        return scores.count > 0 && (scores.averageBelow(20) || scores.lowCount > 0);
    }

    private static Enums.Term2Status annualResult(Scores scores, boolean deprived) {
        if (deprived) return Enums.Term2Status.DEPRIVED;
        if (scores.averageBelow(50) || scores.lowCount >= 4) return Enums.Term2Status.REPEAT_CLASS;
        return scores.lowCount == 0 ? Enums.Term2Status.PROMOTED : Enums.Term2Status.CONDITIONAL;
    }

    private static Enums.LetterGrade annualGrade(Scores scores, Enums.Term2Status result) {
        boolean failing = result == Enums.Term2Status.REPEAT_CLASS || scores.averageBelow(50) || scores.lowCount > 0;
        return letterGrade(scores, failing, 90, 75, 60);
    }

    private static Enums.LetterGrade letterGrade(Scores scores, boolean failing, int a, int b, int c) {
        if (failing) return Enums.LetterGrade.HE;
        if (scores.count == 0) return null;
        if (!scores.averageBelow(a)) return Enums.LetterGrade.ALEF;
        if (!scores.averageBelow(b)) return Enums.LetterGrade.BE;
        if (!scores.averageBelow(c)) return Enums.LetterGrade.JIM;
        return Enums.LetterGrade.DAL;
    }

    private static Map<String, Object> summary(
        Scores scores, int scale, int subjectCount, Enum<?> result, Enums.LetterGrade letter
    ) {
        var summary = statistics(scores, scale, subjectCount);
        summary.put("result_code", result == null ? null : result.name());
        summary.put("letter_grade_code", letter == null ? null : letter.apiCode);
        return summary;
    }

    private static Map<String, Object> statistics(Scores scores, int scale, int subjectCount) {
        var stats = new LinkedHashMap<String, Object>();
        stats.put("score_scale", scale);
        stats.put("total_score", scores.count == 0 ? null : scores.total);
        stats.put("average_score", scores.count == 0 ? null
            : scores.total.divide(BigDecimal.valueOf(scores.count), MathContext.DECIMAL128));
        stats.put("graded_subject_count", scores.count);
        stats.put("subject_count", subjectCount);
        return stats;
    }

    private static long days(Map<String, Object> row, String key) {
        return ((Number) row.get(key)).longValue();
    }

    private static BigDecimal score(Map<String, Object> row, String key) {
        Object value = row.get(key);
        return value == null ? null : new BigDecimal(value.toString());
    }

    private static final class Scores {
        private final BigDecimal lowThreshold;
        private BigDecimal total = BigDecimal.ZERO;
        private int count;
        private int lowCount;

        private Scores(int lowThreshold) {
            this.lowThreshold = BigDecimal.valueOf(lowThreshold);
        }

        private void add(BigDecimal score) {
            if (score == null) return;
            total = total.add(score);
            count++;
            if (score.compareTo(lowThreshold) < 0) lowCount++;
        }

        private boolean averageBelow(int threshold) {
            return total.compareTo(BigDecimal.valueOf((long) threshold * count)) < 0;
        }
    }
}
