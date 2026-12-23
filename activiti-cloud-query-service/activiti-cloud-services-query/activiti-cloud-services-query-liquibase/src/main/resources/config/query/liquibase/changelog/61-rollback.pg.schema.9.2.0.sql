DROP INDEX CONCURRENTLY IF EXISTS idx_pih_relation_type;
CREATE INDEX CONCURRENTLY IF NOT EXISTS idx_pih_relation_type ON process_instance_hierarchy (relation_type);
