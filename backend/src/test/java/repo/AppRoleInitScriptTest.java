package repo;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** STORY-LAUNCH-005: docker/postgres-init/01-app-role.sh against a disposable, empty database. */
class AppRoleInitScriptTest {

    private static final Path SCRIPT = Path.of("..", "docker", "postgres-init", "01-app-role.sh");

    private final String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    private final String database = "test_approle_" + suffix;
    private final String role = "test_app_" + suffix;
    private final String password = "pw-" + UUID.randomUUID();
    private final String adminUrl = EnvConfig.require("DATABASE_URL");
    private final String adminUser = EnvConfig.require("DATABASE_USER");
    private final String adminPassword = EnvConfig.require("DATABASE_PASSWORD");

    private String urlFor(String db) {
        URI uri = URI.create(adminUrl.substring("jdbc:".length()));
        return "jdbc:postgresql://" + uri.getHost() + ":" + (uri.getPort() < 0 ? 5432 : uri.getPort()) + "/" + db;
    }

    @BeforeEach
    void createEmptyDatabase() throws Exception {
        try (Connection c = DriverManager.getConnection(adminUrl, adminUser, adminPassword);
             Statement st = c.createStatement()) {
            st.execute("CREATE DATABASE " + database);
        }
    }

    @AfterEach
    void drop() throws Exception {
        try (Connection c = DriverManager.getConnection(adminUrl, adminUser, adminPassword);
             Statement st = c.createStatement()) {
            st.execute("DROP DATABASE IF EXISTS " + database + " WITH (FORCE)");
            st.execute("DROP ROLE IF EXISTS " + role);
        }
    }

    private int runScript(String appUser, String appPassword) throws IOException, InterruptedException {
        URI uri = URI.create(adminUrl.substring("jdbc:".length()));
        ProcessBuilder pb = new ProcessBuilder("bash", SCRIPT.toString());
        pb.redirectErrorStream(true);
        pb.redirectOutput(ProcessBuilder.Redirect.DISCARD);
        var env = pb.environment();
        env.put("PGHOST", uri.getHost());
        env.put("PGPORT", String.valueOf(uri.getPort() < 0 ? 5432 : uri.getPort()));
        env.put("PGPASSWORD", adminPassword);
        env.put("POSTGRES_USER", adminUser);
        env.put("POSTGRES_DB", database);
        env.put("GW2_APP_DB_USER", appUser);
        env.put("GW2_APP_DB_PASSWORD", appPassword);
        Process p = pb.start();
        if (!p.waitFor(60, TimeUnit.SECONDS)) {
            p.destroyForcibly();
            throw new IOException("init script timed out");
        }
        return p.exitValue();
    }

    @Test
    void initScript_createsLeastPrivilegeRoleThatCanMigrateAndReadWrite() throws Exception {
        assertEquals(0, runScript(role, password));

        try (Connection admin = DriverManager.getConnection(urlFor(database), adminUser, adminPassword);
             Statement st = admin.createStatement();
             ResultSet rs = st.executeQuery("SELECT rolsuper, rolcreaterole, rolcreatedb, rolreplication, "
                     + "rolbypassrls, rolcanlogin FROM pg_roles WHERE rolname = '" + role + "'")) {
            assertTrue(rs.next());
            assertFalse(rs.getBoolean("rolsuper"));
            assertFalse(rs.getBoolean("rolcreaterole"));
            assertFalse(rs.getBoolean("rolcreatedb"));
            assertFalse(rs.getBoolean("rolreplication"));
            assertFalse(rs.getBoolean("rolbypassrls"));
            assertTrue(rs.getBoolean("rolcanlogin"));
        }

        String url = urlFor(database);
        Flyway.configure().dataSource(url, role, password).locations("classpath:db/migration").load().migrate();

        try (Connection app = DriverManager.getConnection(url, role, password); Statement st = app.createStatement()) {
            st.execute("INSERT INTO account_registry (account_id) VALUES ('" + UUID.randomUUID() + "')");
            try (ResultSet rs = st.executeQuery("SELECT count(*) FROM account_registry")) {
                assertTrue(rs.next());
                assertEquals(1, rs.getInt(1));
            }
            try (ResultSet rs = st.executeQuery("SELECT rolsuper FROM pg_roles WHERE rolname = current_user")) {
                assertTrue(rs.next());
                assertFalse(rs.getBoolean(1));
            }
            assertDenied(st, "CREATE ROLE " + role + "_x");
            assertDenied(st, "CREATE DATABASE " + database + "_x");
        }
    }

    @Test
    void initScript_rejectsBlankPasswordAndBootstrapRoleAsApplicationRole() throws Exception {
        assertTrue(runScript(role, "") != 0);
        assertTrue(runScript(adminUser, password) != 0);
    }

    private static void assertDenied(Statement st, String sql) {
        try {
            st.execute(sql);
            throw new AssertionError("expected permission denied: " + sql);
        } catch (SQLException expected) {
            assertEquals("42501", expected.getSQLState());
        }
    }
}
