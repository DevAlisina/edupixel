import java.io.IOException;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

final class Recovery {
    private static final Logger LOG = Logger.getLogger("EduPixel.Updater");
    private static final String PREFIX = "backup-";
    private static final List<String> MEDIA = List.of("data/student-photos", "data/user-avatars", "data/teacher-avatars");

    static Path dataRoot(Path root) throws IOException {
        if (!Files.exists(root.resolve("installed.mode"))) return root.resolve("EduPixel-data");
        String local = System.getenv("LOCALAPPDATA");
        if (local == null || local.isBlank()) throw new IOException("LOCALAPPDATA is unavailable");
        Path base = Path.of(local);
        Path data = base.resolve("EduPixel/data");
        Path legacy = base.resolve("EduPixel-experimental-data");
        if (Files.exists(legacy)) {
            if (Files.exists(data)) throw new IOException("Conflicting school data locations");
            return legacy;
        }
        return data;
    }

    static Path backups(Path root) throws IOException {
        return dataRoot(root).resolve("update-backups");
    }

    static void cleanupInterrupted(Path root) throws IOException {
        Path directory = backups(root);
        if (!Files.isDirectory(directory)) return;
        try (var paths = Files.list(directory)) {
            for (Path path : paths.toList())
                if (path.getFileName().toString().matches("staging-[0-9]+")) Updater.deleteTree(path);
        }
    }

    static long backupBytes(Path root) throws IOException {
        Path data = dataRoot(root);
        Path database = data.resolve("school.db");
        if (!Files.exists(database, LinkOption.NOFOLLOW_LINKS)) return 0;
        long bytes = Files.size(database);
        Path wal = data.resolve("school.db-wal");
        if (Files.exists(wal)) bytes = Math.addExact(bytes, Files.size(wal));
        bytes = Math.multiplyExact(bytes, 2);
        for (String directory : MEDIA) {
            Path photos = data.resolve(directory);
            if (!Files.exists(photos)) continue;
            try (var paths = Files.walk(photos)) {
                for (Path path : paths.toList()) {
                    if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
                        bytes = Math.addExact(bytes, Files.size(path));
                    else if (!Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS))
                        throw new IOException("Unexpected school media path");
                }
            }
        }
        // VACUUM INTO may require temporary SQLite working space in addition to the snapshot.
        return Math.addExact(bytes, 16L * 1024 * 1024);
    }

    static void backup(Path root, Path staged, String oldId, String nextId) throws Exception {
        Path data = dataRoot(root);
        Path database = data.resolve("school.db");
        if (!Files.exists(database, LinkOption.NOFOLLOW_LINKS)) {
            if (MEDIA.stream().anyMatch(path -> Files.exists(data.resolve(path))) || Files.exists(data.resolve("school.db-wal")))
                throw new IOException("School database is missing; back up the data manually before updating");
            return;
        }
        if (!Files.isRegularFile(database, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Invalid school database path");
        long required = backupBytes(root);
        if (Files.getFileStore(data).getUsableSpace() < required)
            throw new IOException("Not enough free disk space for the school data backup. Required: "
                    + Updater.sizeText(required));
        Path directory = backups(root);
        Files.createDirectories(directory);
        Path temporary = Files.createTempDirectory(directory, "staging-");
        try {
            Path copy = temporary.resolve("school.db");
            String executable = Path.of(System.getProperty("java.home"), "bin", "java.exe").toString();
            String updater = Path.of(Recovery.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
            Process process = new ProcessBuilder(executable, "-cp",
                    updater + java.io.File.pathSeparator + staged.resolve("edupixel.jar")
                            + java.io.File.pathSeparator + staged.resolve("lib") + java.io.File.separator + "*",
                    Recovery.class.getName(), database.toString(), copy.toString())
                    .redirectErrorStream(true)
                    .redirectOutput(temporary.resolve("snapshot.log").toFile()).start();
            try {
                if (!process.waitFor(15, TimeUnit.MINUTES)) throw new IOException("Database backup timed out");
                if (process.exitValue() != 0) {
                    LOG.warning("SQLite backup failed: " + Files.readString(temporary.resolve("snapshot.log")));
                    throw new IOException("Could not create a verified school database backup");
                }
            } finally {
                if (process.isAlive()) {
                    process.destroyForcibly();
                    process.waitFor();
                }
            }
            Files.delete(temporary.resolve("snapshot.log"));
            Updater.forceFile(copy);
            for (String media : MEDIA) {
                Path photos = data.resolve(media);
                if (!Files.exists(photos)) continue;
                try (var paths = Files.walk(photos)) {
                    for (Path path : paths.toList()) {
                        Path target = temporary.resolve(media).resolve(photos.relativize(path));
                        if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) Files.createDirectories(target);
                        else if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                            Files.copy(path, target);
                            Updater.forceFile(target);
                        } else throw new IOException("Unexpected school media path");
                    }
                }
            }
            Path metadata = temporary.resolve("versions.txt");
            Files.writeString(metadata, "from=" + oldId + "\nto=" + nextId + "\n");
            Updater.forceFile(metadata);
            Path completed = directory.resolve(PREFIX + System.currentTimeMillis() + "-" + UUID.randomUUID());
            Files.move(temporary, completed, StandardCopyOption.ATOMIC_MOVE);
            LOG.info("Verified school data backup: " + completed);
        } finally {
            Updater.deleteTree(temporary);
        }
    }

    static void pruneBackups(Path root) throws IOException {
        Path directory = backups(root);
        if (!Files.isDirectory(directory)) return;
        try (var paths = Files.list(directory)) {
            List<Path> completed = paths.filter(p -> p.getFileName().toString()
                            .matches("backup-[0-9]{13}-[0-9a-f-]{36}"))
                    .filter(p -> Files.isRegularFile(p.resolve("school.db")) && Files.isRegularFile(p.resolve("versions.txt")))
                    .sorted(Comparator.reverseOrder()).toList();
            for (int i = 2; i < completed.size(); i++) Updater.deleteTree(completed.get(i));
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 2) throw new IllegalArgumentException("Expected database and snapshot paths");
        Path source = Path.of(args[0]).toAbsolutePath();
        Path target = Path.of(args[1]).toAbsolutePath();
        if (!Files.isRegularFile(source) || Files.exists(target)) throw new IOException("Invalid snapshot paths");
        Class.forName("org.sqlite.JDBC");
        try (Connection conn = DriverManager.getConnection("jdbc:sqlite:" + source);
             Statement statement = conn.createStatement()) {
            statement.execute("PRAGMA busy_timeout=5000");
            statement.execute("PRAGMA synchronous=FULL");
            statement.execute("VACUUM INTO '" + target.toString().replace("'", "''") + "'");
        }
        try (Connection conn = DriverManager.getConnection("jdbc:sqlite:" + target);
             Statement statement = conn.createStatement();
             ResultSet result = statement.executeQuery("PRAGMA integrity_check")) {
            if (!result.next() || !"ok".equals(result.getString(1)) || result.next())
                throw new IOException("SQLite snapshot integrity check failed");
        }
    }
}
