CREATE TABLE m1_stock_hold (
    operation TEXT NOT NULL, purpose TEXT NOT NULL CHECK(purpose IN ('TRADE','WITHDRAWAL')),
    owner TEXT NOT NULL, depot TEXT NOT NULL, good TEXT NOT NULL,
    original INTEGER NOT NULL CHECK(original>0), remaining INTEGER NOT NULL CHECK(remaining>=0 AND remaining<=original),
    PRIMARY KEY(operation,purpose), FOREIGN KEY(owner,depot,good) REFERENCES m1_stock(owner,depot,good)
) STRICT;
