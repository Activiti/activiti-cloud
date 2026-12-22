DROP INDEX CONCURRENTLY IF EXISTS bpmn_activity_type_name_starteddate_idx;
CREATE INDEX CONCURRENTLY IF NOT EXISTS bpmn_activity_type_name_starteddate_idx ON bpmn_activity (activity_type, activity_name, started_date DESC NULLS LAST);
