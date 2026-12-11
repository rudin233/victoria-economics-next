CREATE TABLE m1_trade_offer (
    id TEXT PRIMARY KEY NOT NULL, seller TEXT NOT NULL REFERENCES m1_actor(id), seller_executor TEXT NOT NULL,
    buyer TEXT NOT NULL REFERENCES m1_actor(id) CHECK(buyer<>seller),
    depot TEXT NOT NULL REFERENCES m1_depot(id), good TEXT NOT NULL REFERENCES m1_good(id),
    quantity INTEGER NOT NULL CHECK(quantity>0), price INTEGER NOT NULL CHECK(price>0),
    status TEXT NOT NULL CHECK(status IN ('OPEN','SETTLED','CANCELLED','DECLINED','INVALIDATED')),
    at_tick INTEGER NOT NULL, sequence INTEGER NOT NULL,
    closed_at INTEGER, closed_sequence INTEGER, closed_by TEXT
) STRICT;
