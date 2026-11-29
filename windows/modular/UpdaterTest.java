import java.io.*;
import java.nio.file.*;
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

    public static void main(String[] args) throws Exception {
        testTransfer(true);
        testTransfer(false);
        System.out.println("Verified interrupted transfer, range resume, full-response fallback and cancellation.");
    }
}
