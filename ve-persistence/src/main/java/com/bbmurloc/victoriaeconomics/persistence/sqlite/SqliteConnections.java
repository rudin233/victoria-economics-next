package com.bbmurloc.victoriaeconomics.persistence.sqlite;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import org.sqlite.SQLiteConfig;
import org.sqlite.SQLiteDataSource;
import org.sqlite.SQLiteOpenMode;

final class SqliteConnections {
    static final int BUSY_TIMEOUT_MS = 5000;

    private SqliteConnections() {}

    static Connection open(Path path, boolean readOnly, boolean queryOnly) throws SQLException {
        SQLiteConfig config = new SQLiteConfig();
        config.setReadOnly(readOnly);
        config.resetOpenMode(SQLiteOpenMode.CREATE);
        config.setBusyTimeout(BUSY_TIMEOUT_MS);
        config.enforceForeignKeys(true);
        SQLiteDataSource source = new SQLiteDataSource(config);
        source.setUrl("jdbc:sqlite:" + path.toUri().toASCIIString());
        Connection connection = source.getConnection();
        try {
            execute(connection, "PRAGMA synchronous=FULL");
            if (queryOnly) {
                execute(connection, "PRAGMA query_only=ON");
            }
            require(connection, "PRAGMA busy_timeout", Integer.toString(BUSY_TIMEOUT_MS));
            require(connection, "PRAGMA foreign_keys", "1");
            require(connection, "PRAGMA synchronous", "2");
            require(connection, "PRAGMA query_only", queryOnly ? "1" : "0");
            return connection;
        } catch (SQLException | RuntimeException | Error failure) {
            try {
                connection.close();
            } catch (SQLException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    static void enableWal(Connection connection) throws SQLException {
        require(connection, "PRAGMA journal_mode=WAL", "wal");
    }

    static void checkIntegrity(Connection connection) throws SQLException {
        require(connection, "PRAGMA integrity_check", "ok");
        try (var statement = connection.createStatement();
                var rows = statement.executeQuery("PRAGMA foreign_key_check")) {
            if (rows.next()) {
                throw new SQLException("SQLite foreign key check failed");
            }
        }
    }

    private static void require(Connection connection, String sql, String expected) throws SQLException {
        try (var statement = connection.createStatement(); var rows = statement.executeQuery(sql)) {
            if (!rows.next() || !expected.equalsIgnoreCase(rows.getString(1)) || rows.next()) {
                throw new SQLException("Unexpected result for " + sql + " (expected " + expected + ")");
            }
        }
    }

    static void execute(Connection connection, String sql) throws SQLException {
        try (var statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }
}
