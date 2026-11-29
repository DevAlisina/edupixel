import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

/** Executable JAR entry point with optional portable launcher lifecycle control. */
public final class PortableMain {
    public static void main(String[] args) throws Exception {
        if (args.length == 0) {
            Main.main(args);
            return;
        }
        if (args.length != 3) throw new IllegalArgumentException("Expected: data-directory public-directory port");
        // Ensure logs sent to the Win32 UTF-8 decoder have consistent encoding.
        System.setOut(new java.io.PrintStream(System.out, true, StandardCharsets.UTF_8));
        System.setErr(new java.io.PrintStream(System.err, true, StandardCharsets.UTF_8));
        Runtime.getRuntime().addShutdownHook(new Thread(Main::stop, "edupixel-shutdown"));
        try (DataSession session = DataSession.acquire(DataSession.forData(Path.of(args[0])))) {
            try {
                int port = Main.start(args[0], args[1], Integer.parseInt(args[2]));
                System.out.println("EDUPIXEL_READY:" + port);
                System.out.flush();
                // Parent closes the private input pipe on Stop, Close or unexpected exit.
                while (System.in.read() != -1) {}
            } finally {
                Main.stop();
            }
        }
    }
}
