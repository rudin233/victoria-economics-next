CREATE TABLE fixture_entry (
    id INTEGER PRIMARY KEY,
    owner_id INTEGER NOT NULL REFERENCES fixture_owner(id),
    amount INTEGER NOT NULL CHECK (amount > 0)
) STRICT;
