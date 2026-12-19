CREATE TABLE p12_proposal (
    id INTEGER PRIMARY KEY, company INTEGER NOT NULL REFERENCES p01_company(number), motion TEXT NOT NULL,
    target TEXT, value INTEGER NOT NULL, deadline INTEGER NOT NULL, total INTEGER NOT NULL CHECK(total>0),
    proposer TEXT NOT NULL, status TEXT NOT NULL, resolved INTEGER
) STRICT;
