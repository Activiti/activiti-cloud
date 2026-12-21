DROP INDEX CONCURRENTLY IF EXISTS task_var_executionId_idx;
CREATE INDEX CONCURRENTLY IF NOT EXISTS task_var_executionId_idx ON task_variable (execution_id);
