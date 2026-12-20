CREATE TABLE p17_reveal (
    sale INTEGER NOT NULL REFERENCES p17_sale(id), round INTEGER NOT NULL, lot INTEGER NOT NULL,
    player TEXT NOT NULL, amount INTEGER NOT NULL, paid INTEGER NOT NULL CHECK(paid BETWEEN 0 AND amount),
    PRIMARY KEY(sale,round,lot,player)
) STRICT;
