CREATE TABLE m1_settlement (
    id TEXT PRIMARY KEY NOT NULL, offer TEXT NOT NULL UNIQUE REFERENCES m1_trade_offer(id),
    buyer_executor TEXT NOT NULL, at_tick INTEGER NOT NULL, sequence INTEGER NOT NULL
) STRICT;
