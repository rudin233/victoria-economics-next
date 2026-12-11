package com.bbmurloc.victoriaeconomics.persistence.sqlite;

import com.bbmurloc.victoriaeconomics.actor.ActorService.*;
import com.bbmurloc.victoriaeconomics.time.EconomicScheduler.Execution;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;
import java.util.UUID;

public final class SqliteActors implements Repository {
    private final SqliteDatabase database;

    public SqliteActors(SqliteDatabase database) {
        this.database = database;
    }

    @Override public Optional<Actor> find(UUID id) {
        return db().query("SELECT * FROM m1_actor WHERE id=?", SqliteActors::actor, id.toString()).stream().findFirst();
    }
    @Override public Optional<Actor> find(Kind kind, String source) {
        return db().query("SELECT * FROM m1_actor WHERE kind=? AND source=?", SqliteActors::actor, kind.name(), source).stream().findFirst();
    }
    @Override public void insert(Actor actor, Execution tx) {
        db().update("INSERT INTO m1_actor VALUES (?,?,?,?,?,?)", actor.id().toString(), actor.kind().name(),
                actor.status().name(), actor.source(), tx.at().tick(), tx.sequence());
    }
    @Override public void status(UUID id, Status status) {
        db().update("UPDATE m1_actor SET status=? WHERE id=?", status.name(), id.toString());
    }
    @Override public Optional<Grant> grant(UUID id) {
        return db().query("SELECT * FROM m1_actor_grant WHERE id=?", rows -> new Grant(id,
                UUID.fromString(rows.getString("actor")), UUID.fromString(rows.getString("player")),
                Permission.valueOf(rows.getString("permission")), rows.getObject("revoked_sequence") != null),
                id.toString()).stream().findFirst();
    }
    @Override public boolean authorized(UUID actor, UUID player, Permission permission) {
        return !db().query("""
                SELECT id FROM m1_actor_grant WHERE actor=? AND player=? AND permission=? AND revoked_sequence IS NULL
                """, rows -> rows.getString(1), actor.toString(), player.toString(), permission.name()).isEmpty();
    }
    @Override public void grant(Grant grant, Execution tx) {
        db().update("INSERT INTO m1_actor_grant VALUES (?,?,?,?,?,?,NULL,NULL)", grant.id().toString(),
                grant.actor().toString(), grant.player().toString(), grant.permission().name(), tx.at().tick(), tx.sequence());
    }
    @Override public void revoke(UUID id, Execution tx) {
        db().update("UPDATE m1_actor_grant SET revoked_at=?, revoked_sequence=? WHERE id=?",
                tx.at().tick(), tx.sequence(), id.toString());
    }
    @Override public void audit(Execution tx, UUID actor, String action, String principal, String basis) {
        db().update("INSERT INTO m1_actor_audit(actor,action,principal,basis,at_tick,sequence) VALUES (?,?,?,?,?,?)",
                actor.toString(), action, principal, basis, tx.at().tick(), tx.sequence());
    }
    private static Actor actor(ResultSet row) throws SQLException {
        return new Actor(UUID.fromString(row.getString("id")), Kind.valueOf(row.getString("kind")),
                Status.valueOf(row.getString("status")), row.getString("source"));
    }
    private SqliteUnitOfWork db() { return database.currentWrite(); }
}
