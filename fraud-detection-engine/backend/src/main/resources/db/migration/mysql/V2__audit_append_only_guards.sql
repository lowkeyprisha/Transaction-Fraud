-- Defence in depth: the application exposes no UPDATE/DELETE path for audit_logs and maps the
-- entity as @Immutable. These triggers also make the table append-only at the database level,
-- so even ad-hoc SQL from an application account is rejected. Anyone who bypasses them
-- (dropping the trigger needs elevated privileges) is still caught by the SHA-256 hash chain
-- that GET /api/v1/audit/verify re-computes.

CREATE TRIGGER trg_audit_logs_no_update
    BEFORE UPDATE ON audit_logs
    FOR EACH ROW
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'audit_logs is append-only: UPDATE is forbidden';

CREATE TRIGGER trg_audit_logs_no_delete
    BEFORE DELETE ON audit_logs
    FOR EACH ROW
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'audit_logs is append-only: DELETE is forbidden';
