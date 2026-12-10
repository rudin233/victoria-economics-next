package com.bbmurloc.victoriaeconomics.persistence.sqlite;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;

final class SqliteSnapshots {
    private SqliteSnapshots() {}

    static Path create(Connection source, Path target, SqliteSchema schema) throws IOException, SQLException {
        Path destination = target.toAbsolutePath().normalize();
        Files.createDirectories(destination.getParent());
        requireUnused(destination);
        Path candidate = Files.createTempFile(destination.getParent(), ".ve-snapshot-", ".sqlite");
        try {
            try (var vacuum = source.prepareStatement("VACUUM INTO ?")) {
                vacuum.setString(1, candidate.toString());
                vacuum.execute();
            }
            try (var copy = SqliteConnections.open(candidate, true, true)) {
                schema.validate(copy);
            }
            requireUnused(destination);
            return Files.move(candidate, destination);
        } catch (IOException | SQLException | RuntimeException | Error failure) {
            try {
                Files.deleteIfExists(candidate);
            } catch (IOException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    static void requireUnused(Path destination) throws IOException {
        if (!Files.notExists(destination, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("SQLite destination must be a new file: " + destination);
        }
        if (!Files.notExists(SqliteDatabase.quarantineMarker(destination), LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("SQLite destination is quarantined: " + destination);
        }
        requireNoSidecars(destination);
    }

    static void requireNoSidecars(Path database) throws IOException {
        for (String suffix : new String[]{"-wal", "-shm", "-journal"}) {
            if (!Files.notExists(database.resolveSibling(database.getFileName() + suffix), LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("SQLite sidecar exists or its state cannot be verified: " + database + suffix);
            }
        }
    }
}
