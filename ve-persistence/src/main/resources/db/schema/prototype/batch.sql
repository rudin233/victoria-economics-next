CREATE TABLE p01_batch (
    id TEXT PRIMARY KEY NOT NULL, company TEXT NOT NULL REFERENCES p01_company(actor),
    started INTEGER NOT NULL, due INTEGER NOT NULL CHECK(due>started),
    workers INTEGER NOT NULL CHECK(workers>0), payroll INTEGER NOT NULL CHECK(payroll>0),
    input_units INTEGER NOT NULL CHECK(input_units>=0), input_cost INTEGER NOT NULL CHECK(input_cost>=0),
    aborted INTEGER NOT NULL CHECK(aborted IN (0,1)),
    output_units INTEGER NOT NULL CHECK(output_units>0), completed INTEGER CHECK(completed>=due),
    method TEXT NOT NULL CHECK(method IN ('STANDARD','GRAIN','LABOR','YIELD'))
) STRICT;
