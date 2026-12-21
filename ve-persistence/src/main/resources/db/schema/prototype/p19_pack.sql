CREATE TABLE p19_pack (
    project INTEGER NOT NULL REFERENCES p19_project(id), seller INTEGER NOT NULL REFERENCES p01_company(number),
    mandate TEXT NOT NULL REFERENCES m1_actor_grant(id), good TEXT NOT NULL, units INTEGER NOT NULL CHECK(units>0),
    total INTEGER NOT NULL CHECK(total>0), selected INTEGER NOT NULL, signed INTEGER NOT NULL,
    settlement TEXT UNIQUE REFERENCES m1_settlement(id), PRIMARY KEY(project,seller)
) STRICT;
