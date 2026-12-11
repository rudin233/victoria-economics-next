package com.bbmurloc.victoriaeconomics.item;

import com.bbmurloc.victoriaeconomics.item.ItemTransfers.Delivery;
import com.bbmurloc.victoriaeconomics.item.ItemTransfers.Operation;
import com.bbmurloc.victoriaeconomics.item.ItemTransfers.Request;
import com.bbmurloc.victoriaeconomics.item.ItemTransfers.Slot;
import com.bbmurloc.victoriaeconomics.time.EconomicRuntime;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Function;

/** Moves a newly committed operation between the economic writer and the server thread once. */
public final class PracticalItemConversion {
    private final EconomicRuntime economy;
    private final ItemTransfers transfers;

    public PracticalItemConversion(EconomicRuntime economy, ItemTransfers transfers) {
        this.economy = economy;
        this.transfers = transfers;
    }

    public CompletableFuture<Operation> convert(Request request, Slot before, Executor serverThread,
            Function<Operation, Delivery> applyToWorld) {
        return economy.submit(tx -> transfers.beginPractical(tx, request, before)).thenCompose(receipt -> {
            var start = receipt.result();
            var op = start.operation();
            if (!start.fresh()) return CompletableFuture.completedFuture(op);
            // Include dispatch/finish failures in the diagnostic even if no completion can be written.
            return CompletableFuture.completedFuture(op)
                    .thenCompose(authorized -> CompletableFuture.supplyAsync(() -> applyToWorld.apply(authorized), serverThread))
                    .handle((delivery, failure) -> failure == null ? delivery : Delivery.WORLD_ERROR)
                    .thenCompose(delivery -> economy.submit(tx -> transfers.finishPractical(tx, op.id(), delivery)))
                    .handle((finished, failure) -> {
                        if (failure != null) throw new IncompleteConversion(op.id(), failure);
                        return finished.result();
                    });
        });
    }

    public static final class IncompleteConversion extends RuntimeException {
        private final UUID operation;

        private IncompleteConversion(UUID operation, Throwable cause) {
            super("Conversion " + operation + " requires ledger inspection before any repair", cause);
            this.operation = operation;
        }

        public UUID operation() { return operation; }
    }
}
