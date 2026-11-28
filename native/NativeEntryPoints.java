import org.graalvm.nativeimage.IsolateThread;
import org.graalvm.nativeimage.c.function.CEntryPoint;
import org.graalvm.nativeimage.c.type.CCharPointer;
import org.graalvm.nativeimage.c.type.CTypeConversion;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

public final class NativeEntryPoints {
    private static String lastError = "";

    private static String describe(Throwable failure) {
        StringBuilder message = new StringBuilder();
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Throwable cause = failure; cause != null && seen.add(cause); cause = cause.getCause()) {
            if (!message.isEmpty()) message.append("\nCaused by: ");
            message.append(cause);
        }
        return message.toString();
    }
    @CEntryPoint(name="edupixel_start")
    public static synchronized int start(IsolateThread thread, CCharPointer data, CCharPointer assets, int port) {
        try {
            if (data.isNull() || assets.isNull()) throw new IllegalArgumentException("Paths required");
            String dataDirectory = CTypeConversion.toJavaString(data);
            String assetsDirectory = CTypeConversion.toJavaString(assets);
            if (!Main.isRunning()) {
                if (System.getProperty("os.name").startsWith("Windows")) {
                    // Match the IPv4-only mDNS publisher before Main opens any sockets.
                    System.setProperty("java.net.preferIPv4Stack", "true");
                }
                // Android apps cannot rely on the build JVM's default /tmp.
                Path nativeCache = Path.of(dataDirectory).toAbsolutePath().normalize().resolve(".sqlite-native");
                Files.createDirectories(nativeCache);
                System.setProperty("org.sqlite.tmpdir", nativeCache.toString());
            }
            int actual = Main.start(dataDirectory, assetsDirectory, port);
            lastError = "";
            return actual;
        } catch (Throwable e) { lastError = describe(e); return -1; }
    }
    @CEntryPoint(name="edupixel_stop")
    public static synchronized int stop(IsolateThread thread) {
        try { Main.stop(); lastError = ""; return 0; }
        catch (Throwable e) { lastError = describe(e); return -1; }
    }
    @CEntryPoint(name="edupixel_is_running")
    public static int running(IsolateThread thread) { return Main.isRunning() ? 1 : 0; }
    @CEntryPoint(name="edupixel_get_port")
    public static int port(IsolateThread thread) { return Main.getPort(); }
    @CEntryPoint(name="edupixel_api_version")
    public static int version(IsolateThread thread) { return 1; }
    @CEntryPoint(name="edupixel_get_last_error")
    public static synchronized int error(IsolateThread thread, CCharPointer buffer, int capacity) {
        byte[] bytes = lastError.getBytes(StandardCharsets.UTF_8);
        if (!buffer.isNull() && capacity > bytes.length) {
            for (int i=0; i<bytes.length; i++) buffer.write(i, bytes[i]);
            buffer.write(bytes.length, (byte)0);
        }
        return bytes.length + 1;
    }
}
