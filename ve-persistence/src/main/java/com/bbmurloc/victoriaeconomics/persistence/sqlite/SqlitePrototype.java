package com.bbmurloc.victoriaeconomics.persistence.sqlite;

import com.bbmurloc.victoriaeconomics.prototype.Operations;
import com.bbmurloc.victoriaeconomics.prototype.ProductionPolicy;
import com.bbmurloc.victoriaeconomics.prototype.PrototypeRepository;
import com.bbmurloc.victoriaeconomics.prototype.Scenario.Sector;
import com.bbmurloc.victoriaeconomics.time.EconomicScheduler.Execution;
import com.bbmurloc.victoriaeconomics.prototype.Research.Method;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public final class SqlitePrototype extends SqliteMultiplayer implements PrototypeRepository {
    private final SqliteDatabase database;

    private final boolean commercial;
    public SqlitePrototype(SqliteDatabase database) { this(database,false); }
    public SqlitePrototype(SqliteDatabase database, boolean commercial) {
        this.database = database;
        this.commercial = commercial;
    }
    @Override public boolean commercialMode() { return commercial; }
    @Override SqliteUnitOfWork db() { return database.currentWrite(); }

    @Override public Optional<Region> region() {
        return db().query("SELECT * FROM p01_region", r -> new Region(UUID.fromString(r.getString("founder")),
                r.getString("invited") == null ? null : UUID.fromString(r.getString("invited")),
                r.getBoolean("joined"), UUID.fromString(r.getString("treasury")), UUID.fromString(r.getString("residents")),
                r.getLong("last_tick"), r.getLong("income"), r.getLong("purchased"), r.getLong("spending")))
                .stream().findFirst();
    }

    @Override public void save(Region r) {
        db().update("""
                INSERT INTO p01_region VALUES (1,?,?,?,?,?,?,?,?,?)
                ON CONFLICT(singleton) DO UPDATE SET invited=excluded.invited,joined=excluded.joined,last_tick=excluded.last_tick,
                income=excluded.income,purchased=excluded.purchased,spending=excluded.spending
                """, r.founder().toString(), r.invited() == null ? null : r.invited().toString(),
                r.joined() ? 1 : 0, r.treasury().toString(), r.residents().toString(), r.tick(), r.income(), r.purchased(), r.spending());
    }

    @Override public List<Company> companies() {
        return db().query("SELECT * FROM p01_company ORDER BY number", r -> { var firm = new Company(Sector.valueOf(r.getString("sector")),
                UUID.fromString(r.getString("actor")), r.getString("asset"),
                new Plan(r.getBoolean("running"), r.getLong("quote"), r.getLong("ceiling"),
                        r.getBoolean("offering"), r.getString("reason")),
                new Costs(r.getLong("materials"), r.getLong("finished"), r.getLong("revenue"),
                        r.getLong("cogs"), r.getLong("wages"), r.getLong("purchases"), r.getLong("loss"), r.getLong("retired")), r.getInt("number"),
                r.getString("name"), r.getInt("district"));
            firm.policy = new ProductionPolicy(ProductionPolicy.Mode.valueOf(r.getString("mode")), r.getInt("lines"),
                    r.getInt("target"), r.getInt("buffer"), r.getLong("cash_floor"), r.getBoolean("imports"));
            firm.localRate = r.getLong("local_rate");
            firm.rawFinished = r.getLong("raw_finished");
            firm.dayDirect = r.getLong("day_direct");
            firm.wage = com.bbmurloc.victoriaeconomics.prototype.Scenario.Wage.values()[r.getInt("wage") - 1];
            firm.listed = r.getBoolean("listed");
            firm.method = Method.valueOf(r.getString("method"));
            firm.round = r.getInt("issue_round");
            firm.fuelCost = r.getLong("fuel_cost");
            return firm;
        });
    }

    @Override public void save(Company f) {
        var p = f.plan();
        var c = f.costs();
        db().update("""
                INSERT INTO p01_company VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                ON CONFLICT(number) DO UPDATE SET method=excluded.method,listed=excluded.listed,issue_round=excluded.issue_round,
                local_rate=excluded.local_rate,raw_finished=excluded.raw_finished,day_direct=excluded.day_direct,
                wage=excluded.wage,mode=excluded.mode,lines=excluded.lines,target=excluded.target,buffer=excluded.buffer,
                cash_floor=excluded.cash_floor,imports=excluded.imports,
                fuel_cost=excluded.fuel_cost,running=excluded.running,quote=excluded.quote,
                ceiling=excluded.ceiling,offering=excluded.offering,reason=excluded.reason,
                loss=excluded.loss,retired=excluded.retired,materials=excluded.materials,finished=excluded.finished,revenue=excluded.revenue,
                cogs=excluded.cogs,wages=excluded.wages,purchases=excluded.purchases
                """, f.sector.name(), f.number, f.name, f.listed ? 1 : 0, f.round, f.district, f.fuelCost, f.actor.toString(), f.asset, p.running() ? 1 : 0, p.quote(),
                p.ceiling(), p.offering() ? 1 : 0, f.policy.mode().name(), f.policy.lines(), f.policy.target(), f.policy.reserve(),
                f.policy.cash(), f.policy.imports() ? 1 : 0, f.wage.ordinal() + 1, f.localRate, f.rawFinished, f.dayDirect, p.reason(), c.materials(), c.finished(),
                c.loss(), c.retired(), c.revenue(), c.cogs(), c.wages(), c.purchases(), f.method.name());
    }

    @Override public Optional<Batch> active(UUID company) {
        return db().query("SELECT * FROM p01_batch WHERE company=? AND completed IS NULL",
                r -> new Batch(UUID.fromString(r.getString("id")), company, r.getLong("started"),
                        r.getLong("due"), r.getInt("workers"), r.getLong("payroll"), r.getLong("input_units"),
                        r.getLong("input_cost"), r.getLong("output_units"), Method.valueOf(r.getString("method"))), company.toString()).stream().findFirst();
    }

    @Override public void start(Batch b) {
        db().update("INSERT INTO p01_batch VALUES (?,?,?,?,?,?,?,?,0,?,NULL,?)", b.id().toString(),
                b.company().toString(), b.start(), b.due(), b.workers(), b.payroll(), b.input(), b.inputCost(), b.output(), b.method().name());
    }

    @Override public void complete(UUID batch, long tick) {
        if (db().update("UPDATE p01_batch SET completed=? WHERE id=? AND completed IS NULL AND due<=?",
                tick, batch.toString(), tick) != 1) throw new IllegalStateException("Batch not due or already completed");
    }

    @Override public List<Share> shares(UUID company) {
        return db().query("SELECT owner,units,paid_in,dividends,basis,realized FROM p01_share WHERE company=? ORDER BY sequence",
                r -> new Share(UUID.fromString(r.getString(1)), r.getLong(2), r.getLong(3), r.getLong(4), r.getLong(5), r.getLong(6)), company.toString());
    }

    @Override public void issue(Execution tx, UUID company, Share share) {
        db().update("""
                INSERT INTO p01_share VALUES (?,?,?,?,0,?,?,?,0)
                ON CONFLICT(company,owner) DO UPDATE SET units=units+excluded.units,
                paid_in=paid_in+excluded.paid_in,basis=basis+excluded.basis
                """, company.toString(), share.owner().toString(), share.units(), share.capital(),
                tx.at().tick(), tx.sequence(), share.basis());
    }

    @Override public void position(Execution tx, UUID firm, Share p) {
        db().update("""
                INSERT INTO p01_share VALUES (?,?,?,0,0,?,?,?,?)
                ON CONFLICT(company,owner) DO UPDATE SET units=excluded.units,
                basis=excluded.basis,realized=excluded.realized
                """, firm.toString(), p.owner().toString(), p.units(), tx.at().tick(), tx.sequence(), p.basis(), p.realized());
    }

    @Override public void distribute(UUID company, UUID owner, long amount) {
        if (db().update("UPDATE p01_share SET dividends=dividends+? WHERE company=? AND owner=?",
                amount, company.toString(), owner.toString()) != 1) throw new IllegalStateException("Missing shareholding");
    }

    @Override public List<Machine> machines() {
        return db().query("""
                SELECT m.*,c.sector FROM p06_machine m JOIN p01_company c ON m.company=c.number WHERE NOT EXISTS (SELECT 1 FROM p12_retired WHERE machine=m.id) ORDER BY m.id
                """, r -> new Machine(r.getInt(1), r.getInt(2), r.getString(3) == null ? null :
                Site.parse(r.getString(3), Sector.valueOf(r.getString("sector"))), r.getLong(4),
                r.getInt(5), r.getInt(6), r.getInt(7), r.getBoolean(8)));
    }

    @Override public void save(Machine m) {
        db().update("""
                INSERT INTO p06_machine VALUES (?,?,?,?,?,?,?,?)
                ON CONFLICT(id) DO UPDATE SET site=excluded.site,idle=excluded.idle,
                health=excluded.health,credit=excluded.credit,working=excluded.working
                """, m.id(), m.company(), m.site() == null ? null : m.site().key(), m.cost(),
                m.idle(), m.health(), m.credit(), m.working() ? 1 : 0);
    }

    @Override public List<Sale> history(int district, String good, int limit) {
        return db().query("""
                SELECT s.at_tick,o.price/o.quantity,o.quantity FROM m1_settlement s
                JOIN m1_trade_offer o ON o.id=s.offer JOIN p01_company f ON f.actor=o.seller
                WHERE f.district=? AND o.good=? ORDER BY s.rowid DESC LIMIT ?
                """, r -> new Sale(r.getLong(1), r.getLong(2), r.getLong(3)), district, good, limit);
    }

    @Override public long extracted(int district, Sector sector) {
        return db().query("""
                SELECT coalesce(sum(output_units),0) FROM p01_batch b JOIN p01_company f ON b.company=f.actor
                WHERE f.district=? AND f.sector=?
                """, r -> r.getLong(1), district, sector.name()).getFirst();
    }

    @Override public int grants() { return publicReceipts("SCENARIO_GRANT"); }
    @Override public int publicKits() { return publicReceipts("EQUIPMENT"); }

    private int publicReceipts(String kind) {
        return db().query("SELECT count(*) FROM m1_money_entry WHERE kind=? AND total>previous_total",
                r -> r.getInt(1), kind).getFirst();
    }

    @Override public List<Local> locals() {
        return db().query("SELECT * FROM p06_local ORDER BY district", r -> new Local(r.getInt(1),
                UUID.fromString(r.getString(2)), r.getLong(3), r.getLong(4), r.getLong(5)));
    }

    @Override public void save(Local l) {
        db().update("""
                INSERT INTO p06_local VALUES(?,?,?,?,?) ON CONFLICT(district) DO UPDATE SET
                income=excluded.income,purchased=excluded.purchased,spending=excluded.spending
                """, l.district(), l.residents().toString(), l.income(), l.purchased(), l.spending());
    }

    @Override public List<Shipment> cargo() {
        return db().query("SELECT * FROM p06_shipment WHERE arrived IS NULL ORDER BY due,id",
                r -> new Shipment(UUID.fromString(r.getString(1)), r.getInt(2), r.getString(3),
                        r.getLong(4), r.getLong(5), r.getLong(6)));
    }

    @Override public void ship(Shipment s) {
        db().update("INSERT INTO p06_shipment VALUES(?,?,?,?,?,?,NULL)", s.id().toString(),
                s.buyer(), s.good(), s.quantity(), s.landed(), s.due());
    }

    @Override public void deliver(UUID id, long tick) {
        if (db().update("UPDATE p06_shipment SET arrived=? WHERE id=? AND arrived IS NULL", tick,
                id.toString()) != 1) throw new IllegalStateException("Already delivered");
    }

    @Override public List<Order> book(UUID firm) {
        return db().query("""
                SELECT id,owner,bid,price,remaining,hold FROM p06_orders WHERE company=? AND remaining>0
                ORDER BY bid DESC, CASE bid WHEN 1 THEN -price ELSE price END,id
                """, r -> new Order(r.getLong(1), firm, UUID.fromString(r.getString(2)), r.getBoolean(3),
                r.getLong(4), r.getLong(5), UUID.fromString(r.getString(6))), firm.toString());
    }

    @Override public void place(Order o, long tick) {
        db().update("INSERT INTO p06_orders VALUES(?,?,?,?,?,?,?,?,?)", o.id(), o.firm().toString(),
                o.owner().toString(), o.bid() ? 1 : 0, o.price(), o.remaining(), o.remaining(), o.hold().toString(), tick);
    }

    @Override public void reduce(Order o, long amount) {
        if (db().update("UPDATE p06_orders SET remaining=remaining-? WHERE id=? AND remaining>=?",
                amount, o.id(), amount) != 1) throw new IllegalStateException("Order already used");
    }

    @Override public void fill(Fill f) {
        db().update("INSERT INTO p06_fills VALUES(NULL,?,?,?,?,?,?,?,?)", f.firm().toString(),
                f.buyer().toString(), f.seller().toString(), f.units(), f.price(), f.bid(), f.ask(), f.tick());
    }

    @Override public List<Fill> fills(UUID firm) {
        return db().query("SELECT * FROM p06_fills WHERE company=? ORDER BY id DESC LIMIT ?",
                r -> new Fill(firm, UUID.fromString(r.getString(3)), UUID.fromString(r.getString(4)),
                        r.getLong(5), r.getLong(6), r.getLong(7), r.getLong(8), r.getLong(9)),
                firm.toString(), com.bbmurloc.victoriaeconomics.prototype.Scenario.CHART);
    }

    @Override public void observe(int company, long tick, Operations x) {
        db().update("""
                INSERT INTO p12_operations VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)
                ON CONFLICT(company,day) DO UPDATE SET
                made=made+excluded.made,
                sold=sold+excluded.sold,
                cost=cost+excluded.cost,
                revenue=revenue+excluded.revenue,
                margin=margin+excluded.margin,
                flow=flow+excluded.flow,
                used=used+excluded.used,
                installed=installed+excluded.installed,
                change=change+excluded.change,
                wages=wages+excluded.wages,
                loss=loss+excluded.loss
                """, company, Operations.day(tick), x.made(), x.sold(), x.cost(), x.revenue(), x.margin(),
                x.cashFlow(), x.used(), x.installed(), x.change(), x.wages(), x.loss());
    }

    @Override public Operations operations(int company, long day) {
        return db().query("""
                SELECT sum(made),sum(sold),sum(cost),sum(revenue),sum(margin),sum(flow),
                       sum(used),sum(installed),sum(change),sum(wages),sum(loss)
                FROM p12_operations WHERE company=? AND (?=-1 OR day=?)
                """, r -> new Operations(r.getLong(1),r.getLong(2),r.getLong(3),r.getLong(4),r.getLong(5),
                r.getLong(6),r.getLong(7),r.getLong(8),r.getLong(9),r.getLong(10),r.getLong(11)), company, day, day).getFirst();
    }


    @Override public void consume(Demand x) {
        db().update("INSERT INTO p12_demand VALUES (?,?,?,?,?,?,?)", x.tick(), x.district(), x.tier().name(),
                x.need(), x.bought(), x.spent(), x.budget());
    }

    @Override public List<Demand> demand(long tick) {
        return db().query("SELECT * FROM p12_demand WHERE tick=? ORDER BY district,tier",
                r -> new Demand(r.getInt(2), tick, com.bbmurloc.victoriaeconomics.prototype.Scenario.Tier.valueOf(r.getString(3)),
                        r.getLong(4), r.getLong(5), r.getLong(6), r.getLong(7)), tick);
    }


    @Override public int nextMachine() {
        return db().query("SELECT coalesce(max(id),0)+1 FROM p06_machine", r -> r.getInt(1)).getFirst();
    }

    @Override public void retire(int machine, long tick, UUID executor) {
        db().update("INSERT INTO p12_retired VALUES (?,?,?)", machine, tick, executor.toString());
    }

    @Override public void abort(UUID batch) {
        if (db().update("UPDATE p01_batch SET aborted=1 WHERE id=? AND completed IS NOT NULL AND aborted=0",
                batch.toString()) != 1) throw new IllegalStateException("Batch termination conflict");
    }


    @Override public long arrival(int machine) {
        return db().query("SELECT coalesce(max(due),0) FROM p12_moves WHERE machine=?", r -> r.getLong(1), machine).getFirst();
    }

    @Override public void move(int machine, int source, int destination, long tick, long due, UUID basis) {
        if (db().update("UPDATE p06_machine SET company=? WHERE id=? AND company=? AND site IS NULL AND working=0",
                destination, machine, source) != 1) throw new IllegalStateException("Stale machinery");
        db().update("INSERT INTO p12_moves VALUES (?,?,?,?,?,?)", machine, source, destination, tick, due, basis.toString());
    }

    @Override public long sales(int district, String good, long since) {
        return db().query("""
                SELECT coalesce(sum(o.quantity),0) FROM m1_settlement s JOIN m1_trade_offer o ON o.id=s.offer
                JOIN p01_company f ON f.actor=o.seller WHERE s.at_tick>=? AND f.district=? AND o.good=?
                """, r -> r.getLong(1), since, district, good).getFirst();
    }


    @Override public Rates rates(int district) {
        long base = com.bbmurloc.victoriaeconomics.prototype.Scenario.REGIONS.get(district).initialWage();
        return db().query("SELECT * FROM p16_labour WHERE district=?", r -> new Rates(r.getLong(2),
                r.getLong(3),r.getLong(4),r.getLong(5),r.getLong(6)),district).stream()
                .findFirst().orElse(new Rates(0,base,0,0,base));
    }
    @Override public void rates(int district, Rates x) {
        db().update("INSERT OR REPLACE INTO p16_labour VALUES(?,?,?,?,?,?)",district,x.day(),x.base(),
                x.commercial(),x.local(),x.anchor());
    }
    @Override public Sample sample(int district, long start, long end, boolean local) {
        return db().query("""
                SELECT sum(payroll),sum(workers) FROM p01_batch b JOIN p01_company f ON f.actor=b.company
                WHERE completed>=? AND completed<? AND district=? AND (number>=91)=?
                """, r -> new Sample(r.getLong(1),r.getLong(2)), start,end,district,local ? 1 : 0).getFirst();
    }

}
