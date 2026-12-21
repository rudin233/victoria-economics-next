package com.bbmurloc.victoriaeconomics.persistence.sqlite;

import com.bbmurloc.victoriaeconomics.prototype.*;
import com.bbmurloc.victoriaeconomics.prototype.Projects.*;
import java.util.*;

abstract class SqliteCommerce extends SqliteMultiplayer implements City.Port, Industry.Port, Freight.Port, Projects.Port {
    @Override public List<Project> projects() {
        return db().query("SELECT * FROM p19_project ORDER BY (state='OPEN') DESC,id DESC LIMIT 32",
                r->new Project(r.getLong(1),r.getInt(2),UUID.fromString(r.getString(3)),r.getString(4),r.getInt(5),
                        r.getInt(6),r.getLong(7),r.getLong(8),r.getBoolean(9),r.getString(10)));
    }
    @Override public List<Pack> packs(long id) {
        return db().query("SELECT * FROM p19_pack WHERE project=? ORDER BY seller",
                r->new Pack(id,r.getInt(2),UUID.fromString(r.getString(3)),r.getString(4),r.getInt(5),r.getLong(6),
                        r.getBoolean(7),r.getBoolean(8),r.getString(9)==null?null:UUID.fromString(r.getString(9))),id);
    }
    @Override public void save(Project p) {
        db().update("""
                INSERT INTO p19_project VALUES (?,?,?,?,?,?,?,?,?,?) ON CONFLICT(id)
                DO UPDATE SET version=excluded.version,signed=excluded.signed,state=excluded.state
                """,p.id(),p.buyer(),p.grant().toString(),p.material(),p.units(),p.tools(),p.budget(),p.version(),p.signed()?1:0,p.state());
    }
    @Override public void save(Pack p) {
        db().update("""
                INSERT INTO p19_pack VALUES (?,?,?,?,?,?,?,?,?) ON CONFLICT(project,seller)
                DO UPDATE SET mandate=excluded.mandate,units=excluded.units,total=excluded.total,
                selected=excluded.selected,signed=excluded.signed,settlement=excluded.settlement
                """,p.project(),p.seller(),p.grant().toString(),p.good(),p.units(),p.total(),p.selected()?1:0,
                p.signed()?1:0,p.settlement()==null?null:p.settlement().toString());
    }
    @Override public void withdraw(long id,int seller) {
        db().update("DELETE FROM p19_pack WHERE project=? AND seller=?",id,seller);
    }

    @Override public long used(int edge) {
        return db().query("""
                SELECT coalesce(sum(s.quantity),0) FROM p20_route r JOIN p06_shipment s ON s.id=r.shipment
                WHERE s.arrived IS NULL AND r.edge=?
                """,r->r.getLong(1),edge).getFirst();
    }
    @Override public void route(UUID shipment,int edge) {
        db().update("INSERT INTO p20_route VALUES(?,?)",shipment.toString(),edge);
    }

    @Override public List<Industry.Plan> plans() {
        return db().query("SELECT * FROM p21_plan ORDER BY firm",r->new Industry.Plan(r.getInt(1),
                UUID.fromString(r.getString(2)),r.getLong(3),r.getInt(4),r.getInt(5),r.getBoolean(6)));
    }
    @Override public List<Industry.Link> links() {
        return db().query("SELECT * FROM p21_link ORDER BY seller,buyer",
                r->new Industry.Link(r.getInt(1),r.getInt(2),r.getLong(3),r.getInt(4),r.getString(5)));
    }
    @Override public void save(Industry.Plan p) {
        db().update("DELETE FROM p21_link WHERE seller=? OR buyer=?",p.firm(),p.firm());
        db().update("INSERT OR REPLACE INTO p21_plan VALUES(?,?,?,?,?,?)",p.firm(),p.mandate().toString(),
                p.version(),p.supply(),p.demand(),p.fuel()?1:0);
    }
    @Override public void save(Industry.Link l) {
        db().update("INSERT OR REPLACE INTO p21_link VALUES(?,?,?,?,?)",l.seller(),l.buyer(),l.version(),l.partner(),l.state());
    }

    @Override public List<City.Lot> titles() {
        return db().query("SELECT * FROM p22_lot ORDER BY id",r->new City.Lot(r.getInt(1),
                r.getString(2)==null?null:UUID.fromString(r.getString(2)),r.getBoolean(3),r.getLong(4),
                r.getInt(5),r.getLong(6),r.getString(7)==null?null:UUID.fromString(r.getString(7)),r.getLong(8)));
    }
    @Override public void save(City.Lot lot) {
        db().update("INSERT OR REPLACE INTO p22_lot VALUES(?,?,?,?,?,?,?,?)",lot.id(),
                lot.owner()==null?null:lot.owner().toString(),lot.road()?1:0,lot.space(),lot.firm(),lot.version(),
                lot.target()==null?null:lot.target().toString(),lot.price());
    }
}
