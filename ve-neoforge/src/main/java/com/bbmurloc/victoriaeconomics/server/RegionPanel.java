package com.bbmurloc.victoriaeconomics.server;

import com.bbmurloc.victoriaeconomics.prototype.Prototype;
import com.bbmurloc.victoriaeconomics.prototype.PrototypeRepository.Company;
import com.bbmurloc.victoriaeconomics.time.EconomicCalendar;
import static com.bbmurloc.victoriaeconomics.prototype.Prototype.coins;
import static com.bbmurloc.victoriaeconomics.prototype.Scenario.*;

/** Only standing offers, public terms, anonymous household statistics and executed trades. */
final class RegionPanel {
    private RegionPanel() {}

    static void append(StringBuilder out, Prototype game, Company firm, long now, boolean internal) {
        if (internal) row(out, firm.policy.imports() ? "IMPORT" : "LOCAL", "#" + firm.number);
        var companies = game.companies();
        var demand = game.demand();
        long since = Math.max(0, now - EconomicCalendar.DEFAULT.dayLength() + 1);
        for (var stats : game.indicators()) {
            var local = stats.local();
            int id = local.district();
            var area = REGIONS.get(id);
            int hops = distance(firm.district, id);
            row(out, "zone" + id, "────────");
            var rates = game.rates(id);
            int residentJobs = game.localEmployment(id);
            row(out,"population",area.population() + " / " + area.workers());
            row(out,"jobSplit",(stats.employed()-residentJobs) + " / " + residentJobs + " / " + (area.workers()-stats.employed()));
            row(out,"paidMean",mean(rates.commercial()) + " / " + mean(rates.local()));
            row(out,"anchor", coins(rates.anchor()));
            row(out,"residentIds","#" + (LOCAL_START+2*id) + " / #" + (LOCAL_START+2*id+1));
            row(out, "wealth", coins(stats.savings()));
            row(out, "houseFlow", coins(local.income()) + " / " + coins(local.spending()));
            demand.stream().filter(x -> x.district()==id && x.tier()==Tier.BASIC).findFirst().ifPresent(x ->
                    row(out,"window",coins(x.budget()) + " / " + coins(x.budget()-local.spending())));
            row(out, "payIndex", coins(game.rates(id).base()));
            row(out, "labourCost", coins((internal ? firm.workers() : firm.sector.workers) * game.rates(id).base()));
            row(out, "resources", area.wheat() + " / " + stats.ore() + " / " + stats.coal());
            row(out, "delivery", coins((hops==0?0:1) * FREIGHT) + " / " + (hops==0?0:PERIOD));
            row(out, "moveFee", coins(hops * FREIGHT * MACHINE_LOAD));
            for (var d : demand) if (d.district() == id)
                row(out, d.tier().name(), d.bought() + " / " + d.need() + " · " + d.fulfillment() + " · " + coins(d.spent()));
            for (var sector : Sector.values()) {
                long low = Long.MAX_VALUE, quantity = 0;
                for (var f : companies) if (f.district == id && f.sector == sector) {
                    long stock = game.available(f, sector.good);
                    if (stock > 0) low = Math.min(low, f.plan().quote());
                    quantity += stock;
                }
                var trades = game.history(id, sector.good, 1);
                String price = trades.isEmpty() ? "—" : coins(trades.getFirst().price());
                row(out, sector.good, (quantity == 0 ? "—" : coins(low)) + " ×" + quantity
                        + " / " + price + " ×" + game.sales(id, sector.good, since));
            }
        }
    }

    private static void row(StringBuilder out, String label, String value) {
        out.append("\nregions|").append(label).append("|").append(value);
    }

    private static String mean(long rate) { return rate == 0 ? "—" : coins(rate); }

}
