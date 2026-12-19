CREATE TABLE p01_share (
    company TEXT NOT NULL REFERENCES p01_company(actor), owner TEXT NOT NULL REFERENCES m1_actor(id),
    units INTEGER NOT NULL CHECK(units>=0), paid_in INTEGER NOT NULL CHECK(paid_in>=0),
    dividends INTEGER NOT NULL CHECK(dividends>=0), issued_at INTEGER NOT NULL, sequence INTEGER NOT NULL,
    basis INTEGER NOT NULL CHECK(basis>=0), realized INTEGER NOT NULL,
    PRIMARY KEY(company,owner)
) STRICT;
