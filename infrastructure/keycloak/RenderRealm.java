import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

public class RenderRealm {
    public static void main(String[] args) throws Exception {
        Path template = Path.of("/opt/keycloak/init/energytwin-realm.template.json");
        Path outputDir = Path.of("/opt/keycloak/data/import");
        Files.createDirectories(outputDir);
        Path output = outputDir.resolve("energytwin-realm.json");

        String content = Files.readString(template, StandardCharsets.UTF_8);
        Map<String, String> values = Map.of(
            "__WEB_PUBLIC_URL__", requireEnv("WEB_PUBLIC_URL", "http://localhost:3000").replaceAll("/+$", ""),
            "__INTERNAL_CLIENT_SECRET__", requireEnv("KEYCLOAK_INTERNAL_CLIENT_SECRET", null),
            "__DEMO_ADMIN_PASSWORD__", requireEnv("KEYCLOAK_DEMO_ADMIN_PASSWORD", null),
            "__DEMO_OPERATOR_PASSWORD__", requireEnv("KEYCLOAK_DEMO_OPERATOR_PASSWORD", null),
            "__DEMO_USER1_PASSWORD__", requireEnv("KEYCLOAK_DEMO_USER1_PASSWORD", null),
            "__DEMO_USER2_PASSWORD__", requireEnv("KEYCLOAK_DEMO_USER2_PASSWORD", null)
        );

        for (var entry : values.entrySet()) {
            content = content.replace(entry.getKey(), escapeJson(entry.getValue()));
        }
        Files.writeString(output, content, StandardCharsets.UTF_8);
    }

    private static String requireEnv(String name, String fallback) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            if (fallback != null) {
                return fallback;
            }
            throw new IllegalStateException("Missing required environment variable: " + name);
        }
        return value;
    }

    private static String escapeJson(String input) {
        StringBuilder out = new StringBuilder(input.length() + 8);
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            switch (c) {
                case '\\' -> out.append("\\\\");
                case '"' -> out.append("\\\"");
                case '\b' -> out.append("\\b");
                case '\f' -> out.append("\\f");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.toString();
    }
}
