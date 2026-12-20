package com.bbmurloc.victoriaeconomics.accounting;

import com.bbmurloc.victoriaeconomics.actor.ActorService;
import com.bbmurloc.victoriaeconomics.actor.ActorService.Kind;
import com.bbmurloc.victoriaeconomics.actor.ActorService.Permission;
import com.bbmurloc.victoriaeconomics.time.EconomicScheduler.Execution;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

public final class Accounting {
    public record Account(UUID id, UUID actor, long total, long reserved) {
        public Account {
            if (reserved < 0 || total < reserved) throw new IllegalArgumentException("Invalid funds balance");
        }
        public long available() { return total - reserved; }
    }
    public record Hold(String key, UUID account, long original, long remaining) {}
    public record Supply(long total, String bootstrapKey) {}
    public record Bootstrap(String key, String publicSource, long amount) {
        public Bootstrap {
            if (key == null || key.isBlank() || publicSource == null || publicSource.isBlank()) {
                throw new IllegalArgumentException("Invalid public bootstrap source");
            }
            positive(amount);
        }
    }
    public interface Repository {
        Optional<Account> find(UUID actor);
        Account create(UUID actor);
        void change(Execution tx, Account before, Account after, String kind, String basis);
        Optional<Hold> hold(String key);
        void hold(Hold hold);
        void remaining(String key, long remaining);
        Supply supply();
        void supply(Supply supply);
        boolean reconciled();
    }
    private final ActorService actors;
    private final Repository store;
    private final boolean personalRecipientsOnly;

    public Accounting(ActorService actors, Repository store) {
        this(actors, store, false);
    }

    /** Isolated scenarios may disallow gifts to organizations without changing ordinary M1 rules. */
    public Accounting(ActorService actors, Repository store, boolean personalRecipientsOnly) {
        this.personalRecipientsOnly = personalRecipientsOnly;
        this.actors = actors;
        this.store = store;
    }

    public Account open(Execution tx, UUID player, UUID actor, UUID request) {
        actors.authorize(player, actor, Permission.ACCOUNT_OPEN);
        ActorService.playerRequest(player, request).apply(tx, "account/open",
                () -> store.find(actor).orElseGet(() -> store.create(actor)).id().toString(), actor);
        return account(actor);
    }

    public Account query(UUID player, UUID actor) {
        actors.authorize(player, actor, Permission.ACCOUNT_QUERY);
        return account(actor);
    }

    public Account account(UUID actor) {
        return store.find(actor).orElseThrow(() -> new IllegalArgumentException("No open account"));
    }

    public void transfer(Execution tx, UUID player, UUID from, UUID to, long amount, UUID request) {
        if (actors.authorize(player, from, Permission.ACCOUNT_TRANSFER).kind() != Kind.PERSONAL) {
            throw new IllegalArgumentException("Personal transfers require the owner's personal account");
        }
        Kind target = actors.requireActive(to).kind();
        if (personalRecipientsOnly && target != Kind.PERSONAL) {
            throw new IllegalArgumentException("Use an authorized business transaction for this recipient");
        }
        positive(amount);
        ActorService.playerRequest(player, request).apply(tx, "account/transfer", () -> {
            move(tx, account(from), account(to), amount, 0, "TRANSFER", request.toString());
            return "transferred";
        }, from, to, amount);
    }

    /** Internal postings only. The owning use case checks authority and deduplicates the entire operation. */
    public enum Posting {
        SCENARIO_GRANT(Kind.PUBLIC_INSTITUTION, Kind.PERSONAL),
        LOCAL_CAPITAL(Kind.POPULATION, Kind.ENTERPRISE),
        INITIAL_WEALTH(Kind.PUBLIC_INSTITUTION, Kind.POPULATION),
        SUBSCRIPTION(Kind.PERSONAL, Kind.ENTERPRISE),
        FREIGHT(Kind.ENTERPRISE, Kind.PUBLIC_INSTITUTION),
        USED_EQUIPMENT(Kind.ENTERPRISE, Kind.ENTERPRISE),
        EQUIPMENT(Kind.ENTERPRISE, Kind.PUBLIC_INSTITUTION),
        DIVIDEND(Kind.ENTERPRISE, Kind.PERSONAL);

        final Kind from, to;
        Posting(Kind from, Kind to) { this.from = from; this.to = to; }
    }

    public void post(Execution tx, Posting posting, UUID from, UUID to, long minor, UUID basis) {
        positive(minor);
        if (actors.requireActive(from).kind() != posting.from || actors.requireActive(to).kind() != posting.to) {
            throw new IllegalArgumentException("Invalid posting participants");
        }
        move(tx, account(from), account(to), minor, 0, posting.name(), basis.toString());
    }

    /** Internal zero-balance opening for registered organizations, with no delegated access. */
    public Account openOrganization(UUID actor) {
        if (actors.requireActive(actor).kind() == Kind.PERSONAL) throw new IllegalArgumentException("Use personal opening");
        return store.find(actor).orElseGet(() -> store.create(actor));
    }

    /** Trusted settlement only. The association is immutable and checked again at use. */
    public void reserveTrade(Execution tx, UUID actor, UUID trade, long amount) {
        reserve(tx, actor, trade.toString(), amount, "TRADE_RESERVE");
    }

    public void reservePayroll(Execution tx, UUID employer, UUID batch, long minor) {
        if (actors.requireActive(employer).kind() != Kind.ENTERPRISE) throw new IllegalArgumentException("Invalid employer");
        reserve(tx, employer, payrollKey(batch), minor, "PAYROLL_RESERVE");
    }

    public void payPayroll(Execution tx, UUID employer, UUID residents, UUID batch, long minor) {
        if (actors.requireActive(employer).kind() != Kind.ENTERPRISE
                || actors.requireActive(residents).kind() != Kind.POPULATION) {
            throw new IllegalArgumentException("Invalid payroll");
        }
        var from = account(employer);
        var hold = requireHold(from, payrollKey(batch), minor);
        if (hold.remaining() != minor || hold.original() != minor) throw new IllegalStateException("Invalid wage hold");
        move(tx, from, account(residents), minor, minor, "WAGES", batch.toString());
        store.remaining(hold.key(), 0);
    }

    // The legacy trade key is a bare UUID. A batch hold must never be releasable as a trade.
    private static String payrollKey(UUID batch) { return "payroll/" + Objects.requireNonNull(batch); }

    private void reserve(Execution tx, UUID actor, String key, long amount, String kind) {
        actors.requireActive(actor);
        positive(amount);
        Account from = account(actor);
        if (from.available() < amount || store.hold(key).isPresent()) {
            throw new IllegalArgumentException("Insufficient funds or duplicate trade hold");
        }
        store.hold(new Hold(key, from.id(), amount, amount));
        change(tx, from, from.total(), Math.addExact(from.reserved(), amount), kind, key);
    }

    public void consumeTrade(Execution tx, UUID actor, UUID recipient, UUID trade, long amount) {
        actors.requireActive(actor);
        actors.requireActive(recipient);
        var from = account(actor);
        var hold = requireHold(from, trade.toString(), amount);
        move(tx, from, account(recipient), amount, amount, "TRADE_PAY", trade.toString());
        store.remaining(hold.key(), hold.remaining() - amount);
    }

    public void releaseTrade(Execution tx, UUID actor, UUID trade, long amount) {
        var from = account(actor);
        var hold = requireHold(from, trade.toString(), amount);
        change(tx, from, from.total(), from.reserved() - amount, "TRADE_RELEASE", trade.toString());
        store.remaining(hold.key(), hold.remaining() - amount);
    }

    public void bootstrap(Execution tx, Bootstrap config) {
        Objects.requireNonNull(config);
        Supply supply = store.supply();
        if (supply.bootstrapKey() != null) {
            if (!supply.bootstrapKey().equals(config.key())) {
                throw new IllegalArgumentException("Public funds already initialized for this ledger");
            }
            return;
        }
        UUID institution = actors.register(tx, ActorService.SystemUse.REGISTRATION, Kind.PUBLIC_INSTITUTION,
                config.publicSource(), "approved-public-funds-bootstrap", UUID.nameUUIDFromBytes(
                        ("m1-bootstrap/" + config.key()).getBytes(java.nio.charset.StandardCharsets.UTF_8))).id();
        Account account = store.find(institution).orElseGet(() -> store.create(institution));
        change(tx, account, Math.addExact(account.total(), config.amount()), account.reserved(), "BOOTSTRAP", config.key());
        store.supply(new Supply(Math.addExact(supply.total(), config.amount()), config.key()));
    }

    /** Internal monetary retirement with a specific approved basis. No player entry point. */
    public void retirePublicFunds(Execution tx, UUID actor, long amount, String basis, UUID request) {
        if (actors.requireActive(actor).kind() != Kind.PUBLIC_INSTITUTION || basis == null || basis.isBlank()) {
            throw new IllegalArgumentException("Invalid public monetary retirement");
        }
        positive(amount);
        new com.bbmurloc.victoriaeconomics.transaction.EconomicRequest("system/monetary", request)
                .apply(tx, "account/retire", () -> {
                    Account account = account(actor);
                    if (account.available() < amount) throw new IllegalArgumentException("Insufficient public funds");
                    Supply current = store.supply();
                    change(tx, account, account.total() - amount, account.reserved(), "RETIRE", basis);
                    store.supply(new Supply(Math.subtractExact(current.total(), amount), current.bootstrapKey()));
                    return "retired";
                }, actor, amount, basis);
    }

    public boolean reconciled() { return store.reconciled(); }

    private Hold requireHold(Account account, String key, long amount) {
        positive(amount);
        Hold hold = store.hold(key).orElseThrow(() -> new IllegalArgumentException("Unknown fund hold"));
        if (!hold.account().equals(account.id()) || hold.remaining() < amount) {
            throw new IllegalArgumentException("Funds hold does not match this operation");
        }
        return hold;
    }

    private void move(Execution tx, Account from, Account to, long amount, long reserved, String kind, String basis) {
        if (from.id().equals(to.id()) || from.available() < amount - reserved) {
            throw new IllegalArgumentException("Insufficient available funds or self-transfer");
        }
        long target = Math.addExact(to.total(), amount);
        change(tx, from, from.total() - amount, from.reserved() - reserved, kind, basis);
        change(tx, to, target, to.reserved(), kind, basis);
    }

    private void change(Execution tx, Account before, long total, long reserved, String kind, String basis) {
        store.change(tx, before, new Account(before.id(), before.actor(), total, reserved), kind, basis);
    }

    private static void positive(long value) {
        if (value <= 0) throw new IllegalArgumentException("Amount must be positive");
    }
}
