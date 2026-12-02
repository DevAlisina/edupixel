import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;

final class ProfileAvatar {
    static final List<String> PRESETS = List.of("bears", "patchwork", "landscape", "stack", "planets-1", "planets-2");
    private static Path data, assets;

    private ProfileAvatar() {}

    static void configure(Path directory, Path publicRoot) {
        data = directory.resolve("data");
        assets = publicRoot.resolve("avatars");
    }

    record Image(String resource, long id, String ref, Path path, String contentType) {
        String source() { return resource.equals("users") ? "user" : "teacher"; }
    }

    static Path customPath(String resource, long id) {
        return data.resolve(resource.equals("users") ? "user-avatars" : "teacher-avatars").resolve(id + ".jpg");
    }

    static boolean isPreset(String ref) {
        return ref != null && ref.startsWith("preset:") && PRESETS.contains(ref.substring(7));
    }

    static Image own(String resource, long id) throws SQLException {
        var row = Database.queryOne("SELECT avatar_ref FROM " + resource + " WHERE id = ?", id);
        if (row == null) return null;
        String ref = (String) row.get("avatar_ref");
        if ("custom".equals(ref)) {
            Path path = customPath(resource, id);
            return Files.isRegularFile(path) ? new Image(resource, id, ref, path, "image/jpeg") : null;
        }
        if (isPreset(ref)) {
            Path path = assets.resolve(ref.substring(7) + ".svg");
            return Files.isRegularFile(path) ? new Image(resource, id, ref, path, "image/svg+xml") : null;
        }
        return null;
    }

    static Image effective(Auth.Account account) throws SQLException {
        Image own = own("users", account.id());
        return own != null || account.teacherId() == null ? own : own("teachers", account.teacherId());
    }

    static void save(String resource, long id, String ref, byte[] image) throws SQLException, IOException {
        if (image != null) {
            StudentPhoto.write(customPath(resource, id), image);
            ref = "custom";
        }
        Database.execute("UPDATE " + resource + " SET avatar_ref = ?" +
                (resource.equals("users") ? ", updated_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now')" : "") +
                " WHERE id = ?", ref, id);
        if (!"custom".equals(ref)) deleteFile(resource, id);
    }

    static void deleteFile(String resource, long id) {
        try { Files.deleteIfExists(customPath(resource, id)); }
        catch (IOException e) { java.util.logging.Logger.getLogger(ProfileAvatar.class.getName()).warning(e.toString()); }
    }
}
