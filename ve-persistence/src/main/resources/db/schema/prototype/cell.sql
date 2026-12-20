CREATE TABLE p17_cell (
    board INTEGER NOT NULL REFERENCES p17_board(id), cell INTEGER NOT NULL, tile TEXT NOT NULL,
    secret TEXT, PRIMARY KEY(board,cell), UNIQUE(board,secret), CHECK((tile='GOAL')=(secret IS NOT NULL))
) STRICT;
