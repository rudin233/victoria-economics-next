CREATE TABLE p06_votes (
    company TEXT NOT NULL REFERENCES p01_company(actor), round INTEGER NOT NULL,
    owner TEXT NOT NULL REFERENCES m1_actor(id), PRIMARY KEY(company,round,owner)
) STRICT;
