package com.bbmurloc.victoriaeconomics.persistence.sqlite;

import com.bbmurloc.victoriaeconomics.accounting.Money;
import com.bbmurloc.victoriaeconomics.inventory.Inventory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.Size;

import static com.bbmurloc.victoriaeconomics.persistence.sqlite.M1LedgerTest.*;
import static org.assertj.core.api.Assertions.*;

class M1ConservationTest {
    @Property(tries = 18)
    void mixedOperationsTrackBothAssetsAndReleaseEveryReservation(
            @ForAll @Size(min = 1, max = 18) List<@IntRange(min = 1, max = 80) Integer> steps) throws Exception {
        Path directory = Files.createTempDirectory("ve-conservation-");
        Path file = directory.resolve("ledger.sqlite");
        try (var db = SqliteDatabase.open(file); var runtime = runtime(db)) {
            var services = new M1SettlementTest.Services(db);
            var f = get(runtime.submit(services::prepare)).result();
            get(runtime.submit(tx -> services.settlement.close(tx,f.sellerPlayer(),f.stock().owner(),f.offer(),false,id())));
            long sold = 0;
            long paid = 0;
            var buyerStock = new Inventory.Key(f.buyer(), f.stock().location(), f.stock().good());
            for (int step : steps) {
                int action = (step - 1) % 4;
                long units = Math.min(20 - sold, (step - 1) / 4 + 1);
                if (action == 0) {
                    paid += step;
                } else if (action == 1) {
                    sold += units;
                    paid += units * 100;
                }
                long expectedSold = sold;
                long expectedPaid = paid;
                get(runtime.submit(tx -> {
                    if (action == 0) {
                        services.funds.transfer(tx, f.buyerPlayer(), f.buyer(), f.stock().owner(), step, id());
                    } else if (units > 0) {
                        var offer = services.settlement.offer(tx, f.sellerPlayer(), f.stock().owner(), f.buyer(),
                                f.stock().good(), units, new Money(units * 100), id());
                        assertThat(services.inventory.position(f.stock()).reserved()).isEqualTo(units);
                        switch (action) {
                            case 1 -> services.settlement.accept(tx, f.buyerPlayer(), f.buyer(), offer.id(), id());
                            case 2 -> services.settlement.close(tx, f.sellerPlayer(), f.stock().owner(), offer.id(), false, id());
                            case 3 -> services.settlement.close(tx, f.buyerPlayer(), f.buyer(), offer.id(), true, id());
                            default -> throw new AssertionError(action);
                        }
                    }
                    assertThat(services.inventory.position(f.stock()).total()).isEqualTo(20 - expectedSold);
                    assertThat(services.inventory.position(buyerStock).total()).isEqualTo(expectedSold);
                    assertThat(services.funds.account(f.stock().owner()).total()).isEqualTo(expectedPaid);
                    assertThat(services.funds.account(f.buyer()).total()).isEqualTo(50_000 - expectedPaid);
                    assertThat(services.inventory.position(f.stock()).reserved()).isZero();
                    assertThat(services.funds.account(f.buyer()).reserved()).isZero();
                    assertThat(services.funds.reconciled()).isTrue();
                    assertThat(services.inventory.reconciled()).isTrue();
                    return null;
                }));
            }
        } finally {
            Files.deleteIfExists(file.resolveSibling("ledger.sqlite-wal"));
            Files.deleteIfExists(file.resolveSibling("ledger.sqlite-shm"));
            Files.deleteIfExists(file);
            Files.delete(directory);
        }
    }
}
