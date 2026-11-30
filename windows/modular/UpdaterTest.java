import java.io.*;
import java.nio.file.*;
import java.security.KeyPairGenerator;
import java.util.*;

public final class UpdaterTest {
    static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    static void testTransfer(boolean resume) throws Exception {
        byte[] data = new byte[200000];
        new Random(42).nextBytes(data);
        var module = new Updater.Module("backend", Updater.digest(data), data.length, List.of());
        Path temp = Files.createTempFile("edupixel-transfer-", ".part");
        List<Long> offsets = new ArrayList<>();
        try {
            Updater.Source source = new Updater.Source() {
                public byte[] manifest() { throw new UnsupportedOperationException(); }
                public byte[] signature() { throw new UnsupportedOperationException(); }
                public InputStream module(String hash) { throw new UnsupportedOperationException(); }
                public boolean network() { return true; }
                public Updater.Download openModule(Updater.Module m, long offset) {
                    offsets.add(offset);
                    if (offsets.size() == 1)
                        return new Updater.Download(new ByteArrayInputStream(data, 0, 70000), 0);
                    int start = resume ? (int) offset : 0;
                    return new Updater.Download(new ByteArrayInputStream(data, start, data.length - start), start);
                }
            };
            List<Updater.Progress> progress = new ArrayList<>();
            Updater.receive(temp, module, source, progress::add, 0, data.length);
            require(offsets.equals(List.of(0L, 70000L)), "Incorrect retry offset");
            require(Arrays.equals(data, Files.readAllBytes(temp)), "Transfer mismatch");
            require(progress.stream().allMatch(p -> p.completed() <= p.total()), "Invalid progress");
            Updater.Observer cancelled = new Updater.Observer() {
                public void update(Updater.Progress progress) {}
                public boolean cancelled() { return true; }
            };
            try {
                Updater.receive(temp, module, source, cancelled, 0, data.length);
                throw new AssertionError("Cancellation ignored");
            } catch (Updater.Cancelled expected) {}
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    static void testActivationCleanup() throws Exception {
        Path root = Files.createTempDirectory("edupixel-recovery-");
        try {
            Files.write(root.resolve("trust.der"), KeyPairGenerator.getInstance("Ed25519")
                    .generateKeyPair().getPublic().getEncoded());
            Path versions = Files.createDirectory(root.resolve("versions"));
            Path stage = Files.createDirectory(versions.resolve("staging-123"));
            Files.writeString(stage.resolve("partial"), "incomplete");
            Files.writeString(root.resolve("download-123.part"), "incomplete");
            Files.writeString(root.resolve("current-123.tmp"), "incomplete");
            Path backupStage = Files.createDirectories(Recovery.backups(root).resolve("staging-123"));
            Path data = Recovery.dataRoot(root).resolve("school.db");
            Files.writeString(data, "persistent");
            String id = "a".repeat(64);
            Updater.writePointer(root, "current.txt", id);
            new Updater(root).cleanupInterrupted();
            require(Files.readString(root.resolve("current.txt")).equals(id), "Active version changed");
            require(Files.readString(data).equals("persistent"), "Data changed");
            require(!Files.exists(stage) && !Files.exists(backupStage)
                    && !Files.exists(root.resolve("download-123.part"))
                    && !Files.exists(root.resolve("current-123.tmp")), "Interrupted artifacts remain");
            Updater.writePointer(root, "current.txt", "b".repeat(64));
            require(Files.readString(root.resolve("current.txt")).equals("b".repeat(64)), "Activation failed");
        } finally {
            Updater.deleteTree(root);
        }
    }

    static void testDataSessionAndBackupEstimate() throws Exception {
        Path root = Files.createTempDirectory("edupixel-data-session-");
        try {
            Path data = Recovery.dataRoot(root);
            Path lock = DataSession.forInstallation(root);
            require(lock.equals(DataSession.forData(data)), "Server and updater lock paths differ");
            require(Recovery.backupBytes(root) == 0, "Unexpected empty data backup estimate");
            try (DataSession session = DataSession.acquire(lock)) {
                try (DataSession competing = DataSession.acquire(lock)) {
                    throw new AssertionError("Concurrent data session admitted");
                } catch (IOException expected) {}
                Files.write(data.resolve("school.db"), new byte[1024]);
                Files.write(data.resolve("school.db-wal"), new byte[512]);
                Path photos = Files.createDirectories(data.resolve("data/student-photos"));
                Files.write(photos.resolve("student.jpg"), new byte[256]);
                require(Recovery.backupBytes(root) == 16L * 1024 * 1024 + 2 * (1024 + 512) + 256,
                        "Backup estimate omitted database, WAL, photos or working space");
            }
            try (DataSession session = DataSession.acquire(lock)) {
                require(Files.exists(lock), "Lock file unexpectedly removed");
            }
        } finally {
            Updater.deleteTree(root);
        }
    }

    static void testOfflineRequest() throws Exception {
        Path root = Files.createTempDirectory("edupixel-offline-request-");
        try {
            var key = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
            Files.write(root.resolve("trust.der"), key.getPublic().getEncoded());
            String[] modules = {"launcher", "backend", "frontend", "desktop-host", "chromium", "runtime", "updater"};
            String[] paths = {"EduPixelLauncher.exe", "edupixel.jar", "public/login.html",
                    "desktop/EduPixelDesktop.exe", "desktop/libcef.dll", "runtime/bin/java.exe", "updater.jar"};
            byte[] content = {1, 2, 3};
            String hash = Updater.digest(content);
            StringBuilder manifest = new StringBuilder("EDUPIXEL-MODULAR-2\nx64\n20\n");
            for (String module : modules) manifest.append(module).append(" ").append(hash).append(" 3\n");
            for (int i = 0; i < modules.length; i++)
                manifest.append(modules[i]).append("\t").append(hash).append("\t3\t").append(paths[i]).append("\n");
            byte[] bytes = manifest.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
            var signer = java.security.Signature.getInstance("Ed25519");
            signer.initSign(key.getPrivate());
            signer.update(bytes);
            String id = Updater.digest(bytes);
            Path active = Files.createDirectories(root.resolve("versions").resolve(id));
            Files.write(active.resolve("manifest.txt"), bytes);
            Files.write(active.resolve("manifest.sig"), signer.sign());
            Files.writeString(root.resolve("current.txt"), id);
            for (String name : paths) {
                Path file = active.resolve(name);
                Files.createDirectories(file.getParent());
                Files.write(file, content);
            }
            Updater updater = new Updater(root);
            String request = updater.offlineRequest(p -> {});
            require(request.contains("\"sequence\": \"20\""), "Version sequence missing");
            String expected = Updater.digest(("backend\t" + hash + "\t3\tedupixel.jar\n")
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            require(request.contains("\"backend\": \"" + expected + "\""), "Wrong inventory fingerprint");
            Files.write(active.resolve("edupixel.jar"), new byte[]{9, 9, 9});
            require(updater.offlineRequest(p -> {}).contains("\"backend\": null"), "Corrupt module exported as reusable");
        } finally {
            Updater.deleteTree(root);
        }
    }

    static void testProtocolMigration() throws Exception {
        Path root = Files.createTempDirectory("edupixel-protocol-migration-");
        try {
            var key = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
            Files.write(root.resolve("trust.der"), key.getPublic().getEncoded());
            Updater updater = new Updater(root);
            String hash = "a".repeat(64);
            String first = "EDUPIXEL-MODULAR-3\nx64\n22\n2\n"
                    + "core " + hash + " 3\n"
                    + "libraries " + hash + " 3\n"
                    + "core\t" + hash + "\t3\tedupixel.jar\n"
                    + "libraries\t" + hash + "\t3\tlib/sqlite.jar\n";
            var manifest = verifySigned(updater, key, first);
            require(manifest.protocol() == 3 && manifest.modules().size() == 2, "Dynamic manifest rejected");
            String merged = "EDUPIXEL-MODULAR-3\nx64\n24\n1\n"
                    + "all " + hash + " 3\n"
                    + "all\t" + hash + "\t3\tedupixel.jar\n"
                    + "all\t" + hash + "\t3\tlib/sqlite.jar\n";
            require(verifySigned(updater, key, merged).modules().size() == 1, "Merged modules rejected");
            for (String invalid : List.of(
                    first.replace("libraries " + hash, "core " + hash),
                    first.replace("lib/sqlite.jar", "trust.der"),
                    first.replace("lib/sqlite.jar", "lib/../bad.jar"),
                    first.replace("lib/sqlite.jar", "edupixel.jar"),
                    first.replace("\n2\n", "\n3\n"))) {
                try {
                    verifySigned(updater, key, invalid);
                    throw new AssertionError("Invalid protocol 3 manifest accepted");
                } catch (IOException expected) {}
            }
        } finally {
            Updater.deleteTree(root);
        }
    }

    static Updater.Manifest verifySigned(Updater updater, java.security.KeyPair key, String manifest) throws Exception {
        byte[] bytes = manifest.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        var signer = java.security.Signature.getInstance("Ed25519");
        signer.initSign(key.getPrivate());
        signer.update(bytes);
        return updater.verify(bytes, signer.sign());
    }

    public static void main(String[] args) throws Exception {
        testOfflineRequest();
        testProtocolMigration();
        testTransfer(true);
        testTransfer(false);
        testActivationCleanup();
        testDataSessionAndBackupEstimate();
        System.out.println("Verified interrupted transfer, range resume, cancellation, atomic pointer replacement, interrupted cleanup, exclusive data sessions and backup space estimates.");
    }
}

