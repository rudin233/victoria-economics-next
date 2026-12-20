package com.bbmurloc.victoriaeconomics.server;

import com.bbmurloc.victoriaeconomics.accounting.Accounting;
import com.bbmurloc.victoriaeconomics.actor.ActorService;
import com.bbmurloc.victoriaeconomics.goods.GoodsCatalog;
import com.bbmurloc.victoriaeconomics.inventory.Inventory;
import com.bbmurloc.victoriaeconomics.persistence.sqlite.*;
import com.bbmurloc.victoriaeconomics.prototype.Prototype;
import com.bbmurloc.victoriaeconomics.settlement.Settlement;
import com.bbmurloc.victoriaeconomics.time.*;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.*;

class EconomyFormTest {
    @Test void dashboardAndSubmittedFormsUseTheAuthenticatedWriter(@TempDir Path dir) throws Exception {
        try (var db = SqliteDatabase.openPrototype(dir.resolve("form.sqlite"))) {
            var actors = new ActorService(new SqliteActors(db));
            var funds = new Accounting(actors, new SqliteAccounting(db), true);
            var goods = GoodsCatalog.prototype(key -> true);
            var stock = new Inventory(actors, goods, new SqliteInventory(db));
            var trades = new Settlement(actors, funds, stock, goods, new SqliteSettlement(db));
            var game = new Prototype(new SqlitePrototype(db), actors, funds, stock, trades, site -> false);
            var scheduler = new EconomicScheduler(db, new SqliteEconomicTimeStore(db), Map.of(Prototype.CYCLE, game.handler()));
            try (var clock = new EconomicRuntime(scheduler, db::dispatchEconomicPump, EconomicCalendar.DEFAULT,
                    new EconomicRuntime.Options(16, 8, 0, 60000, 10000, 5000), () -> 0)) {
                clock.ready().get(10, TimeUnit.SECONDS);
                UUID player = UUID.randomUUID(), founder = UUID.randomUUID();
                clock.submit(tx -> {
                    new SqliteGoods(db).initialize(goods);
                    var depot = actors.register(tx, ActorService.SystemUse.REGISTRATION, ActorService.Kind.PUBLIC_INSTITUTION,
                            "m1/public-depot", "Public depot", UUID.randomUUID());
                    stock.initialize(depot.id());
                    return game.initialize(tx, founder, true);
                }).get(10, TimeUnit.SECONDS);
                String request = "FARM|1|0.40|20|River|" + UUID.randomUUID();
                for (int i = 0; i < 2; i++) {
                    String result = clock.submit(tx -> EconomyForm.apply(game, tx, player, request, null, 2, null))
                            .get(10, TimeUnit.SECONDS).result();
                    assertThat(EconomyForm.success(result)).startsWith("ok|\n*|FARM|#3 River\n")
                            .contains("overview|wallet|800.00", "equity|units|20 / 20", "equity|last|—", "*|district|2 · 2")
                            .doesNotContain("equity|chart|");
                    for (String row : result.lines().toList()) assertThat(row.split("\\|", -1)).hasSize(3);
                }
                String publicView = clock.submit(tx -> EconomyForm.apply(game, tx, founder,
                        "refresh|3|0.40|1|River|" + UUID.randomUUID(), null, 2, null))
                        .get(10, TimeUnit.SECONDS).result();
                assertThat(publicView).contains("goods|FARM|", "regions|zone0|", "regions|zone1|", "regions|zone2|", "regions|ve:wheat|— ×0 / — ×0").doesNotContain("finance|", "company|", "policy|", "equity|holder|");
                String readOnly = clock.submit(tx -> EconomyForm.apply(game, tx, founder,
                        "refresh|91|0|1|x|" + UUID.randomUUID(), null, 0, null)).get(10,TimeUnit.SECONDS).result();
                assertThat(readOnly).contains("*|resident|100%", "*|efficiency|50%").doesNotContain("equity|","policy|");
                for (String invalid : java.util.List.of("TOP|91","WAGE|3","MINIMUM|3","RAISE|91"))
                    assertThatThrownBy(() -> clock.submit(tx -> EconomyForm.apply(game, tx, founder,
                            invalid+"|55|999|x|" + UUID.randomUUID(), null,0,null)).get(10,TimeUnit.SECONDS))
                            .hasCauseInstanceOf(IllegalArgumentException.class);
                String strategy = clock.submit(tx -> EconomyForm.apply(game, tx, player,
                        "IMPORT|3|0.40|1|River|" + UUID.randomUUID(), null, 2, null))
                        .get(10, TimeUnit.SECONDS).result();
                assertThat(strategy).contains("regions|IMPORT|#3");
                assertThatThrownBy(() -> clock.submit(tx -> EconomyForm.apply(game, tx, founder,
                        "KIT|3|0.40|1|River|" + UUID.randomUUID(), null, 2, null)).get(10, TimeUnit.SECONDS))
                        .hasCauseInstanceOf(IllegalArgumentException.class);
            }
        }
    }
}
