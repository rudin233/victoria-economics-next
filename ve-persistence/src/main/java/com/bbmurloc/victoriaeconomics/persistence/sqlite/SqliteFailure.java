package com.bbmurloc.victoriaeconomics.persistence.sqlite;

public final class SqliteFailure extends RuntimeException {
    public enum Kind {
        SQL, SCHEMA_MISMATCH, UNKNOWN_COMMIT, UNSAFE_CONNECTION, LIFECYCLE
    }

    private final Kind kind;

    SqliteFailure(Kind kind, String message, Throwable cause) {
        super(message, cause);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }
}
