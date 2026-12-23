CREATE TABLE task_assignment_event_metadata (
    audit_event_id NUMBER(19) NOT NULL PRIMARY KEY,
    actor VARCHAR2(255 CHAR),
    actor_username VARCHAR2(255 CHAR),
    reason VARCHAR2(255 CHAR),
    assignment_action VARCHAR2(32 CHAR),
    reassignment_id VARCHAR2(255 CHAR),
    CONSTRAINT fk_task_assignment_event_metadata_event FOREIGN KEY (audit_event_id) REFERENCES audit_event(id) ON DELETE CASCADE
)
/
