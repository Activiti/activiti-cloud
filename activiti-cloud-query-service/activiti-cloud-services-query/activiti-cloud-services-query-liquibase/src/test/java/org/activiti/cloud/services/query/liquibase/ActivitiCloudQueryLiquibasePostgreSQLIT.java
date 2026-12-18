/*
 * Copyright 2017-2026 Hyland Software, Inc. and its affiliates.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.activiti.cloud.services.query.liquibase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest(classes = ActivitiCloudQueryLiquibaseAutoConfigurationIT.class)
@Testcontainers
class ActivitiCloudQueryLiquibasePostgreSQLIT {

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:15-alpine");

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @DynamicPropertySource
    static void registerDataSourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @Test
    void shouldCreateRootUnlinkedStartDateCoveringIndexForProcessInstance() {
        var index = jdbcTemplate.queryForMap(
            """
            SELECT pg_get_indexdef(indexrelid), pg_get_expr(indpred, indrelid), indisvalid
            FROM pg_index
            WHERE indexrelid = 'pi_root_unlinked_startdate_name_idx'::regclass
            """
        );

        assertThat(index)
            .containsEntry(
                "pg_get_expr",
                "((parent_id IS NULL) AND ((linked_process_instance_id IS NULL) OR (linked_process_instance_type IS NULL)))"
            )
            .containsEntry("indisvalid", true)
            .extractingByKey("pg_get_indexdef")
            .asString()
            .contains("start_date DESC NULLS LAST", "INCLUDE (id, name)");
    }

    @Test
    void shouldCreateUnassignedTaskStatusCoveringIndex() {
        var index = jdbcTemplate.queryForMap(
            """
            SELECT pg_get_indexdef(indexrelid), pg_get_expr(indpred, indrelid), indisvalid
            FROM pg_index
            WHERE indexrelid = 'idx_task_status_unassigned'::regclass
            """
        );

        assertThat(index)
            .containsEntry("pg_get_expr", "(assignee IS NULL)")
            .containsEntry("indisvalid", true)
            .extractingByKey("pg_get_indexdef")
            .asString()
            .contains("USING btree (status) INCLUDE (id)");
    }

    @Test
    void shouldCreateActivityTypeNameStartedDateIndexForBpmnActivity() {
        var index = jdbcTemplate.queryForMap(
            """
            SELECT pg_get_indexdef(indexrelid), indisvalid
            FROM pg_index
            WHERE indexrelid = 'bpmn_activity_type_name_starteddate_idx'::regclass
            """
        );

        assertThat(index)
            .containsEntry("indisvalid", true)
            .extractingByKey("pg_get_indexdef")
            .asString()
            .contains("USING btree (activity_type, activity_name, started_date DESC NULLS LAST)");
    }

    @Test
    void shouldKeepActivityTypeStartedDateIndexForBpmnActivity() {
        String indexDef = jdbcTemplate.queryForObject(
            "SELECT indexdef FROM pg_indexes WHERE indexname = 'bpmn_activity_activitytype_starteddate_idx'",
            String.class
        );

        assertThat(indexDef).contains("USING btree (activity_type, started_date DESC NULLS LAST)");
    }

    @Test
    void shouldDropRootUnlinkedStartDateIndexReplacedByCoveringIndex() {
        String oldIndex = jdbcTemplate.queryForObject(
            "SELECT to_regclass('pi_root_unlinked_startdate_idx')::text",
            String.class
        );

        assertThat(oldIndex).isNull();
    }

    @Test
    void shouldDropRedundantIndexesCoveredByOtherIndexes() {
        List<String> remaining = jdbcTemplate.queryForList(
            """
            SELECT indexname FROM pg_indexes
            WHERE indexname IN (
                'idx_task_process_var_taskid_processvarid', 'task_process_variable_task_id_idx',
                'idx_proc_var_defkey_name', 'tcu_taskid_idx',
                'pcsg_processdefinition_idx', 'pcsu_processdefinition_idx', 'idx_pih_ancestor',
                'bpmn_sequence_flow_processinstance_idx'
            )
            """,
            String.class
        );

        assertThat(remaining).isEmpty();
    }

    @Test
    void shouldKeepIndexesCoveringDroppedRedundantIndexes() {
        List<String> covering = jdbcTemplate.queryForList(
            """
            SELECT indexname FROM pg_indexes
            WHERE indexname IN (
                'uk_task_process_var', 'process_definition_key_name_value_idx',
                'task_candidate_user_pkey',
                'process_candidate_starter_group_pkey', 'process_candidate_starter_user_pkey',
                'process_instance_hierarchy_pkey',
                'bpmn_sequence_flow_processinstance_elementid_idx'
            )
            """,
            String.class
        );

        assertThat(covering).hasSize(7);
    }

    @Test
    void shouldCreateAssignmentHistoryTableWithReasonLimitAndOrderedIndex() {
        assertThat(jdbcTemplate.queryForList("SELECT * FROM task_assignment_history")).isEmpty();
        assertThat(jdbcTemplate.queryForList("SELECT * FROM task_assignment_event_receipt")).isEmpty();
        assertThat(
            jdbcTemplate.queryForObject(
                "SELECT indexdef FROM pg_indexes WHERE indexname = 'idx_task_assignment_history_task_time'",
                String.class
            )
        ).contains("(task_id, \"timestamp\" DESC, id DESC)");
        assertThat(
            jdbcTemplate.queryForObject(
                "SELECT indexdef FROM pg_indexes WHERE indexname = 'idx_task_assignment_history_reassignment'",
                String.class
            )
        ).contains("(task_id, reassignment_id)");
        assertThat(
            jdbcTemplate.queryForObject(
                "SELECT character_maximum_length FROM information_schema.columns WHERE table_name = 'task_assignment_history' AND column_name = 'actor_username'",
                Integer.class
            )
        ).isEqualTo(255);

        jdbcTemplate.update(
            "INSERT INTO task_assignment_history (id, task_id, action, timestamp, reason) VALUES (?, ?, ?, ?, ?)",
            "assignment-event",
            "task-id",
            "ASSIGNED",
            100L,
            "a".repeat(255)
        );
        assertThat(
            jdbcTemplate.queryForObject(
                "SELECT reason FROM task_assignment_history WHERE id = 'assignment-event'",
                String.class
            )
        ).hasSize(255);
        String oversizedReason = "a".repeat(256);
        assertThatThrownBy(() ->
            jdbcTemplate.update(
                "INSERT INTO task_assignment_history (id, task_id, action, timestamp, reason) VALUES (?, ?, ?, ?, ?)",
                "too-long-event",
                "task-id",
                "ASSIGNED",
                200L,
                oversizedReason
            )
        ).isInstanceOf(DataIntegrityViolationException.class);
    }
}
