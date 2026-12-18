CREATE TABLE p01_region (
    singleton INTEGER PRIMARY KEY CHECK(singleton=1),
    founder TEXT NOT NULL, invited TEXT CHECK(invited<>founder),
    joined INTEGER NOT NULL CHECK(joined IN (0,1)),
    treasury TEXT NOT NULL REFERENCES m1_actor(id), residents TEXT NOT NULL REFERENCES m1_actor(id),
    last_tick INTEGER NOT NULL, income INTEGER NOT NULL CHECK(income>=0),
    purchased INTEGER NOT NULL CHECK(purchased>=0), spending INTEGER NOT NULL CHECK(spending>=0)
) STRICT;
