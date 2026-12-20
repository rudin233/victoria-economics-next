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
                var board = clock.submit(tx -> EconomyForm.apply(game,tx,player,
                        "R:read|1|1|1|x|" + UUID.randomUUID(),null,0,null)).get().result();
                assertThat(board).doesNotContain("secrets","seed","bag","GRAIN","YIELD","LABOR");
                var client = MultiplayerForm.JSON.fromJson(board.substring(1),MultiplayerForm.Snapshot.class);
                assertThat(client.research().map().tiles()).hasSize(61);
                var dense = new MultiplayerForm.Snapshot(client.me(),client.tick(),client.cash(),
                        java.util.Collections.nCopies(400,new MultiplayerForm.Firm(2,"Bread",com.bbmurloc.victoriaeconomics.prototype.Scenario.Sector.BAKERY,0,true,null)),client.quotes(),client.research(),client.before());
                String packed = MultiplayerForm.encode(dense);
                assertThat(packed).startsWith("!");
                assertThat(MultiplayerForm.decode(packed)).isEqualTo(dense);
                long sale = client.research().auction().sale();
                String sealed = "R:bid:"+sale+":1:0|1|7.91|1|x|"+UUID.randomUUID();
                var response = clock.submit(tx -> EconomyForm.apply(game,tx,player,sealed,null,0,null)).get().result();
                var mine = MultiplayerForm.JSON.fromJson(response.substring(1),MultiplayerForm.Snapshot.class);
                assertThat(mine.research().auction().mine()).containsExactly(791L,0L);
                var other = clock.submit(tx -> EconomyForm.apply(game,tx,founder,
                        "R:read|1|1|1|x|" + UUID.randomUUID(),null,0,null)).get().result();
                assertThat(other).doesNotContain(player.toString(),"hold","amount");
                var theirs = MultiplayerForm.JSON.fromJson(other.substring(1),MultiplayerForm.Snapshot.class);
                assertThat(theirs.research().auction().mine()).containsExactly(0L,0L);
                assertThat(theirs.research().map()).isEqualTo(client.research().map());
                clock.submit(tx -> game.govern(tx,founder,2,
                        com.bbmurloc.victoriaeconomics.prototype.Governance.Motion.APPOINT,0,player,UUID.randomUUID())).get();
                var quote = clock.submit(tx -> EconomyForm.apply(game,tx,founder,
                        "T:sell|1|0.45|60|2|"+UUID.randomUUID(),null,0,null)).get().result();
                var sent = MultiplayerForm.JSON.fromJson(quote.substring(1),MultiplayerForm.Snapshot.class);
                assertThat(sent.quotes().getFirst().quote().total()).isEqualTo(2700);
                var counter = clock.submit(tx -> EconomyForm.apply(game,tx,player,
                        "T:COUNTER:"+sent.quotes().getFirst().quote().id()+":1:"+Long.MAX_VALUE+
                                "|2|0.40|60|x|"+UUID.randomUUID(),null,0,null)).get().result();
                assertThat(MultiplayerForm.JSON.fromJson(counter.substring(1),MultiplayerForm.Snapshot.class)
                        .quotes().getFirst().quote().total()).isEqualTo(2400);
                var privateView = clock.submit(tx -> EconomyForm.apply(game,tx,UUID.randomUUID(),
                        "T:read:"+Long.MAX_VALUE+"|1|1|1|x|"+UUID.randomUUID(),null,0,null)).get().result();
                assertThat(privateView).doesNotContain("proposer","price","stock","grant",founder.toString());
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
