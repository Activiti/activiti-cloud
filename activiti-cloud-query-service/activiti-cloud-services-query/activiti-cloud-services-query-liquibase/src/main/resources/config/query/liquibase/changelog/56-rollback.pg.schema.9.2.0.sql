CREATE INDEX CONCURRENTLY IF NOT EXISTS idx_task_process_var_taskId_processVarId ON task_process_variable (task_id, process_variable_id);
CREATE INDEX CONCURRENTLY IF NOT EXISTS task_process_variable_task_id_idx ON task_process_variable (task_id);
CREATE INDEX CONCURRENTLY IF NOT EXISTS idx_proc_var_defKey_name ON process_variable (process_definition_key, name);
CREATE INDEX CONCURRENTLY IF NOT EXISTS tcu_taskId_idx ON task_candidate_user (task_id);
CREATE INDEX CONCURRENTLY IF NOT EXISTS pcsg_processDefinition_idx ON process_candidate_starter_group (process_definition_id);
CREATE INDEX CONCURRENTLY IF NOT EXISTS pcsu_processDefinition_idx ON process_candidate_starter_user (process_definition_id);
CREATE INDEX CONCURRENTLY IF NOT EXISTS idx_pih_ancestor ON process_instance_hierarchy (ancestor_id);
CREATE INDEX CONCURRENTLY IF NOT EXISTS bpmn_sequence_flow_processInstance_idx ON bpmn_sequence_flow (process_instance_id);
