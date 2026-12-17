package com.bbmurloc.victoriaeconomics.persistence.sqlite;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

final class SqliteSchema {
    private static final String IDENTITY = "/db/schema/infrastructure/schema_identity.sql";
    private final List<String> statements;
    private final String fingerprint;

    private SqliteSchema(List<String> statements, String fingerprint) {
        this.statements = List.copyOf(statements);
        this.fingerprint = fingerprint;
    }

    static SqliteSchema current(String... extraResources) {
        var resources = new ArrayList<>(List.of("/db/schema/time/clock.sql", "/db/schema/time/clock_origin.sql",
                "/db/schema/time/schedule.sql",
                "/db/schema/time/due_index.sql", "/db/schema/time/completion.sql", "/db/schema/time/effect.sql",
                "/db/schema/time/intent.sql", "/db/schema/actor/actor.sql", "/db/schema/actor/grant.sql",
                "/db/schema/actor/active_grant.sql", "/db/schema/actor/audit.sql", "/db/schema/accounting/account.sql",
                "/db/schema/accounting/fund_hold.sql", "/db/schema/accounting/entry.sql", "/db/schema/accounting/supply.sql",
                "/db/schema/goods/identity.sql", "/db/schema/goods/catalog.sql", "/db/schema/inventory/depot.sql",
                "/db/schema/inventory/stock.sql", "/db/schema/inventory/hold.sql", "/db/schema/inventory/movement.sql",
                "/db/schema/settlement/offer.sql", "/db/schema/settlement/record.sql", "/db/schema/item/operation.sql",
                "/db/schema/item/active.sql", "/db/schema/item/audit.sql", "/db/schema/inventory/inbound_claim.sql",
                "/db/schema/territory/spatial_instance.sql", "/db/schema/territory/economic_region.sql",
                "/db/schema/territory/region_space.sql", "/db/schema/territory/administrative_region.sql"));
        resources.addAll(List.of(extraResources));
        return load(resources.toArray(String[]::new));
    }

    static SqliteSchema load(String... domainResources) {
        var resources = new ArrayList<>(List.of(IDENTITY));
        resources.addAll(List.of(domainResources));
        var statements = new ArrayList<String>();
        var hash = digest();
        for (String resource : resources) {
            try (var input = SqliteSchema.class.getResourceAsStream(resource)) {
                if (input == null) {
                    throw new IOException("Missing SQLite schema resource " + resource);
                }
                String sql = new String(input.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
                hashPart(hash, resource);
                hashPart(hash, sql);
                statements.add(sql);
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        }
        return new SqliteSchema(statements, HexFormat.of().formatHex(hash.digest()));
    }

    void initialize(Connection connection) throws SQLException {
        // Each explicitly listed resource is one complete SQLite statement, including any trigger body.
        for (String sql : statements) {
            SqliteConnections.execute(connection, sql);
        }
        try (var insert = connection.prepareStatement(
                "INSERT INTO ve_schema_identity VALUES (1, ?, ?)")) {
            insert.setString(1, fingerprint);
            insert.setString(2, catalogFingerprint(connection));
            insert.executeUpdate();
        }
        SqliteConnections.checkIntegrity(connection);
    }

    void validate(Connection connection) throws SQLException {
        SqliteConnections.checkIntegrity(connection);
        String catalog = catalogFingerprint(connection);
        try (var statement = connection.createStatement();
                var rows = statement.executeQuery(
                        "SELECT definition_fingerprint, catalog_fingerprint FROM ve_schema_identity WHERE singleton = 1")) {
            if (!rows.next()) {
                throw new SQLException("Missing VE schema identity");
            }
            if (!fingerprint.equals(rows.getString(1)) || !catalog.equals(rows.getString(2))) {
                throw new SqliteFailure(SqliteFailure.Kind.SCHEMA_MISMATCH,
                        "The healthy SQLite database does not match the current schema. Preserve it before any explicit development rebuild.", null);
            }
        }
    }

    private static String catalogFingerprint(Connection connection) throws SQLException {
        var hash = digest();
        try (var statement = connection.createStatement();
                var rows = statement.executeQuery("""
                        SELECT type, name, tbl_name, sql
                        FROM sqlite_schema
                        WHERE substr(name, 1, 7) <> 'sqlite_'
                        ORDER BY type, name
                        """)) {
            while (rows.next()) {
                for (int column = 1; column <= 4; column++) {
                    hashPart(hash, rows.getString(column));
                }
            }
        }
        return HexFormat.of().formatHex(hash.digest());
    }

    private static MessageDigest digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static void hashPart(MessageDigest hash, String value) {
        byte[] bytes = value == null ? null : value.getBytes(StandardCharsets.UTF_8);
        hash.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes == null ? -1 : bytes.length).array());
        if (bytes != null) {
            hash.update(bytes);
        }
    }
}
