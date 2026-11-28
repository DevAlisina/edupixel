import java.io.IOException;
import java.net.Inet4Address;
import java.net.NetworkInterface;
import javax.jmdns.JmDNS;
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
            return new TechnicalSettings("0.0.0.0".equals(System.getenv("EDUPIXEL_BIND")), "");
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

    java.util.List<JmDNS> publishMdns() {
        var publishers = new java.util.ArrayList<JmDNS>();
        if (!allInterfaces || mdnsName.isEmpty()) return publishers;
        try {
            boolean published = false;
            for (var network : java.util.Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!network.isUp() || network.isLoopback() || !network.supportsMulticast()) continue;
                for (var address : java.util.Collections.list(network.getInetAddresses())) {
                    if (!(address instanceof Inet4Address) || address.isLoopbackAddress()) continue;
                    try {
                        var publisher = JmDNS.create(address, mdnsName);
                        publishers.add(publisher);
                        published = true;
                        break;
                    } catch (IOException e) {
                        System.err.println("mDNS on " + network.getName() + ": " + e.getMessage());
                    }
                }
            }
            if (!published) System.err.println("mDNS: no active multicast IPv4 interface.");
        } catch (IOException e) {
            System.err.println("mDNS unavailable: " + e.getMessage());
        }
        return publishers;
    }
}
