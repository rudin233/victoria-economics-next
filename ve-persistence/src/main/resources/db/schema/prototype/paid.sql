CREATE INDEX p16_paid ON p01_batch(completed,company) WHERE completed IS NOT NULL;
