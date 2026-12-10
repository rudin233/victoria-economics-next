package com.bbmurloc.victoriaeconomics.transaction;

import java.util.function.Supplier;

@FunctionalInterface
public interface TransactionRunner {
    /**
     * Runs one atomic operation on the owning execution thread.
     * Returns its result only after commit. Nested transactions are unsupported.
     */
    <T> T inTransaction(Supplier<T> operation);
}
