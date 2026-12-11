package com.bbmurloc.victoriaeconomics.persistence.sqlite;

import com.bbmurloc.victoriaeconomics.accounting.Accounting;
import com.bbmurloc.victoriaeconomics.actor.ActorService.Kind;
import com.bbmurloc.victoriaeconomics.actor.ActorService.SystemUse;
import com.bbmurloc.victoriaeconomics.inventory.Inventory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** Offline test tool. It has no game bindings and writes only into a newly created fixture directory. */
public final class M1AcceptanceFixture {
    private M1AcceptanceFixture() {}

    public static void main(String[] args) throws Exception {
        UUID sellerPlayer = player(args[1]);
        UUID buyerPlayer = player(args[2]);
        if (sellerPlayer.equals(buyerPlayer)) {
            throw new IllegalArgumentException("Acceptance requires two different authenticated account UUIDs");
        }
        Path root = Files.createDirectories(Path.of(args[0]).toAbsolutePath().normalize());
        Path directory = Files.createTempDirectory(root, "fixture-");
        try (var database = SqliteDatabase.open(directory.resolve("fixture-source.sqlite"))) {
            var services = new M1SettlementTest.Services(database);
            try (var runtime = M1LedgerTest.runtime(database)) {
                var actors = runtime.submit(tx -> {
                    new SqliteGoods(database).initialize(services.goods);
                    var custodian = services.actors.register(tx, SystemUse.REGISTRATION, Kind.PUBLIC_INSTITUTION,
                            "m1/public-depot", "Approved M1 public depot",
                            UUID.nameUUIDFromBytes("m1/public-depot".getBytes(StandardCharsets.UTF_8)));
                    var depot = services.inventory.initialize(custodian.id());
                    var seller = services.actors.personal(tx, sellerPlayer, UUID.randomUUID());
                    var buyer = services.actors.personal(tx, buyerPlayer, UUID.randomUUID());
                    services.funds.open(tx, sellerPlayer, seller.id(), UUID.randomUUID());
                    services.funds.open(tx, buyerPlayer, buyer.id(), UUID.randomUUID());
                    services.funds.bootstrap(tx, new Accounting.Bootstrap("m1-acceptance-fixture",
                            "m1/acceptance-treasury", 50_000));
                    var treasury = services.actors.register(tx, SystemUse.REGISTRATION, Kind.PUBLIC_INSTITUTION,
                            "m1/acceptance-treasury", "disposable acceptance fixture", UUID.randomUUID());
                    UUID allocation = UUID.randomUUID();
                    services.funds.reserveTrade(tx, treasury.id(), allocation, 50_000);
                    services.funds.consumeTrade(tx, treasury.id(), buyer.id(), allocation, 50_000);
                    var key = new Inventory.Key(seller.id(), depot.id(), "ve:iron_ingot");
                    services.invStore.change(tx, services.inventory.position(key),
                            new Inventory.Position(key, 20, 0), "ACCEPTANCE_FIXTURE", UUID.randomUUID());
                    if (!services.funds.reconciled() || !services.inventory.reconciled()) {
                        throw new IllegalStateException("Acceptance fixture failed reconciliation");
                    }
                    return "Seller Actor " + seller.id() + "\nBuyer Actor " + buyer.id();
                }).get(20, TimeUnit.SECONDS);
                System.out.println(actors.result());
            }
            var snapshot = database.backup(directory.resolve("ve-economy.sqlite")).get(20, TimeUnit.SECONDS);
            System.out.println("Copy only this verified snapshot into an unused acceptance world: " + snapshot);
        }
    }

    private static UUID player(String input) {
        if (!input.matches("[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")) {
            throw new IllegalArgumentException("Supply both player UUIDs via veAcceptanceSeller and veAcceptanceBuyer");
        }
        return UUID.fromString(input);
    }
}
