-- The append-only triggers are MySQL-specific (SIGNAL SQLSTATE). In the H2 test database the
-- guarantee is provided by the application layer (@Immutable entity, read-only repository) and
-- verified by the hash chain. This no-op keeps migration versions aligned across vendors.
SELECT 1;
