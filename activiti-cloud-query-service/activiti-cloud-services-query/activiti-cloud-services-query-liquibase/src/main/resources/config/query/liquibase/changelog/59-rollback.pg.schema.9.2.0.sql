DROP INDEX CONCURRENTLY IF EXISTS bpmn_sequence_flow_eventId_idx;
CREATE INDEX CONCURRENTLY IF NOT EXISTS bpmn_sequence_flow_eventId_idx ON bpmn_sequence_flow (event_id);
