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
package org.activiti.cloud.common.cleanup.repository;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import org.activiti.cloud.common.model.entity.VariableCleanupCandidate;
import org.activiti.cloud.common.model.entity.VariableCleanupType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.util.Assert;

public class JdbcVariableCleanupCandidateRepository {

    private static final String INSERT = """
    insert into process_variable_cleanup (process_instance_id, cleanup_type, emitted_at)
    values (?, ?, ?)
    """;

    private static final String FIND_DUE = """
    select process_instance_id, emitted_at from process_variable_cleanup
    where cleanup_type = ? and emitted_at <= ?
    order by emitted_at, process_instance_id
    """;

    private static final String LOCK_IF_DUE = """
    select process_instance_id from process_variable_cleanup
    where process_instance_id = ? and cleanup_type = ? and emitted_at <= ?
    for update
    """;

    private static final String DELETE = """
    delete from process_variable_cleanup
    where process_instance_id = ? and cleanup_type = ?
    """;

    private final JdbcTemplate jdbcTemplate;
    private final int batchSize;

    public JdbcVariableCleanupCandidateRepository(JdbcTemplate jdbcTemplate, int batchSize) {
        Assert.isTrue(batchSize > 0, "Cleanup registration batch size must be greater than zero");
        this.jdbcTemplate = jdbcTemplate;
        this.batchSize = batchSize;
    }

    public void insertAll(Collection<VariableCleanupCandidate> candidates) {
        if (candidates.isEmpty()) {
            return;
        }
        jdbcTemplate.batchUpdate(INSERT, candidates, batchSize, (statement, candidate) -> {
            statement.setString(1, candidate.processInstanceId());
            statement.setString(2, candidate.cleanupType().name());
            statement.setObject(3, candidate.emittedAt());
        });
    }

    public List<VariableCleanupCandidate> findDue(VariableCleanupType cleanupType, OffsetDateTime cutoff) {
        return jdbcTemplate.query(
            connection -> {
                var statement = connection.prepareStatement(FIND_DUE);
                statement.setString(1, cleanupType.name());
                statement.setObject(2, cutoff);
                statement.setMaxRows(batchSize);
                statement.setFetchSize(batchSize);
                return statement;
            },
            (result, _) ->
                new VariableCleanupCandidate(
                    result.getString("process_instance_id"),
                    cleanupType,
                    result.getObject("emitted_at", OffsetDateTime.class)
                )
        );
    }

    public boolean lockIfDue(VariableCleanupCandidate candidate, OffsetDateTime cutoff) {
        return (
            jdbcTemplate
                .queryForList(
                    LOCK_IF_DUE,
                    String.class,
                    candidate.processInstanceId(),
                    candidate.cleanupType().name(),
                    cutoff
                )
                .size() == 1
        );
    }

    public void delete(VariableCleanupCandidate candidate) {
        jdbcTemplate.update(DELETE, candidate.processInstanceId(), candidate.cleanupType().name());
    }
}
