import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import java.time.Duration;
import java.util.*;
import java.util.zip.*;
import javax.swing.*;

public final class Updater {
    private static final List<String> MODULES = List.of(
            "launcher", "backend", "frontend", "desktop-host", "chromium", "runtime", "updater");
    private static final String FEED =
            "https://github.com/DevAlisina/edupixel-test/releases/download/desktop-experimental/";
    private static final long MAX_MODULE = 2L * 1024 * 1024 * 1024;
    private final Path root;
    private final PublicKey key;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(30))
            .followRedirects(HttpClient.Redirect.NORMAL).build();

    record Module(String name, String hash, long size) {}
    record Manifest(String arch, long sequence, List<Module> modules, byte[] bytes, byte[] signature) {}
    interface Source extends AutoCloseable {
        byte[] manifest() throws Exception;
        byte[] signature() throws Exception;
        InputStream module(String hash) throws Exception;
        default void close() throws Exception {}
    }

    Updater(Path root) throws Exception {
        this.root = root.toRealPath();
        key = KeyFactory.getInstance("Ed25519").generatePublic(
                new X509EncodedKeySpec(Files.readAllBytes(root.resolve("trust.der"))));
    }

    static String hex(byte[] value) { return HexFormat.of().formatHex(value); }
    static String digest(byte[] bytes) throws Exception {
        return hex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
    static String digest(Path file) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = Files.newInputStream(file)) {
            byte[] b = new byte[65536];
            for (int n; (n = in.read(b)) != -1;) md.update(b, 0, n);
        }
        return hex(md.digest());
    }
    static byte[] limited(InputStream in, int size) throws IOException {
        try (in) {
            byte[] data = in.readNBytes(size + 1);
            if (data.length > size) throw new IOException("Metadata exceeds size limit");
            return data;
        }
    }
    Manifest verify(byte[] bytes, byte[] sig) throws Exception {
        if (bytes.length > 8192 || sig.length != 64) throw new IOException("Invalid metadata size");
        Signature verifier = Signature.getInstance("Ed25519");
        verifier.initVerify(key);
        verifier.update(bytes);
        if (!verifier.verify(sig)) throw new SignatureException("Update signature is invalid");
        String[] lines = new String(bytes, StandardCharsets.US_ASCII).split("\n", -1);
        if (lines.length != MODULES.size() + 4 || !lines[0].equals("EDUPIXEL-MODULAR-1")
                || !lines[1].matches("x86|x64") || !lines[2].matches("[1-9][0-9]{0,17}")
                || !lines[lines.length - 1].isEmpty()) throw new IOException("Unsupported manifest");
        List<Module> modules = new ArrayList<>();
        for (int i = 0; i < MODULES.size(); i++) {
            String[] fields = lines[i + 3].split(" ", -1);
            if (fields.length != 3 || !fields[0].equals(MODULES.get(i))
                    || !fields[1].matches("[0-9a-f]{64}") || !fields[2].matches("[1-9][0-9]{0,9}"))
                throw new IOException("Invalid module: " + MODULES.get(i));
            long size = Long.parseLong(fields[2]);
            if (size > MAX_MODULE) throw new IOException("Module exceeds size limit");
            modules.add(new Module(fields[0], fields[1], size));
        }
        return new Manifest(lines[1], Long.parseLong(lines[2]), List.copyOf(modules), bytes, sig);
    }
    Manifest current() throws Exception {
        String id = Files.readString(root.resolve("current.txt"), StandardCharsets.US_ASCII);
        if (!id.matches("[0-9a-f]{64}")) throw new IOException("Invalid current version");
        Path dir = root.resolve("versions").resolve(id);
        byte[] bytes = Files.readAllBytes(dir.resolve("manifest.txt"));
        if (!digest(bytes).equals(id)) throw new IOException("Current manifest hash mismatch");
        return verify(bytes, Files.readAllBytes(dir.resolve("manifest.sig")));
    }
    Source offline(Path file) throws IOException {
        ZipFile zip = new ZipFile(file.toFile());
        return new Source() {
            InputStream entry(String name) throws IOException {
                ZipEntry item = zip.getEntry(name);
                if (item == null || item.isDirectory()) throw new IOException("Missing update entry: " + name);
                return zip.getInputStream(item);
            }
            public byte[] manifest() throws Exception { return limited(entry("manifest.txt"), 8192); }
            public byte[] signature() throws Exception { return limited(entry("manifest.sig"), 64); }
            public InputStream module(String hash) throws Exception { return entry(hash + ".zip"); }
            public void close() throws IOException { zip.close(); }
        };
    }
    InputStream download(String name) throws Exception {
        var request = HttpRequest.newBuilder(URI.create(FEED + name))
                .timeout(Duration.ofMinutes(10)).GET().build();
        var response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
        if (response.statusCode() != 200 || !response.uri().getScheme().equals("https")) {
            response.body().close();
            throw new IOException("Download failed: " + response.statusCode());
        }
        return response.body();
    }
    Source online(String arch) {
        return new Source() {
            public byte[] manifest() throws Exception { return limited(download("manifest-" + arch + ".txt"), 8192); }
            public byte[] signature() throws Exception { return limited(download("manifest-" + arch + ".sig"), 64); }
            public InputStream module(String hash) throws Exception { return download(hash + ".zip"); }
        };
    }
    static boolean valid(Path path, Module mod) throws Exception {
        return Files.isRegularFile(path) && Files.size(path) == mod.size && digest(path).equals(mod.hash);
    }
    Path acquire(Module mod, Source source) throws Exception {
        Path cache = root.resolve("modules");
        Files.createDirectories(cache);
        Path target = cache.resolve(mod.hash + ".zip");
        if (valid(target, mod)) {
            System.out.println("Reused " + mod.name);
            return target;
        }
        Path temp = Files.createTempFile(cache, "download-", ".part");
        try {
            try (InputStream in = source.module(mod.hash); OutputStream out = Files.newOutputStream(temp)) {
                byte[] b = new byte[65536];
                long total = 0;
                for (int n; (n = in.read(b)) != -1;) {
                    if ((total += n) > mod.size) throw new IOException("Module exceeds signed size");
                    out.write(b, 0, n);
                }
            }
            if (!valid(temp, mod)) throw new IOException("Module hash mismatch: " + mod.name);
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            System.out.println("Downloaded " + mod.name + " (" + mod.size + " bytes)");
            return target;
        } finally { Files.deleteIfExists(temp); }
    }
    static void extract(Path archive, Path stage, Set<String> seen) throws Exception {
        try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(archive))) {
            long total = 0;
            for (ZipEntry e; (e = zip.getNextEntry()) != null;) {
                String name = e.getName();
                if (e.isDirectory() || name.contains("\\") || name.contains(":") || name.startsWith("/")
                        || Arrays.stream(name.split("/", -1)).anyMatch(p -> p.isEmpty() || p.equals(".")
                        || p.equals("..") || p.endsWith(".") || p.endsWith(" ")))
                    throw new IOException("Unsafe archive path: " + name);
                Path file = stage.resolve(name).normalize();
                if (!file.startsWith(stage) || !seen.add(name.toLowerCase(Locale.ROOT)))
                    throw new IOException("Overlapping archive path: " + name);
                Files.createDirectories(file.getParent());
                try (OutputStream out = Files.newOutputStream(file, StandardOpenOption.CREATE_NEW)) {
                    byte[] buffer = new byte[65536];
                    for (int n; (n = zip.read(buffer)) != -1;) {
                        if ((total += n) > 8L * MAX_MODULE) throw new IOException("Expanded module too large");
                        out.write(buffer, 0, n);
                    }
                }
            }
        }
    }
    static void deleteTree(Path path) throws IOException {
        if (!Files.exists(path)) return;
        try (var paths = Files.walk(path)) {
            for (Path p : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
        }
    }
    void apply(Source source) throws Exception {
        Manifest old = current();
        Manifest next = verify(source.manifest(), source.signature());
        if (!old.arch.equals(next.arch)) throw new IOException("Update architecture mismatch");
        if (next.sequence <= old.sequence) throw new IOException("Update is not newer than installed version");
        String id = digest(next.bytes);
        String oldId = digest(old.bytes);
        Path versions = root.resolve("versions");
        Path release = versions.resolve(id);
        Path stage = Files.createTempDirectory(versions, "staging-");
        Path pointer = Files.createTempFile(root, "current-", ".tmp");
        try {
            Set<String> seen = new HashSet<>();
            for (Module module : next.modules) extract(acquire(module, source), stage, seen);
            for (String required : List.of("EduPixelLauncher.exe", "edupixel.jar", "public/login.html",
                    "desktop/EduPixelDesktop.exe", "desktop/libcef.dll", "runtime/bin/java.exe",
                    "runtime/bin/javaw.exe", "updater.jar"))
                if (!Files.isRegularFile(stage.resolve(required))) throw new IOException("Missing " + required);
            Files.write(stage.resolve("manifest.txt"), next.bytes, StandardOpenOption.CREATE_NEW);
            Files.write(stage.resolve("manifest.sig"), next.signature, StandardOpenOption.CREATE_NEW);
            if (Files.exists(release)) deleteTree(release);
            Files.move(stage, release, StandardCopyOption.ATOMIC_MOVE);
            Files.writeString(pointer, id, StandardCharsets.US_ASCII);
            Files.move(pointer, root.resolve("current.txt"), StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
            System.out.println("Activated " + id);
            try {
                prune(old, next, oldId, id);
            } catch (IOException e) {
                System.err.println("Cleanup deferred: " + e);
            }
        } finally {
            deleteTree(stage);
            Files.deleteIfExists(pointer);
        }
    }
    void prune(Manifest old, Manifest next, String oldId, String id) throws IOException {
        Set<String> keep = new HashSet<>();
        for (Manifest manifest : List.of(old, next))
            for (Module module : manifest.modules) keep.add(module.hash + ".zip");
        try (var files = Files.list(root.resolve("versions"))) {
            for (Path path : files.toList()) {
                String name = path.getFileName().toString();
                if (name.matches("[0-9a-f]{64}") && !name.equals(oldId) && !name.equals(id))
                    deleteTree(path);
            }
        }
        try (var files = Files.list(root.resolve("modules"))) {
            for (Path path : files.toList()) {
                String name = path.getFileName().toString();
                if (name.matches("[0-9a-f]{64}\\.zip") && !keep.contains(name)) Files.delete(path);
            }
        }
    }
    void gui() {
        Object[] options = {"Offline update", "Check online", "Cancel"};
        int choice = JOptionPane.showOptionDialog(null, "EduPixel must be closed while updating.",
                "EduPixel Updates", JOptionPane.DEFAULT_OPTION, JOptionPane.INFORMATION_MESSAGE,
                null, options, options[0]);
        try {
            Source source;
            if (choice == 0) {
                JFileChooser chooser = new JFileChooser();
                chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("EduPixel update", "epupdate"));
                if (chooser.showOpenDialog(null) != JFileChooser.APPROVE_OPTION) return;
                source = offline(chooser.getSelectedFile().toPath());
            } else if (choice == 1) source = online(current().arch);
            else return;
            JDialog progress = new JDialog((java.awt.Frame) null, "EduPixel Updates", false);
            JProgressBar bar = new JProgressBar();
            bar.setIndeterminate(true);
            progress.add(bar);
            progress.setSize(350, 80);
            progress.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
            progress.setLocationRelativeTo(null);
            progress.setVisible(true);
            new SwingWorker<Void, Void>() {
                protected Void doInBackground() throws Exception {
                    try (source) { apply(source); }
                    return null;
                }
                protected void done() {
                    progress.dispose();
                    try {
                        get();
                        JOptionPane.showMessageDialog(null, "Update installed. Reopen EduPixel.");
                    } catch (Exception e) {
                        JOptionPane.showMessageDialog(null, e.getCause() == null ? e.toString() : e.getCause().toString(),
                                "Update failed", JOptionPane.ERROR_MESSAGE);
                    }
                    System.exit(0);
                }
            }.execute();
        } catch (Exception e) {
            JOptionPane.showMessageDialog(null, e.toString(), "Update failed", JOptionPane.ERROR_MESSAGE);
        }
    }
    public static void main(String[] args) throws Exception {
        if (args.length == 1) {
            Updater updater = new Updater(Path.of(args[0]));
            SwingUtilities.invokeLater(updater::gui);
        } else if (args.length == 3 && args[1].equals("--apply")) {
            Updater updater = new Updater(Path.of(args[0]));
            try (Source source = updater.offline(Path.of(args[2]))) { updater.apply(source); }
        } else throw new IllegalArgumentException("Usage: updater.jar ROOT [--apply FILE]");
    }
}
