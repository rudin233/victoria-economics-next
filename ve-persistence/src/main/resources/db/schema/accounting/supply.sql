CREATE TABLE m1_money_supply (
    singleton INTEGER PRIMARY KEY CHECK(singleton=1), total INTEGER NOT NULL CHECK(total>=0), bootstrap_key TEXT
) STRICT;
