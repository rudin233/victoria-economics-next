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
        boolean control = args.length == 2 && args[1].equals("control");
        try (var w = fixture.new World();
             var csv = Files.newBufferedWriter(fixture.dir.resolve("days.csv"));
             var companies = Files.newBufferedWriter(fixture.dir.resolve("firms.csv"))) {
            csv.write("day,public,personal,enterprise,households,plain,east,west,wages,consumption,dividends,freight,shipped,breadStock,wheatStock,coalStock,total,moneyOK,stockOK\n");
            companies.write("day,firm,region,cash,output,sold,stock,profit,fixedCost,health,starts,installed,utilization,capital,quote,employed,base,rate,operatingCash,inputsConsumed\n");
            w.live();
            int days = control ? 15 : 180;
            for (int day = 0; day <= days; day++) {
                if (!control && day == 1) {
                    w.act(BAKERY, RAISE, 0);
                    w.call(tx -> w.game.act(tx, bob, 2, INVEST, 0, UUID.randomUUID()));
                    w.act(FARM, START, 0);
                    w.act(BAKERY, START, 0);
                    w.act(BAKERY, PRICE, 190);
                    for (int i=0; i<2; i++) {
                        int f = fixture.startLine(w, FARM, new Site(10*i,65,0,FARM));
                        for (int line=1; line<4; line++) {
                            Site site = new Site(10*i+line,65,0,FARM);
                            w.sites.add(site);
                            String receipt = w.call(tx -> w.game.equipment(tx,bob,f,KIT,0,null,UUID.randomUUID()));
                            w.call(tx -> w.game.equipment(tx,bob,f,INSTALL,Integer.parseInt(receipt.substring(1)),site,UUID.randomUUID()));
                        }
                    }
                    w.call(tx -> w.game.wage(tx,bob,4,5,UUID.randomUUID()));
                    w.tick(PERIOD);
                    w.call(tx -> w.game.wage(tx,bob,4,3,UUID.randomUUID()));
                    w.tick(4*PERIOD);
                    act(w,3,STOP,0);
                    act(w,4,STOP,0);
                    w.tick(DAY - 5*PERIOD);
                } else if (day > 0) {
                    if (!control && day == 2) {
                        if (w.firm(BAKERY).distributable() >= 30) w.act(BAKERY,DIVIDEND,1);
                        w.act(BAKERY,PRICE,MAX_QUOTE);
                    }
                    if (!control && day == 3) {
                        w.act(BAKERY,PRICE,185);
                        w.act(FARM,PRICE,60);
                    }
                    if (!control && day == 4) {
                        w.act(FARM,STOP,0);
                        w.act(BAKERY,STOP,0);
                    }
                    w.tick(DAY);
                } else w.reconcile();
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
                    long net = db.query("SELECT sum(total) FROM m1_account", r -> r.getLong(1)).getFirst();
                    if (net != supply()) throw new AssertionError("Unbalanced sectors");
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
                                +fixed+","+health+","+op.used()+","+op.installed()+","+op.utilization()+","+capital+","+f.plan().quote()+","
                                +new SqlitePrototype(w.db).active(f.actor).map(x -> x.workers()).orElse(0)+","
                                +w.game.rates(f.district).base()+","+w.game.rate(f)+","+op.cashFlow()+","
                                +db.query("SELECT sum(input_units) FROM p01_batch WHERE company=?",r -> r.getLong(1),f.actor.toString()).getFirst()+"\n");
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

}
