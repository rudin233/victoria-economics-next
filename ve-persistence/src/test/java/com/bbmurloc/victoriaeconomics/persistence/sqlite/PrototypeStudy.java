package com.bbmurloc.victoriaeconomics.persistence.sqlite;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import com.bbmurloc.victoriaeconomics.prototype.PrototypeRepository.Site;
import com.bbmurloc.victoriaeconomics.prototype.Governance.Motion;
import com.bbmurloc.victoriaeconomics.prototype.Prototype.Action;
import com.bbmurloc.victoriaeconomics.time.EconomicCalendar;
import static com.bbmurloc.victoriaeconomics.prototype.Prototype.Action.*;
import static com.bbmurloc.victoriaeconomics.prototype.Prototype.Plant.*;
import static com.bbmurloc.victoriaeconomics.prototype.Exchange.Command.*;
import static com.bbmurloc.victoriaeconomics.prototype.Scenario.*;
import static com.bbmurloc.victoriaeconomics.prototype.Scenario.Sector.*;

/** Real Manual Driver world. Only player decisions and observations are scripted. */
public final class PrototypeStudy {
    private static final long DAY = EconomicCalendar.DEFAULT.dayLength();

    public static void main(String[] args) throws Exception {
        var root = Files.createDirectories(Path.of(args[0]));
        var fixture = new PrototypeTest();
        fixture.integrated = true;
        fixture.dir = Files.createTempDirectory(root, "study-");
        var alice = fixture.alice;
        var bob = fixture.bob;
        System.out.println(fixture.dir);
        if (args.length == 2 && args[1].equals("control")) {
            control(fixture);
            return;
        }
        try (var w = fixture.new World();
             var csv = Files.newBufferedWriter(fixture.dir.resolve("days.csv"));
             var companies = Files.newBufferedWriter(fixture.dir.resolve("firms.csv"))) {
            csv.write("day,public,personal,enterprise,households,plain,east,west,wages,consumption,dividends,freight,shipped,breadStock,wheatStock,coalStock,total,moneyOK,stockOK\n");
            companies.write("day,firm,region,cash,output,sold,stock,profit,fixedCost,health,starts,installed,utilization,capital,quote\n");
            w.init();
            w.act(BAKERY, RAISE, 0);
            w.call(tx -> w.game.act(tx, bob, 2, INVEST, 0, UUID.randomUUID()));
            w.trade(alice, LIST, 0, 0);
            w.act(FARM, START, 0);
            w.act(BAKERY, START, 0);
            w.tick(2 * PERIOD);
            w.act(BAKERY, STOP, 0);
            w.tick(PERIOD);
            w.act(BAKERY, DIVIDEND, 10);
            w.trade(alice, ASK, 6, 900);
            w.trade(bob, BID, 6, 900);
            w.call(tx -> w.game.govern(tx, bob, 2, Motion.APPOINT, 0, bob, UUID.randomUUID()));
            act(w, 2, START, 0);
            fixture.startLine(w, FARM, new Site(15,65,0,FARM));
            fixture.startLine(w, BAKERY, new Site(20,65,0,BAKERY));
            fixture.startLine(w, BAKERY, new Site(200,65,0,BAKERY));
            fixture.startLine(w, PIT, new Site(-200,65,0,PIT));
            act(w, 5, PRICE, 290);
            act(w, 4, RAISE, 0);
            w.call(tx -> w.game.act(tx, alice, 4, INVEST, 0, UUID.randomUUID()));
            var extra = new Site(22,65,0,BAKERY);
            w.sites.add(extra);
            w.call(tx -> w.game.equipment(tx, bob, 4, KIT, 0, null, UUID.randomUUID()));
            w.call(tx -> w.game.equipment(tx, bob, 4, INSTALL, 5, extra, UUID.randomUUID()));
            w.tick(8 * PERIOD);
            var surplus = w.call(tx -> w.game.report(tx, bob, 4));
            int units = (int) Math.min(30, surplus.bread());
            if (units <= 0) throw new AssertionError("No exportable bread");
            w.call(tx -> w.game.order(tx, bob, 5, 4, units, 263, UUID.randomUUID()));
            w.tick(3 * PERIOD);
            act(w, 4, PRICE, 185);
            w.tick(5 * PERIOD);
            act(w, 4, PRICE, 260);
            w.act(FARM, PRICE, 60);
            act(w, 3, PRICE, 60);
            act(w, 2, LIMIT, 60);
            w.tick(DAY - 19L * PERIOD);
            for (int day = 1; day <= 180; day++) {
                if (day == 2) {
                    w.act(FARM, PRICE, 40);
                    act(w, 3, PRICE, 40);
                    act(w, 4, STOP, 0);
                    act(w, 5, STOP, 0);
                }
                if (day > 1) w.tick(DAY);
                // World.tick has reconciled the M1 ledgers and every enterprise at this boundary.
                int index = day;
                var rows = w.call(tx -> {
                    var db = w.db.currentWrite();
                    String totals = db.query("""
                            SELECT sum(CASE kind WHEN 'PUBLIC_INSTITUTION' THEN total ELSE 0 END),
                              sum(CASE kind WHEN 'PERSONAL' THEN total ELSE 0 END),
                              sum(CASE kind WHEN 'ENTERPRISE' THEN total ELSE 0 END),
                              sum(CASE kind WHEN 'POPULATION' THEN total ELSE 0 END)
                            FROM m1_account a JOIN m1_actor b ON b.id=a.actor
                            """, r -> r.getLong(1)+","+r.getLong(2)+","+r.getLong(3)+","+r.getLong(4)).getFirst();
                    var stats = w.game.indicators();
                    long spent = db.query("SELECT sum(spent) FROM p12_demand WHERE tick>? AND tick<=?",
                            r -> r.getLong(1), (index-1)*DAY, index*DAY).getFirst();
                    long shipped = db.query("SELECT sum(quantity) FROM p06_shipment", r -> r.getLong(1)).getFirst();
                    long freight = db.query("SELECT sum(total-previous_total) FROM m1_money_entry WHERE kind='FREIGHT' AND total>previous_total",
                            r -> r.getLong(1)).getFirst();
                    long wages = 0, dividends = 0;
                    var detail = new StringBuilder();
                    for (var f : w.game.companies()) {
                        var op = w.game.operations(f.number, -1);
                        wages += op.wages();
                        dividends += w.game.register(f).stream().mapToLong(x -> x.dividends()).sum();
                        var assets = w.game.machines().stream().filter(m -> m.company() == f.number).toList();
                        long fixed = assets.stream().mapToLong(m -> m.cost()).sum();
                        long health = assets.stream().mapToLong(m -> m.health()).sum();
                        long capital = w.game.register(f).stream().mapToLong(x -> x.capital()).sum();
                        detail.append(index+","+f.number+","+f.district+","+w.funds.account(f.actor).total()+","
                                +op.made()+","+op.sold()+","+w.game.available(f,f.sector.good)+","+op.profit()+","
                                +fixed+","+health+","+op.used()+","+op.installed()+","+op.utilization()+","+capital+","+f.plan().quote()+"\n");
                    }
                    var stocks = new StringBuilder();
                    for (String good : java.util.List.of(BREAD,WHEAT,COAL))
                        stocks.append(",").append(db.query("SELECT sum(total) FROM m1_stock WHERE good=?", r -> r.getLong(1), good).getFirst());
                    return new String[]{index+","+totals+","+stats.get(0).savings()+","+stats.get(2).savings()+","+stats.get(1).savings()
                            +","+wages+","+spent+","+dividends+","+freight+","+shipped+stocks+","+new SqliteAccounting(w.db).supply().total()+",true,true\n",
                            detail.toString()};
                });
                csv.write(rows[0]);
                companies.write(rows[1]);
                csv.flush();
                companies.flush();
                if (day == 1 || day % 15 == 0) System.out.print(rows[0]);
            }
        }
    }

    private static void act(PrototypeTest.World w, int number, Action action, long amount) throws Exception {
        w.call(tx -> w.game.act(tx, w.investor(), number, action, amount, UUID.randomUUID()));
    }

    private static void control(PrototypeTest fixture) throws Exception {
        try (var w = fixture.new World();
             var out = Files.newBufferedWriter(fixture.dir.resolve("control.csv"))) {
            w.init();
            w.act(FARM, PRICE, 30);
            w.act(BAKERY, PRICE, 170);
            w.act(FARM, START, 0);
            w.act(BAKERY, START, 0);
            out.write("day,wheatOutput,breadOutput,breadSold,farmCash,bakeryCash,households,moneyOK,stockOK\n");
            for (int day = 1; day <= 15; day++) {
                w.tick(DAY);
                var farm = w.call(tx -> w.game.operations(1, -1));
                var bakery = w.call(tx -> w.game.operations(2, -1));
                out.write(day+","+farm.made()+","+bakery.made()+","+bakery.sold()+","+w.firm(FARM).cash().total()+","
                        +w.firm(BAKERY).cash().total()+","+w.status().residents()+",true,true\n");
                out.flush();
            }
        }
    }

}
