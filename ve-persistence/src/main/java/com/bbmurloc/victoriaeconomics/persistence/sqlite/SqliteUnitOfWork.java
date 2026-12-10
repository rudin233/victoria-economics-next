package com.bbmurloc.victoriaeconomics.persistence.sqlite;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/** Repository operations on the connection bound to this callback. */
final class SqliteUnitOfWork {
    private final Connection connection;
    private final Thread owner = Thread.currentThread();
    private final boolean readOnly;
    private boolean active = true;

    SqliteUnitOfWork(Connection connection, boolean readOnly) {
        this.connection = connection;
        this.readOnly = readOnly;
    }

    int update(String sql, Object... parameters) {
        requireActive();
        if (readOnly) {
            throw new IllegalStateException("Cannot write in a query scope");
        }
        requireVerb(sql, "INSERT", "UPDATE", "DELETE");
        try (var statement = connection.prepareStatement(sql)) {
            bind(statement, parameters);
            return statement.executeUpdate();
        } catch (SQLException failure) {
            throw sqlFailure(failure);
        }
    }

    <T> List<T> query(String sql, RowMapper<T> mapper, Object... parameters) {
        requireActive();
        requireVerb(sql, "SELECT");
        try (var statement = connection.prepareStatement(sql)) {
            bind(statement, parameters);
            try (var rows = statement.executeQuery()) {
                var values = new ArrayList<T>();
                while (rows.next()) {
                    values.add(mapper.map(rows));
                }
                return List.copyOf(values);
            }
        } catch (SQLException failure) {
            throw sqlFailure(failure);
        }
    }

    void expire() {
        active = false;
    }

    private void requireActive() {
        if (Thread.currentThread() != owner || !active) {
            throw new IllegalStateException("SQLite scope is unavailable outside its owning callback");
        }
    }

    private static void requireVerb(String sql, String... allowed) {
        String trimmed = sql.stripLeading();
        for (String verb : allowed) {
            if (trimmed.length() > verb.length() && trimmed.regionMatches(true, 0, verb, 0, verb.length())
                    && Character.isWhitespace(trimmed.charAt(verb.length()))) {
                return;
            }
        }
        throw new IllegalArgumentException("Unexpected SQL operation in repository scope");
    }

    private static void bind(PreparedStatement statement, Object[] parameters) throws SQLException {
        for (int index = 0; index < parameters.length; index++) {
            statement.setObject(index + 1, parameters[index]);
        }
    }

    static SqliteFailure sqlFailure(SQLException cause) {
        return new SqliteFailure(SqliteFailure.Kind.SQL, "SQLite operation failed", cause);
    }

    @FunctionalInterface
    interface RowMapper<T> {
        T map(ResultSet rows) throws SQLException;
    }
}
