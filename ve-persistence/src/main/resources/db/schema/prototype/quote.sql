CREATE TABLE p17_quote (
    id INTEGER PRIMARY KEY, seller INTEGER NOT NULL REFERENCES p01_company(number),
    buyer INTEGER NOT NULL REFERENCES p01_company(number) CHECK(buyer<>seller),
    sg TEXT NOT NULL REFERENCES m1_actor_grant(id), bg TEXT NOT NULL REFERENCES m1_actor_grant(id),
    good TEXT NOT NULL, units INTEGER NOT NULL CHECK(units BETWEEN 1 AND 300),
    price INTEGER NOT NULL CHECK(price BETWEEN 1 AND 100000), total INTEGER NOT NULL CHECK(total=units*price),
    proposer TEXT NOT NULL, version INTEGER NOT NULL CHECK(version>0),
    state TEXT NOT NULL CHECK(state IN ('OFFERED','AGREED','FILLED','CLOSED')),
    sold INTEGER NOT NULL CHECK(sold IN (0,1)), bought INTEGER NOT NULL CHECK(bought IN (0,1)),
    settlement TEXT UNIQUE REFERENCES m1_settlement(id),
    CHECK((state='FILLED')=(settlement IS NOT NULL)), CHECK(state<>'FILLED' OR (sold AND bought))
) STRICT;
