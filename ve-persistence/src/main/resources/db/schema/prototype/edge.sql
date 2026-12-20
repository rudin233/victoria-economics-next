CREATE TABLE p17_edge (
    id INTEGER PRIMARY KEY, board INTEGER NOT NULL REFERENCES p17_board(id), player TEXT NOT NULL,
    origin INTEGER NOT NULL, arrow TEXT NOT NULL, direction INTEGER NOT NULL CHECK(direction BETWEEN 0 AND 5),
    removed INTEGER, FOREIGN KEY(board,origin) REFERENCES p17_cell(board,cell)
) STRICT;
