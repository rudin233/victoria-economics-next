package com.bbmurloc.victoriaeconomics.persistence.sqlite;

import com.bbmurloc.victoriaeconomics.inventory.Inventory;
import com.bbmurloc.victoriaeconomics.item.ItemTransfers;
import com.bbmurloc.victoriaeconomics.item.ItemTransfers.*;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static com.bbmurloc.victoriaeconomics.persistence.sqlite.M1LedgerTest.*;
import static org.assertj.core.api.Assertions.*;

class M1ItemTest {
    @TempDir Path dir;

    @Test
    void isolatedWorldEvidenceRecoveryAndReleasePreserveStockExactlyOnceAcrossDbRestart() throws Exception {
        Path path=dir.resolve("item.sqlite");
        UUID ledger=id(), depositId;
        Plan deposit;
        try (var db=SqliteDatabase.open(path); var runtime=runtime(db)) {
            var system=new M1SettlementTest.Services(db);
            var f=get(runtime.submit(system::prepare)).result();
            var items=new ItemTransfers(ledger,system.actors,system.inventory,system.goods,new SqliteItemTransfers(db));
            deposit=new Plan(ledger,f.sellerPlayer(),f.stock(),Direction.DEPOSIT,0,8,
                    "32","24",system.goods.fingerprint(),"a".repeat(64));
            UUID request=id();
            depositId=get(runtime.submit(tx -> items.prepare(tx,deposit,request))).result().id();
            assertThat(get(runtime.submit(tx -> items.prepare(tx,deposit,request))).result().id()).isEqualTo(depositId);
            assertThatThrownBy(() -> get(runtime.submit(tx -> items.prepare(tx,deposit,id())))).hasCauseInstanceOf(IllegalArgumentException.class);
            assertThat(get(runtime.submit(tx -> items.authorizeWorld(tx,depositId))).result().state()).isEqualTo(State.WORLD_AUTHORIZED);
            assertThat(get(runtime.submit(tx -> items.observe(tx, proof(deposit,depositId,"???",Evidence.UNKNOWN,null)))).result().state())
                    .isEqualTo(State.QUARANTINED);
            assertThat(get(runtime.submit(tx -> system.inventory.position(deposit.key()))).result().total()).isEqualTo(20);
        }
        try (var db=SqliteDatabase.open(path); var runtime=runtime(db)) {
            var system=new M1SettlementTest.Services(db);
            var items=new ItemTransfers(ledger,system.actors,system.inventory,system.goods,new SqliteItemTransfers(db));
            assertThat(get(runtime.submit(tx -> items.observe(tx,proof(deposit,depositId,deposit.after(),Evidence.APPLIED,null))))
                    .result().state()).isEqualTo(State.WORLD_DURABLE);
            get(runtime.submit(tx -> items.finalizeStock(tx,depositId)));
            get(runtime.submit(tx -> items.finalizeStock(tx,depositId)));
            assertThat(get(runtime.submit(tx -> system.inventory.position(deposit.key()))).result().total()).isEqualTo(28);
            assertThat(get(runtime.submit(tx -> items.observe(tx,proof(deposit,depositId,deposit.after(),Evidence.APPLIED,null))))
                    .result().state()).isEqualTo(State.FINALIZED);
            var unrelatedReceipt = new Proof(deposit.ledger(), deposit.player(), depositId, deposit.hash(), deposit.after(),
                    "another-snapshot", Evidence.APPLIED, null);
            assertThatThrownBy(() -> get(runtime.submit(tx -> items.observe(tx, unrelatedReceipt))))
                    .hasCauseInstanceOf(IllegalArgumentException.class);
            assertThat(get(runtime.submit(tx -> items.observe(tx,proof(deposit,depositId,"later-slot-value",Evidence.RELEASED,State.FINALIZED))))
                    .result().state()).isEqualTo(State.CLOSED);
            var staleRelease = new Proof(deposit.ledger(), deposit.player(), depositId, deposit.hash(), "later",
                    "another-release", Evidence.RELEASED, State.FINALIZED);
            assertThatThrownBy(() -> get(runtime.submit(tx -> items.observe(tx, staleRelease))))
                    .hasCauseInstanceOf(IllegalArgumentException.class);

            var withdrawal=new Plan(ledger,deposit.player(),deposit.key(),Direction.WITHDRAW,5,6,
                    "empty","six",system.goods.fingerprint(),"b".repeat(64));
            UUID withdrawId=get(runtime.submit(tx -> items.prepare(tx,withdrawal,id()))).result().id();
            get(runtime.submit(tx -> items.authorizeWorld(tx,withdrawId)));
            get(runtime.submit(tx -> items.observe(tx,proof(withdrawal,withdrawId,withdrawal.after(),Evidence.APPLIED,null))));
            get(runtime.submit(tx -> items.finalizeStock(tx,withdrawId)));
            assertThat(get(runtime.submit(tx -> system.inventory.position(deposit.key()))).result().total()).isEqualTo(22);
            get(runtime.submit(tx -> items.observe(tx,proof(withdrawal,withdrawId,"new-slot-value",Evidence.RELEASED,State.FINALIZED))));
            UUID cancelId=get(runtime.submit(tx -> items.prepare(tx,withdrawal,id()))).result().id();
            get(runtime.submit(tx -> items.authorizeWorld(tx,cancelId)));
            assertThat(get(runtime.submit(tx -> items.observe(tx,proof(withdrawal,cancelId,withdrawal.before(),
                    Evidence.FENCED_NOT_APPLIED,null)))).result().state()).isEqualTo(State.ABORTED);
            Inventory.Position end=get(runtime.submit(tx -> system.inventory.position(deposit.key()))).result();
            assertThat(end.total()).isEqualTo(22);
            assertThat(end.reserved()).isEqualTo(10);
        }
    }

    @Test
    void globalCapacityAccountsForAnOutstandingClaim() throws Exception {
        UUID ledger=id();
        try (var db=SqliteDatabase.open(dir.resolve("capacity.sqlite")); var runtime=runtime(db)) {
            var system=new M1SettlementTest.Services(db);
            var f=get(runtime.submit(system::prepare)).result();
            get(runtime.submit(tx -> {
                system.invStore.change(tx,system.inventory.position(f.stock()),
                        new Inventory.Position(f.stock(),Long.MAX_VALUE-1,10),"TEST_FIXTURE",id());
                return null;
            }));
            var items=new ItemTransfers(ledger,system.actors,system.inventory,system.goods,new SqliteItemTransfers(db));
            var p=new Plan(ledger,f.sellerPlayer(),f.stock(),Direction.DEPOSIT,0,1,"one","empty",system.goods.fingerprint(),"c".repeat(64));
            var op=get(runtime.submit(tx -> items.prepare(tx,p,id()))).result();
            var key=new Inventory.Key(f.buyer(),f.stock().location(),f.stock().good());
            var competing=new Plan(ledger,f.buyerPlayer(),key,Direction.DEPOSIT,0,1,"one","empty",system.goods.fingerprint(),"d".repeat(64));
            assertThatThrownBy(() -> get(runtime.submit(tx -> items.prepare(tx,competing,id())))).hasCauseInstanceOf(ArithmeticException.class);
            get(runtime.submit(tx -> items.cancelPrepared(tx,op.id(),f.sellerPlayer())));
            get(runtime.submit(tx -> items.prepare(tx,competing,id())));
        }
    }

    private static Proof proof(Plan plan,UUID operation,String fingerprint,Evidence kind,State outcome) {
        return new Proof(plan.ledger(),plan.player(),operation,plan.hash(),fingerprint,"fixture-persisted-version",kind,outcome);
    }
}
