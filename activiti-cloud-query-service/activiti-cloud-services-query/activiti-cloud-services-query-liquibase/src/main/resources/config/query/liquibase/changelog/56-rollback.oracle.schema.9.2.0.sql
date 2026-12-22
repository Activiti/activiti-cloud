declare
  procedure create_index_if_missing(p_ddl varchar2) is
  begin
    execute immediate p_ddl;
  exception
    when others then
      if sqlcode not in (-955, -1408) then raise; end if;
  end;
begin
  create_index_if_missing('create index idx_task_process_var_taskId_processVarId on task_process_variable (task_id, process_variable_id)');
  create_index_if_missing('create index task_process_variable_task_id_idx on task_process_variable (task_id)');
  create_index_if_missing('create index tcu_taskId_idx on task_candidate_user (task_id)');
  create_index_if_missing('create index pcsg_processDefinition_idx on process_candidate_starter_group (process_definition_id)');
  create_index_if_missing('create index pcsu_processDefinition_idx on process_candidate_starter_user (process_definition_id)');
  create_index_if_missing('create index idx_pih_ancestor on process_instance_hierarchy (ancestor_id)');
  create_index_if_missing('create index bpmn_sequence_flow_processInstance_idx on bpmn_sequence_flow (process_instance_id)');
end;
