import java.io.*;
import java.net.URI;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.*;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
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
    private static final int CHECK_AVAILABLE = 10;
    private static final int RETRIES = 3;
    record Progress(String message, long completed, long total) {}
    interface Observer {
        void update(Progress progress);
        default boolean cancelled() { return false; }
    }
    private static final Observer SILENT = progress -> {};
    record Plan(Manifest old, Manifest next, Set<String> reuse, long download, long disk, long backupDisk) {}
    record Download(InputStream stream, long offset) implements AutoCloseable {
        public void close() throws IOException { stream.close(); }
    }
    static final class Cancelled extends IOException {
        Cancelled() { super("Update cancelled"); }
    }

    record FileEntry(String path, String hash, long size) {}
    record Module(String name, String hash, long size, List<FileEntry> files) {}
    record Manifest(int protocol, String arch, long sequence, List<Module> modules, byte[] bytes, byte[] signature) {}
    interface Source extends AutoCloseable {
        byte[] manifest() throws Exception;
        byte[] signature() throws Exception;
        InputStream module(String hash) throws Exception;
        default boolean network() { return false; }
        default boolean hasModule(String hash) { return true; }
        default Download openModule(Module module, long offset) throws Exception {
            return new Download(module(module.hash), 0);
        }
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
        if (lines.length < 6 || !lines[1].matches("x86|x64")
                || !lines[2].matches("[1-9][0-9]{0,17}")
                || !lines[lines.length - 1].isEmpty()) throw new IOException("Unsupported manifest");
        int protocol;
        int header;
        int count;
        if (lines[0].equals("EDUPIXEL-MODULAR-2")) {
            protocol = 2;
            header = 3;
            count = MODULES.size();
        } else if (lines[0].equals("EDUPIXEL-MODULAR-3") && lines[3].matches("[1-9][0-9]{0,2}")) {
            protocol = 3;
            header = 4;
            count = Integer.parseInt(lines[3]);
            if (count > 128) throw new IOException("Too many modules");
        } else throw new IOException("Unsupported manifest");
        if (lines.length <= header + count + 1) throw new IOException("Incomplete manifest");
        Map<String, List<FileEntry>> inventory = new LinkedHashMap<>();
        Map<String, String[]> headers = new LinkedHashMap<>();
        for (int i = 0; i < count; i++) {
            String[] fields = lines[header + i].split(" ", -1);
            if (fields.length != 3 || !fields[0].matches("[a-z][a-z0-9-]{0,47}")
                    || (protocol == 2 && !fields[0].equals(MODULES.get(i)))
                    || !fields[1].matches("[0-9a-f]{64}") || !fields[2].matches("[1-9][0-9]{0,9}")
                    || inventory.putIfAbsent(fields[0], new ArrayList<>()) != null)
                throw new IOException("Invalid module declaration");
            headers.put(fields[0], fields);
        }
        Set<String> seen = new HashSet<>();
        for (int i = header + count; i < lines.length - 1; i++) {
            String[] fields = lines[i].split("\t", -1);
            if (fields.length != 4 || !inventory.containsKey(fields[0])
                    || !fields[1].matches("[0-9a-f]{64}") || !fields[2].matches("0|[1-9][0-9]{0,9}")
                    || !safePath(fields[3])
                    || !(protocol == 2 ? belongs(fields[0], fields[3]) : distributionPath(fields[3]))
                    || !seen.add(fields[3].toLowerCase(Locale.ROOT)))
                throw new IOException("Invalid file inventory");
            long size = Long.parseLong(fields[2]);
            if (size > 8L * MAX_MODULE) throw new IOException("File exceeds size limit");
            inventory.get(fields[0]).add(new FileEntry(fields[3], fields[1], size));
        }
        for (String path : seen) {
            for (int slash = path.indexOf('/'); slash >= 0; slash = path.indexOf('/', slash + 1))
                if (seen.contains(path.substring(0, slash))) throw new IOException("Conflicting file paths");
        }
        List<Module> modules = new ArrayList<>();
        for (var declaration : headers.entrySet()) {
            String[] fields = declaration.getValue();
            long size = Long.parseLong(fields[2]);
            List<FileEntry> files = inventory.get(fields[0]);
            if (size > MAX_MODULE || files.isEmpty() || files.stream().mapToLong(FileEntry::size).sum() > 8L * MAX_MODULE)
                throw new IOException("Invalid module size or inventory");
            modules.add(new Module(fields[0], fields[1], size, List.copyOf(files)));
        }
        return new Manifest(protocol, lines[1], Long.parseLong(lines[2]), List.copyOf(modules), bytes, sig);
    }
    Manifest current() throws Exception {
        return installedManifest(Files.readString(root.resolve("current.txt"), StandardCharsets.US_ASCII));
    }
    Manifest installedManifest(String id) throws Exception {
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
            public boolean hasModule(String hash) { return zip.getEntry(hash + ".zip") != null; }
            public void close() throws IOException { zip.close(); }
        };
    }
    static final class FeedNotFound extends IOException {
        FeedNotFound() { super("Update feed not found"); }
    }

    Download download(String name, long offset, long expectedSize) throws IOException {
        URI uri = URI.create(FEED + name);
        for (int redirects = 0; redirects <= 5; redirects++) {
            if (!"https".equals(uri.getScheme()) || uri.getUserInfo() != null)
                throw new IOException("Insecure update redirect");
            HttpURLConnection connection = (HttpURLConnection) uri.toURL().openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(20000);
            connection.setRequestProperty("Accept-Encoding", "identity");
            if (offset > 0) connection.setRequestProperty("Range", "bytes=" + offset + "-");
            try {
                int code = connection.getResponseCode();
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    String location = connection.getHeaderField("Location");
                    if (location == null) throw new IOException("Missing redirect location");
                    uri = uri.resolve(location);
                    connection.disconnect();
                    continue;
                }
                long start = 0;
                if (code == 206 && offset > 0) {
                    String expected = "bytes " + offset + "-" + (expectedSize - 1) + "/" + expectedSize;
                    if (!expected.equals(connection.getHeaderField("Content-Range")))
                        throw new IOException("Invalid partial response");
                    start = offset;
                } else if (code == 404) {
                    throw new FeedNotFound();
                } else if (code != 200) {
                    throw new IOException("Download failed: HTTP " + code);
                }
                return new Download(new FilterInputStream(connection.getInputStream()) {
                    @Override public void close() throws IOException {
                        try { super.close(); } finally { connection.disconnect(); }
                    }
                }, start);
            } catch (IOException | RuntimeException e) {
                connection.disconnect();
                throw e;
            }
        }
        throw new IOException("Too many update redirects");
    }

    InputStream download(String name) throws IOException {
        return download(name, 0, 0).stream;
    }
    Source online(Manifest installed) {
        String arch = installed.arch;
        return new Source() {
            private Manifest target;

            private Manifest target() throws Exception {
                if (target != null) return target;
                try {
                    target = readChannel("desktop-experimental-v3", 3);
                } catch (FeedNotFound missing) {
                    if (installed.protocol == 3) throw missing;
                    target = readChannel("desktop-experimental", 2);
                }
                return target;
            }

            private Manifest readChannel(String channel, int protocol) throws Exception {
                Map<String, byte[]> entries = new HashMap<>();
                try (var zip = new ZipInputStream(download(channel + "/channel.epmeta"))) {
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
                Manifest result = verify(entries.get("manifest-" + arch + ".txt"), entries.get("manifest-" + arch + ".sig"));
                if (!result.arch.equals(arch) || result.protocol != protocol || result.sequence % 2 != 0)
                    throw new IOException("Invalid beta release");
                return result;
            }

            public byte[] manifest() throws Exception { return target().bytes; }
            public byte[] signature() throws Exception { return target().signature; }
            private String modulePath(String hash) throws Exception {
                return "desktop-v0.1." + target().sequence / 2 + "-beta/" + hash + ".zip";
            }
            public InputStream module(String hash) throws Exception { return download(modulePath(hash)); }
            public boolean network() { return true; }
            public Download openModule(Module module, long offset) throws Exception {
                return download(modulePath(module.hash), offset, module.size);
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
    static boolean distributionPath(String name) {
        return name.equals("EduPixelLauncher.exe") || name.equals("edupixel.jar")
                || name.equals("updater.jar") || name.startsWith("public/")
                || name.startsWith("desktop/") || name.startsWith("runtime/")
                || name.matches("lib/[a-zA-Z0-9._-]+\\.jar");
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
            if (entry.path.startsWith("runtime/") || entry.path.equals("updater.jar")) {
                Files.copy(from, to);
                forceFile(to);
            } else {
                try {
                    Files.createLink(to, from);
                } catch (IOException | UnsupportedOperationException e) {
                    Files.copy(from, to);
                    forceFile(to);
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
    static void checkCancelled(Observer observer) throws Cancelled {
        if (observer.cancelled()) throw new Cancelled();
    }

    static void receive(Path temp, Module module, Source source, Observer observer,
                        long completed, long total) throws Exception {
        int attempts = source.network() ? RETRIES : 1;
        for (int attempt = 1; attempt <= attempts; attempt++) {
            checkCancelled(observer);
            long offset = Files.size(temp);
            try (Download part = source.openModule(module, offset);
                 OutputStream out = Files.newOutputStream(temp, StandardOpenOption.WRITE,
                         part.offset == 0 ? StandardOpenOption.TRUNCATE_EXISTING : StandardOpenOption.APPEND)) {
                if (part.offset != 0 && part.offset != offset) throw new IOException("Invalid resume offset");
                long received = part.offset;
                long lastReport = 0;
                byte[] buffer = new byte[65536];
                observer.update(new Progress("Receiving " + module.name, completed + received, total));
                for (int n; (n = part.stream.read(buffer)) != -1;) {
                    checkCancelled(observer);
                    if (received + n > module.size) throw new IOException("Data exceeds signed size");
                    out.write(buffer, 0, n);
                    received += n;
                    long now = System.nanoTime();
                    if (now - lastReport >= 150_000_000L) {
                        observer.update(new Progress("Receiving " + module.name, completed + received, total));
                        lastReport = now;
                    }
                }
                if (received != module.size) throw new EOFException("Incomplete module");
            } catch (Cancelled e) {
                throw e;
            } catch (IOException e) {
                if (attempt == attempts) throw e;
                LOG.log(Level.WARNING, "Module transfer interrupted: " + module.name, e);
                if (Files.size(temp) >= module.size) {
                    if (valid(temp, module.size, module.hash)) return;
                    Files.newOutputStream(temp, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING).close();
                }
                observer.update(new Progress("Retrying " + module.name + " (" + (attempt + 1) + "/" + attempts + ")",
                        completed + Files.size(temp), total));
                Thread.sleep(attempt * 1000L);
                continue;
            }
            return;
        }
    }

    void downloadModule(Module module, Source source, Path stage, Observer observer,
                        long completed, long total) throws Exception {
        Path temp = Files.createTempFile(root, "download-", ".part");
        try {
            receive(temp, module, source, observer, completed, total);
            if (!valid(temp, module.size, module.hash))
                throw new IOException("Module hash mismatch: " + module.name);
            checkCancelled(observer);
            observer.update(new Progress("Verifying and extracting " + module.name, completed + module.size, total));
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
                forceFile(file);
            }
        }
        if (!expected.isEmpty()) throw new IOException("Missing archive files: " + module.name);
    }
    static void forceFile(Path file) throws IOException {
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.WRITE)) {
            channel.force(true);
        }
    }

    static void writePointer(Path root, String name, String id) throws IOException {
        Path temp = Files.createTempFile(root, "current-", ".tmp");
        try {
            Files.writeString(temp, id, StandardCharsets.US_ASCII);
            forceFile(temp);
            Files.move(temp, root.resolve(name), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    static void deleteTree(Path path) throws IOException {
        if (!Files.exists(path)) return;
        try (var paths = Files.walk(path)) {
            for (Path p : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
        }
    }
    Manifest target(Source source, Manifest old) throws Exception {
        Manifest next = verify(source.manifest(), source.signature());
        if (!old.arch.equals(next.arch)) throw new IOException("Update architecture mismatch");
        if (next.protocol < old.protocol) throw new IOException("Update protocol downgrade");
        return next;
    }

    static String version(Manifest manifest) {
        return manifest.sequence % 2 == 0 ? "0.1." + manifest.sequence / 2 + "-beta"
                : "Test build " + manifest.sequence;
    }

    Plan plan(Source source, Observer observer) throws Exception {
        Manifest old = current();
        Manifest next = target(source, old);
        if (next.sequence <= old.sequence) throw new IOException("Update is not newer than installed version");
        Path active = root.resolve("versions").resolve(digest(old.bytes));
        Set<String> reuse = new HashSet<>();
        long download = 0, unpacked = 0, largestArchive = 0;
        for (Module module : next.modules) {
            checkCancelled(observer);
            observer.update(new Progress("Checking " + module.name, 0, 0));
            unpacked += module.files.stream().mapToLong(FileEntry::size).sum();
            if (reusable(active, module)) reuse.add(module.name);
            else {
                if (!source.hasModule(module.hash))
                    throw new IOException("Offline package is missing " + module.name + ". Use a full offline update.");
                download += module.size;
                largestArchive = Math.max(largestArchive, module.size);
            }
        }
        return new Plan(old, next, Set.copyOf(reuse), download,
                unpacked + largestArchive + 16L * 1024 * 1024, Recovery.backupBytes(root));
    }

    void ensureSpace(Plan plan) throws IOException {
        FileStore installStore = Files.getFileStore(root);
        long required = plan.disk;
        if (plan.backupDisk > 0) {
            FileStore dataStore = Files.getFileStore(Recovery.dataRoot(root));
            if (installStore.equals(dataStore)) required = Math.addExact(required, plan.backupDisk);
            else if (dataStore.getUsableSpace() < plan.backupDisk)
                throw new IOException("Not enough free disk space on the school data drive. Required: "
                        + sizeText(plan.backupDisk));
        }
        if (installStore.getUsableSpace() < required)
            throw new IOException("Not enough free disk space on the installation drive. Required: " + sizeText(required));
    }

    void apply(Source source) throws Exception {
        apply(source, plan(source, SILENT), SILENT);
    }

    void apply(Source source, Plan plan, Observer observer) throws Exception {
        Manifest old = plan.old, next = plan.next;
        if (!digest(current().bytes).equals(digest(old.bytes))) throw new IOException("Installed version changed");
        cleanupInterrupted();
        ensureSpace(plan);
        checkCancelled(observer);
        String id = digest(next.bytes);
        String oldId = digest(old.bytes);
        Path versions = root.resolve("versions");
        Path release = versions.resolve(id);
        Path stage = Files.createTempDirectory(versions, "staging-");
        try {
            Path active = versions.resolve(oldId);
            long completed = 0;
            for (Module module : next.modules) {
                checkCancelled(observer);
                if (plan.reuse.contains(module.name)) {
                    observer.update(new Progress("Reusing " + module.name, completed, plan.download));
                    reuse(active, stage, module);
                } else {
                    downloadModule(module, source, stage, observer, completed, plan.download);
                    completed += module.size;
                }
            }
            checkCancelled(observer);
            for (String required : List.of("EduPixelLauncher.exe", "edupixel.jar", "public/login.html",
                    "desktop/EduPixelDesktop.exe", "desktop/libcef.dll", "runtime/bin/java.exe",
                    "runtime/bin/javaw.exe", "updater.jar"))
                if (!Files.isRegularFile(stage.resolve(required))) throw new IOException("Missing " + required);
            Files.write(stage.resolve("manifest.txt"), next.bytes, StandardOpenOption.CREATE_NEW);
            Files.write(stage.resolve("manifest.sig"), next.signature, StandardOpenOption.CREATE_NEW);
            forceFile(stage.resolve("manifest.txt"));
            forceFile(stage.resolve("manifest.sig"));
            observer.update(new Progress("Backing up school data", plan.download, plan.download));
            Recovery.backup(root, stage, oldId, id);
            checkCancelled(observer);
            observer.update(new Progress("Activating update", plan.download, plan.download));
            if (Files.exists(release)) deleteTree(release);
            Files.move(stage, release, StandardCopyOption.ATOMIC_MOVE);
            writePointer(root, "current.txt", id);
            status("Activated " + id);
            try {
                prune(oldId, id);
                Recovery.pruneBackups(root);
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
        }
    }

    void cleanupInterrupted() throws IOException {
        try (var files = Files.list(root)) {
            for (Path path : files.toList()) {
                String name = path.getFileName().toString();
                if (name.matches("download-[0-9]+\\.part|current-[0-9]+\\.tmp"))
                    Files.deleteIfExists(path);
            }
        }
        try (var files = Files.list(root.resolve("versions"))) {
            for (Path path : files.toList())
                if (path.getFileName().toString().matches("staging-[0-9]+")) deleteTree(path);
        }
        Recovery.cleanupInterrupted(root);
    }

    void recoverPrevious() throws Exception {
        Manifest active = current();
        Manifest previous = null;
        try (var files = Files.list(root.resolve("versions"))) {
            for (Path directory : files.toList()) {
                String id = directory.getFileName().toString();
                if (!id.matches("[0-9a-f]{64}") || !Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS))
                    continue;
                Manifest candidate;
                try {
                    candidate = installedManifest(id);
                } catch (Exception e) {
                    LOG.log(Level.WARNING, "Ignoring invalid recovery manifest: " + id, e);
                    continue;
                }
                if (candidate.arch.equals(active.arch) && candidate.sequence < active.sequence
                        && (previous == null || candidate.sequence > previous.sequence))
                    previous = candidate;
            }
        }
        if (previous == null) throw new IOException("No older recovery version is available");
        String id = digest(previous.bytes);
        Path directory = root.resolve("versions").resolve(id);
        for (Module module : previous.modules)
            if (!reusable(directory, module)) throw new IOException("Recovery version is damaged: " + module.name);
        writePointer(root, "current.txt", id);
        status("Recovered application version " + version(previous) + "; school data was not modified");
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
    static String sizeText(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.ROOT, "%.1f KiB", bytes / 1024.0);
        if (bytes < 1024L * 1024 * 1024) return String.format(Locale.ROOT, "%.1f MiB", bytes / 1048576.0);
        return String.format(Locale.ROOT, "%.2f GiB", bytes / 1073741824.0);
    }

    int checkOnly() throws Exception {
        Manifest old = current();
        try (Source source = online(old)) {
            Manifest next = target(source, old);
            LOG.info("Installed " + version(old) + "; channel " + version(next));
            return next.sequence > old.sequence ? CHECK_AVAILABLE : 0;
        }
    }

    boolean restart() {
        try {
            var parent = ProcessHandle.current().parent();
            if (parent.isEmpty()) return false;
            Path active = root.resolve("versions").resolve(digest(current().bytes));
            new ProcessBuilder(active.resolve("runtime/bin/javaw.exe").toString(), "-jar",
                    active.resolve("updater.jar").toString(), root.toString(),
                    "--restart-after", Long.toString(parent.get().pid()))
                    .directory(root.toFile()).start();
            return true;
        } catch (Exception e) {
            LOG.log(Level.WARNING, "Automatic restart unavailable", e);
            return false;
        }
    }

    void restartAfter(long pid) throws Exception {
        var parent = ProcessHandle.of(pid);
        if (parent.isPresent() && parent.get().isAlive())
            parent.get().onExit().get(30, TimeUnit.SECONDS);
        new ProcessBuilder(root.resolve("EduPixel.exe").toString())
                .directory(root.toFile()).start();
    }

    static String moduleFingerprint(Module module) throws Exception {
        String inventory = module.files.stream()
                .map(file -> module.name + "\t" + file.hash + "\t" + file.size + "\t" + file.path + "\n")
                .sorted().collect(java.util.stream.Collectors.joining());
        return digest(inventory.getBytes(StandardCharsets.UTF_8));
    }

    String offlineRequest(Observer observer) throws Exception {
        Manifest installed = current();
        Path active = root.resolve("versions").resolve(digest(installed.bytes));
        StringBuilder json = new StringBuilder("{\n  \"schema\": \"edupixel.offline-request.v"
                + (installed.protocol == 2 ? "1" : "2") + "\",\n"
                + "  \"max_protocol\": 3,\n"
                + "  \"architecture\": \"" + installed.arch + "\",\n"
                + "  \"sequence\": \"" + installed.sequence + "\",\n  \"modules\": {\n");
        for (int i = 0; i < installed.modules.size(); i++) {
            Module module = installed.modules.get(i);
            checkCancelled(observer);
            observer.update(new Progress("Checking " + module.name, 0, 0));
            json.append("    \"").append(module.name).append("\": ");
            if (reusable(active, module)) json.append('"').append(moduleFingerprint(module)).append('"');
            else json.append("null");
            json.append(i + 1 == installed.modules.size() ? "\n" : ",\n");
        }
        checkCancelled(observer);
        return json.append("  }\n}\n").toString();
    }

    private Path chooseRequestDestination() {
        JFileChooser chooser = new JFileChooser();
        chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("EduPixel update request", "json"));
        chooser.setSelectedFile(new File("edupixel-update-request.json"));
        if (chooser.showSaveDialog(null) != JFileChooser.APPROVE_OPTION) return null;
        Path file = chooser.getSelectedFile().toPath();
        if (!file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".json"))
            file = file.resolveSibling(file.getFileName() + ".json");
        if (Files.exists(file) && JOptionPane.showConfirmDialog(null,
                "Replace the existing file?", "Export update request", JOptionPane.YES_NO_OPTION)
                != JOptionPane.YES_OPTION) return null;
        return file;
    }

    void gui() {
        DataSession session;
        try {
            session = DataSession.acquire(DataSession.forInstallation(root));
        } catch (IOException e) {
            LOG.log(Level.WARNING, "School data session unavailable", e);
            JOptionPane.showMessageDialog(null, e.getMessage(), "EduPixel Updates", JOptionPane.ERROR_MESSAGE);
            System.exit(1);
            return;
        }
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception e) {
            LOG.log(Level.FINE, "System look and feel unavailable", e);
        }
        var icon = Updater.class.getResource("/EduPixel.png");
        if (icon != null) JOptionPane.getRootFrame().setIconImage(new ImageIcon(icon).getImage());
        Object[] options = {"Check online", "Offline update", "Cancel"};
        int choice = JOptionPane.showOptionDialog(null, "Check for a new EduPixel version or select an offline update.",
                "EduPixel Updates", JOptionPane.DEFAULT_OPTION, JOptionPane.INFORMATION_MESSAGE,
                null, options, options[0]);
        Path offlineFile = null, requestFile = null;
        if (choice == 1) {
            Object[] offlineOptions = {"Select update file", "Export update request", "Cancel"};
            int action = JOptionPane.showOptionDialog(null, "Install an offline package or export an update request.",
                    "Offline update", JOptionPane.DEFAULT_OPTION, JOptionPane.INFORMATION_MESSAGE,
                    null, offlineOptions, offlineOptions[0]);
            if (action == 0) {
                JFileChooser chooser = new JFileChooser();
                chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("EduPixel update", "epupdate"));
                if (chooser.showOpenDialog(null) != JFileChooser.APPROVE_OPTION) { System.exit(0); return; }
                offlineFile = chooser.getSelectedFile().toPath();
            } else if (action == 1) {
                requestFile = chooseRequestDestination();
                if (requestFile == null) { System.exit(0); return; }
            } else { System.exit(0); return; }
        } else if (choice != 0) { System.exit(0); return; }
        Path selectedFile = offlineFile, exportFile = requestFile;
        AtomicBoolean cancelled = new AtomicBoolean();
        JDialog dialog = new JDialog((java.awt.Frame) null, "EduPixel Updates", false);
        JLabel detail = new JLabel("Checking for updates...");
        JProgressBar bar = new JProgressBar(0, 100);
        bar.setIndeterminate(true);
        bar.setStringPainted(true);
        bar.setString("Checking");
        JButton cancel = new JButton("Cancel");
        cancel.addActionListener(event -> {
            cancelled.set(true);
            cancel.setEnabled(false);
            detail.setText("Cancelling safely...");
        });
        JPanel panel = new JPanel(new java.awt.BorderLayout(8, 12));
        panel.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        panel.add(detail, java.awt.BorderLayout.NORTH);
        panel.add(bar, java.awt.BorderLayout.CENTER);
        JPanel buttons = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.RIGHT, 0, 0));
        buttons.add(cancel);
        panel.add(buttons, java.awt.BorderLayout.SOUTH);
        dialog.setContentPane(panel);
        if (icon != null) dialog.setIconImage(new ImageIcon(icon).getImage());
        dialog.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        dialog.setSize(470, 155);
        dialog.setLocationRelativeTo(null);
        dialog.setVisible(true);

        new SwingWorker<String, Progress>() {
            protected String doInBackground() throws Exception {
                Observer observer = new Observer() {
                    public void update(Progress value) { publish(value); }
                    public boolean cancelled() { return cancelled.get(); }
                };
                try (session) {
                    if (exportFile != null) {
                        String json = offlineRequest(observer);
                        Files.writeString(exportFile, json, StandardCharsets.UTF_8);
                        return "Update request saved. Open the offline update page on an online device.\n"
                                + "https://devalisina.github.io/edupixel/";
                    }
                    return updateSelectedSource(observer, selectedFile, dialog, cancelled);
                }
            }

            private String updateSelectedSource(Observer observer, Path selectedFile, JDialog dialog,
                                                AtomicBoolean cancelled) throws Exception {
                Manifest old = current();
                try (Source source = selectedFile == null ? online(old) : offline(selectedFile)) {
                    Manifest next = target(source, old);
                    if (next.sequence == old.sequence) return "EduPixel is up to date (" + version(old) + ").";
                    if (next.sequence < old.sequence) return "No newer version is available.";
                    Plan plan = plan(source, observer);
                    checkCancelled(observer);
                    ensureSpace(plan);
                    AtomicBoolean approved = new AtomicBoolean();
                    SwingUtilities.invokeAndWait(() -> {
                        if (cancelled.get()) return;
                        StringBuilder summary = new StringBuilder("Installed: " + version(plan.old) +
                                "\nAvailable: " + version(plan.next) + "\n\n");
                        for (Module module : plan.next.modules)
                            summary.append(module.name).append(": ")
                                    .append(plan.reuse.contains(module.name) ? "Unchanged" : sizeText(module.size))
                                    .append("\n");
                        summary.append("\n").append(source.network() ? "Download: " : "Read from package: ")
                                .append(sizeText(plan.download))
                                .append("\nInstallation space (upper estimate): ").append(sizeText(plan.disk))
                                .append("\nData backup space (upper estimate): ").append(sizeText(plan.backupDisk))
                                .append("\nSchool data is backed up before activation.");
                        approved.set(JOptionPane.showConfirmDialog(dialog, summary.toString(),
                                "Install update", JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION);
                    });
                    if (!approved.get()) throw new Cancelled();
                    apply(source, plan, observer);
                    return null;
                }
            }
            protected void process(List<Progress> chunks) {
                Progress value = chunks.get(chunks.size() - 1);
                if (!cancelled.get()) detail.setText(value.message);
                if (value.message.equals("Activating update")) cancel.setEnabled(false);
                bar.setIndeterminate(value.total == 0);
                if (value.total > 0) {
                    int percent = (int) Math.min(100, value.completed * 100 / value.total);
                    bar.setValue(percent);
                    bar.setString(percent + "% - " + sizeText(value.completed) + " / " + sizeText(value.total));
                } else bar.setString(value.message);
            }
            protected void done() {
                dialog.dispose();
                try {
                    String result = get();
                    if (result == null) {
                        int action = JOptionPane.showConfirmDialog(null, "Update installed. Reopen EduPixel now?",
                                "EduPixel Updates", JOptionPane.YES_NO_OPTION);
                        if (action == JOptionPane.YES_OPTION && !restart())
                            JOptionPane.showMessageDialog(null, "Please reopen EduPixel manually.");
                    } else JOptionPane.showMessageDialog(null, result);
                } catch (Exception e) {
                    Throwable cause = e.getCause() == null ? e : e.getCause();
                    if (!(cause instanceof Cancelled)) {
                        LOG.log(Level.SEVERE, "Update failed", cause);
                        JOptionPane.showMessageDialog(null, "Update failed. Check the current installation.\n"
                                + cause.getMessage() + "\nSee the updater log for details.",
                                "EduPixel Updates", JOptionPane.ERROR_MESSAGE);
                    }
                    System.exit(cause instanceof Cancelled ? 0 : 1);
                }
                System.exit(0);
            }
        }.execute();
    }

    FileChannel openSession() throws IOException {
        return FileChannel.open(root.resolve("session.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
    }

    static FileLock acquireSession(FileChannel channel) throws IOException {
        FileLock lock = channel.tryLock();
        if (lock == null) throw new IOException("Close EduPixel before recovering or applying an update");
        return lock;
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 0) throw new IllegalArgumentException("Usage: updater.jar ROOT [--apply FILE | --check-only]");
        Updater updater = new Updater(Path.of(args[0]));
        updater.initializeLogging();
        if (args.length == 1) {
            SwingUtilities.invokeLater(updater::gui);
        } else if (args.length == 2 && args[1].equals("--check-only")) {
            try { System.exit(updater.checkOnly()); }
            catch (Exception e) { LOG.log(Level.WARNING, "Background update check failed", e); System.exit(1); }
        } else if (args.length == 3 && args[1].equals("--recover-previous") && args[2].equals("--confirm-data-compatible")) {
            try (FileChannel channel = updater.openSession(); FileLock lock = acquireSession(channel);
                 DataSession session = DataSession.acquire(DataSession.forInstallation(updater.root))) {
                updater.recoverPrevious();
            }
        } else if (args.length == 3 && args[1].equals("--restart-after")) {
            updater.restartAfter(Long.parseLong(args[2]));
        } else if (args.length == 3 && args[1].equals("--apply")) {
            try (FileChannel channel = updater.openSession(); FileLock lock = acquireSession(channel);
                 DataSession session = DataSession.acquire(DataSession.forInstallation(updater.root));
                 Source source = updater.offline(Path.of(args[2]))) { updater.apply(source); }
            catch (Exception e) { LOG.log(Level.SEVERE, "Update failed", e); throw e; }
        } else throw new IllegalArgumentException("Usage: updater.jar ROOT [--apply FILE | --check-only]");
    }
}

