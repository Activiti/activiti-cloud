DROP INDEX CONCURRENTLY IF EXISTS proc_var_executionId_idx;
CREATE INDEX CONCURRENTLY IF NOT EXISTS proc_var_executionId_idx ON process_variable (execution_id);
