import com.sun.net.httpserver.HttpExchange;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.SQLException;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

final class Auth {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final HexFormat HEX = HexFormat.of();
    private static final int ITERATIONS = 600_000;
    private static final long SESSION_MS = 8 * 60 * 60 * 1000L;
    private static final Map<String, Session> SESSIONS = new ConcurrentHashMap<>();
    private static final Map<String, Integer> ATTEMPTS = new java.util.HashMap<>();
    static void reset() { SESSIONS.clear(); ATTEMPTS.clear(); }

    private static long attemptWindow;
    private static final boolean SECURE_COOKIE = Boolean.parseBoolean(System.getenv("EDUPIXEL_SECURE_COOKIE"));
    private static final String COOKIE = "edupixel_session";

    private Auth() {}

    record Account(long id, String username, boolean admin, Long teacherId, boolean mustChange, String hash) {}
    private record Session(long userId, String hash, long expires) {}

    static void init() throws SQLException {
        Database.writeTransaction(conn -> {
            var columns = Database.queryList(conn, "PRAGMA table_info(users)");
            try (var statement = conn.createStatement()) {
                if (columns.stream().noneMatch(c -> "is_admin".equals(c.get("name")))) {
                    statement.execute("ALTER TABLE users ADD COLUMN is_admin INTEGER NOT NULL DEFAULT 0 CHECK (is_admin IN (0, 1))");
                }
                if (columns.stream().noneMatch(c -> "must_change_password".equals(c.get("name")))) {
                    statement.execute("ALTER TABLE users ADD COLUMN must_change_password INTEGER NOT NULL DEFAULT 0 CHECK (must_change_password IN (0, 1))");
                }
            }
            if (Database.queryList(conn, "SELECT id FROM users WHERE is_admin = 1").isEmpty()) {
                var legacy = Database.queryList(conn, "SELECT id FROM users WHERE username = 'admin'");
                if (!legacy.isEmpty()) {
                    Object id = legacy.getFirst().get("id");
                    String username = "admin-legacy-" + id;
                    while (!Database.queryList(conn, "SELECT id FROM users WHERE username = ?", username).isEmpty()) {
                        username += "-";
                    }
                    Database.execute(conn, "UPDATE users SET username = ? WHERE id = ?", username, id);
                }
                Database.execute(conn, """
                    INSERT INTO users (username, password_hash, is_admin, must_change_password)
                    VALUES ('admin', ?, 1, 1)
                    """, hash("admin"));
            }
            return null;
        });
    }

    private static Account account(String column, Object value) throws SQLException {
        var row = Database.queryOne("""
            SELECT u.id, u.username, u.password_hash, u.is_admin, u.must_change_password, t.id AS teacher_id
            FROM users u LEFT JOIN teachers t ON t.user_id = u.id
            WHERE u.is_active = 1 AND u.""" + column + " = ?", value);
        if (row == null) return null;
        var teacher = (Number) row.get("teacher_id");
        boolean admin = ((Number) row.get("is_admin")).intValue() == 1;
        if (!admin && teacher == null) return null;
        return new Account(((Number) row.get("id")).longValue(), (String) row.get("username"),
            admin, teacher == null ? null : teacher.longValue(),
            ((Number) row.get("must_change_password")).intValue() == 1, (String) row.get("password_hash"));
    }

    static Account login(String username, String password) throws SQLException {
        var account = account("username", username);
        if (account == null) {
            derive(password, new byte[16]);
            return null;
        }
        if (!verify(password, account.hash())) return null;
        if (!account.hash().startsWith("pbkdf2:")) {
            Database.execute("UPDATE users SET password_hash = ? WHERE id = ?", hash(password), account.id());
            account = account("id", account.id());
        }
        return account;
    }

    static synchronized boolean allowAttempt(HttpExchange ex) {
        long window = System.currentTimeMillis() / 60_000;
        if (window != attemptWindow) {
            ATTEMPTS.clear();
            attemptWindow = window;
        }
        String ip = ex.getRemoteAddress().getAddress().getHostAddress();
        if (!ATTEMPTS.containsKey(ip) && ATTEMPTS.size() >= 4096) return false;
        int attempts = ATTEMPTS.getOrDefault(ip, 0);
        if (attempts >= 15) return false;
        ATTEMPTS.put(ip, attempts + 1);
        return true;
    }

    static Account resolve(HttpExchange ex) throws SQLException {
        String token = token(ex);
        if (token == null) return null;
        var session = SESSIONS.get(token);
        if (session == null) return null;
        if (session.expires() <= System.currentTimeMillis()) {
            SESSIONS.remove(token, session);
            return null;
        }
        var account = account("id", session.userId());
        if (account != null && account.hash().equals(session.hash())) return account;
        SESSIONS.remove(token, session);
        return null;
    }

    static void start(HttpExchange ex, Account account) {
        end(ex, false);
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        long now = System.currentTimeMillis();
        SESSIONS.values().removeIf(session -> session.expires() <= now);
        SESSIONS.put(token, new Session(account.id(), account.hash(), now + SESSION_MS));
        setCookie(ex, token, SESSION_MS / 1000L);
    }

    static void end(HttpExchange ex, boolean clearCookie) {
        String token = token(ex);
        if (token != null) SESSIONS.remove(token);
        if (clearCookie) setCookie(ex, "", 0);
    }

    static void revoke(long userId) {
        SESSIONS.values().removeIf(session -> session.userId() == userId);
    }

    private static String token(HttpExchange ex) {
        var headers = ex.getRequestHeaders().get("Cookie");
        if (headers == null) return null;
        for (String header : headers) {
            for (String part : header.split(";")) {
                String cookie = part.strip();
                if (cookie.startsWith(COOKIE + "=")) return cookie.substring(COOKIE.length() + 1);
            }
        }
        return null;
    }

    private static void setCookie(HttpExchange ex, String token, long maxAge) {
        ex.getResponseHeaders().set("Set-Cookie", COOKIE + "=" + token
            + "; Path=/; HttpOnly; SameSite=Strict; Max-Age=" + maxAge + (SECURE_COOKIE ? "; Secure" : ""));
    }

    static String hash(String password) {
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        return "pbkdf2:" + HEX.formatHex(salt) + ":" + HEX.formatHex(derive(password, salt));
    }

    static boolean verify(String password, String hash) {
        try {
            String[] parts = hash.split(":");
            if (parts.length == 3 && "pbkdf2".equals(parts[0])) {
                return MessageDigest.isEqual(HEX.parseHex(parts[2]), derive(password, HEX.parseHex(parts[1])));
            }
            if (parts.length != 2) return false;
            var digest = MessageDigest.getInstance("SHA-256");
            digest.update(HEX.parseHex(parts[0]));
            return MessageDigest.isEqual(HEX.parseHex(parts[1]), digest.digest(password.getBytes(StandardCharsets.UTF_8)));
        } catch (IllegalArgumentException | java.security.NoSuchAlgorithmException e) {
            return false;
        }
    }

    private static byte[] derive(String password, byte[] salt) {
        var spec = new PBEKeySpec(password.toCharArray(), salt, ITERATIONS, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException(e);
        } finally {
            spec.clearPassword();
        }
    }
}
