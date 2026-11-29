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
                if (i == 1) {
                    var enrollment = Database.queryOne("SELECT * FROM enrollments WHERE id = 1");
                    if (enrollment == null || !"".equals(enrollment.get("term1_remarks"))
                            || !"".equals(enrollment.get("term2_remarks"))) {
                        throw new AssertionError("Existing enrollment remarks were not migrated");
                    }
                }
                try { Main.start(root.toString(), "public", 0); throw new AssertionError(); } catch (IllegalStateException expected) {}
                Main.stop(); Main.stop();
                if (Main.isRunning() || Main.getPort()!=0 || !Files.exists(root.resolve("school.db"))) throw new AssertionError();
                if (i == 0) {
                    Database.execute("INSERT INTO academic_years (id, name, start_date, end_date) VALUES (1, 'Test', '2026-03-21', '2026-12-20')");
                    Database.execute("INSERT INTO classes (id, name, grade_level, section_group, academic_year_id) VALUES (1, 'Test', '12', 'A', 1)");
                    Database.execute("INSERT INTO students (id, first_name, father_name, asas_number) VALUES (1, 'Test', 'Parent', '99999')");
                    Database.execute("INSERT INTO enrollments (id, student_id, class_id) VALUES (1, 1, 1)");
                    Database.execute("ALTER TABLE enrollments DROP COLUMN term1_remarks");
                    Database.execute("ALTER TABLE enrollments DROP COLUMN term2_remarks");
                }
            }
            var disabledMdns = new TechnicalSettings(false, "edupixel").publishMdns(12345).response();
            if (!"disabled".equals(disabledMdns.get("state")) || !Integer.valueOf(12345).equals(disabledMdns.get("port"))) throw new AssertionError(disabledMdns);
            var unnamedMdns = new TechnicalSettings(true, "").publishMdns(12345).response();
            if (!"disabled".equals(unnamedMdns.get("state"))) throw new AssertionError(unnamedMdns);
            // Network settings must be applied to the embedded entry point
            // on restart, just as they are to the standalone application.
            Main.start(root.toString(), "public", 0);
            TechnicalSettings.save(java.util.Map.of("all_interfaces", false, "mdns_name", ""));
            Main.stop();

            InetAddress lan = NetworkInterface.networkInterfaces()
                .filter(network -> {
                    try { return network.isUp() && !network.isLoopback(); }
                    catch (SocketException e) { throw new java.io.UncheckedIOException(e); }
                })
                .flatMap(NetworkInterface::inetAddresses)
                .filter(address -> address instanceof Inet4Address && !address.isLoopbackAddress())
                .findFirst().orElseThrow(() -> new AssertionError("Network test needs a non-loopback IPv4 address"));

            int localPort = Main.start(root.toString(), "public", 0);
            try (Socket socket = new Socket()) {
                try {
                    socket.connect(new InetSocketAddress(lan, localPort), 2000);
                    throw new AssertionError("Local-only server accepted a non-loopback connection");
                } catch (java.io.IOException expected) {
                    // Connection to the non-loopback address must fail.
                }
            }
            TechnicalSettings.save(java.util.Map.of("all_interfaces", true, "mdns_name", ""));
            Main.stop();

            int lanPort = Main.start(root.toString(), "public", 0);
            var lanUri = URI.create("http://" + lan.getHostAddress() + ":" + lanPort + "/api/health");
            var lanResponse = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(lanUri).timeout(java.time.Duration.ofSeconds(5)).build(),
                HttpResponse.BodyHandlers.ofString());
            if (lanResponse.statusCode() != 200) throw new AssertionError(lanResponse.statusCode());
            TechnicalSettings.save(java.util.Map.of("all_interfaces", false, "mdns_name", ""));
            Main.stop();

            int restoredPort = Main.start(root.toString(), "public", 0);
            try (Socket socket = new Socket()) {
                try {
                    socket.connect(new InetSocketAddress(lan, restoredPort), 2000);
                    throw new AssertionError("Local-only binding was not restored");
                } catch (java.io.IOException expected) {}
            }
            Main.stop();
            System.out.println("Lifecycle and network settings tests passed");
        } finally { Main.stop(); try(var paths=Files.walk(root)){ for(var p:paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(p); } }
    }
}
