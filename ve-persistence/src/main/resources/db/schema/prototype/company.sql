CREATE TABLE p01_company (
    sector TEXT NOT NULL, number INTEGER PRIMARY KEY, name TEXT NOT NULL UNIQUE COLLATE NOCASE,
    listed INTEGER NOT NULL CHECK(listed IN (0,1)), issue_round INTEGER NOT NULL,
    district INTEGER NOT NULL, fuel_cost INTEGER NOT NULL CHECK(fuel_cost>=0),
    actor TEXT NOT NULL UNIQUE REFERENCES m1_actor(id), asset TEXT NOT NULL UNIQUE,
    running INTEGER NOT NULL CHECK(running IN (0,1)), quote INTEGER NOT NULL CHECK(quote>0),
    ceiling INTEGER NOT NULL CHECK(ceiling>0), offering INTEGER NOT NULL CHECK(offering IN (0,1)),
    mode TEXT NOT NULL, lines INTEGER NOT NULL, target INTEGER NOT NULL, buffer INTEGER NOT NULL,
    cash_floor INTEGER NOT NULL, imports INTEGER NOT NULL,
    wage INTEGER NOT NULL CHECK(wage BETWEEN 1 AND 5), local_rate INTEGER NOT NULL CHECK(local_rate>=0),
    raw_finished INTEGER NOT NULL CHECK(raw_finished>=0), day_direct INTEGER NOT NULL CHECK(day_direct>=0),
    reason TEXT NOT NULL,
    materials INTEGER NOT NULL CHECK(materials>=0), finished INTEGER NOT NULL CHECK(finished>=0),
    loss INTEGER NOT NULL, retired INTEGER NOT NULL,
    revenue INTEGER NOT NULL CHECK(revenue>=0), cogs INTEGER NOT NULL CHECK(cogs>=0),
    wages INTEGER NOT NULL CHECK(wages>=0), purchases INTEGER NOT NULL CHECK(purchases>=0),
    method TEXT NOT NULL CHECK(method IN ('STANDARD','GRAIN','LABOR','YIELD'))
) STRICT;
