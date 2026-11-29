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
import java.util.logging.*;

public final class Updater {
    private static final List<String> MODULES = List.of(
            "launcher", "backend", "frontend", "desktop-host", "chromium", "runtime", "updater");
    private static final String FEED =
            "https://github.com/DevAlisina/edupixel/releases/download/";
    private static final int MAX_MANIFEST = 4 * 1024 * 1024;
    private static final long MAX_MODULE = 2L * 1024 * 1024 * 1024;
    private static final Logger LOG = Logger.getLogger("EduPixel.Updater");
    private final Path root;
    private final PublicKey key;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(30))
            .followRedirects(HttpClient.Redirect.NORMAL).build();

    record FileEntry(String path, String hash, long size) {}
    record Module(String name, String hash, long size, List<FileEntry> files) {}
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

    private void initializeLogging() {
        try {
            Path directory = Files.exists(root.resolve("installed.mode"))
                    ? Path.of(System.getenv("LOCALAPPDATA"), "EduPixel", "logs")
                    : root.resolve("EduPixel-data").resolve("logs");
            Files.createDirectories(directory);
            FileHandler handler = new FileHandler(directory.resolve("updater-%g.log").toString(), 2 * 1024 * 1024, 4, true);
            handler.setEncoding(StandardCharsets.UTF_8.name());
            handler.setFormatter(new SimpleFormatter());
            LOG.setUseParentHandlers(false);
            LOG.addHandler(handler);
            LOG.info("Updater started");
        } catch (Exception e) {
            System.err.println("Logging unavailable: " + e);
        }
    }
    private static void status(String message) {
        System.out.println(message);
        LOG.info(message);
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
        if (bytes.length > MAX_MANIFEST || sig.length != 64) throw new IOException("Invalid metadata size");
        Signature verifier = Signature.getInstance("Ed25519");
        verifier.initVerify(key);
        verifier.update(bytes);
        if (!verifier.verify(sig)) throw new SignatureException("Update signature is invalid");
        String[] lines = new String(bytes, StandardCharsets.UTF_8).split("\n", -1);
        if (lines.length <= MODULES.size() + 4 || !lines[0].equals("EDUPIXEL-MODULAR-2")
                || !lines[1].matches("x86|x64") || !lines[2].matches("[1-9][0-9]{0,17}")
                || !lines[lines.length - 1].isEmpty()) throw new IOException("Unsupported manifest");
        Map<String, List<FileEntry>> inventory = new LinkedHashMap<>();
        for (String name : MODULES) inventory.put(name, new ArrayList<>());
        Set<String> seen = new HashSet<>();
        for (int i = MODULES.size() + 3; i < lines.length - 1; i++) {
            String[] fields = lines[i].split("\t", -1);
            if (fields.length != 4 || !inventory.containsKey(fields[0])
                    || !fields[1].matches("[0-9a-f]{64}") || !fields[2].matches("0|[1-9][0-9]{0,9}")
                    || !safePath(fields[3]) || !belongs(fields[0], fields[3])
                    || !seen.add(fields[3].toLowerCase(Locale.ROOT)))
                throw new IOException("Invalid file inventory");
            long size = Long.parseLong(fields[2]);
            if (size > 8L * MAX_MODULE) throw new IOException("File exceeds size limit");
            inventory.get(fields[0]).add(new FileEntry(fields[3], fields[1], size));
        }
        List<Module> modules = new ArrayList<>();
        for (int i = 0; i < MODULES.size(); i++) {
            String[] fields = lines[i + 3].split(" ", -1);
            if (fields.length != 3 || !fields[0].equals(MODULES.get(i))
                    || !fields[1].matches("[0-9a-f]{64}") || !fields[2].matches("[1-9][0-9]{0,9}"))
                throw new IOException("Invalid module: " + MODULES.get(i));
            long size = Long.parseLong(fields[2]);
            List<FileEntry> files = inventory.get(fields[0]);
            if (size > MAX_MODULE || files.isEmpty() || files.stream().mapToLong(FileEntry::size).sum() > 8L * MAX_MODULE)
                throw new IOException("Invalid module size or inventory");
            modules.add(new Module(fields[0], fields[1], size, List.copyOf(files)));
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
            public byte[] manifest() throws Exception { return limited(entry("manifest.txt"), MAX_MANIFEST); }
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
            private Manifest target;

            private Manifest target() throws Exception {
                if (target != null) return target;
                Map<String, byte[]> entries = new HashMap<>();
                try (var zip = new ZipInputStream(download("desktop-experimental/channel.epmeta"))) {
                    for (ZipEntry entry; (entry = zip.getNextEntry()) != null;) {
                        String name = entry.getName();
                        if (entry.isDirectory() || !name.matches("manifest-(x86|x64)\\.(txt|sig)")
                                || entries.containsKey(name)) throw new IOException("Invalid channel metadata");
                        int limit = name.endsWith(".sig") ? 64 : MAX_MANIFEST;
                        byte[] bytes = zip.readNBytes(limit + 1);
                        if (bytes.length > limit) throw new IOException("Channel metadata exceeds size limit");
                        entries.put(name, bytes);
                    }
                }
                if (entries.size() != 4) throw new IOException("Incomplete channel metadata");
                target = verify(entries.get("manifest-" + arch + ".txt"), entries.get("manifest-" + arch + ".sig"));
                if (!target.arch.equals(arch) || target.sequence % 2 != 0)
                    throw new IOException("Invalid beta release");
                return target;
            }

            public byte[] manifest() throws Exception { return target().bytes; }
            public byte[] signature() throws Exception { return target().signature; }
            public InputStream module(String hash) throws Exception {
                return download("desktop-v0.1." + target().sequence / 2 + "-beta/" + hash + ".zip");
            }
        };
    }
    static boolean safePath(String name) {
        if (name.isEmpty() || name.indexOf('\\') >= 0 || name.startsWith("/") ||
                name.chars().anyMatch(c -> c < 32 || "<>:\"|?*".indexOf(c) >= 0)) return false;
        for (String part : name.split("/", -1)) {
            if (part.isEmpty() || part.endsWith(".") || part.endsWith(" ")) return false;
            String base = part.split("\\.", 2)[0].toUpperCase(Locale.ROOT);
            if (base.matches("CON|PRN|AUX|NUL|COM[1-9¹²³]|LPT[1-9¹²³]")) return false;
        }
        return true;
    }
    static boolean belongs(String module, String name) {
        return switch (module) {
            case "launcher" -> name.equals("EduPixelLauncher.exe");
            case "backend" -> name.equals("edupixel.jar");
            case "frontend" -> name.startsWith("public/");
            case "desktop-host" -> name.equals("desktop/EduPixelDesktop.exe");
            case "chromium" -> name.startsWith("desktop/") && !name.equalsIgnoreCase("desktop/EduPixelDesktop.exe");
            case "runtime" -> name.startsWith("runtime/");
            case "updater" -> name.equals("updater.jar");
            default -> false;
        };
    }
    static boolean valid(Path path, long size, String hash) throws Exception {
        return Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)
                && Files.size(path) == size && digest(path).equals(hash);
    }
    static boolean reusable(Path active, Module module) throws Exception {
        Path realActive = active.toRealPath();
        for (FileEntry entry : module.files) {
            Path file = active.resolve(entry.path);
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) return false;
            Path realFile = file.toRealPath();
            if (!realFile.startsWith(realActive)
                    || !file.toRealPath(LinkOption.NOFOLLOW_LINKS).equals(realFile)
                    || !valid(file, entry.size, entry.hash)) return false;
        }
        return true;
    }
    static void reuse(Path active, Path stage, Module module) throws Exception {
        for (FileEntry entry : module.files) {
            Path from = active.resolve(entry.path), to = stage.resolve(entry.path);
            Files.createDirectories(to.getParent());
            if (module.name.equals("runtime") || module.name.equals("updater")) {
                Files.copy(from, to);
            } else {
                try {
                    Files.createLink(to, from);
                } catch (IOException | UnsupportedOperationException e) {
                    Files.copy(from, to);
                }
            }
            if (!valid(to, entry.size, entry.hash)) throw new IOException("Reused file changed: " + entry.path);
        }
        status("Reused " + module.name);
    }
    static void transfer(InputStream in, OutputStream out, long size) throws IOException {
        byte[] buffer = new byte[65536];
        long total = 0;
        for (int n; (n = in.read(buffer)) != -1;) {
            if ((total += n) > size) throw new IOException("Data exceeds signed size");
            out.write(buffer, 0, n);
        }
        if (total != size) throw new IOException("Unexpected data length");
    }
    void downloadModule(Module module, Source source, Path stage) throws Exception {
        Path temp = Files.createTempFile(root, "download-", ".part");
        try {
            try (InputStream in = source.module(module.hash); OutputStream out = Files.newOutputStream(temp)) {
                transfer(in, out, module.size);
            }
            if (!valid(temp, module.size, module.hash))
                throw new IOException("Module hash mismatch: " + module.name);
            extract(temp, stage, module);
            status("Downloaded " + module.name + " (" + module.size + " bytes)");
        } finally {
            Files.deleteIfExists(temp);
        }
    }
    static void extract(Path archive, Path stage, Module module) throws Exception {
        Map<String, FileEntry> expected = new HashMap<>();
        for (FileEntry entry : module.files) expected.put(entry.path, entry);
        try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(archive))) {
            for (ZipEntry e; (e = zip.getNextEntry()) != null;) {
                FileEntry entry = expected.remove(e.getName());
                if (e.isDirectory() || entry == null) throw new IOException("Unexpected archive entry: " + e.getName());
                Path file = stage.resolve(entry.path);
                Files.createDirectories(file.getParent());
                try (OutputStream out = Files.newOutputStream(file, StandardOpenOption.CREATE_NEW)) {
                    transfer(zip, out, entry.size);
                }
                if (!valid(file, entry.size, entry.hash)) throw new IOException("File hash mismatch: " + entry.path);
            }
        }
        if (!expected.isEmpty()) throw new IOException("Missing archive files: " + module.name);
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
        Path pointer = null;
        try {
            pointer = Files.createTempFile(root, "current-", ".tmp");
            Path active = versions.resolve(oldId);
            for (Module module : next.modules) {
                if (reusable(active, module)) reuse(active, stage, module);
                else downloadModule(module, source, stage);
            }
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
            status("Activated " + id);
            try {
                prune(oldId, id);
            } catch (IOException e) {
                LOG.log(Level.WARNING, "Cleanup deferred", e);
            }
        } catch (Exception failure) {
            try {
                deleteTree(stage);
            } catch (IOException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        } finally {
            try {
                if (pointer != null) Files.deleteIfExists(pointer);
            } catch (IOException cleanup) {
                LOG.log(Level.WARNING, "Pointer cleanup deferred", cleanup);
            }
        }
    }
    void prune(String oldId, String id) throws IOException {
        try (var files = Files.list(root.resolve("versions"))) {
            for (Path path : files.toList()) {
                String name = path.getFileName().toString();
                if ((name.matches("[0-9a-f]{64}") && !name.equals(oldId) && !name.equals(id))
                        || name.startsWith("staging-")) deleteTree(path);
            }
        }
    }
    void gui() {
        var icon = Updater.class.getResource("/EduPixel.png");
        if (icon != null) JOptionPane.getRootFrame().setIconImage(new ImageIcon(icon).getImage());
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
            if (icon != null) progress.setIconImage(new ImageIcon(icon).getImage());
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
                        LOG.log(Level.SEVERE, "Update failed", e);
                        JOptionPane.showMessageDialog(null, e.getCause() == null ? e.toString() : e.getCause().toString(),
                                "Update failed", JOptionPane.ERROR_MESSAGE);
                    }
                    System.exit(0);
                }
            }.execute();
        } catch (Exception e) {
            LOG.log(Level.SEVERE, "Update failed", e);
            JOptionPane.showMessageDialog(null, e.toString(), "Update failed", JOptionPane.ERROR_MESSAGE);
        }
    }
    public static void main(String[] args) throws Exception {
        if (args.length == 1) {
            Updater updater = new Updater(Path.of(args[0]));
            updater.initializeLogging();
            SwingUtilities.invokeLater(updater::gui);
        } else if (args.length == 3 && args[1].equals("--apply")) {
            Updater updater = new Updater(Path.of(args[0]));
            updater.initializeLogging();
            try (Source source = updater.offline(Path.of(args[2]))) { updater.apply(source); }
            catch (Exception e) { LOG.log(Level.SEVERE, "Update failed", e); throw e; }
        } else throw new IllegalArgumentException("Usage: updater.jar ROOT [--apply FILE]");
    }
}
