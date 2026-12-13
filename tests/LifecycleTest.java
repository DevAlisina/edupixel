import java.nio.file.*;
import java.net.*;
import java.net.http.*;
public class LifecycleTest {
    private static void testTimetable() throws Exception {
        Database.execute("INSERT INTO academic_years(id,name,start_date,end_date) VALUES (999,'Timetable','2026-03-21','2026-12-20')");
        Database.execute("INSERT INTO classes(id,name,grade_level,section_group,academic_year_id) VALUES (901,'A','9','A',999),(902,'B','10','B',999)");
        Database.execute("INSERT INTO subjects(id,name) VALUES (901,'Timetable mathematics')");
        Database.execute("INSERT INTO teachers(id,full_name) VALUES (901,'Teacher A'),(902,'Teacher B')");
        var draft=new java.util.LinkedHashMap<>(Timetable.empty());
        draft.put("periods",java.util.List.of(2,0,0,0,0,0));
        draft.put("curriculum",java.util.List.of(
            java.util.Map.of("grade","9","subject_id",901,"hours",2),
            java.util.Map.of("grade","10","subject_id",901,"hours",2)));
        draft.put("qualifications",java.util.List.of(
            java.util.Map.of("grade","9","subject_id",901,"teacher_id",901),
            java.util.Map.of("grade","10","subject_id",901,"teacher_id",902)));
        var locked=java.util.Map.of("class_id",901,"subject_id",901,"teacher_id",901,"day",0,"period",0,"locked",true);
        draft.put("entries",java.util.List.of(locked));
        if(Boolean.TRUE.equals(Timetable.validate(999,draft).get("valid")))throw new AssertionError("Partial timetable accepted");
        Timetable.generate(999,draft);
        java.util.Map<String,Object> result;
        long deadline=System.nanoTime()+15_000_000_000L;
        do {Thread.sleep(20);result=Timetable.status(999);}while("running".equals(result.get("status"))&&System.nanoTime()<deadline);
        if(!"complete".equals(result.get("status")))throw new AssertionError(result);
        draft.put("entries",result.get("entries"));
        if(!Boolean.TRUE.equals(Timetable.validate(999,draft).get("valid")))throw new AssertionError("Generated timetable invalid");
        var entries=Timetable.rows(result.get("entries"));
        if(entries.stream().noneMatch(e->Boolean.TRUE.equals(e.get("locked"))&&Timetable.id(e,"class_id")==901&&Timetable.id(e,"period")==0))
            throw new AssertionError("Locked lesson changed");
        Database.execute("INSERT INTO class_subjects(id,class_id,subject_id) VALUES (901,901,901)");
        var saved=Timetable.save(999,0,draft,true);
        if(Timetable.number(saved.get("revision"))!=1||saved.get("published")==null)throw new AssertionError(saved);
        if(Timetable.id(Database.queryOne("SELECT * FROM class_subjects WHERE id=901"),"teacher_id")!=901)
            throw new AssertionError("Existing assignment identity changed");
        try{Timetable.save(999,0,draft,true);throw new AssertionError("Stale revision accepted");}
        catch(IllegalArgumentException expected){}
        draft.put("qualifications",java.util.List.of());
        if(Boolean.TRUE.equals(Timetable.validate(999,draft).get("valid")))throw new AssertionError("Unqualified teacher accepted");
        try{Timetable.save(999,1,draft,true);throw new AssertionError("Invalid timetable published");}
        catch(IllegalArgumentException expected){}
        if(Timetable.number(Timetable.load(999).get("revision"))!=1)throw new AssertionError("Invalid publication changed revision");
        var report=Timetable.report(999);
        if(!"published".equals(report.get("status"))||Timetable.rows(report.get("entries")).size()!=4)
            throw new AssertionError("Approved report missing lessons");
        var own=Timetable.personal(999,901);
        if(!"published".equals(own.get("status"))||Timetable.rows(own.get("entries")).size()!=2)
            throw new AssertionError("Personal timetable scope failed");
        Database.execute("UPDATE class_subjects SET teacher_id=902 WHERE id=901");
        if(!Boolean.TRUE.equals(Timetable.load(999).get("published_stale"))||!"stale".equals(Timetable.personal(999,901).get("status")))
            throw new AssertionError("Modified operational assignment did not invalidate publication");
        Database.execute("UPDATE class_subjects SET teacher_id=901 WHERE id=901");
        if(Boolean.TRUE.equals(Timetable.load(999).get("published_stale")))throw new AssertionError("Restored assignment remains stale");
        System.out.println("Timetable scheduling and publication passed");
    }

    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("edupixel-test-");
        try {
            for (int i=0;i<2;i++) {
                int port = Main.start(root.toString(), "public", 0);
                if (!Main.isRunning() || Main.getPort()!=port) throw new AssertionError();
                var client = HttpClient.newHttpClient();
                for (String path : new String[]{"/api/health", "/login.html"}) {
                    var response = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path)).build(), HttpResponse.BodyHandlers.ofString());
                    if (response.statusCode()!=200) throw new AssertionError(response.statusCode());
                }
                if (i == 1) {
                    var enrollment = Database.queryOne("SELECT * FROM enrollments WHERE id = 1");
                    if (enrollment == null || !"".equals(enrollment.get("term1_remarks"))
                            || !"".equals(enrollment.get("term2_remarks"))) {
                        throw new AssertionError("Existing enrollment remarks were not migrated");
                    }
                    var classroom = Database.queryOne("SELECT * FROM classes WHERE id=1");
                    if (((Number) classroom.get("term1_deprivation_days")).longValue() != 28
                            || ((Number) classroom.get("deprivation_days")).longValue() != 56
                            || !"Test".equals(classroom.get("name"))) throw new AssertionError("Class days migration lost data");
                    Database.execute("UPDATE classes SET term1_deprivation_days=NULL, deprivation_days=NULL WHERE id=1");
                    classroom = Database.queryOne("SELECT * FROM classes WHERE id=1");
                    if (classroom.get("term1_deprivation_days") != null || classroom.get("deprivation_days") != null
                            || !Database.queryList("PRAGMA foreign_key_check").isEmpty())
                        throw new AssertionError("Class days migration did not preserve nullable fields and foreign keys");
                    if (((Number) Database.queryOne("SELECT seq FROM sqlite_sequence WHERE name='classes'").get("seq")).longValue() != 100)
                        throw new AssertionError("Class ID sequence not preserved");
                    System.out.println("Optional class days migration passed");
                    Database.execute("UPDATE enrollments SET term1_status='TRANSFERRED_OUT' WHERE id=1");
                    if (!"TRANSFERRED_OUT".equals(Database.queryOne("SELECT term1_status FROM enrollments WHERE id=1").get("term1_status")))
                        throw new AssertionError("First-term transfer status migration failed");
                    Database.execute("UPDATE enrollments SET term1_status='REGISTERED' WHERE id=1");
                    testGradeBatch(port, client);
                    testReportTerms();
                    testTimetable();
                }
                try { Main.start(root.toString(), "public", 0); throw new AssertionError(); } catch (IllegalStateException expected) {}
                Main.stop(); Main.stop();
                if (Main.isRunning() || Main.getPort()!=0 || !Files.exists(root.resolve("school.db"))) throw new AssertionError();
                if (i == 0) {
                    Database.execute("INSERT INTO academic_years (id, name, start_date, end_date) VALUES (1, 'Test', '2026-03-21', '2026-12-20')");
                    Database.execute("INSERT INTO classes (id, name, grade_level, section_group, academic_year_id) VALUES (1, 'Test', '12', 'A', 1)");
                    Database.execute("INSERT INTO students (id, first_name, father_name) VALUES (1, 'Test', 'Parent')");
                    Database.execute("INSERT INTO student_memberships(id,student_id,asas_number) VALUES (1,1,'99999')");
                    Database.execute("INSERT INTO enrollments (id, membership_id, class_id) VALUES (1, 1, 1)");
                    restoreLegacyClassDays();
                    restoreLegacyEnrollmentStatuses();
                    Database.execute("ALTER TABLE enrollments DROP COLUMN term1_remarks");
                    Database.execute("ALTER TABLE enrollments DROP COLUMN term2_remarks");
                    Database.execute("ALTER TABLE users DROP COLUMN avatar_ref");
                    Database.execute("ALTER TABLE teachers DROP COLUMN avatar_ref");
                }
            }
            var disabledMdns = new TechnicalSettings(false, "edupixel").publishMdns(12345).response();
            if (!"disabled".equals(disabledMdns.get("state")) || !Integer.valueOf(12345).equals(disabledMdns.get("port"))) throw new AssertionError(disabledMdns);
            var unnamedMdns = new TechnicalSettings(true, "").publishMdns(12345).response();
            if (!"disabled".equals(unnamedMdns.get("state"))) throw new AssertionError(unnamedMdns);
            // Network settings must be applied to the embedded entry point
            // on restart, just as they are to the standalone application.
            Main.start(root.toString(), "public", 0);
            TechnicalSettings.save(java.util.Map.of("all_interfaces", false, "mdns_name", ""));
            Main.stop();

            InetAddress lan = NetworkInterface.networkInterfaces()
                .filter(network -> {
                    try { return network.isUp() && !network.isLoopback(); }
                    catch (SocketException e) { throw new java.io.UncheckedIOException(e); }
                })
                .flatMap(NetworkInterface::inetAddresses)
                .filter(address -> address instanceof Inet4Address && !address.isLoopbackAddress())
                .findFirst().orElseThrow(() -> new AssertionError("Network test needs a non-loopback IPv4 address"));

            int localPort = Main.start(root.toString(), "public", 0);
            try (Socket socket = new Socket()) {
                try {
                    socket.connect(new InetSocketAddress(lan, localPort), 2000);
                    throw new AssertionError("Local-only server accepted a non-loopback connection");
                } catch (java.io.IOException expected) {
                    // Connection to the non-loopback address must fail.
                }
            }
            TechnicalSettings.save(java.util.Map.of("all_interfaces", true, "mdns_name", ""));
            Main.stop();

            int lanPort = Main.start(root.toString(), "public", 0);
            var lanUri = URI.create("http://" + lan.getHostAddress() + ":" + lanPort + "/api/health");
            var lanResponse = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(lanUri).timeout(java.time.Duration.ofSeconds(5)).build(),
                HttpResponse.BodyHandlers.ofString());
            if (lanResponse.statusCode() != 200) throw new AssertionError(lanResponse.statusCode());
            TechnicalSettings.save(java.util.Map.of("all_interfaces", false, "mdns_name", ""));
            Main.stop();

            int restoredPort = Main.start(root.toString(), "public", 0);
            try (Socket socket = new Socket()) {
                try {
                    socket.connect(new InetSocketAddress(lan, restoredPort), 2000);
                    throw new AssertionError("Local-only binding was not restored");
                } catch (java.io.IOException expected) {}
            }
            Main.stop();
            System.out.println("Lifecycle and network settings tests passed");
        } finally { Main.stop(); try(var paths=Files.walk(root)){ for(var p:paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(p); } }
    }

    private static void restoreLegacyClassDays() throws Exception {
        // Recreate the schema from the previous release before restarting the server.
        try (var conn = Database.connect(); var st = conn.createStatement()) {
            st.execute("PRAGMA foreign_keys=OFF");
            st.execute("PRAGMA legacy_alter_table=ON");
            var ddl = (String) Database.queryList(conn, "SELECT sql FROM sqlite_schema WHERE name='classes'").getFirst().get("sql");
            var objects = Database.queryList(conn, "SELECT sql FROM sqlite_schema WHERE tbl_name='classes' AND type IN ('trigger','index') AND sql IS NOT NULL");
            st.execute("UPDATE classes SET term1_deprivation_days=28,deprivation_days=56 WHERE id=1");
            String legacy = ddl.substring(ddl.indexOf('('))
                .replace("deprivation_days INTEGER CHECK (deprivation_days IS NULL OR (typeof(deprivation_days) = 'integer' AND deprivation_days >= 0))",
                    "deprivation_days INTEGER NOT NULL DEFAULT 56 CHECK (deprivation_days >= 0)")
                .replace("term1_deprivation_days INTEGER CHECK (term1_deprivation_days IS NULL OR (typeof(term1_deprivation_days) = 'integer' AND term1_deprivation_days >= 0))",
                    "term1_deprivation_days INTEGER NOT NULL DEFAULT 28 CHECK (typeof(term1_deprivation_days) = 'integer' AND term1_deprivation_days >= 0)");
            st.execute("CREATE TABLE classes_legacy " + legacy);
            st.execute("INSERT INTO classes_legacy SELECT * FROM classes");
            st.execute("DROP TABLE classes");
            st.execute("ALTER TABLE classes_legacy RENAME TO classes");
            for (var object : objects) st.execute((String) object.get("sql"));
            st.execute("UPDATE sqlite_sequence SET seq=100 WHERE name='classes'");
        }
    }

    private static void restoreLegacyEnrollmentStatuses() throws Exception {
        try (var conn = Database.connect(); var st = conn.createStatement()) {
            st.execute("PRAGMA foreign_keys=OFF");
            st.execute("PRAGMA legacy_alter_table=ON");
            var ddl = (String) Database.queryList(conn, "SELECT sql FROM sqlite_schema WHERE name='enrollments'").getFirst().get("sql");
            var objects = Database.queryList(conn, "SELECT sql FROM sqlite_schema WHERE tbl_name='enrollments' AND type IN ('trigger','index') AND sql IS NOT NULL");
            String legacy = ddl.substring(ddl.indexOf('(')).replace("'EXCUSED','ABSENT','DEPRIVED','TRANSFERRED_OUT')", "'EXCUSED','ABSENT','DEPRIVED')");
            if (legacy.equals(ddl.substring(ddl.indexOf('(')))) throw new AssertionError("Missing status constraint");
            st.execute("CREATE TABLE enrollments_legacy " + legacy);
            st.execute("INSERT INTO enrollments_legacy SELECT * FROM enrollments");
            st.execute("DROP TABLE enrollments");
            st.execute("ALTER TABLE enrollments_legacy RENAME TO enrollments");
            for (var object : objects) st.execute((String) object.get("sql"));
        }
    }

    private static void testGradeBatch(int port, HttpClient client) throws Exception {
        Database.execute("INSERT INTO subjects (id, name) VALUES (1, 'First'), (2, 'Second'), (3, 'Other')");
        Database.execute("INSERT INTO classes (id, name, grade_level, section_group, academic_year_id) VALUES (2, 'Other', '12', 'B', 1)");
        Database.execute("INSERT INTO users (username, password_hash) VALUES ('grade-test', ?)", Auth.hash("test-password"));
        Database.execute("INSERT INTO teachers (id, full_name, user_id) SELECT 1, 'Test Teacher', id FROM users WHERE username = 'grade-test'");
        Database.execute("INSERT INTO class_subjects (id, class_id, subject_id, teacher_id) VALUES (1, 1, 1, 1), (2, 1, 2, NULL), (3, 2, 3, NULL)");

        String admin = login(port, client, "admin", "admin");
        var password = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/auth/password"))
            .header("Cookie", admin).header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString("{\"password\":\"test-admin-password\"}")).build(), HttpResponse.BodyHandlers.ofString());
        if (password.statusCode() != 200) throw new AssertionError(password.body());
        admin = password.headers().firstValue("Set-Cookie").orElseThrow().split(";")[0];
        String teacher = login(port, client, "grade-test", "test-password");
        testAvatars(port, client, admin, teacher);

        gradeBatch(port, client, admin, "TERM_1", "{\"1\":25,\"2\":0}", 200);
        expectScore(1, "TERM_1", 25.0);
        expectScore(2, "TERM_1", 0.0);
        gradeBatch(port, client, teacher, "TERM_1", "{\"1\":null}", 200);
        expectScore(1, "TERM_1", null);
        expectScore(2, "TERM_1", 0.0);
        var result = EnrollmentResult.calculate(1, Database.enrollmentResultRows(1));
        var summary = (java.util.Map<?, ?>) result.get("term_1");
        if (!Integer.valueOf(1).equals(summary.get("graded_subject_count"))
                || ((Number) summary.get("total_score")).doubleValue() != 0.0) throw new AssertionError(summary);

        gradeBatch(port, client, teacher, "TERM_1", "{\"1\":null}", 200);
        gradeBatch(port, client, teacher, "TERM_1", "{\"2\":null}", 403);
        gradeBatch(port, client, admin, "TERM_1", "{\"3\":null}", 400);
        gradeBatch(port, client, admin, "TERM_1", "{\"1\":\"\"}", 400);
        gradeBatch(port, client, admin, "TERM_1", "{\"1\":25}", 200);
        gradeBatch(port, client, teacher, "TERM_2", "{\"1\":50}", 200);
        gradeBatch(port, client, admin, "TERM_1", "{\"2\":null,\"1\":null}", 409);
        expectScore(1, "TERM_1", 25.0);
        expectScore(2, "TERM_1", 0.0);
        expectScore(1, "TERM_2", 50.0);

        gradeBatch(port, client, teacher, "TERM_2", "{\"1\":null}", 200);
        gradeBatch(port, client, admin, "TERM_1", "{\"1\":null,\"2\":19}", 200);
        expectScore(1, "TERM_2", null);
        expectScore(1, "TERM_1", null);
        expectScore(2, "TERM_1", 19.0);
        gradeBatch(port, client, admin, "TERM_1", "{\"2\":null}", 200);
        result = EnrollmentResult.calculate(1, Database.enrollmentResultRows(1));
        summary = (java.util.Map<?, ?>) result.get("term_1");
        if (!Integer.valueOf(0).equals(summary.get("graded_subject_count")) || summary.get("total_score") != null) {
            throw new AssertionError(summary);
        }
        gradeBatch(port, client, admin, "TERM_2", "{\"1\":90}", 200, true);
        expectScore(1, "TERM_2", 90.0);
        gradeBatch(port, client, teacher, "TERM_2", "{\"1\":null}", 200, true);
        expectScore(1, "TERM_2", null);
        System.out.println("Grade batch clearing tests passed");
    }

    private static void testAvatars(int port, HttpClient client, String admin, String teacher) throws Exception {
        long userId = ((Number) Database.queryOne("SELECT user_id FROM teachers WHERE id=1").get("user_id")).longValue();
        String userPath = "/api/users/" + userId + "/avatar";
        String teacherPath = "/api/teachers/1/avatar";
        String effective = "/api/auth/avatar";
        String preset = "{\"avatar_ref\":\"preset:bears\"}";
        String other = "{\"avatar_ref\":\"preset:stack\"}";
        avatarSource(port, client, teacher, null);
        avatarRequest(port, client, teacher, effective, "GET", null, null, 404);
        avatarRequest(port, client, admin, teacherPath, "PUT", "application/json", preset.getBytes(), 200);
        avatarSource(port, client, teacher, "teacher");
        var inherited = avatarRequest(port, client, teacher, effective, "GET", null, null, 200);
        if (!java.util.Arrays.equals(inherited.body(), Files.readAllBytes(Path.of("public/avatars/bears.svg"))))
            throw new AssertionError("Teacher avatar mismatch");
        avatarRequest(port, client, teacher, teacherPath, "GET", null, null, 403);
        avatarRequest(port, client, teacher, userPath, "PUT", "application/json", other.getBytes(), 403);
        avatarRequest(port, client, admin, userPath, "PUT", "application/json", other.getBytes(), 200);
        avatarSource(port, client, teacher, "user");
        var own = avatarRequest(port, client, teacher, effective, "GET", null, null, 200);
        if (!java.util.Arrays.equals(own.body(), Files.readAllBytes(Path.of("public/avatars/stack.svg"))))
            throw new AssertionError("User avatar mismatch");
        avatarRequest(port, client, admin, userPath, "PUT", "application/json",
            "{\"avatar_ref\":\"preset:unknown\"}".getBytes(), 400);
        avatarRequest(port, client, admin, userPath, "PUT", "image/png", new byte[]{1,2,3}, 400);

        var bitmap = new java.awt.image.BufferedImage(800, 400, java.awt.image.BufferedImage.TYPE_INT_RGB);
        var out = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(bitmap, "png", out);
        avatarRequest(port, client, admin, userPath, "PUT", "image/png", out.toByteArray(), 200);
        Path file = ProfileAvatar.customPath("users", userId);
        if (!Files.isRegularFile(file) || javax.imageio.ImageIO.read(file.toFile()).getWidth() != 512)
            throw new AssertionError("Avatar not normalized and stored on disk");
        var photo = avatarRequest(port, client, teacher, effective, "GET", null, null, 200);
        if (!"image/jpeg".equals(photo.headers().firstValue("Content-Type").orElse("")))
            throw new AssertionError("Custom avatar MIME type");
        avatarRequest(port, client, admin, userPath, "DELETE", null, null, 200);
        if (Files.exists(file)) throw new AssertionError("Avatar file not removed");
        avatarSource(port, client, teacher, "teacher");
        avatarRequest(port, client, admin, teacherPath, "DELETE", null, null, 200);
        avatarSource(port, client, teacher, null);
        System.out.println("Profile avatar tests passed");
    }

    private static void avatarSource(int port, HttpClient client, String cookie, String expected) throws Exception {
        var response = avatarRequest(port, client, cookie, "/api/auth/session", "GET", null, null, 200);
        var profile = MiniJson.parseObject(new String(response.body(), java.nio.charset.StandardCharsets.UTF_8));
        if (!java.util.Objects.equals(expected, profile.get("avatar_source"))
                || !java.util.Objects.equals(expected == null ? null : "/api/auth/avatar", profile.get("avatar_url")))
            throw new AssertionError(profile);
    }

    private static HttpResponse<byte[]> avatarRequest(int port, HttpClient client, String cookie, String path,
            String method, String contentType, byte[] body, int status) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).header("Cookie", cookie);
        if (contentType != null) request.header("Content-Type", contentType);
        var response = client.send(request.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofByteArray(body)).build(), HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() != status) throw new AssertionError(path + ": " + response.statusCode());
        return response;
    }

    private static String login(int port, HttpClient client, String username, String password) throws Exception {
        var response = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/auth/login"))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(MiniJson.stringify(java.util.Map.of("username", username, "password", password))))
            .build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) throw new AssertionError(response.body());
        return response.headers().firstValue("Set-Cookie").orElseThrow().split(";")[0];
    }

    private static void gradeBatch(int port, HttpClient client, String cookie, String term, String scores, int expected) throws Exception {
        gradeBatch(port, client, cookie, term, scores, expected, false);
    }

    private static void gradeBatch(int port, HttpClient client, String cookie, String term, String scores, int expected, boolean annualException) throws Exception {
        String body = "{\"enrollment_id\":1,\"term\":\"" + term + "\",\"scores\":" + scores + ",\"annual_exception\":" + annualException + "}";
        var response = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/grades/batch"))
            .header("Cookie", cookie).header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != expected) throw new AssertionError(body + ": " + response.statusCode() + " " + response.body());
    }

    private static void expectScore(long subject, String term, Double expected) throws Exception {
        var row = Database.queryOne("SELECT score FROM grades WHERE enrollment_id = 1 AND class_subject_id = ? AND term = ?", subject, term);
        Double actual = row == null ? null : ((Number) row.get("score")).doubleValue();
        if (!java.util.Objects.equals(expected, actual)) throw new AssertionError("Expected " + expected + " but got " + actual);
    }

    private static void testReportTerms() throws Exception {
        Database.execute("UPDATE enrollments SET annual_exception = 0, term1_status = 'SUCCESSFUL', term2_status = 'PROMOTED' WHERE id = 1");
        Database.execute("INSERT INTO academic_years (id, name, start_date, end_date) VALUES (2, 'First', '2024-03-21', '2024-12-20'), (3, 'Second', '2025-03-21', '2025-12-20')");
        Database.execute("INSERT INTO classes (id, name, grade_level, section_group, academic_year_id) VALUES (3, 'First', '10', 'A', 2), (4, 'Second', '11', 'A', 3)");
        Database.execute("INSERT INTO class_subjects (id, class_id, subject_id) VALUES (4, 3, 1), (5, 4, 1)");
        Database.execute("INSERT INTO enrollments (id, membership_id, class_id, term1_status, term2_status) VALUES (2, 1, 3, 'SUCCESSFUL', 'PROMOTED'), (3, 1, 4, 'SUCCESSFUL', 'PROMOTED')");
        Database.saveGrades(1, 1, Enums.Term.TERM_1, java.util.Map.of(1L, 30.0));
        Database.saveGrades(1, 1, Enums.Term.TERM_2, java.util.Map.of(1L, 50.0));
        Database.saveGrades(2, 3, Enums.Term.TERM_1, java.util.Map.of(4L, 20.0));
        Database.saveGrades(2, 3, Enums.Term.TERM_2, java.util.Map.of(4L, 40.0));
        Database.saveGrades(3, 4, Enums.Term.TERM_1, java.util.Map.of(5L, 25.0));
        Database.saveGrades(3, 4, Enums.Term.TERM_2, java.util.Map.of(5L, 45.0));

        for (String layout : java.util.List.of("three-years", "review")) {
            for (Enums.Term term : Enums.Term.values()) {
                boolean annual = term == Enums.Term.TERM_2;
                var data = ClassReport.load(1, term, layout);
                var student = (java.util.Map<?, ?>) ((java.util.List<?>) data.get("enrollments")).getFirst();
                var report = (java.util.Map<?, ?>) student.get("report");
                expectReport(report, annual ? "ANNUAL" : "TERM_1", annual ? 80.0 : 30.0, annual ? 50.0 : null);
                var history = (java.util.Map<?, ?>) student.get("history");
                expectReport((java.util.Map<?, ?>) ((java.util.Map<?, ?>) history.get("10")).get("report"), "ANNUAL", 60.0, 40.0);
                expectReport((java.util.Map<?, ?>) ((java.util.Map<?, ?>) history.get("11")).get("report"), "ANNUAL", 70.0, 45.0);
            }
        }
        for (String status : java.util.List.of("DEPRIVED", "TRANSFERRED_OUT")) {
            Database.execute("UPDATE enrollments SET term2_status=? WHERE id=1", status);
            for (boolean all : new boolean[]{false, true}) {
                var stats = (java.util.List<?>) ClassReport.grade12Statistics(1, all).get("statistics");
                var first = (java.util.Map<?, ?>) stats.getFirst();
                if (!Integer.valueOf(1).equals(first.get("deprived"))) throw new AssertionError(first);
            }
        }
        Database.execute("UPDATE enrollments SET term2_status='PROMOTED' WHERE id=1");
        System.out.println("Three-year report term tests passed");
    }

    private static void expectReport(java.util.Map<?, ?> report, String period, double total, Double exam) {
        var summary = (java.util.Map<?, ?>) report.get("summary");
        var subject = (java.util.Map<?, ?>) ((java.util.List<?>) report.get("subjects")).getFirst();
        var score = (Number) subject.get("term2_score");
        if (!period.equals(report.get("period")) || ((Number) summary.get("total_score")).doubleValue() != total
                || !java.util.Objects.equals(exam, score == null ? null : score.doubleValue())
                || (exam == null && (report.get("term_2") != null || subject.get("final_score") != null))) {
            throw new AssertionError(report);
        }
    }
}
