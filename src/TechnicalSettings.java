import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.Inet4Address;
import java.net.NetworkInterface;
import javax.jmdns.JmDNS;
import javax.jmdns.ServiceInfo;
import javax.jmdns.impl.JmDNSImpl;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.LinkedHashMap;
import java.sql.SQLException;
import java.util.Locale;
import java.util.Map;

record TechnicalSettings(boolean allInterfaces, String mdnsName) {
    static void initialize() throws SQLException {
        Database.execute("""
            CREATE TABLE IF NOT EXISTS technical_settings (
                id INTEGER PRIMARY KEY CHECK (id = 1),
                all_interfaces INTEGER NOT NULL CHECK (all_interfaces IN (0, 1)),
                mdns_name TEXT NOT NULL
            )
            """);
    }

    static TechnicalSettings load() throws SQLException {
        var row = Database.queryOne("SELECT all_interfaces, mdns_name FROM technical_settings WHERE id=1");
        if (row == null) {
            String bind = System.getenv("EDUPIXEL_BIND");
            boolean all = bind == null || "0.0.0.0".equals(bind);
            return new TechnicalSettings(all, all ? "edupixel" : "");
        }
        return new TechnicalSettings(((Number) row.get("all_interfaces")).intValue() == 1, (String) row.get("mdns_name"));
    }

    static TechnicalSettings save(Map<String, Object> body) throws SQLException {
        if (!(body.get("all_interfaces") instanceof Boolean all) || !(body.get("mdns_name") instanceof String name)) {
            throw new IllegalArgumentException("حالت شبکه و نام mDNS را وارد کنید.");
        }
        name = name.strip().toLowerCase(Locale.ROOT);
        if (name.endsWith(".local")) name = name.substring(0, name.length() - 6);
        if (!name.isEmpty() && !name.matches("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?")) {
            throw new IllegalArgumentException("نام mDNS باید یک نام انگلیسی معتبر مانند edupixel-school باشد.");
        }
        Database.execute("""
            INSERT INTO technical_settings VALUES (1, ?, ?)
            ON CONFLICT(id) DO UPDATE SET all_interfaces=excluded.all_interfaces, mdns_name=excluded.mdns_name
            """, all ? 1 : 0, name);
        return new TechnicalSettings(all, name);
    }

    String bindAddress() {
        return allInterfaces ? "0.0.0.0" : "127.0.0.1";
    }

    Map<String, Object> response() {
        return Map.of("all_interfaces", allInterfaces, "mdns_name", mdnsName);
    }

    record MdnsEndpoint(JmDNS publisher, String network, String address) {}

    record MdnsPublication(boolean enabled, int port, List<MdnsEndpoint> endpoints, List<String> diagnostics) {
        static MdnsPublication disabled() {
            return new MdnsPublication(false, 0, List.of(), List.of());
        }

        Map<String, Object> response() {
            var results = new ArrayList<Map<String, Object>>();
            boolean announced = false;
            for (var endpoint : endpoints) {
                var publisher = endpoint.publisher();
                var state = publisher instanceof JmDNSImpl impl
                    ? (impl.isAnnounced() ? "announced" : impl.isClosed() || impl.isClosing() ? "closed" : "starting")
                    : "starting";
                announced |= "announced".equals(state);
                String host = publisher.getHostName();
                if (host.endsWith(".")) host = host.substring(0, host.length() - 1);
                results.add(Map.of("interface", endpoint.network(), "address", endpoint.address(),
                    "hostname", host, "state", state));
            }
            boolean starting = results.stream().anyMatch(row -> "starting".equals(row.get("state")));
            String state = !enabled ? "disabled" : announced ? "announced" : starting ? "starting" : "failed";
            return Map.of("state", state, "port", port, "endpoints", results, "diagnostics", diagnostics);
        }

        void close() {
            for (var endpoint : endpoints) {
                try { endpoint.publisher().close(); }
                catch (IOException | RuntimeException e) {
                    System.err.println("mDNS: " + diagnostic("Close on " + endpoint.network() + " " + endpoint.address(), e));
                }
            }
        }
    }

    Map<String, Object> response(MdnsPublication publication) {
        var result = new LinkedHashMap<>(response());
        result.put("mdns_runtime", publication.response());
        return result;
    }

    private static String diagnostic(String operation, Throwable error) {
        var trace = new StringWriter();
        try (var writer = new PrintWriter(trace)) {
            error.printStackTrace(writer);
        }
        return operation + ":\n" + trace.toString().stripTrailing();
    }

    MdnsPublication publishMdns(int port) {
        System.out.println("mDNS: startup bind=" + bindAddress() + " name=" + mdnsName + " port=" + port);
        if (!allInterfaces || mdnsName.isEmpty()) return new MdnsPublication(false, port, List.of(), List.of());
        var endpoints = new ArrayList<MdnsEndpoint>();
        var diagnostics = new ArrayList<String>();
        try {
            var networks = NetworkInterface.getNetworkInterfaces();
            if (networks != null) for (var network : Collections.list(networks)) {
                try {
                    System.out.println("mDNS: interface=" + network.getName() + " display=" + network.getDisplayName()
                        + " up=" + network.isUp() + " loopback=" + network.isLoopback() + " multicast=" + network.supportsMulticast());
                    if (!network.isUp() || network.isLoopback()) continue;
                    if (!network.supportsMulticast()) {
                        diagnostics.add(network.getName() + ": multicast not supported");
                        continue;
                    }
                    for (var address : Collections.list(network.getInetAddresses())) {
                        if (!(address instanceof Inet4Address) || address.isLoopbackAddress()) continue;
                        String ip = address.getHostAddress();
                        try {
                            System.out.println("mDNS: opening publisher interface=" + network.getName() + " address=" + ip);
                            var publisher = JmDNS.create(address, mdnsName);
                            System.out.println("mDNS: publisher created address=" + ip + " host=" + publisher.getHostName());
                            endpoints.add(new MdnsEndpoint(publisher, network.getName(), ip));
                            try {
                                publisher.registerService(ServiceInfo.create("_http._tcp.local.", mdnsName, port, "path=/"));
                                System.out.println("mDNS: service registered address=" + ip + " port=" + port);
                            } catch (IOException | RuntimeException | LinkageError e) {
                                diagnostics.add(diagnostic(network.getName() + " " + ip + ": HTTP service registration", e));
                            }
                            break;
                        } catch (IOException | RuntimeException | LinkageError e) {
                            diagnostics.add(diagnostic(network.getName() + " " + ip + ": create JmDNS publisher", e));
                        }
                    }
                } catch (IOException | RuntimeException | LinkageError e) {
                    diagnostics.add(diagnostic(network.getName() + ": inspect network interface", e));
                }
            }
        } catch (IOException | RuntimeException | LinkageError e) {
            diagnostics.add(diagnostic("Network enumeration", e));
        }
        if (endpoints.isEmpty()) diagnostics.add("No active multicast IPv4 publisher");
        for (String diagnostic : diagnostics) System.err.println("mDNS: " + diagnostic);
        return new MdnsPublication(true, port, List.copyOf(endpoints), List.copyOf(diagnostics));
    }
}
