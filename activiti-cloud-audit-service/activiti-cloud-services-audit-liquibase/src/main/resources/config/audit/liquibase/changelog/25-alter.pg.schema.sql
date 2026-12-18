DROP INDEX CONCURRENTLY IF EXISTS idx_audit_event_process_id_id;
CREATE INDEX CONCURRENTLY idx_audit_event_process_id_id ON audit_event (process_instance_id, id);
