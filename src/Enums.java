public final class Enums {
    private Enums() {}

    public enum Term {
        TERM_1("چهارونیم ماهه"),
        TERM_2("سالانه");

        public final String persianTitle;
        Term(String persianTitle) { this.persianTitle = persianTitle; }
    }

    // وضعیت ترم اول (چهارونیم ماهه)
    public enum Term1Status {
        REGISTERED("ثبت نام شده"),
        SUCCESSFUL("موفق"),
        NEEDS_MORE_EFFORT("تلاش بیشتر"),
        EXCUSED("معذرتی"),
        ABSENT("غایب"),
        DEPRIVED("محروم"),
        TRANSFERRED_OUT("سه پارچه");

        public final String persianTitle;
        Term1Status(String persianTitle) { this.persianTitle = persianTitle; }
    }

    // وضعیت ترم دوم (سالانه / نهایی)
    public enum Term2Status {
        REGISTERED("ثبت نام شده"),
        PROMOTED("ارتقا صنف"),
        CONDITIONAL("مشروط"),
        REPEAT_CLASS("تکرار صنف"),
        DEPRIVED("محروم"),
        EXCUSED("معذرتی"),
        TRANSFERRED_OUT("سه پارچه");

        public final String persianTitle;
        Term2Status(String persianTitle) { this.persianTitle = persianTitle; }
    }

    // درجه‌ها و کدهای API
    public enum LetterGrade {
        ALEF("الف", "A"),
        BE("ب", "B"),
        JIM("ج", "C"),
        DAL("د", "D"),
        HE("هـ", "E");

        public final String persianTitle;
        public final String apiCode;
        LetterGrade(String persianTitle, String apiCode) {
            this.persianTitle = persianTitle;
            this.apiCode = apiCode;
        }
    }

    public static <E extends Enum<E>> E parseEnum(Class<E> type, String value, E defaultVal) {
        if (value == null || value.isBlank()) return defaultVal;
        try {
            return Enum.valueOf(type, value.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("مقدار نامعتبر برای " + type.getSimpleName() + ": " + value);
        }
    }
}
