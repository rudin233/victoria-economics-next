package com.bbmurloc.victoriaeconomics.persistence.sqlite;

import com.bbmurloc.victoriaeconomics.actor.ActorService.*;
import com.bbmurloc.victoriaeconomics.prototype.Governance.*;
import java.util.List;
import java.util.UUID;

abstract class SqliteGovernance implements Port {
    abstract SqliteUnitOfWork db();

    @Override public List<Grant> mandates(UUID company) {
        return db().query("""
                SELECT id,player,permission FROM m1_actor_grant WHERE actor=? AND revoked_sequence IS NULL
                AND permission IN ('MANAGE_PRODUCTION','ISSUE_SHARES','DISTRIBUTE_PROFIT')
                """, r -> new Grant(UUID.fromString(r.getString(1)), company, UUID.fromString(r.getString(2)),
                Permission.valueOf(r.getString(3)), false), company.toString());
    }

    @Override public List<Proposal> proposals(int company) {
        return db().query("""
                SELECT p.*,sum(CASE WHEN v.vote=1 THEN v.units ELSE 0 END) AS yes,
                       sum(CASE WHEN v.vote=0 THEN v.units ELSE 0 END) AS no
                FROM p12_proposal p JOIN p12_vote v ON v.proposal=p.id WHERE p.company=?
                GROUP BY p.id ORDER BY p.id DESC LIMIT 8
                """, r -> new Proposal(r.getLong("id"), company, Motion.valueOf(r.getString("motion")),
                r.getString("target") == null ? null : UUID.fromString(r.getString("target")), r.getLong("value"),
                r.getLong("deadline"), r.getLong("total"), r.getLong("yes"), r.getLong("no"), r.getString("status")), company);
    }

    @Override public void record(Proposal p, UUID owner) {
        db().update("INSERT INTO p12_proposal VALUES(?,?,?,?,?,?,?,?,?,NULL)", p.id(), p.company(), p.motion().name(),
                p.target() == null ? null : p.target().toString(), p.value(), p.deadline(), p.total(), owner.toString(), p.status());
        db().update("""
                INSERT INTO p12_vote SELECT ?,s.owner,s.units,NULL,NULL FROM p01_share s
                JOIN p01_company f ON f.actor=s.company WHERE f.number=? AND s.units>0
                """, p.id(), p.company());
    }

    @Override public long weight(long id, UUID owner) {
        return db().query("SELECT units FROM p12_vote WHERE proposal=? AND owner=? AND vote IS NULL",
                r -> r.getLong(1), id, owner.toString()).stream().findFirst().orElse(0L);
    }

    @Override public void cast(long id, UUID owner, boolean yes, long tick) {
        if (db().update("UPDATE p12_vote SET vote=?,cast_at=? WHERE proposal=? AND owner=? AND vote IS NULL",
                yes ? 1 : 0, tick, id, owner.toString()) != 1) throw new IllegalArgumentException("No vote");
    }

    @Override public void resolve(long id, String status, long tick) {
        if (db().update("UPDATE p12_proposal SET status=?,resolved=? WHERE id=? AND status='OPEN'",
                status, tick, id) != 1) throw new IllegalStateException("Stale ballot");
    }
}
