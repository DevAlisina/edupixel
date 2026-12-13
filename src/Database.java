import java.sql.*;
import java.util.*;

public final class Database {
    private static String DB_URL = "jdbc:sqlite:school.db";

    private Database() {}

    static void configure(java.nio.file.Path directory) { DB_URL = "jdbc:sqlite:" + directory.resolve("school.db"); }

    public static Connection connect() throws SQLException {
        Connection conn = DriverManager.getConnection(DB_URL);
        try (Statement st = conn.createStatement()) {
            st.execute("PRAGMA foreign_keys = ON;");
            st.execute("PRAGMA busy_timeout = 5000;");
        }
        return conn;
    }

    public static void init() throws SQLException {
        try (Connection conn = connect(); Statement st = conn.createStatement()) {
            st.execute("PRAGMA journal_mode = WAL;");
            st.execute("PRAGMA synchronous = NORMAL;");

            st.execute("""
                CREATE TABLE IF NOT EXISTS school_settings (
                    id INTEGER PRIMARY KEY CHECK (id = 1),
                    school_name TEXT NOT NULL,
                    province TEXT NOT NULL,
                    education_office TEXT NOT NULL
                );
            """);
            st.execute("""
                INSERT INTO school_settings (id, school_name, province, education_office)
                VALUES (1, 'لیسه پسرانه سید محمد قناد', 'هرات', 'شهر')
                ON CONFLICT(id) DO NOTHING;
            """);

            // ۱. جدول یوزرها
            st.execute("""
                CREATE TABLE IF NOT EXISTS users (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    username TEXT NOT NULL UNIQUE,
                    password_hash TEXT NOT NULL,
                    is_active INTEGER NOT NULL DEFAULT 1 CHECK (is_active IN (0, 1)),
                    created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
                    updated_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now'))
                );
            """);

            // ۲. جدول اساتید
            st.execute("""
                CREATE TABLE IF NOT EXISTS teachers (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    full_name TEXT NOT NULL,
                    user_id INTEGER UNIQUE,
                    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE SET NULL
                );
            """);

            // ۳. جدول دروس
            st.execute("""
                CREATE TABLE IF NOT EXISTS subjects (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    name TEXT NOT NULL UNIQUE
                );
            """);

            // ۴. جدول سال درسی
            st.execute("""
                CREATE TABLE IF NOT EXISTS academic_years (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    name TEXT NOT NULL UNIQUE,
                    start_date TEXT NOT NULL,
                    end_date TEXT NOT NULL
                );
            """);

            // ۵. جدول کلاس‌ها (+ تعداد روزهای محرومی برای این کلاس در سال درسی مربوطه)
            st.execute("""
                CREATE TABLE IF NOT EXISTS classes (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    name TEXT NOT NULL,
                    grade_level TEXT NOT NULL,
                    section_group TEXT NOT NULL,
                    shift TEXT,
                    academic_year_id INTEGER NOT NULL,
                    homeroom_teacher_id INTEGER,
                    deprivation_days INTEGER CHECK (deprivation_days IS NULL OR (typeof(deprivation_days) = 'integer' AND deprivation_days >= 0)),
                    term1_deprivation_days INTEGER CHECK (term1_deprivation_days IS NULL OR (typeof(term1_deprivation_days) = 'integer' AND term1_deprivation_days >= 0)),
                    FOREIGN KEY (academic_year_id) REFERENCES academic_years(id) ON DELETE RESTRICT,
                    FOREIGN KEY (homeroom_teacher_id) REFERENCES teachers(id) ON DELETE SET NULL,
                    UNIQUE (grade_level, section_group, academic_year_id)
                );
            """);

            // ۶. جدول اطلاعات ثابت دانش‌آموزان
            st.execute("""
                CREATE TABLE IF NOT EXISTS students (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    first_name TEXT NOT NULL,
                    father_name TEXT NOT NULL,
                    grandfather_name TEXT,
                    first_name_en TEXT,
                    father_name_en TEXT,
                    grandfather_name_en TEXT,
                    photo_path TEXT,
                    last_name TEXT,
                    mother_tongue TEXT,
                    electronic_tazkira_number TEXT,
                    last_name_en TEXT,
                    father_occupation TEXT,
                    paper_tazkira_number TEXT,
                    paper_tazkira_volume TEXT,
                    paper_tazkira_page TEXT,
                    paper_tazkira_record TEXT,
                    brother_name TEXT,
                    paternal_uncle_name TEXT,
                    maternal_uncle_name TEXT,
                    paternal_cousin_name TEXT,
                    maternal_cousin_name TEXT,
                    relative_phone TEXT,
                    blood_group TEXT,
                    disability_type TEXT,
                    orphan_type TEXT,
                    father_tongue TEXT,
                    father_tazkira_number TEXT,
                    father_education_level TEXT,
                    guardian_name TEXT,
                    guardian_phone TEXT,
                    birth_date TEXT,
                    current_residence TEXT,
                    permanent_residence TEXT,
                    created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
                    updated_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now'))
                );
            """);

            st.execute("""
                CREATE TABLE IF NOT EXISTS student_memberships (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    student_id INTEGER NOT NULL REFERENCES students(id) ON DELETE CASCADE,
                    asas_number TEXT NOT NULL UNIQUE CHECK (length(trim(asas_number)) > 0),
                    admission_type TEXT CHECK (admission_type IN ('NEW_ADMISSION','PLACEMENT','IMMIGRANT','READMISSION','TRANSFER_IN')),
                    admission_year INTEGER CHECK (admission_year BETWEEN 1 AND 9999),
                    admission_date TEXT,
                    admission_grade TEXT,
                    admission_section TEXT,
                    admission_letter_number TEXT,
                    admission_authority TEXT,
                    is_dismissed INTEGER NOT NULL DEFAULT 0 CHECK (is_dismissed IN (0,1)),
                    dismissed_at TEXT,
                    dismissal_letter_number TEXT,
                    dismissal_authority TEXT,
                    superseded_at TEXT,
                    created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
                    updated_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now'))
                );
            """);
            st.execute("CREATE UNIQUE INDEX IF NOT EXISTS one_current_membership ON student_memberships(student_id) WHERE superseded_at IS NULL");

            // ۷. جدول ثبت‌نام (+ تفکیک روزهای حاضر، غیرحاضر، مریض و رخصت در ترم ۱ و ۲)
            st.execute("""
                CREATE TABLE IF NOT EXISTS enrollments (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    membership_id INTEGER NOT NULL,
                    class_id INTEGER NOT NULL,
                    term1_status TEXT NOT NULL DEFAULT 'REGISTERED'
                        CHECK (term1_status IN ('REGISTERED','SUCCESSFUL','NEEDS_MORE_EFFORT','EXCUSED','ABSENT','DEPRIVED','TRANSFERRED_OUT')),
                    term2_status TEXT DEFAULT NULL
                        CHECK (term2_status IS NULL OR term2_status IN ('REGISTERED','PROMOTED','CONDITIONAL','REPEAT_CLASS','DEPRIVED','EXCUSED','TRANSFERRED_OUT')),
                    term1_present INTEGER NOT NULL DEFAULT 0 CHECK (term1_present >= 0),
                    term1_absent  INTEGER NOT NULL DEFAULT 0 CHECK (term1_absent >= 0),
                    term1_sick    INTEGER NOT NULL DEFAULT 0 CHECK (term1_sick >= 0),
                    term1_leave   INTEGER NOT NULL DEFAULT 0 CHECK (term1_leave >= 0),
                    term2_present INTEGER NOT NULL DEFAULT 0 CHECK (term2_present >= 0),
                    term2_absent  INTEGER NOT NULL DEFAULT 0 CHECK (term2_absent >= 0),
                    term2_sick    INTEGER NOT NULL DEFAULT 0 CHECK (term2_sick >= 0),
                    term2_leave   INTEGER NOT NULL DEFAULT 0 CHECK (term2_leave >= 0),
                    term1_remarks TEXT NOT NULL DEFAULT '',
                    term2_remarks TEXT NOT NULL DEFAULT '',
                    created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
                    updated_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
                    FOREIGN KEY (membership_id) REFERENCES student_memberships(id) ON DELETE CASCADE,
                    FOREIGN KEY (class_id) REFERENCES classes(id) ON DELETE CASCADE,
                    UNIQUE (membership_id, class_id),
                    UNIQUE (id, class_id),
                    CHECK (term1_status NOT IN ('REGISTERED','DEPRIVED') OR term2_status IS NULL)
                );
            """);

            // ۸. جدول میانی دروس هر کلاس
            st.execute("""
                CREATE TABLE IF NOT EXISTS class_subjects (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    class_id INTEGER NOT NULL,
                    subject_id INTEGER NOT NULL,
                    teacher_id INTEGER,
                    sort_order INTEGER NOT NULL DEFAULT 0,
                    created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
                    updated_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
                    FOREIGN KEY (class_id) REFERENCES classes(id) ON DELETE CASCADE,
                    FOREIGN KEY (subject_id) REFERENCES subjects(id) ON DELETE RESTRICT,
                    FOREIGN KEY (teacher_id) REFERENCES teachers(id) ON DELETE SET NULL,
                    UNIQUE (class_id, subject_id),
                    UNIQUE (id, class_id)
                );
            """);

            // ۹. جدول نمرات
            st.execute("""
                CREATE TABLE IF NOT EXISTS grades (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    class_subject_id INTEGER NOT NULL,
                    enrollment_id INTEGER NOT NULL,
                    class_id INTEGER NOT NULL,
                    score REAL NOT NULL,
                    term TEXT NOT NULL CHECK (term IN ('TERM_1', 'TERM_2')),
                    created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
                    updated_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
                    FOREIGN KEY (enrollment_id, class_id) REFERENCES enrollments(id, class_id) ON DELETE CASCADE,
                    FOREIGN KEY (class_subject_id, class_id) REFERENCES class_subjects(id, class_id) ON DELETE RESTRICT,
                    UNIQUE (enrollment_id, class_subject_id, term),
                    CHECK (
                        (term = 'TERM_1' AND score >= 0 AND score <= 40)
                        OR
                        (term = 'TERM_2' AND score >= 0 AND score <= 60)
                    )
                );
            """);
        }

        // بررسی و اضافه کردن خودکار ستون‌های جدید به دیتابیس موجود بدون حذف داده‌ها
        migrateMemberships();
        migrateSchemaIfNeeded();
        migrateOptionalClassDays();
        try (Connection conn = connect(); Statement st = conn.createStatement()) {
            st.execute("CREATE INDEX IF NOT EXISTS enrollments_by_class ON enrollments(class_id)");
            st.execute("CREATE INDEX IF NOT EXISTS memberships_by_student ON student_memberships(student_id)");
        }
        try (Connection conn = connect()) {
            DateSchema.migrate(conn);
            AttendanceTotals.installTriggers(conn);
        }
        migrateStudentPhotos();

        // تریگرهای اعتبارسنجی نمرات
        writeTransaction(conn -> {
            String ddl = (String) queryList(conn, "SELECT sql FROM sqlite_schema WHERE name='grades'").getFirst().get("sql");
            if (ddl.contains("score <= 60")) {
                execute(conn, ddl.replaceFirst("(?i)CREATE TABLE [^ (]+", "CREATE TABLE grades_rebuilt").replace("score <= 60","score <= 100"));
                execute(conn, "INSERT INTO grades_rebuilt SELECT * FROM grades");
                execute(conn, "DROP TABLE grades");
                execute(conn, "ALTER TABLE grades_rebuilt RENAME TO grades");
            }
            return null;
        });
        ensureGradeTriggers();
        Timetable.init();
        Auth.init();
    }

    private static void migrateMemberships() throws SQLException {
        try (Connection conn = connect(); Statement st = conn.createStatement()) {
            if (!tableHasColumn(conn, "students", "asas_number")) return;
            st.execute("PRAGMA foreign_keys = OFF");
            st.execute("PRAGMA legacy_alter_table = ON");
            st.execute("BEGIN IMMEDIATE");
            try {
                st.execute("""
                    INSERT INTO student_memberships(id, student_id, asas_number, admission_year, admission_section, created_at, updated_at)
                    SELECT id, id, asas_number, enrollment_year, registration_group, created_at, updated_at FROM students
                    """);
                String enrollmentDDL = (String) queryList(conn, "SELECT sql FROM sqlite_schema WHERE name='enrollments'").getFirst().get("sql");
                var enrollmentObjects = queryList(conn, "SELECT sql FROM sqlite_schema WHERE tbl_name='enrollments' AND type IN ('trigger','index') AND sql IS NOT NULL");
                var enrollmentColumns = queryList(conn, "PRAGMA table_info(enrollments)").stream()
                    .map(row -> (String) row.get("name")).toList();
                String newDDL = enrollmentDDL.substring(enrollmentDDL.indexOf('('))
                    .replace("student_id", "membership_id").replace("REFERENCES students", "REFERENCES student_memberships");
                st.execute("CREATE TABLE memberships_new_enrollments " + newDDL);
                st.execute("INSERT INTO memberships_new_enrollments (" + String.join(",", enrollmentColumns).replace("student_id", "membership_id")
                    + ") SELECT " + String.join(",", enrollmentColumns) + " FROM enrollments");
                st.execute("DROP TABLE enrollments");
                st.execute("ALTER TABLE memberships_new_enrollments RENAME TO enrollments");
                for (var object : enrollmentObjects) st.execute(((String) object.get("sql")).replace("student_id", "membership_id"));

                String studentDDL = (String) queryList(conn, "SELECT sql FROM sqlite_schema WHERE name='students'").getFirst().get("sql");
                var studentObjects = queryList(conn, "SELECT sql FROM sqlite_schema WHERE tbl_name='students' AND type IN ('trigger','index') AND sql IS NOT NULL");
                var studentColumns = queryList(conn, "PRAGMA table_info(students)").stream()
                    .map(row -> (String) row.get("name"))
                    .filter(name -> !Set.of("asas_number","enrollment_year","registration_group").contains(name)).toList();
                String newStudentDDL = studentDDL.substring(studentDDL.indexOf('('))
                    .replaceAll("(?m)^\\s*(asas_number|enrollment_year|registration_group)\\s+[^\\n]*,\\s*$", "")
                    .replace("national_id", "electronic_tazkira_number");
                st.execute("CREATE TABLE memberships_new_students " + newStudentDDL);
                st.execute("INSERT INTO memberships_new_students (" + String.join(",", studentColumns).replace("national_id","electronic_tazkira_number")
                    + ") SELECT " + String.join(",", studentColumns) + " FROM students");
                st.execute("DROP TABLE students");
                st.execute("ALTER TABLE memberships_new_students RENAME TO students");
                for (var object : studentObjects) {
                    String sql = (String) object.get("sql");
                    if (!sql.contains("asas_number") && !sql.contains("enrollment_year") && !sql.contains("registration_group"))
                        st.execute(sql.replace("national_id", "electronic_tazkira_number"));
                }
                if (!queryList(conn, "PRAGMA foreign_key_check").isEmpty()) throw new SQLException("Membership migration violated foreign keys");
                st.execute("COMMIT");
            } catch (SQLException | RuntimeException e) {
                st.execute("ROLLBACK");
                throw e;
            }
            st.execute("PRAGMA legacy_alter_table = OFF");
            st.execute("PRAGMA foreign_keys = ON");
        }
    }

    private static void migrateOptionalClassDays() throws SQLException {
        try (Connection conn = connect(); Statement st = conn.createStatement()) {
            var info = queryList(conn, "PRAGMA table_info(classes)");
            if (info.stream().noneMatch(row -> Set.of("deprivation_days", "term1_deprivation_days").contains(row.get("name"))
                    && ((Number) row.get("notnull")).intValue() != 0)) return;
            st.execute("PRAGMA foreign_keys = OFF");
            st.execute("PRAGMA legacy_alter_table = ON");
            st.execute("BEGIN IMMEDIATE");
            try {
                String ddl = (String) queryList(conn, "SELECT sql FROM sqlite_schema WHERE name='classes'").getFirst().get("sql");
                var objects = queryList(conn, "SELECT sql FROM sqlite_schema WHERE tbl_name='classes' AND type IN ('trigger','index') AND sql IS NOT NULL");
                var sequence = queryList(conn, "SELECT seq FROM sqlite_sequence WHERE name='classes'");
                String columns = String.join(",", info.stream().map(row -> (String) row.get("name")).toList());
                String newDDL = ddl.substring(ddl.indexOf('('))
                    .replaceAll("(?i)\\bdeprivation_days\\s+INTEGER\\s+NOT NULL\\s+DEFAULT\\s+\\d+(?:\\s+CHECK\\s*\\(deprivation_days\\s*>=\\s*0\\))?",
                        "deprivation_days INTEGER CHECK (deprivation_days IS NULL OR (typeof(deprivation_days) = 'integer' AND deprivation_days >= 0))")
                    .replaceAll("(?i)\\bterm1_deprivation_days\\s+INTEGER\\s+NOT NULL\\s+DEFAULT\\s+\\d+", "term1_deprivation_days INTEGER")
                    .replace("CHECK (typeof(term1_deprivation_days) = 'integer' AND term1_deprivation_days >= 0)",
                        "CHECK (term1_deprivation_days IS NULL OR (typeof(term1_deprivation_days) = 'integer' AND term1_deprivation_days >= 0))");
                st.execute("CREATE TABLE classes_optional_days " + newDDL);
                st.execute("INSERT INTO classes_optional_days (" + columns + ") SELECT " + columns + " FROM classes");
                st.execute("DROP TABLE classes");
                st.execute("ALTER TABLE classes_optional_days RENAME TO classes");
                for (var object : objects) st.execute((String) object.get("sql"));
                if (!sequence.isEmpty()) {
                    execute(conn, "DELETE FROM sqlite_sequence WHERE name='classes'");
                    execute(conn, "INSERT INTO sqlite_sequence(name,seq) VALUES ('classes',?)", sequence.getFirst().get("seq"));
                }
                for (var column : queryList(conn, "PRAGMA table_info(classes)")) {
                    if (Set.of("deprivation_days", "term1_deprivation_days").contains(column.get("name"))
                            && ((Number) column.get("notnull")).intValue() != 0)
                        throw new SQLException("Class days migration failed to remove NOT NULL");
                }
                if (!queryList(conn, "PRAGMA foreign_key_check").isEmpty()) throw new SQLException("Class days migration violated foreign keys");
                st.execute("COMMIT");
            } catch (SQLException | RuntimeException e) {
                st.execute("ROLLBACK");
                throw e;
            }
            st.execute("PRAGMA legacy_alter_table = OFF");
            st.execute("PRAGMA foreign_keys = ON");
        }
    }

    private static void migrateStudentPhotos() throws SQLException {
        try (Connection conn = connect(); Statement st = conn.createStatement()) {
            try (ResultSet tables = st.executeQuery("""
                SELECT 1 FROM sqlite_schema WHERE type = 'table' AND name = 'student_photos'
            """)) {
                if (!tables.next()) return;
            }
            conn.setAutoCommit(false);
            try {
                try (ResultSet photos = st.executeQuery("SELECT student_id, image FROM student_photos")) {
                    while (photos.next()) {
                        StudentPhoto.write(photos.getLong("student_id"), photos.getBytes("image"));
                    }
                }
                st.executeUpdate("""
                    UPDATE students SET photo_path = '/api/students/' || id || '/photo',
                        updated_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now')
                    WHERE id IN (SELECT student_id FROM student_photos)
                """);
                st.execute("DROP TABLE student_photos");
                conn.commit();
            } catch (java.io.IOException e) {
                conn.rollback();
                throw new SQLException("انتقال عکس‌های شاگردان به پوشه ممکن نشد", e);
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            }
        }
    }

    private static boolean tableHasColumn(Connection conn, String tableName, String colName) throws SQLException {
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("PRAGMA table_info(" + tableName + ")")) {
            while (rs.next()) {
                if (colName.equalsIgnoreCase(rs.getString("name"))) return true;
            }
            return false;
        }
    }

    private static void addColumnIfNotExists(Connection conn, String table, String colDef, String colName) throws SQLException {
        if (!tableHasColumn(conn, table, colName)) {
            try (Statement st = conn.createStatement()) {
                st.execute("ALTER TABLE " + table + " ADD COLUMN " + colDef + ";");
            }
        }
    }

    static final List<String> SCHOOL_STAFF_FIELDS = List.of("principal");
    static final List<String> CLASS_STAFF_FIELDS = List.of(
        "committee_member_1", "committee_member_2", "committee_member_3",
        "head_teacher", "academic_director"
    );

    static final String SCHOOL_SETTINGS_QUERY =
        "SELECT school_name, province, education_office, " + String.join(", ", SCHOOL_STAFF_FIELDS)
            + " FROM school_settings WHERE id = 1";

    private static void migrateSchemaIfNeeded() throws SQLException {
        try (Connection conn = connect()) {
            addColumnIfNotExists(conn, "classes", "shift TEXT", "shift");
            for (String field : List.of("last_name_en", "father_occupation", "paper_tazkira_number", "paper_tazkira_volume", "paper_tazkira_page", "paper_tazkira_record", "brother_name", "paternal_uncle_name", "maternal_uncle_name", "paternal_cousin_name", "maternal_cousin_name", "relative_phone", "blood_group", "disability_type", "orphan_type", "father_tongue", "father_tazkira_number", "father_education_level", "guardian_name", "guardian_phone")) {
                addColumnIfNotExists(conn, "students", field + " TEXT", field);
            }
            for (String field : SCHOOL_STAFF_FIELDS) {
                addColumnIfNotExists(conn, "school_settings", field + " TEXT NOT NULL DEFAULT ''", field);
            }
            // Migrate existing signatories once, without overwriting subsequent class edits.
            for (String field : CLASS_STAFF_FIELDS) {
                if (!tableHasColumn(conn, "classes", field)) {
                    try (var statement = conn.createStatement()) {
                        statement.execute("SAVEPOINT class_staff_migration");
                        try {
                            addColumnIfNotExists(conn, "classes", field + " TEXT NOT NULL DEFAULT ''", field);
                            if (tableHasColumn(conn, "school_settings", field)) {
                                statement.executeUpdate("UPDATE classes SET " + field
                                    + " = COALESCE((SELECT " + field + " FROM school_settings WHERE id=1), '')");
                            }
                            statement.execute("RELEASE class_staff_migration");
                        } catch (SQLException e) {
                            statement.execute("ROLLBACK TO class_staff_migration");
                            statement.execute("RELEASE class_staff_migration");
                            throw e;
                        }
                    }
                }
            }
            addColumnIfNotExists(conn, "users", "avatar_ref TEXT", "avatar_ref");
            addColumnIfNotExists(conn, "teachers", "avatar_ref TEXT", "avatar_ref");
            addColumnIfNotExists(conn, "students", "photo_path TEXT", "photo_path");
            addColumnIfNotExists(conn, "students", "first_name_en TEXT", "first_name_en");
            addColumnIfNotExists(conn, "students", "father_name_en TEXT", "father_name_en");
            addColumnIfNotExists(conn, "students", "grandfather_name_en TEXT", "grandfather_name_en");

            // ۱. اضافه کردن ضوابط ایام محرومی و ایام تعلیمی به صنف‌ها
            addColumnIfNotExists(conn, "classes", "deprivation_days INTEGER CHECK (deprivation_days IS NULL OR (typeof(deprivation_days) = 'integer' AND deprivation_days >= 0))", "deprivation_days");
            addColumnIfNotExists(conn, "classes", "term1_deprivation_days INTEGER CHECK (term1_deprivation_days IS NULL OR (typeof(term1_deprivation_days) = 'integer' AND term1_deprivation_days >= 0))", "term1_deprivation_days");

            if (tableHasColumn(conn, "classes", "instructional_days")) {
                try (var statement = conn.createStatement()) {
                    statement.execute("ALTER TABLE classes DROP COLUMN instructional_days");
                }
            }

            for (String term : List.of("term1", "term2")) {
                String column = term + "_instructional_days";
                addColumnIfNotExists(conn, "classes", column
                    + " INTEGER CHECK (" + column + " IS NULL OR (typeof(" + column + ") = 'integer' AND " + column + " >= 0))", column);
            }

            for (String term : List.of("term1", "term2")) {
                String column = term + "_result_signature";
                addColumnIfNotExists(conn, "enrollments", column + " TEXT", column);
                String remarks = term + "_remarks";
                addColumnIfNotExists(conn, "enrollments", remarks + " TEXT NOT NULL DEFAULT ''", remarks);
            }

            for (String flag : List.of("term1_attendance_exception","term2_attendance_exception","annual_exception")) {
                addColumnIfNotExists(conn, "enrollments", flag + " INTEGER NOT NULL DEFAULT 0 CHECK (" + flag + " IN (0,1))", flag);
            }
            // ۲. اضافه کردن ستون‌های حاضری به ثبت‌نام‌ها در صورت عدم وجود
            addColumnIfNotExists(conn, "enrollments", "term1_attendance_mask INTEGER NOT NULL DEFAULT 0", "term1_attendance_mask");
            addColumnIfNotExists(conn, "enrollments", "term2_attendance_mask INTEGER NOT NULL DEFAULT 0", "term2_attendance_mask");
            addColumnIfNotExists(conn, "enrollments", "term1_present INTEGER NOT NULL DEFAULT 0", "term1_present");
            addColumnIfNotExists(conn, "enrollments", "term1_absent INTEGER NOT NULL DEFAULT 0", "term1_absent");
            addColumnIfNotExists(conn, "enrollments", "term1_sick INTEGER NOT NULL DEFAULT 0", "term1_sick");
            addColumnIfNotExists(conn, "enrollments", "term1_leave INTEGER NOT NULL DEFAULT 0", "term1_leave");
            addColumnIfNotExists(conn, "enrollments", "term2_present INTEGER NOT NULL DEFAULT 0", "term2_present");
            addColumnIfNotExists(conn, "enrollments", "term2_absent INTEGER NOT NULL DEFAULT 0", "term2_absent");
            addColumnIfNotExists(conn, "enrollments", "term2_sick INTEGER NOT NULL DEFAULT 0", "term2_sick");
            addColumnIfNotExists(conn, "enrollments", "term2_leave INTEGER NOT NULL DEFAULT 0", "term2_leave");
        }
    }

    private static void ensureGradeTriggers() throws SQLException {
        try (Connection conn = connect(); Statement st = conn.createStatement()) {
            for (String event : List.of("INSERT","UPDATE")) {
                st.execute("CREATE TRIGGER IF NOT EXISTS grade_term1_deprived_" + event
                    + " BEFORE " + event + " ON grades WHEN NEW.term='TERM_2' AND EXISTS (SELECT 1 FROM enrollments WHERE id=NEW.enrollment_id AND term1_status='DEPRIVED')"
                    + " BEGIN SELECT RAISE(ABORT,'CHECK constraint failed: شاگرد در چهارونیم‌ماهه محروم است'); END");
                st.execute("CREATE TRIGGER IF NOT EXISTS grade_scale_" + event + " BEFORE " + event + " ON grades WHEN EXISTS (SELECT 1 FROM enrollments WHERE id=NEW.enrollment_id AND ((annual_exception=1 AND NEW.term='TERM_1') OR (annual_exception=0 AND NEW.term='TERM_2' AND NEW.score>60))) BEGIN SELECT RAISE(ABORT,'CHECK constraint failed: مبنای نمره معتبر نیست'); END");
            }
            st.execute("""
                CREATE TRIGGER IF NOT EXISTS trg_grades_term2_requires_term1_insert
                BEFORE INSERT ON grades
                WHEN NEW.term = 'TERM_2' AND (SELECT annual_exception FROM enrollments WHERE id=NEW.enrollment_id)=0
                BEGIN
                    SELECT CASE
                        WHEN NOT EXISTS (
                            SELECT 1 FROM grades
                            WHERE enrollment_id = NEW.enrollment_id
                              AND class_subject_id = NEW.class_subject_id
                              AND term = 'TERM_1'
                        )
                        THEN RAISE(ABORT, 'CHECK constraint failed: ثبت نمره سالانه بدون داشتن نمره چهارونیم ماهه برای این درس مجاز نیست')
                    END;
                END;
            """);

            st.execute("""
                CREATE TRIGGER IF NOT EXISTS trg_grades_term2_requires_term1_update
                BEFORE UPDATE ON grades
                WHEN NEW.term = 'TERM_2' AND (SELECT annual_exception FROM enrollments WHERE id=NEW.enrollment_id)=0
                BEGIN
                    SELECT CASE
                        WHEN NOT EXISTS (
                            SELECT 1 FROM grades
                            WHERE enrollment_id = NEW.enrollment_id
                              AND class_subject_id = NEW.class_subject_id
                              AND term = 'TERM_1'
                              AND id != OLD.id
                        )
                        THEN RAISE(ABORT, 'CHECK constraint failed: ثبت نمره سالانه بدون داشتن نمره چهارونیم ماهه برای این درس مجاز نیست')
                    END;
                END;
            """);

            st.execute("""
                CREATE TRIGGER IF NOT EXISTS trg_grades_prevent_orphan_term2_on_update
                BEFORE UPDATE ON grades
                WHEN OLD.term = 'TERM_1'
                 AND (NEW.term != 'TERM_1' OR NEW.enrollment_id != OLD.enrollment_id OR NEW.class_subject_id != OLD.class_subject_id)
                BEGIN
                    SELECT CASE
                        WHEN EXISTS (
                            SELECT 1 FROM grades
                            WHERE enrollment_id = OLD.enrollment_id
                              AND class_subject_id = OLD.class_subject_id
                              AND term = 'TERM_2'
                        )
                        THEN RAISE(ABORT, 'CHECK constraint failed: تا زمانی که نمره سالانه ثبت است، تغییر نمره چهارونیم ماهه مجاز نیست')
                    END;
                END;
            """);

            st.execute("""
                CREATE TRIGGER IF NOT EXISTS trg_grades_prevent_delete_term1_if_term2_exists
                BEFORE DELETE ON grades
                WHEN OLD.term = 'TERM_1'
                BEGIN
                    SELECT CASE
                        WHEN EXISTS (SELECT 1 FROM enrollments WHERE id = OLD.enrollment_id)
                         AND EXISTS (
                            SELECT 1 FROM grades
                            WHERE enrollment_id = OLD.enrollment_id
                              AND class_subject_id = OLD.class_subject_id
                              AND term = 'TERM_2'
                        )
                        THEN RAISE(ABORT, 'CHECK constraint failed: تا زمانی که نمره سالانه ثبت است، نمره چهارونیم ماهه قابل حذف نیست')
                    END;
                END;
            """);
        }
    }

    public static List<Map<String, Object>> queryList(String sql, Object... params) throws SQLException {
        try (Connection conn = connect()) {
            return queryList(conn, sql, params);
        }
    }

    static List<Map<String, Object>> queryList(Connection conn, String sql, Object... params) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            bind(ps, params);
            try (ResultSet rs = ps.executeQuery()) {
                ResultSetMetaData meta = rs.getMetaData();
                int cols = meta.getColumnCount();
                List<Map<String, Object>> rows = new ArrayList<>();
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    for (int i = 1; i <= cols; i++) {
                        row.put(meta.getColumnLabel(i), rs.getObject(i));
                    }
                    rows.add(row);
                }
                return rows;
            }
        }
    }

    // One read gives the enrollment, its class subjects, and both scores from the same snapshot.
    public static List<Map<String, Object>> enrollmentResultRows(long enrollmentId) throws SQLException {
        try (Connection conn = connect()) {
            return enrollmentResultRows(conn, enrollmentId);
        }
    }

    static List<Map<String, Object>> enrollmentResultRows(Connection conn, long enrollmentId) throws SQLException {
        return queryList(conn, """
            SELECT e.annual_exception, e.term1_attendance_exception, e.term2_attendance_exception, e.term1_status, e.term2_status, e.term1_absent, e.term2_absent,
                   e.term1_attendance_mask, e.term2_attendance_mask,
                   e.term1_result_signature, e.term2_result_signature,
                   e.term1_present, e.term1_sick, e.term1_leave,
                   e.term2_present, e.term2_sick, e.term2_leave, c.deprivation_days, c.term1_deprivation_days,
                   c.term1_instructional_days, c.term2_instructional_days,
                   s.id AS subject_id, s.name AS subject_name,
                   g1.score AS term1_score, g2.score AS term2_score
            FROM enrollments e
            JOIN classes c ON c.id = e.class_id
            LEFT JOIN class_subjects cs ON cs.class_id = c.id
            LEFT JOIN subjects s ON s.id = cs.subject_id
            LEFT JOIN grades g1 ON g1.enrollment_id = e.id AND g1.class_subject_id = cs.id
                               AND g1.term = 'TERM_1'
            LEFT JOIN grades g2 ON g2.enrollment_id = e.id AND g2.class_subject_id = cs.id
                               AND g2.term = 'TERM_2'
            WHERE e.id = ?
            ORDER BY cs.sort_order, cs.id
        """, enrollmentId);
    }

    public static Map<String, Object> queryOne(String sql, Object... params) throws SQLException {
        List<Map<String, Object>> list = queryList(sql, params);
        return list.isEmpty() ? null : list.get(0);
    }

    public static long insertAndReturnId(String sql, Object... params) throws SQLException {
        try (Connection conn = connect()) {
            return insertAndReturnId(conn, sql, params);
        }
    }

    static long insertAndReturnId(Connection conn, String sql, Object... params) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            bind(ps, params);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) return keys.getLong(1);
                throw new SQLException("شناسه تولید شده دریافت نشد");
            }
        }
    }

    public static int execute(String sql, Object... params) throws SQLException {
        try (Connection conn = connect()) {
            return execute(conn, sql, params);
        }
    }

    static int execute(Connection conn, String sql, Object... params) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            bind(ps, params);
            return ps.executeUpdate();
        }
    }

    @FunctionalInterface
    interface WriteOperation<T> {
        T run(Connection conn) throws SQLException;
    }

    static <T> T writeTransaction(WriteOperation<T> operation) throws SQLException {
        try (Connection conn = connect(); Statement control = conn.createStatement()) {
            control.execute("BEGIN IMMEDIATE");
            try {
                T result = operation.run(conn);
                control.execute("COMMIT");
                return result;
            } catch (SQLException | RuntimeException e) {
                try {
                    control.execute("ROLLBACK");
                } catch (SQLException rollback) {
                    e.addSuppressed(rollback);
                }
                throw e;
            }
        }
    }

    public static Map<String, Object> saveGrades(long enrollmentId, long classId, Enums.Term term,
                                  Map<Long, Double> scores) throws SQLException {
        return saveGrades(enrollmentId,classId,term,scores,null);
    }

    static Map<String,Object> saveGrades(long enrollmentId,long classId,Enums.Term term, Map<Long,Double> scores, Boolean exception) throws SQLException {
        String sql = """
            INSERT INTO grades (class_subject_id, enrollment_id, class_id, score, term)
            VALUES (?, ?, ?, ?, ?)
            ON CONFLICT(enrollment_id, class_subject_id, term)
            DO UPDATE SET score = excluded.score, updated_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now')
        """;
        return writeTransaction(conn -> {
            if (term == Enums.Term.TERM_2 && !queryList(conn,
                    "SELECT id FROM enrollments WHERE id=? AND term1_status='DEPRIVED'", enrollmentId).isEmpty()) {
                throw new IllegalArgumentException("شاگرد در چهارونیم‌ماهه محروم است.");
            }
            if (exception != null) {
                int changed = execute(conn, "UPDATE enrollments SET annual_exception=? WHERE id=? AND (annual_exception=? OR NOT EXISTS(SELECT 1 FROM grades WHERE enrollment_id=? AND term=?))",
                    exception ? 1 : 0,enrollmentId,exception ? 1 : 0,enrollmentId,exception ? "TERM_1" : "TERM_2");
                if (changed == 0) throw new IllegalArgumentException("تغییر مبنا با نمرات موجود سازگار نیست.");
            }
            try (PreparedStatement upsert = conn.prepareStatement(sql);
                 PreparedStatement delete = conn.prepareStatement("""
                     DELETE FROM grades WHERE class_subject_id = ? AND enrollment_id = ? AND class_id = ? AND term = ?
                     """)) {
                for (var entry : scores.entrySet()) {
                    if (entry.getValue() == null) {
                        if (queryList(conn, "SELECT id FROM class_subjects WHERE id = ? AND class_id = ?", entry.getKey(), classId).isEmpty()) {
                            throw new IllegalArgumentException("درس متعلق به صنف این ثبت‌نام نیست");
                        }
                        bind(delete, entry.getKey(), enrollmentId, classId, term.name());
                        delete.addBatch();
                    } else {
                        bind(upsert, entry.getKey(), enrollmentId, classId, entry.getValue(), term.name());
                        upsert.addBatch();
                    }
                }
                delete.executeBatch();
                upsert.executeBatch();
            }
            return queryList(conn, "SELECT * FROM enrollments WHERE id = ?", enrollmentId).getFirst();
        });
    }

    private static void bind(PreparedStatement ps, Object... params) throws SQLException {
        for (int i = 0; i < params.length; i++) {
            ps.setObject(i + 1, params[i]);
        }
    }

}
