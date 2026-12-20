CREATE TABLE p06_machine (
    id INTEGER PRIMARY KEY, company INTEGER NOT NULL REFERENCES p01_company(number),
    site TEXT UNIQUE, cost INTEGER NOT NULL CHECK(cost>=0), /* legacy only */ idle INTEGER NOT NULL CHECK(idle>=0),
    health INTEGER NOT NULL CHECK(health BETWEEN 0 AND 100), credit INTEGER NOT NULL CHECK(credit BETWEEN 0 AND 100),
    working INTEGER NOT NULL CHECK(working IN (0,1))
) STRICT;
