package infra;

import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** STORY-LAUNCH-005: static assertions on docker/compose.production.yaml (no Docker daemon needed). */
class ProductionComposeConfigTest {

    private static final Path DOCKER = Path.of("..", "docker");

    @SuppressWarnings("unchecked")
    private static Map<String, Object> service(String name) throws IOException {
        try (Reader in = Files.newBufferedReader(DOCKER.resolve("compose.production.yaml"))) {
            Map<String, Object> root = new Yaml().load(in);
            return (Map<String, Object>) ((Map<String, Object>) root.get("services")).get(name);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> env(String service) throws IOException {
        return (Map<String, Object>) service(service).get("environment");
    }

    @Test
    void backend_usesSeparateApplicationRoleWithRequiredPasswordAndNoDefault() throws IOException {
        Map<String, Object> backend = env("backend");

        String user = String.valueOf(backend.get("DATABASE_USER"));
        String password = String.valueOf(backend.get("DATABASE_PASSWORD"));
        assertTrue(user.contains("GW2_STACK_APP_DB_USER"), user);
        assertTrue(password.startsWith("${GW2_STACK_APP_DB_PASSWORD:?"), password);
        assertFalse(password.contains(":-"), "application password must have no default");
    }

    @Test
    void backend_hasNoBootstrapCredentials() throws IOException {
        Map<String, Object> backend = env("backend");

        for (Object value : backend.values()) {
            String text = String.valueOf(value);
            assertFalse(text.contains("GW2_STACK_DB_PASSWORD"), text);
            assertNotEquals("gw2", text);
        }
    }

    @Test
    void postgres_keepsBootstrapRoleAndReceivesApplicationRoleSettingsForInit() throws IOException {
        Map<String, Object> postgres = env("postgres");

        assertEquals("gw2", postgres.get("POSTGRES_USER"));
        assertTrue(String.valueOf(postgres.get("POSTGRES_PASSWORD")).startsWith("${GW2_STACK_DB_PASSWORD:?"));
        assertTrue(String.valueOf(postgres.get("GW2_APP_DB_PASSWORD")).startsWith("${GW2_STACK_APP_DB_PASSWORD:?"));
        assertFalse(String.valueOf(postgres.get("GW2_APP_DB_PASSWORD")).contains(":-"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void postgres_mountsInitScriptReadOnlyIntoInitdbDirectory() throws IOException {
        List<String> volumes = (List<String>) service("postgres").get("volumes");

        assertTrue(volumes.contains(
                "./postgres-init/01-app-role.sh:/docker-entrypoint-initdb.d/01-app-role.sh:ro"), volumes.toString());
        assertTrue(Files.isRegularFile(DOCKER.resolve("postgres-init/01-app-role.sh")));
    }

    @Test
    void backend_requiresCanonicalHttpsOriginWithClearMessage() throws IOException {
        String origin = String.valueOf(env("backend").get("GW2_ACCOUNT_ACCESS_ALLOWED_ORIGINS"));

        assertTrue(origin.startsWith("${GW2_ACCOUNT_ACCESS_ALLOWED_ORIGINS:?"), origin);
        assertFalse(origin.contains(":-"), "origin must have no default");
        assertTrue(origin.contains("https://") && origin.contains("no wildcard") && origin.contains("no http"), origin);
    }

    @Test
    void forwardingHeaderTrustIsNotEnabled() throws IOException {
        for (String name : List.of("postgres", "backend", "frontend")) {
            for (String key : env(name).keySet()) {
                assertFalse(key.toLowerCase(java.util.Locale.ROOT).contains("forward"), key);
            }
        }
    }

    @Test
    void initScript_containsNoPasswordLiteralAndTakesItFromTheEnvironment() throws IOException {
        String script = Files.readString(DOCKER.resolve("postgres-init/01-app-role.sh"));

        assertTrue(script.contains("GW2_APP_DB_PASSWORD"));
        assertFalse(script.matches("(?s).*PASSWORD\\s+'[^']*'.*"), "no quoted password literal");
    }

    @Test
    void envExample_documentsNewVariablesWithoutRealValues() throws IOException {
        String example = Files.readString(DOCKER.resolve("compose.env.example"));

        assertTrue(example.contains("GW2_STACK_APP_DB_PASSWORD"));
        assertTrue(example.contains("GW2_ACCOUNT_ACCESS_ALLOWED_ORIGINS"));
        assertTrue(example.contains("https://example.invalid"));
    }

    @Test
    void localCompose_doesNotNeedTheNewVariables() throws IOException {
        String local = Files.readString(DOCKER.resolve("compose.yaml"));

        assertFalse(local.contains("GW2_STACK_APP_DB_PASSWORD"));
        assertFalse(local.contains("GW2_ACCOUNT_ACCESS_ALLOWED_ORIGINS"));
    }
}
