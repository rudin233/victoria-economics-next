package com.bbmurloc.victoriaeconomics.persistence.sqlite;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.function.Consumer;
import java.util.function.Supplier;

final class SqliteTransactions implements AutoCloseable {
    private final Thread owner = Thread.currentThread();
    private final Connection connection;
    private final Consumer<Throwable> onQuarantine;
    private SqliteUnitOfWork current;
    private volatile boolean quarantined;
    private boolean closed;

    SqliteTransactions(Connection connection, Consumer<Throwable> onQuarantine) {
        this.connection = connection;
        this.onQuarantine = onQuarantine;
    }

    <T> T run(Supplier<T> work) {
        Connection writer = idleConnection();
        // Use SQLite SQL transaction control consistently. Xerial's JDBC commit() starts another transaction.
        try {
            SqliteConnections.execute(writer, "BEGIN IMMEDIATE");
        } catch (SQLException cause) {
            var failure = SqliteUnitOfWork.sqlFailure(cause);
            int primaryCode = cause.getErrorCode() & 0xff;
            if (primaryCode != 5 && primaryCode != 6) { // SQLITE_BUSY and SQLITE_LOCKED leave BEGIN unapplied.
                quarantine(failure);
            }
            throw failure;
        } catch (RuntimeException | Error failure) {
            quarantine(failure);
            throw failure;
        }
        current = new SqliteUnitOfWork(writer, false);
        T result;
        try {
            result = work.get();
        } catch (RuntimeException | Error failure) {
            try {
                SqliteConnections.execute(writer, "ROLLBACK");
            } catch (SQLException | RuntimeException | Error rollback) {
                failure.addSuppressed(rollback);
                quarantine(failure);
            }
            throw failure;
        } finally {
            current.expire();
            current = null;
        }

        try {
            SqliteConnections.execute(writer, "COMMIT");
        } catch (SQLException | RuntimeException failure) {
            var unknown = new SqliteFailure(SqliteFailure.Kind.UNKNOWN_COMMIT,
                    "SQLite commit outcome is unknown. Verify persisted state before any retry.", failure);
            quarantine(unknown);
            throw unknown;
        } catch (Error failure) {
            quarantine(failure);
            throw failure;
        }
        return result;
    }

    SqliteUnitOfWork current() {
        requireOwner();
        if (current == null) {
            throw new IllegalStateException("Repository writes require an active transaction");
        }
        return current;
    }

    Connection idleConnection() {
        requireOwner();
        if (quarantined || closed) {
            throw new SqliteFailure(SqliteFailure.Kind.UNSAFE_CONNECTION, "SQLite writer is unavailable", null);
        }
        if (current != null) {
            throw new IllegalStateException("Nested SQLite transactions and maintenance inside a transaction are unsupported");
        }
        return connection;
    }

    boolean isQuarantined() {
        return quarantined;
    }

    @Override
    public void close() throws SQLException {
        requireOwner();
        if (!closed) {
            connection.close();
            closed = true;
        }
    }

    private void quarantine(Throwable original) {
        quarantined = true;
        try {
            onQuarantine.accept(original);
        } catch (RuntimeException | Error markerFailure) {
            original.addSuppressed(markerFailure);
        }
        try {
            close();
        } catch (SQLException | RuntimeException | Error cleanup) {
            original.addSuppressed(cleanup);
        }
    }

    private void requireOwner() {
        if (Thread.currentThread() != owner) {
            throw new IllegalStateException("SQLite writer is restricted to its owning thread");
        }
    }
}
