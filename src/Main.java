import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.Executors;

public class Main {
    private static final ThreadLocal<Auth.Account> ACCOUNT = new ThreadLocal<>();
    private static final java.util.concurrent.locks.ReentrantReadWriteLock ACCESS_LOCK =
        new java.util.concurrent.locks.ReentrantReadWriteLock(true);
    private static final int PORT = 8080;

    private static HttpServer activeServer;
    private static java.util.concurrent.ExecutorService executor;
    private static java.nio.file.Path publicRoot = java.nio.file.Path.of("public").toAbsolutePath();
    private static volatile TechnicalSettings.MdnsPublication mdns = TechnicalSettings.MdnsPublication.disabled();

    public static void main(String[] args) throws Exception {
        startInternal(java.nio.file.Path.of("."), java.nio.file.Path.of("public"), PORT);
        Runtime.getRuntime().addShutdownHook(new Thread(Main::stop));
    }

    public static synchronized int start(String writableDirectory, String assetsDirectory, int port) throws Exception {
        return startInternal(java.nio.file.Path.of(writableDirectory), java.nio.file.Path.of(assetsDirectory), port);
    }

    private static synchronized int startInternal(java.nio.file.Path data, java.nio.file.Path assets, int port) throws Exception {
        if (activeServer != null) throw new IllegalStateException("Already running");
        if (port < 0 || port > 65535) throw new IllegalArgumentException("Invalid port");
        data = data.toAbsolutePath().normalize();
        assets = assets.toAbsolutePath().normalize();
        if (!Files.isRegularFile(assets.resolve("index.html"))) throw new IOException("Missing public/index.html");
        Files.createDirectories(data);
        var probe = Files.createTempFile(data, ".write-test", ".tmp");
        Files.delete(probe);
        Database.configure(data);
        StudentPhoto.configure(data);
        ProfileAvatar.configure(data, assets);
        publicRoot = assets;
        Database.init();
        TechnicalSettings.initialize();
        UiTemplates.initialize();
        var technical = TechnicalSettings.load();
        String bind = technical.bindAddress();
        HttpServer server = HttpServer.create(new InetSocketAddress(bind, port), 0);
        var pool = Executors.newFixedThreadPool(4);
        try {
        server.setExecutor(pool);
        server.createContext("/api/technical-settings", ex -> handle(ex, Main::technicalSettings));
        server.createContext("/api/ui-settings", ex -> handle(ex, Main::uiSettings));
        server.createContext("/api/school-settings", ex -> handle(ex, Main::schoolSettings));
        server.createContext("/api/auth", ex -> handle(ex, Main::auth));
        server.createContext("/api/health", ex -> handle(ex, Main::health));
        server.createContext("/api/users", ex -> handle(ex, Main::users));
        server.createContext("/api/teachers", ex -> handle(ex, Main::teachers));
        server.createContext("/api/subjects", ex -> handle(ex, Main::subjects));
        server.createContext("/api/academic-years", ex -> handle(ex, Main::academicYears));
        server.createContext("/api/classes", ex -> handle(ex, Main::classes));
        server.createContext("/api/class-subjects", ex -> handle(ex, Main::classSubjects));
        server.createContext("/api/timetables", ex -> handle(ex, Main::timetables));
        server.createContext("/api/students", ex -> handle(ex, Main::students));
        server.createContext("/api/enrollments", ex -> handle(ex, Main::enrollments));
        server.createContext("/api/grades", ex -> handle(ex, Main::grades));
        server.createContext("/", ex -> handle(ex, Main::serveUi));

        server.start();
        mdns = technical.publishMdns(server.getAddress().getPort());
        executor = pool;
        activeServer = server;
        return server.getAddress().getPort();
        } catch (Exception | Error e) {
            server.stop(0);
            pool.shutdownNow();
            throw e;
        }
    }

    public static synchronized boolean isRunning() { return activeServer != null; }
    public static synchronized int getPort() { return activeServer == null ? 0 : activeServer.getAddress().getPort(); }
    public static synchronized void stop() {
        if (activeServer == null) return;
        activeServer.stop(1);
        executor.shutdownNow();
        boolean interrupted = false;
        while (!executor.isTerminated()) {
            try { executor.awaitTermination(1, java.util.concurrent.TimeUnit.SECONDS); }
            catch (InterruptedException e) { interrupted = true; }
        }
        mdns.close();
        mdns = TechnicalSettings.MdnsPublication.disabled();
        Timetable.reset();
        Auth.reset();
        activeServer = null;
        executor = null;
        if (interrupted) Thread.currentThread().interrupt();
    }

    @FunctionalInterface
    interface RouteHandler {
        void accept(HttpExchange ex) throws Exception;
    }

    private static void handle(HttpExchange ex, RouteHandler fn) {
        String path = ex.getRequestURI().getPath();
        String method = ex.getRequestMethod();
        boolean read = "GET".equals(method);
        var lock = read ? ACCESS_LOCK.readLock() : ACCESS_LOCK.writeLock();
        lock.lock();
        try {
            ex.getResponseHeaders().set("Cache-Control", "no-store");
            ex.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
            String fetchSite = ex.getRequestHeaders().getFirst("Sec-Fetch-Site");
            if (!read && ("cross-site".equals(fetchSite) || "same-site".equals(fetchSite))) {
                throw new Access.Denied();
            }
            if (path.equals("/login.html") || path.equals("/login.js")
                    || path.equals("/theme.css") || path.equals("/icons/hugeicons.svg")
                    || path.equals("/transcript/Vazirmatn.ttf") || path.equals("/api/auth/login")
                    || path.equals("/api/health") || path.equals("/branding/edupixel.png")
                    || (read && path.equals("/api/auth/school-name"))) {
                fn.accept(ex);
                return;
            }
            var account = Auth.resolve(ex);
            if (account == null || (account.mustChange() && !path.startsWith("/api/auth/"))) {
                if (read && !path.startsWith("/api/")) {
                    ex.getResponseHeaders().set("Location", "/login.html");
                    ex.sendResponseHeaders(303, -1);
                    ex.close();
                } else {
                    sendJson(ex, account == null ? 401 : 403, Map.of("error",
                        account == null ? "ابتدا وارد شوید." : "ابتدا رمز پیش‌فرض را تغییر دهید."));
                }
                return;
            }
            ACCOUNT.set(account);
            if (!account.admin()) authorizeTeacher(ex, account, read);
            fn.accept(ex);
        } catch (Access.Denied e) {
            sendJson(ex, 403, Map.of("error", "دسترسی مجاز نیست."));
        } catch (IllegalArgumentException e) {
            sendJson(ex, 400, Map.of("error", e.getMessage()));
        } catch (SQLException e) {
            String msg = e.getMessage() == null ? "خطای دیتابیس" : e.getMessage();
            String upper = msg.toUpperCase(Locale.ROOT);
            int code = (upper.contains("UNIQUE") || upper.contains("FOREIGN KEY") || upper.contains("CHECK")) ? 409 : 500;
            if (msg.contains("civil date:")) {
                sendJson(ex, 400, Map.of("error", "تاریخ میلادی باید معتبر باشد و پایان سال پیش از شروع آن نباشد"));
                return;
            }
            sendJson(ex, code, Map.of("error", msg));
        } catch (Exception e) {
            sendJson(ex, 500, Map.of("error", e.getMessage() == null ? "خطای داخلی سرور" : e.getMessage()));
        } finally {
            ACCOUNT.remove();
            lock.unlock();
        }
    }

    private static void authorizeTeacher(HttpExchange ex, Auth.Account user, boolean read) throws SQLException {
        String path = ex.getRequestURI().getPath();
        if (path.startsWith("/api/auth/") || (read && path.equals("/api/ui-settings"))) return;
        if(read && path.matches("/api/timetables/[0-9]+/personal")) {
            requireScope(Access.years(user),parseParamLong(path.split("/")[3],"academic_year_id"));return;
        }
        if (!path.startsWith("/api/")) {
            if (!read) throw new Access.Denied();
            var query = parseQuery(ex);
            if (path.equals("/reports/grade12-statistics-all.html")) throw new Access.Denied();
            if (path.equals("/reports/student-record.html")) {
                requireScope(Access.students(user), parseParamLong(query.getOrDefault("student_id", "0"), "student_id"));
                requireScope(Access.memberships(user), parseParamLong(query.get("membership_id"), "membership_id"));
            } else if (path.startsWith("/reports/") && path.endsWith(".html")) {
                requireScope(Access.classes(user), parseParamLong(query.getOrDefault("class_id", "0"), "class_id"));
            }
            if (Set.of("/transcript/", "/transcript/index.html").contains(path)) {
                requireScope(Access.enrollments(user), parseParamLong(query.getOrDefault("enrollment_id", "0"), "enrollment_id"));
            }
            return;
        }

        String[] parts = path.split("/", -1);
        String resource = parts[2];
        if (!read) {
            boolean gradeWrite = resource.equals("grades") && (
                ("POST".equals(ex.getRequestMethod()) && Set.of("/api/grades", "/api/grades/batch").contains(path))
                || (parts.length == 4 && parts[3].matches("[0-9]+")
                    && Set.of("PUT", "PATCH").contains(ex.getRequestMethod())));
            boolean attendanceWrite = "PATCH".equals(ex.getRequestMethod())
                && path.matches("/api/enrollments/[0-9]+/attendance/?");
            if (!gradeWrite && !attendanceWrite) throw new Access.Denied();
        }
        String scope = switch (resource) {
            case "classes" -> Access.classes(user);
            case "enrollments" -> Access.enrollments(user);
            case "students" -> Access.students(user);
            case "academic-years" -> Access.years(user);
            case "class-subjects" -> "SELECT id FROM class_subjects WHERE class_id IN (" + Access.classes(user) + ")";
            case "grades" -> "SELECT id FROM grades WHERE class_id IN (" + Access.classes(user) + ")";
            case "school-settings" -> null;
            default -> throw new Access.Denied();
        };
        if (scope != null && parts.length > 3 && !parts[3].isEmpty() && !path.equals("/api/grades/batch")) {
            requireScope(scope, parseParamLong(parts[3], "id"));
        }
    }

    private static void requireScope(String query, long id) throws SQLException {
        if (!Access.contains(query, id)) throw new Access.Denied();
    }

    private static void auth(HttpExchange ex) throws Exception {
        String path = ex.getRequestURI().getPath();
        String method = ex.getRequestMethod();
        var account = ACCOUNT.get();
        switch (path) {
            case "/api/auth/school-name" -> {
                if (!"GET".equals(method)) { methodNotAllowed(ex); return; }
                sendJson(ex, 200, Database.queryOne("SELECT school_name FROM school_settings WHERE id = 1"));
            }
            case "/api/auth/login" -> {
                if (!"POST".equals(method)) { methodNotAllowed(ex); return; }
                if (!Auth.allowAttempt(ex)) {
                    sendJson(ex, 429, Map.of("error", "تعداد تلاش‌ها زیاد است. کمی بعد دوباره تلاش کنید."));
                    return;
                }
                var body = readJsonBody(ex);
                var user = Auth.login(reqStr(body, "username"), password(body, "password"));
                if (user == null) {
                    sendJson(ex, 401, Map.of("error", "ورود با این نام کاربری و رمز ممکن نیست."));
                    return;
                }
                Auth.start(ex, user);
                sendJson(ex, 200, profile(user));
            }
            case "/api/auth/session" -> {
                if (!"GET".equals(method)) { methodNotAllowed(ex); return; }
                sendJson(ex, 200, profile(account));
            }
            case "/api/auth/avatar" -> {
                if (!"GET".equals(method)) { methodNotAllowed(ex); return; }
                sendAvatar(ex, ProfileAvatar.effective(account));
            }
            case "/api/auth/logout" -> {
                if (!"POST".equals(method)) { methodNotAllowed(ex); return; }
                Auth.end(ex, true);
                sendJson(ex, 200, Map.of("ok", true));
            }
            case "/api/auth/password" -> {
                if (!"POST".equals(method)) { methodNotAllowed(ex); return; }
                var body = readJsonBody(ex);
                if (!account.mustChange() && !Auth.verify(password(body, "current_password"), account.hash())) {
                    sendJson(ex, 403, Map.of("error", "رمز فعلی درست نیست."));
                    return;
                }
                String next = password(body, "password");
                if (next.length() < 12 || Auth.verify(next, account.hash())) {
                    throw new IllegalArgumentException("رمز تازه باید متفاوت و دست‌کم ۱۲ نویسه باشد.");
                }
                Database.execute("""
                    UPDATE users SET password_hash = ?, must_change_password = 0,
                        updated_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now') WHERE id = ?
                    """, Auth.hash(next), account.id());
                Auth.revoke(account.id());
                Auth.start(ex, Auth.login(account.username(), next));
                sendJson(ex, 200, Map.of("ok", true));
            }
            default -> notFound(ex);
        }
    }

    private static Map<String, Object> profile(Auth.Account user) throws SQLException {
        var result = new LinkedHashMap<String, Object>();
        result.put("username", user.username());
        result.put("is_admin", user.admin());
        result.put("teacher_id", user.teacherId());
        result.put("must_change_password", user.mustChange());
        var avatar = ProfileAvatar.effective(user);
        result.put("avatar_url", avatar == null ? null : "/api/auth/avatar");
        result.put("avatar_source", avatar == null ? null : avatar.source());
        return result;
    }

    private static String password(Map<String, Object> body, String key) {
        if (!(body.get(key) instanceof String value) || value.isBlank() || value.length() > 256) {
            throw new IllegalArgumentException("رمز عبور نامعتبر است.");
        }
        return value;
    }

    // 0) سلامت سرور
    private static final List<String> PROVINCES = List.of(
        "ارزگان", "بادغیس", "بامیان", "بدخشان", "بغلان", "بلخ", "پروان", "پکتیا",
        "پکتیکا", "پنجشیر", "تخار", "جوزجان", "خوست", "دایکندی", "زابل", "سرپل",
        "سمنگان", "غزنی", "غور", "فاریاب", "فراه", "کابل", "کاپیسا", "کندز",
        "کنر", "کندهار", "لغمان", "لوگر", "میدان وردک", "ننگرهار", "نورستان",
        "نیمروز", "هرات", "هلمند"
    );

    private static void uiSettings(HttpExchange ex) throws Exception {
        if (!"".equals(subPath(ex, "/api/ui-settings"))) { notFound(ex); return; }
        switch (ex.getRequestMethod()) {
            case "GET" -> sendJson(ex, 200, UiTemplates.response());
            case "PUT" -> {
                if (!ACCOUNT.get().admin()) throw new Access.Denied();
                UiTemplates.save(reqStr(readJsonBody(ex), "template"));
                sendJson(ex, 200, UiTemplates.response());
            }
            default -> methodNotAllowed(ex);
        }
    }

    private static void technicalSettings(HttpExchange ex) throws Exception {
        if (!ACCOUNT.get().admin()) throw new Access.Denied();
        if (!"".equals(subPath(ex, "/api/technical-settings"))) { notFound(ex); return; }
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        switch (ex.getRequestMethod()) {
            case "GET" -> sendJson(ex, 200, TechnicalSettings.load().response(mdns));
            case "PUT" -> sendJson(ex, 200, TechnicalSettings.save(readJsonBody(ex)).response(mdns));
            default -> methodNotAllowed(ex);
        }
    }

    private static void schoolSettings(HttpExchange ex) throws Exception {
        if ("/provinces".equals(subPath(ex, "/api/school-settings"))) {
            if ("GET".equals(ex.getRequestMethod())) sendJson(ex, 200, PROVINCES);
            else methodNotAllowed(ex);
            return;
        }
        if (!"".equals(subPath(ex, "/api/school-settings"))) {
            notFound(ex);
            return;
        }
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        switch (ex.getRequestMethod()) {
            case "GET" -> sendJson(ex, 200, Database.queryOne(Database.SCHOOL_SETTINGS_QUERY));
            case "PUT" -> {
                var body = readJsonBody(ex);
                var changes = new LinkedHashMap<String, Object>();
                for (String field : List.of("school_name", "province", "education_office")) {
                    changes.put(field, schoolSetting(body, field));
                }
                for (String field : Database.SCHOOL_STAFF_FIELDS) {
                    if (!body.containsKey(field)) continue;
                    if (!(body.get(field) instanceof String value) || value.contains("\r") || value.contains("\n")) {
                        throw new IllegalArgumentException("برای " + field + " یک متن تک‌خطی وارد کنید");
                    }
                    changes.put(field, value.strip());
                }
                String assignments = String.join(", ", changes.keySet().stream().map(field -> field + " = ?").toList());
                var settings = Database.writeTransaction(conn -> {
                    Database.execute(conn, "UPDATE school_settings SET " + assignments + " WHERE id = 1",
                        changes.values().toArray());
                    return Database.queryList(conn, Database.SCHOOL_SETTINGS_QUERY).getFirst();
                });
                sendJson(ex, 200, settings);
            }
            default -> methodNotAllowed(ex);
        }
    }

    private static String schoolSetting(Map<String, Object> body, String key) {
        if (body.get(key) instanceof String value && !value.isBlank()
                && !value.contains("\r") && !value.contains("\n")) {
            return value.strip();
        }
        throw new IllegalArgumentException("برای " + key + " یک متن تک‌خطی وارد کنید");
    }

    private static void health(HttpExchange ex) {
        if (!"GET".equals(ex.getRequestMethod())) { methodNotAllowed(ex); return; }
        sendJson(ex, 200, Map.of("status", "ok", "db", "sqlite"));
    }

    // 1) یوزرها: /api/users | /api/users/{id}
    private static void users(HttpExchange ex) throws Exception {
        String sub = subPath(ex, "/api/users");
        if (sub == null) { notFound(ex); return; }
        String method = ex.getRequestMethod();

        if (sub.matches("/[0-9]+/avatar")) {
            avatar(ex, "users", parseId(sub.substring(0, sub.lastIndexOf('/'))));
            return;
        }
        if (sub.isEmpty()) {
            switch (method) {
                case "GET" -> sendJson(ex, 200, Database.queryList(
                    "SELECT id, username, is_active, is_admin, created_at, updated_at, avatar_ref FROM users ORDER BY id"));
                case "POST" -> {
                    var body = readJsonBody(ex);
                    String username = reqStr(body, "username");
                    String password = password(body, "password");
                    int isActive = optBool(body, "is_active", true) ? 1 : 0;
                    long id = Database.insertAndReturnId(
                        "INSERT INTO users (username, password_hash, is_active) VALUES (?, ?, ?)",
                        username, Auth.hash(password), isActive
                    );
                    sendJson(ex, 201, Database.queryOne(
                        "SELECT id, username, is_active, is_admin, created_at, updated_at, avatar_ref FROM users WHERE id = ?", id));
                }
                default -> methodNotAllowed(ex);
            }
        } else if (isIdPath(sub)) {
            long id = parseId(sub);
            switch (method) {
                case "GET" -> {
                    var row = Database.queryOne(
                        "SELECT id, username, is_active, is_admin, created_at, updated_at, avatar_ref FROM users WHERE id = ?", id);
                    if (row == null) notFound(ex); else sendJson(ex, 200, row);
                }
                case "PUT", "PATCH" -> {
                    var existing = Database.queryOne("SELECT * FROM users WHERE id = ?", id);
                    if (existing == null) { notFound(ex); return; }
                    var body = readJsonBody(ex);

                    String username = body.containsKey("username")
                        ? reqStr(body, "username") : asStr(existing.get("username"));
                    String passwordHash = body.containsKey("password")
                        ? Auth.hash(password(body, "password")) : asStr(existing.get("password_hash"));
                    int isActive = body.containsKey("is_active")
                        ? (reqBool(body, "is_active") ? 1 : 0) : asLong(existing.get("is_active")).intValue();

                    if (asLong(existing.get("is_admin")) == 1
                            && (isActive != 1 || (body.containsKey("password") && password(body, "password").length() < 12))) {
                        throw new IllegalArgumentException("حساب مدیر باید فعال باشد و رمز تازه دست‌کم ۱۲ نویسه داشته باشد.");
                    }

                    Database.execute("""
                        UPDATE users
                        SET username = ?, password_hash = ?, is_active = ?, updated_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now')
                        WHERE id = ?
                    """, username, passwordHash, isActive, id);
                    if (body.containsKey("password") || isActive == 0) Auth.revoke(id);

                    sendJson(ex, 200, Database.queryOne(
                        "SELECT id, username, is_active, is_admin, created_at, updated_at, avatar_ref FROM users WHERE id = ?", id));
                }
                case "DELETE" -> {
                    if (Access.contains("SELECT id FROM users WHERE is_admin = 1", id)) throw new Access.Denied();
                    deleteById(ex, "users", id);
                    ProfileAvatar.deleteFile("users", id);
                    Auth.revoke(id);
                }
                default -> methodNotAllowed(ex);
            }
        } else {
            notFound(ex);
        }
    }

    // 2) اساتید: /api/teachers | /api/teachers/{id}
    private static void teachers(HttpExchange ex) throws Exception {
        String sub = subPath(ex, "/api/teachers");
        if (sub == null) { notFound(ex); return; }
        String method = ex.getRequestMethod();

        if (sub.matches("/[0-9]+/avatar")) {
            avatar(ex, "teachers", parseId(sub.substring(0, sub.lastIndexOf('/'))));
            return;
        }
        if (sub.isEmpty()) {
            switch (method) {
                case "GET" -> sendJson(ex, 200, Database.queryList("""
                    SELECT t.id, t.full_name, t.user_id, u.username, t.avatar_ref
                    FROM teachers t LEFT JOIN users u ON u.id = t.user_id
                    ORDER BY t.id
                """));
                case "POST" -> {
                    var body = readJsonBody(ex);
                    long id = Database.insertAndReturnId(
                        "INSERT INTO teachers (full_name, user_id) VALUES (?, ?)",
                        reqStr(body, "full_name"), optLong(body, "user_id")
                    );
                    sendJson(ex, 201, Database.queryOne("SELECT * FROM teachers WHERE id = ?", id));
                }
                default -> methodNotAllowed(ex);
            }
        } else if (isIdPath(sub)) {
            long id = parseId(sub);
            switch (method) {
                case "GET" -> {
                    var row = Database.queryOne("""
                        SELECT t.id, t.full_name, t.user_id, u.username, t.avatar_ref
                        FROM teachers t LEFT JOIN users u ON u.id = t.user_id
                        WHERE t.id = ?
                    """, id);
                    if (row == null) notFound(ex); else sendJson(ex, 200, row);
                }
                case "PUT", "PATCH" -> {
                    var existing = Database.queryOne("SELECT * FROM teachers WHERE id = ?", id);
                    if (existing == null) { notFound(ex); return; }
                    var body = readJsonBody(ex);

                    String fullName = body.containsKey("full_name")
                        ? reqStr(body, "full_name") : asStr(existing.get("full_name"));
                    Long userId = body.containsKey("user_id")
                        ? optLong(body, "user_id") : asLong(existing.get("user_id"));

                    Database.execute("UPDATE teachers SET full_name = ?, user_id = ? WHERE id = ?", fullName, userId, id);
                    sendJson(ex, 200, Database.queryOne("SELECT * FROM teachers WHERE id = ?", id));
                }
                case "DELETE" -> {
                    deleteById(ex, "teachers", id);
                    ProfileAvatar.deleteFile("teachers", id);
                }
                default -> methodNotAllowed(ex);
            }
        } else {
            notFound(ex);
        }
    }

    // 3) دروس: /api/subjects | /api/subjects/{id}
    private static void subjects(HttpExchange ex) throws Exception {
        String sub = subPath(ex, "/api/subjects");
        if (sub == null) { notFound(ex); return; }
        String method = ex.getRequestMethod();

        if (sub.isEmpty()) {
            switch (method) {
                case "GET" -> sendJson(ex, 200, Database.queryList("SELECT * FROM subjects ORDER BY id"));
                case "POST" -> {
                    var body = readJsonBody(ex);
                    long id = Database.insertAndReturnId("INSERT INTO subjects (name) VALUES (?)", reqStr(body, "name"));
                    sendJson(ex, 201, Database.queryOne("SELECT * FROM subjects WHERE id = ?", id));
                }
                default -> methodNotAllowed(ex);
            }
        } else if (isIdPath(sub)) {
            long id = parseId(sub);
            switch (method) {
                case "GET" -> {
                    var row = Database.queryOne("SELECT * FROM subjects WHERE id = ?", id);
                    if (row == null) notFound(ex); else sendJson(ex, 200, row);
                }
                case "PUT", "PATCH" -> {
                    var existing = Database.queryOne("SELECT * FROM subjects WHERE id = ?", id);
                    if (existing == null) { notFound(ex); return; }
                    var body = readJsonBody(ex);
                    String name = body.containsKey("name") ? reqStr(body, "name") : asStr(existing.get("name"));
                    Database.execute("UPDATE subjects SET name = ? WHERE id = ?", name, id);
                    sendJson(ex, 200, Database.queryOne("SELECT * FROM subjects WHERE id = ?", id));
                }
                case "DELETE" -> deleteById(ex, "subjects", id);
                default -> methodNotAllowed(ex);
            }
        } else {
            notFound(ex);
        }
    }

    // 4) سال درسی: /api/academic-years | /api/academic-years/{id}
    private static void academicYears(HttpExchange ex) throws Exception {
        String sub = subPath(ex, "/api/academic-years");
        if (sub == null) { notFound(ex); return; }
        String method = ex.getRequestMethod();

        if (sub.isEmpty()) {
            switch (method) {
                case "GET" -> sendJson(ex, 200, Database.queryList("SELECT * FROM academic_years"
                    + (ACCOUNT.get().admin() ? "" : " WHERE id IN (" + Access.years(ACCOUNT.get()) + ")") + " ORDER BY id"));
                case "POST" -> {
                    var body = readJsonBody(ex);
                    String start = civilDate(body, "start_date", null, true);
                    String end = civilDate(body, "end_date", null, true);
                    validateYearOrder(start, end);
                    long id = Database.insertAndReturnId(
                        "INSERT INTO academic_years (name, start_date, end_date) VALUES (?, ?, ?)",
                        reqStr(body, "name"), start, end
                    );
                    sendJson(ex, 201, Database.queryOne("SELECT * FROM academic_years WHERE id = ?", id));
                }
                default -> methodNotAllowed(ex);
            }
        } else if (isIdPath(sub)) {
            long id = parseId(sub);
            switch (method) {
                case "GET" -> {
                    var row = Database.queryOne("SELECT * FROM academic_years WHERE id = ?", id);
                    if (row == null) notFound(ex); else sendJson(ex, 200, row);
                }
                case "PUT", "PATCH" -> {
                    var existing = Database.queryOne("SELECT * FROM academic_years WHERE id = ?", id);
                    if (existing == null) { notFound(ex); return; }
                    var body = readJsonBody(ex);

                    String name = body.containsKey("name") ? reqStr(body, "name") : asStr(existing.get("name"));
                    String previousStart = asStr(existing.get("start_date"));
                    String previousEnd = asStr(existing.get("end_date"));
                    String start = civilDate(body, "start_date", previousStart, true);
                    String end = civilDate(body, "end_date", previousEnd, true);
                    if (!Objects.equals(start, previousStart) || !Objects.equals(end, previousEnd)) {
                        validateYearOrder(start, end);
                    }

                    Database.execute("""
                        UPDATE academic_years
                        SET name = ?, start_date = coalesce(?, start_date), end_date = coalesce(?, end_date)
                        WHERE id = ?
                    """, name, body.containsKey("start_date") ? start : null,
                         body.containsKey("end_date") ? end : null, id);
                    sendJson(ex, 200, Database.queryOne("SELECT * FROM academic_years WHERE id = ?", id));
                }
                case "DELETE" -> deleteById(ex, "academic_years", id);
                default -> methodNotAllowed(ex);
            }
        } else {
            notFound(ex);
        }
    }

    // 5) کلاس‌ها: /api/classes | /api/classes/{id}
    private static void classes(HttpExchange ex) throws Exception {
        String sub = subPath(ex, "/api/classes");
        if (sub == null) { notFound(ex); return; }
        String method = ex.getRequestMethod();

        if (sub.matches("/\\d+/reports")) {
            if (!"GET".equals(method)) { methodNotAllowed(ex); return; }
            long classId = parseId(sub.substring(0, sub.lastIndexOf('/')));
            var query = parseQuery(ex);
            String layout = query.get("layout");
            if ("grade12-statistics".equals(layout) || "grade12-statistics-all".equals(layout)) {
                boolean all = "grade12-statistics-all".equals(layout);
                if (all && !ACCOUNT.get().admin()) throw new Access.Denied();
                var stats = ClassReport.grade12Statistics(classId, all);
                if (stats == null) notFound(ex); else sendJson(ex, 200, stats);
                return;
            }
            var term = Enums.parseEnum(Enums.Term.class, query.get("term"), null);
            if (term == null) throw new IllegalArgumentException("دورهٔ گزارش را انتخاب کنید.");
            var report = ClassReport.load(classId, term, layout);
            if (report == null) notFound(ex); else sendJson(ex, 200, report);
            return;
        }

        if (sub.matches("/\\d+/results/finalize")) {
            if (!"POST".equals(method)) { methodNotAllowed(ex); return; }
            long classId = parseId(sub.substring(0, sub.indexOf('/', 1)));
            var term = finalizationTerm(ex);
            var outcomes = Database.writeTransaction(conn -> {
                if (Database.queryList(conn, "SELECT id FROM classes WHERE id = ?", classId).isEmpty()) return null;
                var enrollments = Database.queryList(conn, "SELECT id FROM enrollments WHERE class_id = ? ORDER BY id", classId);
                var results = new ArrayList<Map<String, Object>>();
                for (var row : enrollments) {
                    results.add(ResultFinalization.finalizeTerm(conn, asLong(row.get("id")), term));
                }
                return results;
            });
            if (outcomes == null) notFound(ex);
            else sendJson(ex, 200, Map.of("class_id", classId, "term", term.name(), "outcomes", outcomes));
            return;
        }

        if (sub.isEmpty()) {
            switch (method) {
                case "GET" -> {
                    var q = parseQuery(ex);
                    StringBuilder sql = new StringBuilder("""
                        SELECT c.*, ay.name AS academic_year_name, t.full_name AS homeroom_teacher_name
                        FROM classes c JOIN academic_years ay ON ay.id = c.academic_year_id
                        LEFT JOIN teachers t ON t.id = c.homeroom_teacher_id WHERE 1=1
                        """);
                    if (!ACCOUNT.get().admin()) sql.append(" AND c.id IN (").append(Access.classes(ACCOUNT.get())).append(")");
                    if (q.containsKey("academic_year_id")) {
                        sql.append(" AND c.academic_year_id = ?");
                        sendJson(ex, 200, Database.queryList(sql + " ORDER BY c.id",
                            parseParamLong(q.get("academic_year_id"), "academic_year_id")));
                    } else {
                        sendJson(ex, 200, Database.queryList(sql + " ORDER BY c.id"));
                    }
                }
                case "POST" -> {
                    var body = readJsonBody(ex);
                    Long deprivationDays = instructionalDays(body, "deprivation_days");
                    Long firstDeprivationDays = instructionalDays(body, "term1_deprivation_days");
                    long id = Database.insertAndReturnId("""
                        INSERT INTO classes (name, grade_level, section_group, academic_year_id, homeroom_teacher_id,
                                             deprivation_days, term1_deprivation_days, term1_instructional_days, term2_instructional_days, shift,
                                             committee_member_1, committee_member_2, committee_member_3, academic_director, head_teacher)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                        reqStr(body, "name"),
                        reqStr(body, "grade_level"),
                        reqStr(body, "section_group"),
                        reqLong(body, "academic_year_id"),
                        optLong(body, "homeroom_teacher_id"),
                        deprivationDays, firstDeprivationDays,
                        instructionalDays(body, "term1_instructional_days"),
                        instructionalDays(body, "term2_instructional_days"), optStr(body,"shift"),
                        classStaff(body, Map.of(), "committee_member_1"), classStaff(body, Map.of(), "committee_member_2"),
                        classStaff(body, Map.of(), "committee_member_3"), classStaff(body, Map.of(), "academic_director"),
                        classStaff(body, Map.of(), "head_teacher")
                    );
                    sendJson(ex, 201, Database.queryOne("SELECT * FROM classes WHERE id = ?", id));
                }
                default -> methodNotAllowed(ex);
            }
        } else if (isIdPath(sub)) {
            long id = parseId(sub);
            switch (method) {
                case "GET" -> {
                    var row = Database.queryOne("""
                        SELECT c.*, ay.name AS academic_year_name, t.full_name AS homeroom_teacher_name
                        FROM classes c
                        JOIN academic_years ay ON ay.id = c.academic_year_id
                        LEFT JOIN teachers t ON t.id = c.homeroom_teacher_id
                        WHERE c.id = ?
                    """, id);
                    if (row == null) notFound(ex); else sendJson(ex, 200, row);
                }
                case "PUT", "PATCH" -> {
                    var existing = Database.queryOne("SELECT * FROM classes WHERE id = ?", id);
                    if (existing == null) { notFound(ex); return; }
                    var body = readJsonBody(ex);

                    String name = body.containsKey("name") ? reqStr(body, "name") : asStr(existing.get("name"));
                    String gradeLevel = body.containsKey("grade_level") ? reqStr(body, "grade_level") : asStr(existing.get("grade_level"));
                    String sectionGroup = body.containsKey("section_group") ? reqStr(body, "section_group") : asStr(existing.get("section_group"));
                    long ayId = body.containsKey("academic_year_id") ? reqLong(body, "academic_year_id") : asLong(existing.get("academic_year_id"));
                    Long hrId = body.containsKey("homeroom_teacher_id") ? optLong(body, "homeroom_teacher_id") : asLong(existing.get("homeroom_teacher_id"));
                    Long deprivationDays = editedInstructionalDays(body, existing, "deprivation_days");

                    Database.execute("""
                        UPDATE classes
                        SET name = ?, grade_level = ?, section_group = ?, academic_year_id = ?, homeroom_teacher_id = ?,
                            deprivation_days = ?, term1_deprivation_days = ?, term1_instructional_days = ?, term2_instructional_days = ?, shift = ?,
                            committee_member_1 = ?, committee_member_2 = ?, committee_member_3 = ?, academic_director = ?, head_teacher = ?
                        WHERE id = ?
                    """, name, gradeLevel, sectionGroup, ayId, hrId, deprivationDays,
                        editedInstructionalDays(body, existing, "term1_deprivation_days"),
                        editedInstructionalDays(body, existing, "term1_instructional_days"),
                        editedInstructionalDays(body, existing, "term2_instructional_days"), body.containsKey("shift") ? optStr(body,"shift") : existing.get("shift"),
                        classStaff(body, existing, "committee_member_1"), classStaff(body, existing, "committee_member_2"),
                        classStaff(body, existing, "committee_member_3"), classStaff(body, existing, "academic_director"),
                        classStaff(body, existing, "head_teacher"), id);
                    sendJson(ex, 200, Database.queryOne("SELECT * FROM classes WHERE id = ?", id));
                }
                case "DELETE" -> deleteById(ex, "classes", id);
                default -> methodNotAllowed(ex);
            }
        } else {
            notFound(ex);
        }
    }

    private static String classStaff(Map<String, Object> body, Map<String, Object> existing, String field) {
        Object raw = body.containsKey(field) ? body.get(field) : existing.get(field);
        if (raw == null) return "";
        if (!(raw instanceof String value) || value.contains("\r") || value.contains("\n")) {
            throw new IllegalArgumentException("نام مسئول باید متن تک‌خطی باشد.");
        }
        return value.strip();
    }

    private static Long editedInstructionalDays(Map<String, Object> body, Map<String, Object> existing, String key) {
        return body.containsKey(key) ? instructionalDays(body, key) : asLong(existing.get(key));
    }

    private static Long instructionalDays(Map<String, Object> body, String key) {
        Object value = body.get(key);
        if (value == null) return null;
        try {
            long days = new java.math.BigDecimal(value.toString()).longValueExact();
            if (days >= 0) return days;
        } catch (NumberFormatException | ArithmeticException ignored) {
            // Fractional values and numbers outside the SQLite integer range are invalid.
        }
        throw new IllegalArgumentException("ایام تعلیمی باید عدد صحیح نامنفی باشد.");
    }

    private static void timetables(HttpExchange ex) throws Exception {
        String sub=subPath(ex,"/api/timetables");
        if(sub==null || !sub.matches("/[0-9]+(?:/(validate|generate|status|cancel|publish|personal|report))?")) {
            notFound(ex); return;
        }
        String[] parts=sub.substring(1).split("/");
        long year=parseParamLong(parts[0],"academic_year_id");
        String action=parts.length==1?"":parts[1];
        String method=ex.getRequestMethod();
        if(action.equals("personal")&&"GET".equals(method)&&!ACCOUNT.get().admin()) {
            sendJson(ex,200,Timetable.personal(year,ACCOUNT.get().teacherId()));return;
        }
        if(!ACCOUNT.get().admin())throw new Access.Denied();
        if("GET".equals(method)) {
            if(action.isEmpty()) sendJson(ex,200,Timetable.load(year));
            else if(action.equals("status")) sendJson(ex,200,Timetable.status(year));
            else if(action.equals("report")) sendJson(ex,200,Timetable.report(year));
            else methodNotAllowed(ex);
            return;
        }
        if(!"POST".equals(method)) {methodNotAllowed(ex);return;}
        if(action.equals("cancel")) {sendJson(ex,200,Timetable.cancel(year));return;}
        var body=readJsonBody(ex);
        var draft=Timetable.object(body.get("draft"));
        switch(action) {
            case "validate" -> sendJson(ex,200,Timetable.validate(year,draft));
            case "generate" -> sendJson(ex,202,Timetable.generate(year,draft));
            case "", "publish" -> sendJson(ex,200,Timetable.save(year,reqLong(body,"revision"),draft,action.equals("publish")));
            default -> methodNotAllowed(ex);
        }
    }

    // 5.5) دروس کلاس‌ها: /api/class-subjects | /api/class-subjects/{id} | /api/class-subjects/copy
    private static void classSubjects(HttpExchange ex) throws Exception {
        String sub = subPath(ex, "/api/class-subjects");
        if (sub == null) { notFound(ex); return; }
        String method = ex.getRequestMethod();

        if (sub.isEmpty()) {
            switch (method) {
                case "GET" -> {
                    var q = parseQuery(ex);
                    StringBuilder sql = new StringBuilder("""
                        SELECT cs.*,
                               c.name AS class_name,
                               c.academic_year_id,
                               ay.name AS academic_year_name,
                               s.name AS subject_name,
                               t.full_name AS teacher_name
                        FROM class_subjects cs
                        JOIN classes c ON c.id = cs.class_id
                        JOIN academic_years ay ON ay.id = c.academic_year_id
                        JOIN subjects s ON s.id = cs.subject_id
                        LEFT JOIN teachers t ON t.id = cs.teacher_id
                        WHERE 1=1
                    """);
                    if (!ACCOUNT.get().admin()) sql.append(" AND cs.class_id IN (").append(Access.classes(ACCOUNT.get())).append(")");
                    List<Object> params = new ArrayList<>();
                    if (q.containsKey("class_id")) {
                        sql.append(" AND cs.class_id = ?");
                        params.add(parseParamLong(q.get("class_id"), "class_id"));
                    }
                    if (q.containsKey("subject_id")) {
                        sql.append(" AND cs.subject_id = ?");
                        params.add(parseParamLong(q.get("subject_id"), "subject_id"));
                    }
                    if (q.containsKey("teacher_id")) {
                        sql.append(" AND cs.teacher_id = ?");
                        params.add(parseParamLong(q.get("teacher_id"), "teacher_id"));
                    }
                    if (q.containsKey("count")) {
                        sendJson(ex, 200, Database.queryOne("SELECT COUNT(*) AS total FROM (" + sql + ")", params.toArray()));
                    } else {
                        sql.append(" ORDER BY cs.class_id, cs.sort_order, cs.id");
                        sendJson(ex, 200, Database.queryList(sql.toString(), params.toArray()));
                    }
                }
                case "POST" -> {
                    var body = readJsonBody(ex);
                    long classId = reqLong(body, "class_id");
                    long subjectId = reqLong(body, "subject_id");
                    Long teacherId = optLong(body, "teacher_id");
                    long sortOrder = optLong(body, "sort_order", 0L);

                    long id = Database.insertAndReturnId("""
                        INSERT INTO class_subjects (class_id, subject_id, teacher_id, sort_order)
                        VALUES (?, ?, ?, ?)
                    """, classId, subjectId, teacherId, sortOrder);

                    sendJson(ex, 201, Database.queryOne("SELECT * FROM class_subjects WHERE id = ?", id));
                }
                default -> methodNotAllowed(ex);
            }
        } else if ("/copy".equals(sub)) {
            if (!"POST".equals(method)) { methodNotAllowed(ex); return; }
            var body = readJsonBody(ex);
            long sourceClassId = reqLong(body, "source_class_id");
            long targetClassId = reqLong(body, "target_class_id");
            if (sourceClassId == targetClassId) {
                throw new IllegalArgumentException("کلاس مبدا و مقصد نمی‌توانند یکسان باشند");
            }
            if (Database.queryOne("SELECT id FROM classes WHERE id = ?", sourceClassId) == null) {
                throw new IllegalArgumentException("کلاس مبدا یافت نشد");
            }
            if (Database.queryOne("SELECT id FROM classes WHERE id = ?", targetClassId) == null) {
                throw new IllegalArgumentException("کلاس مقصد یافت نشد");
            }

            int inserted = Database.execute("""
                INSERT OR IGNORE INTO class_subjects (class_id, subject_id, teacher_id, sort_order)
                SELECT ?, subject_id, teacher_id, sort_order
                FROM class_subjects
                WHERE class_id = ?
            """, targetClassId, sourceClassId);

            sendJson(ex, 200, Map.of("copied", inserted, "target_class_id", targetClassId));
        } else if (isIdPath(sub)) {
            long id = parseId(sub);
            switch (method) {
                case "GET" -> {
                    var row = Database.queryOne("""
                        SELECT cs.*,
                               c.name AS class_name,
                               ay.name AS academic_year_name,
                               s.name AS subject_name,
                               t.full_name AS teacher_name
                        FROM class_subjects cs
                        JOIN classes c ON c.id = cs.class_id
                        JOIN academic_years ay ON ay.id = c.academic_year_id
                        JOIN subjects s ON s.id = cs.subject_id
                        LEFT JOIN teachers t ON t.id = cs.teacher_id
                        WHERE cs.id = ?
                    """, id);
                    if (row == null) notFound(ex); else sendJson(ex, 200, row);
                }
                case "PUT", "PATCH" -> {
                    var existing = Database.queryOne("SELECT * FROM class_subjects WHERE id = ?", id);
                    if (existing == null) { notFound(ex); return; }
                    var body = readJsonBody(ex);

                    long classId = body.containsKey("class_id")
                        ? reqLong(body, "class_id") : asLong(existing.get("class_id"));
                    long subjectId = body.containsKey("subject_id")
                        ? reqLong(body, "subject_id") : asLong(existing.get("subject_id"));
                    Long teacherId = body.containsKey("teacher_id")
                        ? optLong(body, "teacher_id") : asLong(existing.get("teacher_id"));
                    long sortOrder = body.containsKey("sort_order")
                        ? optLong(body, "sort_order", 0L) : asLongDef(existing.get("sort_order"), 0L);

                    Database.execute("""
                        UPDATE class_subjects
                        SET class_id = ?, subject_id = ?, teacher_id = ?, sort_order = ?, updated_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now')
                        WHERE id = ?
                    """, classId, subjectId, teacherId, sortOrder, id);

                    sendJson(ex, 200, Database.queryOne("SELECT * FROM class_subjects WHERE id = ?", id));
                }
                case "DELETE" -> deleteById(ex, "class_subjects", id);
                default -> methodNotAllowed(ex);
            }
        } else {
            notFound(ex);
        }
    }

    private static void sendAvatar(HttpExchange ex, ProfileAvatar.Image image) throws IOException {
        if (image == null) { notFound(ex); return; }
        byte[] bytes;
        try { bytes = Files.readAllBytes(image.path()); }
        catch (NoSuchFileException e) { notFound(ex); return; }
        ex.getResponseHeaders().set("Content-Type", image.contentType());
        ex.getResponseHeaders().set("Cache-Control", "private, no-store");
        ex.sendResponseHeaders(200, bytes.length);
        try (OutputStream out = ex.getResponseBody()) { out.write(bytes); }
    }

    private static void avatar(HttpExchange ex, String resource, long id) throws Exception {
        if (Database.queryOne("SELECT id FROM " + resource + " WHERE id = ?", id) == null) {
            notFound(ex); return;
        }
        switch (ex.getRequestMethod()) {
            case "GET" -> sendAvatar(ex, ProfileAvatar.own(resource, id));
            case "PUT" -> {
                String contentType = ex.getRequestHeaders().getFirst("Content-Type");
                if (contentType != null && contentType.startsWith("application/json")) {
                    String ref = reqStr(readJsonBody(ex), "avatar_ref");
                    if (!ProfileAvatar.isPreset(ref)) throw new IllegalArgumentException("تصویر آماده نامعتبر است.");
                    ProfileAvatar.save(resource, id, ref, null);
                } else {
                    int limit = 5 * 1024 * 1024;
                    byte[] upload;
                    try (InputStream in = ex.getRequestBody()) { upload = in.readNBytes(limit + 1); }
                    if (upload.length > limit) {
                        sendJson(ex, 413, Map.of("error", "حجم عکس نباید بیشتر از ۵ مگابایت باشد"));
                        return;
                    }
                    ProfileAvatar.save(resource, id, null, StudentPhoto.normalize(upload, 512));
                }
                sendJson(ex, 200, Map.of("ok", true));
            }
            case "DELETE" -> {
                ProfileAvatar.save(resource, id, null, null);
                sendJson(ex, 200, Map.of("ok", true));
            }
            default -> methodNotAllowed(ex);
        }
    }

    // 6) دانش‌آموزان: /api/students | /api/students/{id}
    private static void studentPhoto(HttpExchange ex, long id) throws Exception {
        ex.getResponseHeaders().set("Cache-Control", "private, no-store");
        switch (ex.getRequestMethod()) {
            case "GET" -> {
                var student = Database.queryOne("SELECT photo_path FROM students WHERE id = ?", id);
                if (student == null || student.get("photo_path") == null) { notFound(ex); return; }
                byte[] bytes;
                try {
                    bytes = Files.readAllBytes(StudentPhoto.path(id));
                } catch (NoSuchFileException e) {
                    notFound(ex);
                    return;
                }
                ex.getResponseHeaders().set("Content-Type", "image/jpeg");
                ex.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
                ex.sendResponseHeaders(200, bytes.length);
                try (OutputStream out = ex.getResponseBody()) { out.write(bytes); }
            }
            case "PUT" -> {
                int limit = 5 * 1024 * 1024;
                byte[] upload;
                try (InputStream in = ex.getRequestBody()) { upload = in.readNBytes(limit + 1); }
                if (upload.length > limit) {
                    sendJson(ex, 413, Map.of("error", "حجم عکس نباید بیشتر از ۵ مگابایت باشد"));
                    return;
                }
                byte[] jpeg = StudentPhoto.normalize(upload);
                String url = StudentPhoto.url(id);
                synchronized (StudentPhoto.class) {
                    var student = Database.queryOne("SELECT photo_path FROM students WHERE id = ?", id);
                    if (student == null) { notFound(ex); return; }
                    StudentPhoto.write(id, jpeg);
                    Database.execute("""
                        UPDATE students SET photo_path = ?, updated_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now')
                        WHERE id = ?
                    """, url, id);
                }
                sendJson(ex, 200, Map.of("photo_path", url));
            }
            default -> methodNotAllowed(ex);
        }
    }

    private static final List<String> STUDENT_FIELDS = List.of(
        "first_name", "father_name", "grandfather_name", "last_name", "first_name_en",
        "father_name_en", "grandfather_name_en", "mother_tongue", "electronic_tazkira_number", "birth_date",
        "current_residence", "permanent_residence", "last_name_en", "father_occupation", "paper_tazkira_number",
        "paper_tazkira_volume", "paper_tazkira_page", "paper_tazkira_record", "brother_name", "paternal_uncle_name",
        "maternal_uncle_name", "paternal_cousin_name", "maternal_cousin_name", "relative_phone", "blood_group",
        "disability_type", "orphan_type", "father_tongue", "father_tazkira_number", "father_education_level",
        "guardian_name", "guardian_phone");
    private static final List<String> MEMBERSHIP_FIELDS = List.of(
        "admission_type", "admission_year", "admission_date", "admission_grade", "admission_section",
        "admission_letter_number", "admission_authority");
    private static final Set<String> ADMISSION_TYPES = Set.of(
        "NEW_ADMISSION", "PLACEMENT", "IMMIGRANT", "READMISSION", "TRANSFER_IN");

    private static Object studentValue(Map<String, Object> body, String field) {
        return switch (field) {
            case "first_name", "father_name" -> reqStr(body, field);
            case "birth_date" -> civilDate(body, field, null, false);
            default -> optStr(body, field);
        };
    }

    private static Object membershipValue(Map<String, Object> body, String field) {
        return switch (field) {
            case "admission_type" -> {
                String value = optStr(body, field);
                if (value != null && !ADMISSION_TYPES.contains(value))
                    throw new IllegalArgumentException("نوع شمولیت نامعتبر است.");
                yield value;
            }
            case "admission_year" -> {
                Long year = optLong(body, field);
                if (year != null && (year < 1 || year > 9999))
                    throw new IllegalArgumentException("سال شمولیت نامعتبر است.");
                yield year;
            }
            case "admission_date" -> civilDate(body, field, null, false);
            default -> optStr(body, field);
        };
    }

    private static long insertRecord(java.sql.Connection conn, String table, Map<String, Object> values) throws SQLException {
        return Database.insertAndReturnId(conn, "INSERT INTO " + table + " (" + String.join(",", values.keySet())
            + ") VALUES (" + String.join(",", Collections.nCopies(values.size(), "?")) + ")", values.values().toArray());
    }

    private static void updateRecord(java.sql.Connection conn, String table, long id, Map<String, Object> values) throws SQLException {
        if (values.isEmpty()) return;
        var args = new ArrayList<>(values.values());
        args.add(id);
        Database.execute(conn, "UPDATE " + table + " SET "
            + String.join(",", values.keySet().stream().map(key -> key + "=?").toList())
            + ", updated_at=strftime('%Y-%m-%dT%H:%M:%fZ','now') WHERE id=?", args.toArray());
    }

    private static long insertMembership(java.sql.Connection conn, long studentId, Map<String, Object> body, boolean readmission) throws SQLException {
        var values = new LinkedHashMap<String, Object>();
        values.put("student_id", studentId);
        values.put("asas_number", reqStr(body, "asas_number").strip());
        for (String field : MEMBERSHIP_FIELDS) values.put(field, membershipValue(body, field));
        if (readmission) values.put("admission_type", "READMISSION");
        return insertRecord(conn, "student_memberships", values);
    }

    private static long createStudent(java.sql.Connection conn, Map<String, Object> body, Long classId) throws SQLException {
        var values = new LinkedHashMap<String, Object>();
        for (String field : STUDENT_FIELDS) values.put(field, studentValue(body, field));
        long studentId = insertRecord(conn, "students", values);
        long membershipId = insertMembership(conn, studentId, body, false);
        if (classId != null) Database.execute(conn, "INSERT INTO enrollments (membership_id,class_id) VALUES (?,?)", membershipId, classId);
        return studentId;
    }

    private static String membershipScope() {
        return ACCOUNT.get().admin() ? "1=1" : "m.id IN (" + Access.memberships(ACCOUNT.get()) + ")";
    }

    private static List<Map<String, Object>> studentRows(Map<String, String> query, Long studentId) throws SQLException {
        return studentRows(query, studentId, null);
    }

    private static List<Map<String, Object>> studentRows(Map<String, String> query, Long studentId, Map<String, Object> page) throws SQLException {
        String scope = membershipScope();
        StringBuilder sql = new StringBuilder("SELECT s.* FROM students s WHERE EXISTS (SELECT 1 FROM student_memberships m WHERE m.student_id=s.id AND " + scope + ")");
        var args = new ArrayList<Object>();
        if (studentId != null) { sql.append(" AND s.id=?"); args.add(studentId); }
        if (query.containsKey("asas_number")) {
            sql.append(" AND EXISTS (SELECT 1 FROM student_memberships m WHERE m.student_id=s.id AND " + scope + " AND m.asas_number=?)");
            args.add(query.get("asas_number"));
        } else if (query.containsKey("q") && !query.get("q").isBlank()) {
            String like = "%" + query.get("q").strip() + "%";
            sql.append(" AND (s.first_name LIKE ? OR s.father_name LIKE ? OR s.last_name LIKE ? OR EXISTS (SELECT 1 FROM student_memberships m WHERE m.student_id=s.id AND " + scope + " AND m.asas_number LIKE ?))");
            Collections.addAll(args, like, like, like, like);
        }
        try (var conn = Database.connect()) {
            conn.setAutoCommit(false);
            if (page != null) {
                page.put("total", Database.queryList(conn, "SELECT COUNT(*) AS total FROM (" + sql + ")", args.toArray()).getFirst().get("total"));
                if (query.containsKey("count")) return List.of();
            }
            String ordered = sql + " ORDER BY s.id";
            if (page != null) {
                long limit = parseParamLong(query.getOrDefault("limit", "50"), "limit");
                long offset = parseParamLong(query.getOrDefault("offset", "0"), "offset");
                if (limit < 1 || limit > 100 || offset < 0) throw new IllegalArgumentException("صفحه‌بندی نامعتبر است.");
                ordered += " LIMIT ? OFFSET ?";
                args.add(limit);
                args.add(offset);
            }
            var students = Database.queryList(conn, ordered, args.toArray());
            var memberships = Database.queryList(conn, "SELECT m.* FROM student_memberships m WHERE " + scope
                + " AND m.student_id IN (SELECT selected.id FROM (" + ordered + ") selected) ORDER BY m.id DESC", args.toArray());
            var byStudent = new HashMap<Object, List<Map<String, Object>>>();
            for (var membership : memberships) byStudent.computeIfAbsent(membership.get("student_id"), key -> new ArrayList<>()).add(membership);
            for (var student : students) {
                var history = byStudent.get(student.get("id"));
                var current = history.getFirst();
                student.put("membership_id", current.get("id"));
                for (String field : MEMBERSHIP_FIELDS) student.put(field, current.get(field));
                for (String field : List.of("asas_number","is_dismissed","dismissed_at","superseded_at")) student.put(field, current.get(field));
                student.put("memberships", history);
            }
            conn.commit();
            return students;
        }
    }

    private static Map<String, Object> studentRow(long id) throws SQLException {
        var rows = studentRows(Map.of(), id);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private static void studentMembershipAction(HttpExchange ex, long studentId, String action) throws Exception {
        if (!ACCOUNT.get().admin()) throw new Access.Denied();
        if (!"POST".equals(ex.getRequestMethod())) { methodNotAllowed(ex); return; }
        var body = readJsonBody(ex);
        boolean found = Database.writeTransaction(conn -> {
            var rows = Database.queryList(conn, "SELECT * FROM student_memberships WHERE student_id=? AND superseded_at IS NULL", studentId);
            if (rows.isEmpty()) return false;
            long membershipId = asLong(rows.getFirst().get("id"));
            if (body.containsKey("membership_id") && reqLong(body, "membership_id") != membershipId)
                throw new IllegalArgumentException("عضویت جاری تغییر کرده است؛ اطلاعات را تازه کنید.");
            if (action.equals("readmit")) {
                Database.execute(conn, "UPDATE student_memberships SET superseded_at=strftime('%Y-%m-%dT%H:%M:%fZ','now'), updated_at=strftime('%Y-%m-%dT%H:%M:%fZ','now') WHERE id=?", membershipId);
                insertMembership(conn, studentId, body, true);
            } else {
                var changes = new LinkedHashMap<String,Object>();
                changes.put("is_dismissed", 1);
                changes.put("dismissed_at", Objects.requireNonNullElse(civilDate(body,"dismissed_at",null,false),
                    java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kabul")).toString()));
                changes.put("dismissal_letter_number", optStr(body,"dismissal_letter_number"));
                changes.put("dismissal_authority", optStr(body,"dismissal_authority"));
                if (asLong(rows.getFirst().get("is_dismissed")) == 0) updateRecord(conn,"student_memberships",membershipId,changes);
            }
            return true;
        });
        if (!found) notFound(ex); else sendJson(ex, 200, studentRow(studentId));
    }

    private static void bulkStudents(HttpExchange ex) throws Exception {
        if (!ACCOUNT.get().admin()) throw new Access.Denied();
        if (!"POST".equals(ex.getRequestMethod())) { methodNotAllowed(ex); return; }
        var request = readJsonBody(ex);
        Long classId = optLong(request, "class_id");
        if (classId != null && classId <= 0) throw new IllegalArgumentException("صنف نامعتبر است.");
        Object input = request.get("students");
        if (!(input instanceof List<?> rows) || rows.isEmpty() || rows.size() > 1000)
            throw new IllegalArgumentException("بین ۱ تا ۱۰۰۰ دانش‌آموز وارد کنید.");
        var values = new ArrayList<Map<String, Object>>();
        var numbers = new HashSet<String>();
        for (int i = 0; i < rows.size(); i++) {
            try {
                if (!(rows.get(i) instanceof Map<?, ?> raw)) throw new IllegalArgumentException("اطلاعات نامعتبر است.");
                var body = new HashMap<String, Object>();
                for (var entry : raw.entrySet()) {
                    if (!(entry.getKey() instanceof String key)) throw new IllegalArgumentException("عنوان نامعتبر است.");
                    body.put(key, entry.getValue());
                }
                for (String field : STUDENT_FIELDS) studentValue(body, field);
                for (String field : MEMBERSHIP_FIELDS) membershipValue(body, field);
                if (!numbers.add(reqStr(body, "asas_number").strip())) throw new IllegalArgumentException("نمبر اساس تکراری است.");
                values.add(body);
            } catch (IllegalArgumentException error) {
                throw new IllegalArgumentException("ردیف " + (i + 1) + ": " + error.getMessage());
            }
        }
        Database.writeTransaction(conn -> {
            if (classId != null && Database.queryList(conn, "SELECT id FROM classes WHERE id = ?", classId).isEmpty())
                throw new IllegalArgumentException("صنف انتخاب‌شده یافت نشد.");
            for (int i = 0; i < values.size(); i++) {
                var row = values.get(i);
                if (!Database.queryList(conn, "SELECT id FROM student_memberships WHERE asas_number = ?", reqStr(row, "asas_number").strip()).isEmpty())
                    throw new IllegalArgumentException("ردیف " + (i + 1) + ": نمبر اساس قبلاً ثبت شده است.");
                createStudent(conn, row, classId);
            }
            return null;
        });
        sendJson(ex, 201, Map.of("count", values.size(), "enrolled_count", classId == null ? 0 : values.size()));
    }

    private static void students(HttpExchange ex) throws Exception {
        String sub = subPath(ex, "/api/students");
        if (sub == null) { notFound(ex); return; }
        String method = ex.getRequestMethod();

        if (sub.equals("/bulk")) { bulkStudents(ex); return; }
        if (sub.matches("/\\d+/record")) {
            if (!"GET".equals(method)) { methodNotAllowed(ex); return; }
            long id = parseId(sub.substring(0, sub.lastIndexOf('/')));
            long membershipId = parseParamLong(parseQuery(ex).get("membership_id"), "membership_id");
            var account = ACCOUNT.get();
            if (!account.admin()) requireScope(Access.memberships(account), membershipId);
            var record = StudentRecord.load(id, membershipId, account);
            if (record == null) notFound(ex); else sendJson(ex, 200, record);
            return;
        }
        if (sub.matches("/\\d+/(readmit|dismiss)")) {
            int slash = sub.lastIndexOf('/');
            studentMembershipAction(ex, parseId(sub.substring(0, slash)), sub.substring(slash + 1));
            return;
        }


        if (sub.matches("/\\d+/photo")) {
            studentPhoto(ex, parseId(sub.substring(0, sub.lastIndexOf('/'))));
            return;
        }

        if (sub.isEmpty()) {
            switch (method) {
                case "GET" -> {
                    var query = parseQuery(ex);
                    if (query.containsKey("limit") || query.containsKey("offset") || query.containsKey("count")) {
                        var page = new LinkedHashMap<String, Object>();
                        var rows = studentRows(query, null, page);
                        if (!query.containsKey("count")) page.put("rows", rows);
                        sendJson(ex, 200, page);
                    } else sendJson(ex, 200, studentRows(query, null));
                }
                case "POST" -> {
                    var body = readJsonBody(ex);
                    long id = Database.writeTransaction(conn -> createStudent(conn, body, null));
                    sendJson(ex, 201, studentRow(id));
                }
                default -> methodNotAllowed(ex);
            }
        } else if (isIdPath(sub)) {
            long id = parseId(sub);
            switch (method) {
                case "GET" -> {
                    var row = studentRow(id);
                    if (row == null) notFound(ex); else sendJson(ex, 200, row);
                }
                case "PUT", "PATCH" -> {
                    var existing = studentRow(id);
                    if (existing == null) { notFound(ex); return; }
                    var body = readJsonBody(ex);
                    if (body.containsKey("asas_number") && !Objects.equals(reqStr(body,"asas_number").strip(), existing.get("asas_number")))
                        throw new IllegalArgumentException("برای نمبر اساس جدید از شمولیت مجدد استفاده کنید.");
                    Database.writeTransaction(conn -> {
                        var identity = new LinkedHashMap<String,Object>();
                        var membership = new LinkedHashMap<String,Object>();
                        for (String field : STUDENT_FIELDS)
                            if (body.containsKey(field)) identity.put(field, studentValue(body, field));
                        for (String field : MEMBERSHIP_FIELDS)
                            if (body.containsKey(field)) membership.put(field, membershipValue(body, field));
                        updateRecord(conn, "students", id, identity);
                        updateRecord(conn, "student_memberships", asLong(existing.get("membership_id")), membership);
                        return null;
                    });
                    sendJson(ex, 200, studentRow(id));
                }
                case "DELETE" -> {
                    synchronized (StudentPhoto.class) {
                        int affected = Database.execute("DELETE FROM students WHERE id = ?", id);
                        if (affected == 0) { notFound(ex); return; }
                        try {
                            Files.deleteIfExists(StudentPhoto.path(id));
                        } catch (IOException e) {
                            System.err.println("Could not remove photo for deleted student " + id + ": " + e.getMessage());
                        }
                    }
                    sendJson(ex, 200, Map.of("deleted", true, "id", id));
                }
                default -> methodNotAllowed(ex);
            }
        } else {
            notFound(ex);
        }
    }

    // 7) انرولمنت‌ها (همراه با ایام حاضری/غیبت): /api/enrollments | /api/enrollments/{id} | /api/enrollments/{id}/status
    private static void enrollments(HttpExchange ex) throws Exception {
        String sub = subPath(ex, "/api/enrollments");
        if (sub == null) { notFound(ex); return; }
        String method = ex.getRequestMethod();

        if (sub.isEmpty()) {
            switch (method) {
                case "GET" -> {
                    var q = parseQuery(ex);
                    StringBuilder sql = new StringBuilder("""
                        SELECT e.*, m.student_id, s.first_name, s.last_name, s.father_name, m.asas_number, c.name AS class_name, c.deprivation_days
                        FROM enrollments e
                        JOIN student_memberships m ON m.id = e.membership_id
                        JOIN students s ON s.id = m.student_id
                        JOIN classes c ON c.id = e.class_id
                        WHERE 1=1
                    """);
                    if (!ACCOUNT.get().admin()) sql.append(" AND e.class_id IN (").append(Access.classes(ACCOUNT.get())).append(")");
                    List<Object> params = new ArrayList<>();
                    if (q.containsKey("class_id")) {
                        sql.append(" AND e.class_id = ?");
                        params.add(parseParamLong(q.get("class_id"), "class_id"));
                    }
                    if (q.containsKey("student_id")) {
                        sql.append(" AND m.student_id = ?");
                        params.add(parseParamLong(q.get("student_id"), "student_id"));
                    }
                    if (q.containsKey("student_ids")) {
                        String[] ids = q.get("student_ids").split(",", -1);
                        if (ids.length > 100) throw new IllegalArgumentException("حداکثر ۱۰۰ شناسه مجاز است.");
                        sql.append(" AND m.student_id IN (").append(String.join(",", Collections.nCopies(ids.length, "?"))).append(")");
                        for (String id : ids) params.add(parseParamLong(id, "student_ids"));
                    }
                    if (q.containsKey("membership_id")) {
                        sql.append(" AND e.membership_id = ?");
                        params.add(parseParamLong(q.get("membership_id"), "membership_id"));
                    }
                    if (q.containsKey("count")) {
                        sendJson(ex, 200, Database.queryOne("SELECT COUNT(*) AS total FROM (" + sql + ")", params.toArray()));
                    } else {
                        sql.append(" ORDER BY e.id");
                        sendJson(ex, 200, Database.queryList(sql.toString(), params.toArray()));
                    }
                }
                case "POST" -> {
                    var body = readJsonBody(ex);
                    long membershipId = reqLong(body, "membership_id");
                    long classId = reqLong(body, "class_id");
                    Enums.Term1Status t1 = Enums.parseEnum(Enums.Term1Status.class, optStr(body, "term1_status"), Enums.Term1Status.REGISTERED);
                    String t2Raw = optStr(body, "term2_status");
                    Enums.Term2Status t2 = (t2Raw == null || t2Raw.isBlank())
                        ? null : Enums.parseEnum(Enums.Term2Status.class, t2Raw, null);

                    validateManualFirstStatus(t1.name(), null);
                    validateManualAnnualStatus(t2 == null ? null : t2.name(), null);
                    if (!annualAllowed(t1) && t2 != null) {
                        throw new IllegalArgumentException("تا زمانی که وضعیت چهار و نیم ماهه قطعی نشده، وضعیت سالانه باید خالی باشد");
                    }

                    long t1Pres = Objects.requireNonNullElse(attendancePatchValue(body, "term1_present"), 0L);
                    long t1Abs = Objects.requireNonNullElse(attendancePatchValue(body, "term1_absent"), 0L);
                    long t1Sick = Objects.requireNonNullElse(attendancePatchValue(body, "term1_sick"), 0L);
                    long t1Leave = Objects.requireNonNullElse(attendancePatchValue(body, "term1_leave"), 0L);
                    long t2Pres = Objects.requireNonNullElse(attendancePatchValue(body, "term2_present"), 0L);
                    long t2Abs = Objects.requireNonNullElse(attendancePatchValue(body, "term2_absent"), 0L);
                    long t2Sick = Objects.requireNonNullElse(attendancePatchValue(body, "term2_sick"), 0L);
                    long t2Leave = Objects.requireNonNullElse(attendancePatchValue(body, "term2_leave"), 0L);

                    if (!annualAllowed(t1) && attendanceMask(body, "term2") != 0) {
                        throw new IllegalArgumentException(ANNUAL_ATTENDANCE_LOCKED);
                    }

                    long id = Database.writeTransaction(conn -> {
                        if (Database.queryList(conn,"SELECT id FROM student_memberships WHERE id=? AND superseded_at IS NULL",membershipId).isEmpty())
                            throw new IllegalArgumentException("عضویت جاری یافت نشد.");
                        if (attendanceMask(body, "term1") != 0) {
                            AttendanceTotals.validate(conn, classId, "term1", t1Pres, t1Abs, t1Sick, t1Leave);
                        }
                        if (attendanceMask(body, "term2") != 0) {
                            AttendanceTotals.validate(conn, classId, "term2", t2Pres, t2Abs, t2Sick, t2Leave);
                        }
                        return Database.insertAndReturnId(conn, """
                            INSERT INTO enrollments (
                                membership_id, class_id, term1_status, term2_status,
                                term1_present, term1_absent, term1_sick, term1_leave,
                                term2_present, term2_absent, term2_sick, term2_leave,
                                term1_attendance_mask, term2_attendance_mask, term1_remarks, term2_remarks
                            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """, membershipId, classId, t1.name(), t2 == null ? null : t2.name(),
                             t1Pres, t1Abs, t1Sick, t1Leave,
                             t2Pres, t2Abs, t2Sick, t2Leave, attendanceMask(body, "term1"),
                             !annualAllowed(t1) ? 0 : attendanceMask(body, "term2"),
                             enrollmentRemark(body, "term1_remarks", ""), enrollmentRemark(body, "term2_remarks", ""));
                    });

                    sendJson(ex, 201, Database.queryOne("SELECT * FROM enrollments WHERE id = ?", id));
                }
                default -> methodNotAllowed(ex);
            }
        } else if (sub.matches("/\\d+/result/finalize")) {
            if (!"POST".equals(method)) { methodNotAllowed(ex); return; }
            long id = parseId(sub.substring(0, sub.indexOf('/', 1)));
            var term = finalizationTerm(ex);
            var outcome = Database.writeTransaction(conn -> ResultFinalization.finalizeTerm(conn, id, term));
            if (outcome == null) notFound(ex);
            else sendJson(ex, "incomplete".equals(outcome.get("status")) ? 409 : 200, outcome);
        } else if (sub.matches("/\\d+/attendance")) {
            if (!"PATCH".equals(method)) { methodNotAllowed(ex); return; }
            saveAttendance(ex, parseId(sub.substring(0, sub.lastIndexOf('/'))));
        } else if (sub.matches("/\\d+/result")) {
            if (!"GET".equals(method)) { methodNotAllowed(ex); return; }
            long id = parseId(sub.substring(0, sub.length() - "/result".length()));
            var rows = Database.enrollmentResultRows(id);
            if (rows.isEmpty()) notFound(ex);
            else sendJson(ex, 200, EnrollmentResult.calculate(id, rows));
        } else if (isIdPath(sub) || sub.matches("/\\d+/status")) {
            long id = Long.parseLong(sub.substring(1).split("/")[0]);
            boolean statusOnly = sub.endsWith("/status");

            if (statusOnly && !("PATCH".equals(method) || "PUT".equals(method))) {
                methodNotAllowed(ex);
                return;
            }

            switch (method) {
                case "GET" -> {
                    var row = Database.queryOne("""
                        SELECT e.*, m.student_id, s.first_name, s.last_name, s.father_name, m.asas_number, c.name AS class_name, c.deprivation_days
                        FROM enrollments e
                        JOIN student_memberships m ON m.id = e.membership_id
                        JOIN students s ON s.id = m.student_id
                        JOIN classes c ON c.id = e.class_id
                        WHERE e.id = ?
                    """, id);
                    if (row == null) notFound(ex); else sendJson(ex, 200, row);
                }
                case "PUT", "PATCH" -> {
                    var body = readJsonBody(ex);
                    var saved = Database.writeTransaction(conn -> {
                        var rows = Database.queryList(conn, "SELECT * FROM enrollments WHERE id = ?", id);
                        if (rows.isEmpty()) return null;
                        var existing = rows.getFirst();

                        long membershipId = asLong(existing.get("membership_id"));
                        if (!statusOnly && body.containsKey("membership_id") && reqLong(body,"membership_id") != membershipId)
                            throw new IllegalArgumentException("عضویت ثبت‌نام قابل تغییر نیست.");
                        long classId = (!statusOnly && body.containsKey("class_id"))
                            ? reqLong(body, "class_id") : asLong(existing.get("class_id"));

                        Enums.Term1Status t1 = body.containsKey("term1_status")
                            ? Enums.parseEnum(Enums.Term1Status.class, reqStr(body, "term1_status"), null)
                            : Enums.parseEnum(Enums.Term1Status.class, asStr(existing.get("term1_status")), null);

                        String t2;
                        if (body.containsKey("term2_status")) {
                            String t2Raw = optStr(body, "term2_status");
                            t2 = (t2Raw == null || t2Raw.isBlank())
                                ? null : Enums.parseEnum(Enums.Term2Status.class, t2Raw, null).name();
                        } else {
                            t2 = asStr(existing.get("term2_status"));
                        }

                        validateManualFirstStatus(t1.name(), asStr(existing.get("term1_status")));
                        validateManualAnnualStatus(t2, asStr(existing.get("term2_status")));
                        if (!annualAllowed(t1) && t2 != null) {
                            throw new IllegalArgumentException("تا زمانی که وضعیت چهار و نیم ماهه قطعی نشده، وضعیت سالانه باید خالی باشد");
                        }

                        Map<String, Object> attendance = statusOnly ? Map.of() : body;
                        Long t1Pres = attendancePatchValue(attendance, "term1_present");
                        Long t1Abs = attendancePatchValue(attendance, "term1_absent");
                        Long t1Sick = attendancePatchValue(attendance, "term1_sick");
                        Long t1Leave = attendancePatchValue(attendance, "term1_leave");
                        Long t2Pres = attendancePatchValue(attendance, "term2_present");
                        Long t2Abs = attendancePatchValue(attendance, "term2_absent");
                        Long t2Sick = attendancePatchValue(attendance, "term2_sick");
                        Long t2Leave = attendancePatchValue(attendance, "term2_leave");

                        if (!annualAllowed(t1) && (
                            attendanceChanged(existing, "term2_present", t2Pres)
                            || attendanceChanged(existing, "term2_absent", t2Abs)
                            || attendanceChanged(existing, "term2_sick", t2Sick)
                            || attendanceChanged(existing, "term2_leave", t2Leave))) {
                            throw new IllegalArgumentException(ANNUAL_ATTENDANCE_LOCKED);
                        }

                        int firstMask = attendanceMask(attendance, "term1");
                        int secondMask = !annualAllowed(t1) ? 0 : attendanceMask(attendance, "term2");
                        int firstTouched = attendanceMask(attendance, "term1", true);
                        int secondTouched = attendanceMask(attendance, "term2", true);
                        boolean moved = classId != asLong(existing.get("class_id"));
                        validateAttendancePatch(conn, classId, existing, "term1", moved, firstTouched,
                            t1Pres, t1Abs, t1Sick, t1Leave);
                        validateAttendancePatch(conn, classId, existing, "term2", moved, secondTouched,
                            t2Pres, t2Abs, t2Sick, t2Leave);
                        Database.execute(conn, """
                            UPDATE enrollments
                            SET membership_id = ?, class_id = ?, term1_status = ?, term2_status = ?,
                                term1_present = COALESCE(?, term1_present), term1_absent = COALESCE(?, term1_absent),
                                term1_sick = COALESCE(?, term1_sick), term1_leave = COALESCE(?, term1_leave),
                                term2_present = COALESCE(?, term2_present), term2_absent = COALESCE(?, term2_absent),
                                term2_sick = COALESCE(?, term2_sick), term2_leave = COALESCE(?, term2_leave),
                                term1_attendance_mask = (term1_attendance_mask & ~?) | ?,
                                term2_attendance_mask = (term2_attendance_mask & ~?) | ?,
                                term1_remarks = ?, term2_remarks = ?,
                                updated_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now')
                            WHERE id = ?
                        """, membershipId, classId, t1.name(), t2,
                             t1Pres, t1Abs, t1Sick, t1Leave, t2Pres, t2Abs, t2Sick, t2Leave, firstTouched, firstMask, secondTouched, secondMask,
                             enrollmentRemark(attendance, "term1_remarks", asStr(existing.get("term1_remarks"))),
                             enrollmentRemark(attendance, "term2_remarks", asStr(existing.get("term2_remarks"))), id);
                        return Database.queryList(conn, "SELECT * FROM enrollments WHERE id = ?", id).getFirst();
                    });
                    if (saved == null) notFound(ex);
                    else sendJson(ex, 200, saved);
                }
                case "DELETE" -> deleteById(ex, "enrollments", id);
                default -> methodNotAllowed(ex);
            }
        } else {
            notFound(ex);
        }
    }

    private static void validateManualFirstStatus(String next, String previous) {
        if (!Objects.equals(next, previous) && !Set.of("REGISTERED", "ABSENT", "TRANSFERRED_OUT").contains(next))
            throw new IllegalArgumentException("نتیجهٔ چهار و نیم ماهه از طریق قطعی‌سازی تعیین می‌شود.");
    }

    private static void validateManualAnnualStatus(String next, String previous) {
        if (next == null || Objects.equals(next, previous)) return;
        if (!Set.of("REGISTERED", "TRANSFERRED_OUT").contains(next)) {
            throw new IllegalArgumentException("نتیجهٔ سالانه از طریق قطعی‌سازی تعیین می‌شود.");
        }
    }

    private static boolean annualAllowed(Enums.Term1Status status) {
        return status != Enums.Term1Status.REGISTERED && status != Enums.Term1Status.DEPRIVED;
    }

    private static final String ANNUAL_ATTENDANCE_LOCKED =
        "برای ثبت حاضری سالانه، ابتدا نتیجهٔ چهار و نیم ماهه را در بخش ثبت‌نام قطعی کنید؛ شاگرد محروم مجاز به ثبت حاضری سالانه نیست.";

    private static Long attendancePatchValue(Map<String, Object> body, String key) {
        if (!body.containsKey(key)) return null;
        return body.get(key) == null ? 0L : attendanceDays(body, key);
    }

    private static void validateAttendancePatch(java.sql.Connection conn, long classId, Map<String, Object> existing,
            String term, boolean moved, int touched, Long... patch) throws SQLException {
        if (touched == 0 && !moved) return;
        var fields = List.of("present", "absent", "sick", "leave");
        long[] counts = new long[fields.size()];
        boolean recorded = asLong(existing.get(term + "_attendance_mask")) != 0;
        for (int i = 0; i < counts.length; i++) {
            counts[i] = patch[i] == null ? asLong(existing.get(term + "_" + fields.get(i))) : patch[i];
            recorded |= counts[i] != 0;
        }
        if (touched != 0 || recorded) {
            if (asLong(existing.get(term + "_attendance_exception")) == 0) AttendanceTotals.validate(conn, classId, term, counts);
            else AttendanceTotals.requireDays(conn, classId, term);
        }
    }

    private static boolean attendanceChanged(Map<String, Object> existing, String key, Long value) {
        return value != null && value != asLongDef(existing.get(key), 0L);
    }

    private static Enums.Term finalizationTerm(HttpExchange ex) throws IOException {
        return Enums.parseEnum(Enums.Term.class, reqStr(readJsonBody(ex), "term"), null);
    }

    private static int attendanceMask(Map<String, Object> body, String prefix) {
        return attendanceMask(body, prefix, false);
    }

    private static int attendanceMask(Map<String, Object> body, String prefix, boolean includeNull) {
        int mask = 0;
        var keys = List.of("present", "absent", "sick", "leave");
        for (int i = 0; i < keys.size(); i++) {
            String key = prefix + "_" + keys.get(i);
            if (includeNull ? body.containsKey(key) : body.get(key) != null) mask |= 1 << i;
        }
        return mask;
    }

    private static String enrollmentRemark(Map<String, Object> body, String key, String fallback) {
        if (!body.containsKey(key)) return fallback;
        Object raw = body.get(key);
        if (raw == null) return "";
        if (raw instanceof String value && value.length() <= 120
                && value.codePoints().noneMatch(c -> Character.isISOControl(c) || c == 0x2028 || c == 0x2029)) {
            return value.strip();
        }
        throw new IllegalArgumentException("ملاحظات باید متن تک‌خطی و حداکثر ۱۲۰ نویسه باشد.");
    }

    private static void saveAttendance(HttpExchange ex, long id) throws Exception {
        var body = readJsonBody(ex);
        Enums.Term term = Enums.parseEnum(Enums.Term.class, reqStr(body, "term"), null);
        boolean annual = term == Enums.Term.TERM_2;
        String prefix = annual ? "term2" : "term1";
        String sql = """
            UPDATE enrollments
            SET %1$s_present = ?, %1$s_absent = ?, %1$s_sick = ?, %1$s_leave = ?,
                %1$s_attendance_mask = ?, %1$s_attendance_exception = ?,
                updated_at = strftime('%%Y-%%m-%%dT%%H:%%M:%%fZ', 'now')
            WHERE id = ? AND (? = 0 OR term1_status NOT IN ('REGISTERED','DEPRIVED'))
        """.formatted(prefix);
        var attendanceFields = List.of("present", "absent", "sick", "leave");
        int mask = 0;
        long[] days = new long[4];
        for (int i = 0; i < attendanceFields.size(); i++) {
            String field = attendanceFields.get(i);
            if (!body.containsKey(field)) throw new IllegalArgumentException("تمام فیلدهای حاضری را ارسال کنید.");
            if (body.get(field) != null) {
                days[i] = attendanceDays(body, field);
                mask |= 1 << i;
            }
        }
        final int recordedMask = mask;
        long present = days[0], absent = days[1], sick = days[2], leave = days[3];
        int updated = Database.writeTransaction(conn -> {
            var rows = Database.queryList(conn, "SELECT * FROM enrollments WHERE id = ?", id);
            if (rows.isEmpty()) return -1;
            var enrollment = rows.getFirst();
            if (annual && !annualAllowed(Enums.Term1Status.valueOf((String) enrollment.get("term1_status")))) return 0;
            boolean exception = body.containsKey("exception") ? Boolean.TRUE.equals(body.get("exception")) : asLong(enrollment.get(prefix + "_attendance_exception")) == 1;
            if (recordedMask != 0) {
                long classId = asLong(enrollment.get("class_id"));
                if (exception) AttendanceTotals.requireDays(conn, classId, prefix);
                else AttendanceTotals.validate(conn, classId, prefix, present, absent, sick, leave);
            }
            return Database.execute(conn, sql, present, absent, sick, leave,
                recordedMask, exception ? 1 : 0, id, annual ? 1 : 0);
        });

        var enrollment = Database.queryOne("SELECT * FROM enrollments WHERE id = ?", id);
        if (updated < 0) notFound(ex);
        else if (updated == 0) sendJson(ex, 409, Map.of("error", ANNUAL_ATTENDANCE_LOCKED));
        else sendJson(ex, 200, enrollment);
    }

    private static long attendanceDays(Map<String, Object> body, String key) {
        if (body.get(key) instanceof Number value) {
            try {
                long days = new java.math.BigDecimal(value.toString()).longValueExact();
                if (days >= 0) return days;
            } catch (NumberFormatException | ArithmeticException ignored) {
                // Reject fractional values and values outside the SQLite integer range.
            }
        }
        throw new IllegalArgumentException("تعداد روزها باید عدد صحیح نامنفی باشد (" + key + ")");
    }

    // 8) نمرات: /api/grades | /api/grades/{id}
    private static void grades(HttpExchange ex) throws Exception {
        String sub = subPath(ex, "/api/grades");
        if (sub == null) { notFound(ex); return; }
        String method = ex.getRequestMethod();

        if ("/batch".equals(sub)) {
            if ("POST".equals(method)) saveGradeBatch(ex);
            else methodNotAllowed(ex);
            return;
        }

        if (sub.isEmpty()) {
            switch (method) {
                case "GET" -> {
                    var q = parseQuery(ex);
                    StringBuilder sql = new StringBuilder("""
                        SELECT g.*,
                               cs.subject_id,
                               sub.name AS subject_name,
                               cs.teacher_id,
                               t.full_name AS teacher_name,
                               cs.sort_order,
                               c.name AS class_name,
                               m.student_id, e.membership_id,
                               st.first_name,
                               st.father_name,
                               m.asas_number
                        FROM grades g
                        JOIN class_subjects cs ON cs.id = g.class_subject_id
                        JOIN subjects sub ON sub.id = cs.subject_id
                        LEFT JOIN teachers t ON t.id = cs.teacher_id
                        JOIN enrollments e ON e.id = g.enrollment_id
                        JOIN classes c ON c.id = g.class_id
                        JOIN student_memberships m ON m.id = e.membership_id
                        JOIN students st ON st.id = m.student_id
                        WHERE 1=1
                    """);
                    if (!ACCOUNT.get().admin()) sql.append(" AND g.class_id IN (").append(Access.classes(ACCOUNT.get())).append(")");
                    List<Object> params = new ArrayList<>();
                    if (q.containsKey("enrollment_id")) {
                        sql.append(" AND g.enrollment_id = ?");
                        params.add(parseParamLong(q.get("enrollment_id"), "enrollment_id"));
                    }
                    if (q.containsKey("class_id")) {
                        sql.append(" AND g.class_id = ?");
                        params.add(parseParamLong(q.get("class_id"), "class_id"));
                    }
                    if (q.containsKey("class_subject_id")) {
                        sql.append(" AND g.class_subject_id = ?");
                        params.add(parseParamLong(q.get("class_subject_id"), "class_subject_id"));
                    }
                    if (q.containsKey("term")) {
                        Enums.Term term = Enums.parseEnum(Enums.Term.class, q.get("term"), null);
                        sql.append(" AND g.term = ?");
                        params.add(term.name());
                    }
                    sql.append(" ORDER BY g.term, cs.sort_order, cs.subject_id, g.id");
                    sendJson(ex, 200, Database.queryList(sql.toString(), params.toArray()));
                }
                case "POST" -> {
                    var body = readJsonBody(ex);
                    long enrollmentId = reqLong(body, "enrollment_id");
                    long classSubjectId = reqLong(body, "class_subject_id");
                    double score = reqDouble(body, "score");
                    Enums.Term term = Enums.parseEnum(Enums.Term.class, reqStr(body, "term"), null);

                    Access.grade(ACCOUNT.get(), enrollmentId, classSubjectId);
                    validateScoreForTerm(term, score, enrollmentId);

                    var enrollment = Database.queryOne("SELECT id, class_id FROM enrollments WHERE id = ?", enrollmentId);
                    if (enrollment == null) {
                        throw new IllegalArgumentException("ثبت‌نام (enrollment) یافت نشد");
                    }
                    long classId = asLong(enrollment.get("class_id"));

                    if (term == Enums.Term.TERM_2) {
                        var t1Grade = Database.queryOne("""
                            SELECT id FROM grades
                            WHERE enrollment_id = ? AND class_subject_id = ? AND term = 'TERM_1'
                        """, enrollmentId, classSubjectId);
                        if (t1Grade == null && !annualException(enrollmentId)) {
                            throw new IllegalArgumentException("ابتدا باید نمره چهار و نیم ماهه برای این درس ثبت شود");
                        }
                    }

                    Database.saveGrades(enrollmentId, classId, term, Map.of(classSubjectId, score));

                    var saved = Database.queryOne(
                        "SELECT * FROM grades WHERE enrollment_id = ? AND class_subject_id = ? AND term = ?",
                        enrollmentId, classSubjectId, term.name()
                    );
                    sendJson(ex, 201, saved);
                }
                default -> methodNotAllowed(ex);
            }
        } else if (isIdPath(sub)) {
            long id = parseId(sub);
            switch (method) {
                case "GET" -> {
                    var row = Database.queryOne("""
                        SELECT g.*,
                               cs.subject_id,
                               sub.name AS subject_name,
                               cs.teacher_id,
                               t.full_name AS teacher_name,
                               c.name AS class_name
                        FROM grades g
                        JOIN class_subjects cs ON cs.id = g.class_subject_id
                        JOIN subjects sub ON sub.id = cs.subject_id
                        LEFT JOIN teachers t ON t.id = cs.teacher_id
                        JOIN classes c ON c.id = g.class_id
                        WHERE g.id = ?
                    """, id);
                    if (row == null) notFound(ex); else sendJson(ex, 200, row);
                }
                case "PUT", "PATCH" -> {
                    var existing = Database.queryOne("SELECT * FROM grades WHERE id = ?", id);
                    if (existing == null) { notFound(ex); return; }
                    var body = readJsonBody(ex);

                    long oldEnrollmentId = asLong(existing.get("enrollment_id"));
                    long oldClassSubjectId = asLong(existing.get("class_subject_id"));
                    String oldTerm = asStr(existing.get("term"));

                    long classSubjectId = body.containsKey("class_subject_id")
                        ? reqLong(body, "class_subject_id") : oldClassSubjectId;
                    long enrollmentId = body.containsKey("enrollment_id")
                        ? reqLong(body, "enrollment_id") : oldEnrollmentId;
                    double score = body.containsKey("score")
                        ? reqDouble(body, "score") : asDouble(existing.get("score"));
                    Enums.Term termEnum = body.containsKey("term")
                        ? Enums.parseEnum(Enums.Term.class, reqStr(body, "term"), null)
                        : Enums.parseEnum(Enums.Term.class, oldTerm, null);

                    if (!ACCOUNT.get().admin()) {
                        if (oldEnrollmentId != enrollmentId || oldClassSubjectId != classSubjectId
                                || !oldTerm.equals(termEnum.name())) throw new Access.Denied();
                        Access.grade(ACCOUNT.get(), enrollmentId, classSubjectId);
                    }
                    validateScoreForTerm(termEnum, score, enrollmentId);

                    var enrollment = Database.queryOne("SELECT id, class_id FROM enrollments WHERE id = ?", enrollmentId);
                    if (enrollment == null) {
                        throw new IllegalArgumentException("ثبت‌نام (enrollment) یافت نشد");
                    }
                    long classId = asLong(enrollment.get("class_id"));

                    if ("TERM_1".equals(oldTerm)
                            && (termEnum != Enums.Term.TERM_1 || enrollmentId != oldEnrollmentId || classSubjectId != oldClassSubjectId)) {
                        var t2Grade = Database.queryOne("""
                            SELECT id FROM grades
                            WHERE enrollment_id = ? AND class_subject_id = ? AND term = 'TERM_2'
                        """, oldEnrollmentId, oldClassSubjectId);
                        if (t2Grade != null) {
                            throw new IllegalArgumentException("تا زمانی که نمره سالانه برای این درس ثبت است، تغییر نمره چهار و نیم ماهه مجاز نیست");
                        }
                    }

                    if (termEnum == Enums.Term.TERM_2) {
                        var t1Grade = Database.queryOne("""
                            SELECT id FROM grades
                            WHERE enrollment_id = ? AND class_subject_id = ? AND term = 'TERM_1' AND id != ?
                        """, enrollmentId, classSubjectId, id);
                        if (t1Grade == null && !annualException(enrollmentId)) {
                            throw new IllegalArgumentException("ابتدا باید نمره چهار و نیم ماهه برای این درس ثبت شود");
                        }
                    }

                    Database.execute("""
                        UPDATE grades
                        SET class_subject_id = ?, enrollment_id = ?, class_id = ?, score = ?, term = ?, updated_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now')
                        WHERE id = ?
                    """, classSubjectId, enrollmentId, classId, score, termEnum.name(), id);
                    sendJson(ex, 200, Database.queryOne("SELECT * FROM grades WHERE id = ?", id));
                }
                case "DELETE" -> {
                    var existing = Database.queryOne("SELECT * FROM grades WHERE id = ?", id);
                    if (existing == null) { notFound(ex); return; }
                    if ("TERM_1".equals(asStr(existing.get("term")))) {
                        var t2Grade = Database.queryOne("""
                            SELECT id FROM grades
                            WHERE enrollment_id = ? AND class_subject_id = ? AND term = 'TERM_2'
                        """, asLong(existing.get("enrollment_id")), asLong(existing.get("class_subject_id")));
                        if (t2Grade != null) {
                            throw new IllegalArgumentException("تا زمانی که نمره سالانه برای این درس ثبت است، نمره چهار و نیم ماهه قابل حذف نیست");
                        }
                    }
                    deleteById(ex, "grades", id);
                }
                default -> methodNotAllowed(ex);
            }
        } else {
            notFound(ex);
        }
    }

    private static void saveGradeBatch(HttpExchange ex) throws Exception {
        var body = readJsonBody(ex);
        long enrollmentId = reqLong(body, "enrollment_id");
        if (enrollmentId <= 0 || (body.get("enrollment_id") instanceof Number number
                                  && number.doubleValue() != enrollmentId)) {
            throw new IllegalArgumentException("شناسهٔ ثبت‌نام باید عدد صحیح مثبت باشد");
        }
        Enums.Term term = Enums.parseEnum(Enums.Term.class, reqStr(body, "term"), null);
        if (!(body.get("scores") instanceof Map<?, ?> entries) || entries.isEmpty()) {
            throw new IllegalArgumentException("حداقل یک نمره برای ذخیره وارد کنید");
        }

        Map<Long, Double> scores = new LinkedHashMap<>();
        for (var entry : entries.entrySet()) {
            long classSubjectId = parseParamLong((String) entry.getKey(), "class_subject_id");
            if (classSubjectId <= 0 || scores.containsKey(classSubjectId)) {
                throw new IllegalArgumentException("شناسهٔ درس نامعتبر یا تکراری است");
            }
            Access.grade(ACCOUNT.get(), enrollmentId, classSubjectId);
            Double score = null;
            if (entry.getValue() != null) {
                if (!(entry.getValue() instanceof Number number)) {
                    throw new IllegalArgumentException("نمره باید عدد باشد");
                }
                score = number.doubleValue();
                if (!(term == Enums.Term.TERM_2 && Boolean.TRUE.equals(body.get("annual_exception")) && score >= 0 && score <= 100)) validateScoreForTerm(term, score, enrollmentId);
            }
            scores.put(classSubjectId, score);
        }

        var enrollment = Database.queryOne("SELECT class_id FROM enrollments WHERE id = ?", enrollmentId);
        if (enrollment == null) {
            notFound(ex);
            return;
        }
        Boolean exception = term == Enums.Term.TERM_2 && body.get("annual_exception") instanceof Boolean flag ? flag : null;
        var saved = Database.saveGrades(enrollmentId, asLong(enrollment.get("class_id")), term, scores, exception);
        sendJson(ex, 200, Map.of("saved", scores.size(), "enrollment", saved));
    }

    private static boolean annualException(long id) throws SQLException {
        var row = Database.queryOne("SELECT annual_exception FROM enrollments WHERE id=?", id);
        return row != null && asLong(row.get("annual_exception")) == 1;
    }
    private static void validateScoreForTerm(Enums.Term term, double score, long enrollmentId) throws SQLException {
        if (!Double.isFinite(score)) {
            throw new IllegalArgumentException("نمره باید عدد معتبر باشد");
        }
        if (term == Enums.Term.TERM_1 && (score < 0 || score > 40)) {
            throw new IllegalArgumentException("نمره چهار و نیم ماهه باید بین 0 تا 40 باشد");
        }
        if (term == Enums.Term.TERM_2 && (score < 0 || score > (annualException(enrollmentId) ? 100 : 60))) {
            throw new IllegalArgumentException("نمره سالانه باید بین 0 تا 60 باشد");
        }
    }

    // --- ابزارهای کمکی مسیریابی، دیتابیس و JSON ---
    private static String subPath(HttpExchange ex, String base) {
        String path = ex.getRequestURI().getPath();
        if (path.endsWith("/") && path.length() > 1) {
            path = path.substring(0, path.length() - 1);
        }
        if (!path.startsWith(base)) return null;
        String sub = path.substring(base.length());
        if (!sub.isEmpty() && !sub.startsWith("/")) return null;
        return sub;
    }

    private static boolean isIdPath(String sub) {
        return sub.matches("/\\d+");
    }

    private static long parseId(String sub) {
        return Long.parseLong(sub.substring(1));
    }

    private static void deleteById(HttpExchange ex, String table, long id) throws SQLException {
        int affected = Database.execute("DELETE FROM " + table + " WHERE id = ?", id);
        if (affected == 0) {
            notFound(ex);
        } else {
            sendJson(ex, 200, Map.of("deleted", true, "id", id));
        }
    }

    private static Map<String, String> parseQuery(HttpExchange ex) {
        Map<String, String> map = new LinkedHashMap<>();
        String raw = ex.getRequestURI().getRawQuery();
        if (raw == null || raw.isBlank()) return map;
        for (String pair : raw.split("&")) {
            int idx = pair.indexOf('=');
            if (idx > 0) {
                String k = URLDecoder.decode(pair.substring(0, idx), StandardCharsets.UTF_8);
                String v = URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8);
                map.put(k, v);
            }
        }
        return map;
    }

    private static Map<String, Object> readJsonBody(HttpExchange ex) throws IOException {
        String type = ex.getRequestHeaders().getFirst("Content-Type");
        if (type == null || !type.split(";", 2)[0].strip().equalsIgnoreCase("application/json")) {
            throw new IllegalArgumentException("Content-Type باید application/json باشد.");
        }
        try (InputStream is = ex.getRequestBody()) {
            byte[] bytes = is.readNBytes(1_048_577);
            if (bytes.length > 1_048_576) throw new IllegalArgumentException("درخواست بیش از حد بزرگ است.");
            String raw = new String(bytes, StandardCharsets.UTF_8);
            return MiniJson.parseObject(raw);
        }
    }

    private static void sendJson(HttpExchange ex, int status, Object payload) {
        try {
            byte[] bytes = MiniJson.stringify(payload).getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
            ex.sendResponseHeaders(status, bytes.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(bytes);
            }
        } catch (IOException ignored) {}
    }

    private static void notFound(HttpExchange ex) {
        sendJson(ex, 404, Map.of("error", "یافت نشد"));
    }

    private static void methodNotAllowed(HttpExchange ex) {
        sendJson(ex, 405, Map.of("error", "متد HTTP مجاز نیست"));
    }

    private static String civilDate(Map<String, Object> body, String key, String original, boolean required) {
        if (!body.containsKey(key) && (original != null || !required)) return original;
        Object value = body.get(key);
        if (value == null || value instanceof String text && text.isBlank()) {
            if (required) throw new IllegalArgumentException("تاریخ اجباری است: " + key);
            return null;
        }
        if (value instanceof String text && parseCivilDate(text) != null) return text;
        throw new IllegalArgumentException("تاریخ میلادی معتبر با قالب YYYY-MM-DD وارد کنید: " + key);
    }

    private static java.time.LocalDate parseCivilDate(String value) {
        if (value == null || !value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}") || value.startsWith("0000")) {
            return null;
        }
        try {
            return java.time.LocalDate.parse(value);
        } catch (java.time.format.DateTimeParseException ignored) {
            return null;
        }
    }

    private static void validateYearOrder(String start, String end) {
        var startDate = parseCivilDate(start);
        var endDate = parseCivilDate(end);
        // An untouched legacy value may be repaired in a later request.
        if (startDate != null && endDate != null && endDate.isBefore(startDate)) {
            throw new IllegalArgumentException("تاریخ پایان سال تعلیمی نباید پیش از تاریخ شروع باشد");
        }
    }

    private static String reqStr(Map<String, Object> m, String k) {
        String v = optStr(m, k);
        if (v == null || v.isBlank()) throw new IllegalArgumentException("فیلد اجباری است: " + k);
        return v;
    }

    private static String optStr(Map<String, Object> m, String k) {
        Object v = m.get(k);
        return v == null ? null : String.valueOf(v);
    }

    private static long reqLong(Map<String, Object> m, String k) {
        Long v = optLong(m, k);
        if (v == null) throw new IllegalArgumentException("فیلد عددی اجباری است: " + k);
        return v;
    }

    private static Long optLong(Map<String, Object> m, String k) {
        Object v = m.get(k);
        if (v == null) return null;
        if (v instanceof Number n) return n.longValue();
        try { return Long.parseLong(String.valueOf(v)); }
        catch (NumberFormatException e) { throw new IllegalArgumentException("عدد نامعتبر برای " + k); }
    }

    private static long optLong(Map<String, Object> m, String k, long def) {
        Long v = optLong(m, k);
        return v == null ? def : v;
    }

    private static long parseParamLong(String val, String name) {
        try { return Long.parseLong(val); }
        catch (NumberFormatException e) { throw new IllegalArgumentException("پارامتر عددی نامعتبر: " + name); }
    }

    private static double reqDouble(Map<String, Object> m, String k) {
        Object v = m.get(k);
        if (v == null) throw new IllegalArgumentException("فیلد عددی اجباری است: " + k);
        if (v instanceof Number n) return n.doubleValue();
        try { return Double.parseDouble(String.valueOf(v)); }
        catch (NumberFormatException e) { throw new IllegalArgumentException("عدد نامعتبر برای " + k); }
    }

    private static boolean reqBool(Map<String, Object> m, String k) {
        Object v = m.get(k);
        if (v == null) throw new IllegalArgumentException("فیلد بولی اجباری است: " + k);
        if (v instanceof Boolean b) return b;
        return Boolean.parseBoolean(String.valueOf(v));
    }

    private static boolean optBool(Map<String, Object> m, String k, boolean def) {
        Object v = m.get(k);
        return v == null ? def : reqBool(m, k);
    }

    private static String asStr(Object v) {
        return v == null ? null : String.valueOf(v);
    }

    private static Long asLong(Object v) {
        return v == null ? null : ((Number) v).longValue();
    }

    private static long asLongDef(Object v, long def) {
        Long val = asLong(v);
        return val == null ? def : val;
    }

    private static double asDouble(Object v) {
        return ((Number) v).doubleValue();
    }

    // سرو رابط کاربری وب در ریشه (/)
    private static void serveUi(HttpExchange ex) throws Exception {
        if (!"GET".equals(ex.getRequestMethod())) { methodNotAllowed(ex); return; }
        String path = ex.getRequestURI().getPath();
        String asset = switch (path) {
            case "/" -> UiTemplates.asset();
            case "/index.html", "/classic.html" -> "index.html";
            case "/modern.html", "/modern.css", "/modern.js", "/modern-data.js", "/modern-host.js", "/modern-timetable.js", "/ui-matrix.js", "/ui-template.js" -> path.substring(1);
            case "/overlay-scrollbar.css", "/overlay-scrollbar.js", "/modern-scrollbars.js", "/timetable-print.html", "/timetable-print.js" -> path.substring(1);
            case "/login.html", "/login.js", "/theme.css", "/branding/edupixel.png", "/workspace.js", "/workspace.css", "/excel-import.js", "/excel-import.css", "/excel-import-worker.js", "/vendor/sheetjs-0.20.3.min.js", "/icons/hugeicons.svg" -> path.substring(1);
            case "/transcript/", "/transcript/index.html" -> "transcript/index.html";
            case "/reports/grades.html", "/reports/results.html", "/reports/subjects.html", "/reports/summary.html",
                 "/reports/cover.html", "/reports/review.html", "/reports/result-lists.html", "/reports/preview.js", "/reports/grade12-template.html", "/reports/grade10-11-template.html", "/reports/grade12-summary-template.html", "/reports/grade10-11-summary-template.html", "/reports/grade12.js", "/reports/grade10-11-review-template.html", "/reports/grade12-review-template.html",
                 "/reports/grade1-6-template.html", "/reports/grade7-9-template.html", "/reports/grade12-statistics.html", "/reports/grade12-statistics-all.html",
                 "/reports/student-record.html", "/reports/student-record.js",
                 "/transcript/academic-year.js", "/solar-date-picker.js",
                 "/transcript/preview.js", "/pdf-export.js", "/print/preview.js", "/print/preview.css",
                 "/transcript/Vazirmatn.ttf",
                 "/transcript/Arms-of-the-Islamic-Emirate-of-Afghanistan.svg",
                 "/transcript/MinistryOfEducation-Logo.svg" -> path.substring(1);
            default -> null;
        };
        if (asset == null && path.startsWith("/avatars/") && path.endsWith(".svg")
                && ProfileAvatar.PRESETS.contains(path.substring(9, path.length() - 4))) asset = path.substring(1);
        if (asset == null) { notFound(ex); return; }
        java.nio.file.Path file = publicRoot.resolve(asset);
        if (!java.nio.file.Files.isRegularFile(file)) { notFound(ex); return; }
        String contentType = asset.endsWith(".svg") ? "image/svg+xml"
            : asset.endsWith(".png") ? "image/png"
            : asset.endsWith(".ttf") ? "font/ttf"
            : asset.endsWith(".css") ? "text/css; charset=utf-8"
            : asset.endsWith(".js") ? "text/javascript; charset=utf-8" : "text/html; charset=utf-8";
        byte[] bytes = java.nio.file.Files.readAllBytes(file);
        if (asset.equals("icons/hugeicons.svg")) {
            ex.getResponseHeaders().set("Cache-Control", "public, max-age=300");
        }
        ex.getResponseHeaders().set("Content-Type", contentType);
        ex.sendResponseHeaders(200, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }
}
