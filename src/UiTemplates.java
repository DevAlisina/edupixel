import java.sql.SQLException;
import java.util.List;
import java.util.Map;

final class UiTemplates {
    static final String DEFAULT = "modern";
    private record Template(String id, String name, String asset) {}
    private static final List<Template> TEMPLATES = List.of(
        new Template("modern", "ادوپیکسل جدید", "modern.html"),
        new Template("classic", "ادوپیکسل کلاسیک", "index.html")
    );

    private UiTemplates() {}

    static void initialize() throws SQLException {
        Database.execute("CREATE TABLE IF NOT EXISTS ui_settings (id INTEGER PRIMARY KEY CHECK(id=1), template TEXT NOT NULL)");
    }

    private static Template resolve(String id) {
        return TEMPLATES.stream().filter(template -> template.id().equals(id)).findFirst().orElse(null);
    }

    static String selected() throws SQLException {
        var row = Database.queryOne("SELECT template FROM ui_settings WHERE id=1");
        String value = row == null ? DEFAULT : String.valueOf(row.get("template"));
        return resolve(value) == null ? DEFAULT : value;
    }

    static String asset() throws SQLException { return resolve(selected()).asset(); }

    static Map<String, Object> response() throws SQLException {
        return Map.of("template", selected(), "default", DEFAULT, "templates",
            TEMPLATES.stream().map(template -> Map.of("id", template.id(), "name", template.name())).toList());
    }

    static void save(String template) throws SQLException {
        if (resolve(template) == null) throw new IllegalArgumentException("قالب رابط کاربری نامعتبر است.");
        Database.execute("INSERT INTO ui_settings (id,template) VALUES (1,?) ON CONFLICT(id) DO UPDATE SET template=excluded.template", template);
    }
}
