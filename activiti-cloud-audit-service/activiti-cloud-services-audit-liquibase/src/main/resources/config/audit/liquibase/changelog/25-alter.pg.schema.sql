CREATE TABLE task_assignment_event_metadata (
    audit_event_id BIGINT NOT NULL PRIMARY KEY,
    actor VARCHAR(255),
    actor_username VARCHAR(255),
    reason VARCHAR(255),
    assignment_action VARCHAR(32),
    reassignment_id VARCHAR(255),
    CONSTRAINT fk_task_assignment_event_metadata_event FOREIGN KEY (audit_event_id) REFERENCES audit_event(id) ON DELETE CASCADE
);
