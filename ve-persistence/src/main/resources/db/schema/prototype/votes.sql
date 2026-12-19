CREATE TABLE p12_vote (
    proposal INTEGER NOT NULL REFERENCES p12_proposal(id), owner TEXT NOT NULL REFERENCES m1_actor(id),
    units INTEGER NOT NULL CHECK(units>0), vote INTEGER CHECK(vote IN (0,1)), cast_at INTEGER,
    PRIMARY KEY(proposal,owner)
) STRICT;
