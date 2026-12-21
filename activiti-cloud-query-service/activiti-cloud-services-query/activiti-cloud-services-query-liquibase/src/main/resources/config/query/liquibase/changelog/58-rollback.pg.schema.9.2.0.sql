DROP INDEX CONCURRENTLY IF EXISTS task_variable_value_idx;
CREATE INDEX CONCURRENTLY task_variable_value_idx ON task_variable USING GIN ((value -> 'value') jsonb_path_ops);
