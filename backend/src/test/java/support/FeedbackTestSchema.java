package support;

import org.flywaydb.core.Flyway;
import repo.Db;
import repo.EnvConfig;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

/**
 * A disposable, fully migrated PostgreSQL schema (never public) that every {@code Db.open()} call uses
 * until it is closed; the pattern of {@code AccountOverviewRealDbTest}.
 */
public final class FeedbackTestSchema implements AutoCloseable {
    private final String schema = "test_feedback_" + UUID.randomUUID().toString().replace("-", "");
    private final Connection admin;
    private final String previous = System.getProperty(Db.TEST_SCHEMA_PROPERTY);

    public FeedbackTestSchema() throws SQLException {
        admin = DriverManager.getConnection(EnvConfig.require("DATABASE_URL"), EnvConfig.require("DATABASE_USER"),
                EnvConfig.require("DATABASE_PASSWORD"));
        exec("CREATE SCHEMA " + schema);
        Flyway.configure().dataSource(EnvConfig.require("DATABASE_URL"), EnvConfig.require("DATABASE_USER"),
                EnvConfig.require("DATABASE_PASSWORD")).schemas(schema).defaultSchema(schema)
                .locations("classpath:db/migration").load().migrate();
        admin.setSchema(schema);
        System.setProperty(Db.TEST_SCHEMA_PROPERTY, schema);
    }

    /** Runs a statement as the test, outside the application's own connections. */
    public void exec(String sql) throws SQLException {
        try (Statement s = admin.createStatement()) { s.execute(sql); }
    }

    public long count(String sql) throws SQLException {
        try (Statement s = admin.createStatement(); var rs = s.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    public String text(String sql) throws SQLException {
        try (Statement s = admin.createStatement(); var rs = s.executeQuery(sql)) {
            return rs.next() ? rs.getString(1) : null;
        }
    }

    @Override
    public void close() throws SQLException {
        if (previous == null) System.clearProperty(Db.TEST_SCHEMA_PROPERTY);
        else System.setProperty(Db.TEST_SCHEMA_PROPERTY, previous);
        try { exec("DROP SCHEMA IF EXISTS " + schema + " CASCADE"); } finally { admin.close(); }
    }
}
