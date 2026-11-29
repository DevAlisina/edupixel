import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

final class DataSession implements AutoCloseable {
    private final FileChannel channel;
    private final FileLock lock;

    private DataSession(FileChannel channel, FileLock lock) {
        this.channel = channel;
        this.lock = lock;
    }

    private static Path installedBase() throws IOException {
        String local = System.getenv("LOCALAPPDATA");
        if (local == null || local.isBlank()) throw new IOException("LOCALAPPDATA is unavailable");
        return Path.of(local).toAbsolutePath().normalize();
    }

    static Path forData(Path directory) throws IOException {
        Path data = directory.toAbsolutePath().normalize();
        String local = System.getenv("LOCALAPPDATA");
        if (local != null && !local.isBlank()) {
            Path base = installedBase();
            if (data.equals(base.resolve("EduPixel/data")) || data.equals(base.resolve("EduPixel-experimental-data")))
                return base.resolve("EduPixel/data.lock");
        }
        return data.resolve(".edupixel-data.lock");
    }

    static Path forInstallation(Path root) throws IOException {
        if (Files.exists(root.resolve("installed.mode"))) return installedBase().resolve("EduPixel/data.lock");
        return forData(root.resolve("EduPixel-data"));
    }

    static DataSession acquire(Path file) throws IOException {
        Files.createDirectories(file.getParent());
        FileChannel channel;
        try {
            channel = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        } catch (IOException e) {
            throw new IOException("Cannot open the school data lock. Close other EduPixel sessions and check permissions.", e);
        }
        try {
            FileLock lock = channel.tryLock();
            if (lock == null) throw new IOException("School data is in use. Close other EduPixel sessions first.");
            return new DataSession(channel, lock);
        } catch (OverlappingFileLockException e) {
            channel.close();
            throw new IOException("School data is in use. Close other EduPixel sessions first.", e);
        } catch (IOException | RuntimeException e) {
            try { channel.close(); } catch (IOException close) { e.addSuppressed(close); }
            throw e;
        }
    }

    @Override
    public void close() throws IOException {
        try {
            lock.release();
        } finally {
            channel.close();
        }
    }
}
