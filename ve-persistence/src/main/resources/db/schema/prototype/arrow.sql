CREATE TABLE p17_arrow (
    player TEXT NOT NULL, arrow TEXT NOT NULL, count INTEGER NOT NULL CHECK(count>=0),
    PRIMARY KEY(player,arrow)
) STRICT;
