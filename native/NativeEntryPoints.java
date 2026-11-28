import org.graalvm.nativeimage.IsolateThread;
import org.graalvm.nativeimage.c.function.CEntryPoint;
import org.graalvm.nativeimage.c.type.CCharPointer;
import org.graalvm.nativeimage.c.type.CTypeConversion;
import java.nio.charset.StandardCharsets;

public final class NativeEntryPoints {
    private static String lastError = "";
    @CEntryPoint(name="edupixel_start")
    public static synchronized int start(IsolateThread thread, CCharPointer data, CCharPointer assets, int port) {
        try {
            if (data.isNull() || assets.isNull()) throw new IllegalArgumentException("Paths required");
            int actual = Main.start(CTypeConversion.toJavaString(data), CTypeConversion.toJavaString(assets), port);
            lastError = "";
            return actual;
        } catch (Throwable e) { lastError = e.toString(); return -1; }
    }
    @CEntryPoint(name="edupixel_stop")
    public static synchronized int stop(IsolateThread thread) {
        try { Main.stop(); lastError = ""; return 0; }
        catch (Throwable e) { lastError = e.toString(); return -1; }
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
