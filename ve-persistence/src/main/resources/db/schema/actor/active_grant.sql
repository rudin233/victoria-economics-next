CREATE UNIQUE INDEX m1_active_grant ON m1_actor_grant(actor, player, permission) WHERE revoked_sequence IS NULL;
