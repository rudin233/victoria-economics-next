CREATE UNIQUE INDEX p01_active ON p01_batch(company) WHERE completed IS NULL;
