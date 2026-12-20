CREATE TABLE p17_discovery (
    method TEXT PRIMARY KEY NOT NULL, board INTEGER NOT NULL, cell INTEGER NOT NULL,
    player TEXT NOT NULL, tick INTEGER NOT NULL, expires INTEGER NOT NULL CHECK(expires>tick),
    firm INTEGER REFERENCES p01_company(number), path TEXT NOT NULL,
    UNIQUE(board,cell), FOREIGN KEY(board,cell) REFERENCES p17_cell(board,cell)
) STRICT;
