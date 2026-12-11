CREATE TABLE m1_fund_hold (
    trade TEXT PRIMARY KEY NOT NULL, account TEXT NOT NULL REFERENCES m1_account(id),
    original INTEGER NOT NULL CHECK(original>0), remaining INTEGER NOT NULL CHECK(remaining>=0 AND remaining<=original)
) STRICT;
