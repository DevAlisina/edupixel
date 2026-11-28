import java.nio.file.*;
import java.net.*;
import java.net.http.*;
public class LifecycleTest {
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("edupixel-test-");
        try {
            for (int i=0;i<2;i++) {
                int port = Main.start(root.toString(), "public", 0);
                if (!Main.isRunning() || Main.getPort()!=port) throw new AssertionError();
                var client = HttpClient.newHttpClient();
                for (String path : new String[]{"/api/health", "/login.html"}) {
                    var response = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path)).build(), HttpResponse.BodyHandlers.ofString());
                    if (response.statusCode()!=200) throw new AssertionError(response.statusCode());
                }
                try { Main.start(root.toString(), "public", 0); throw new AssertionError(); } catch (IllegalStateException expected) {}
                Main.stop(); Main.stop();
                if (Main.isRunning() || Main.getPort()!=0 || !Files.exists(root.resolve("school.db"))) throw new AssertionError();
            }
            System.out.println("Lifecycle test passed");
        } finally { Main.stop(); try(var paths=Files.walk(root)){ for(var p:paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(p); } }
    }
}
