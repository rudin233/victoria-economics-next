CREATE TABLE p12_demand (
    tick INTEGER NOT NULL, district INTEGER NOT NULL, tier TEXT NOT NULL, need INTEGER NOT NULL,
    bought INTEGER NOT NULL CHECK(bought BETWEEN 0 AND need), spent INTEGER NOT NULL CHECK(spent BETWEEN 0 AND budget),
    budget INTEGER NOT NULL, PRIMARY KEY(tick,district,tier)
) STRICT;
