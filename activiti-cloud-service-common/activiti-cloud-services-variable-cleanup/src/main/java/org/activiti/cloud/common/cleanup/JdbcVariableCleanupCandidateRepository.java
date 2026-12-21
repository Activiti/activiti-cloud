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
package org.activiti.cloud.common.cleanup;

import java.util.Collection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.util.Assert;

public class JdbcVariableCleanupCandidateRepository {

    private static final String INSERT = """
    insert into process_variable_cleanup (process_instance_id, cleanup_type, emitted_at)
    values (?, ?, ?)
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
}
