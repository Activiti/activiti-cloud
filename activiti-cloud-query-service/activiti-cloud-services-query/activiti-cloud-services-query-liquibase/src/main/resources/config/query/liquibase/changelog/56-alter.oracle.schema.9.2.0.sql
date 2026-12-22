declare
  procedure drop_index_if_exists(p_index_name varchar2) is
    v_count number;
  begin
    select count(*) into v_count from user_indexes where index_name = upper(p_index_name);
    if v_count > 0 then
      execute immediate 'drop index ' || p_index_name;
    end if;
  end;
begin
  drop_index_if_exists('idx_task_process_var_taskId_processVarId');
  drop_index_if_exists('task_process_variable_task_id_idx');
  drop_index_if_exists('tcu_taskId_idx');
  drop_index_if_exists('pcsg_processDefinition_idx');
  drop_index_if_exists('pcsu_processDefinition_idx');
  drop_index_if_exists('idx_pih_ancestor');
  drop_index_if_exists('bpmn_sequence_flow_processInstance_idx');
end;
