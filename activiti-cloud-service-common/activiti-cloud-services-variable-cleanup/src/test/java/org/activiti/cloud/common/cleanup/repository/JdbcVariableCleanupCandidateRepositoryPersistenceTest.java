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

import static org.assertj.core.api.Assertions.assertThat;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.activiti.cloud.common.model.entity.VariableCleanupCandidate;
import org.activiti.cloud.common.model.entity.VariableCleanupType;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;

class JdbcVariableCleanupCandidateRepositoryPersistenceTest {

    private final OffsetDateTime cutoff = OffsetDateTime.parse("2026-12-01T10:00:00Z");
    private JdbcTemplate jdbc;

    @BeforeEach
    void initialize() {
        var source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        jdbc = new JdbcTemplate(source);
        jdbc.execute(
            """
            create table process_variable_cleanup (
                process_instance_id varchar(255) not null,
                cleanup_type varchar(16) not null,
                emitted_at timestamp(6) with time zone not null,
                primary key (process_instance_id, cleanup_type)
            )
            """
        );
    }

    @AfterEach
    void closeDatabase() {
        jdbc.execute("shutdown");
    }

    @ParameterizedTest
    @CsvSource({ "QUERY, AUDIT", "AUDIT, QUERY" })
    void should_selectOnlyOwnDueCandidatesIncludingExactCutoff(VariableCleanupType type, VariableCleanupType other) {
        var repository = new JdbcVariableCleanupCandidateRepository(jdbc, 100);
        var old = new VariableCleanupCandidate("old", type, cutoff.minusSeconds(1));
        var boundary = new VariableCleanupCandidate("boundary", type, cutoff);
        repository.insertAll(
            List.of(
                old,
                boundary,
                new VariableCleanupCandidate("future", type, cutoff.plusSeconds(1)),
                new VariableCleanupCandidate("other", other, cutoff.minusHours(1))
            )
        );

        var candidates = repository.findDue(type, cutoff);

        assertThat(candidates).containsExactly(old, boundary);
    }

    @ParameterizedTest
    @ValueSource(ints = { 1, 2, 100 })
    void should_boundSelectedCandidatesByBatchSize(int batchSize) {
        var repository = new JdbcVariableCleanupCandidateRepository(jdbc, batchSize);
        var candidates = IntStream.range(0, 5)
            .mapToObj(index ->
                new VariableCleanupCandidate(
                    "process-" + index,
                    VariableCleanupType.QUERY,
                    cutoff.minusSeconds(5 - index)
                )
            )
            .toList();
        repository.insertAll(candidates);

        assertThat(repository.findDue(VariableCleanupType.QUERY, cutoff)).containsExactlyElementsOf(
            candidates.subList(0, Math.min(batchSize, candidates.size()))
        );
    }

    @Test
    void should_orderEqualEmissionTimesByProcessId() {
        var repository = new JdbcVariableCleanupCandidateRepository(jdbc, 2);
        var first = new VariableCleanupCandidate("a", VariableCleanupType.QUERY, cutoff);
        var second = new VariableCleanupCandidate("b", VariableCleanupType.QUERY, cutoff);
        var third = new VariableCleanupCandidate("c", VariableCleanupType.QUERY, cutoff);
        repository.insertAll(List.of(third, second, first));

        assertThat(repository.findDue(VariableCleanupType.QUERY, cutoff)).containsExactly(first, second);
    }

    @Test
    void should_deleteOnlyMatchingProcessAndCleanupType() {
        var repository = new JdbcVariableCleanupCandidateRepository(jdbc, 100);
        var query = new VariableCleanupCandidate("process", VariableCleanupType.QUERY, cutoff);
        var audit = new VariableCleanupCandidate("process", VariableCleanupType.AUDIT, cutoff);
        var other = new VariableCleanupCandidate("other", VariableCleanupType.QUERY, cutoff);
        repository.insertAll(List.of(query, audit, other));

        repository.delete(query);

        assertThat(repository.findDue(VariableCleanupType.QUERY, cutoff)).containsExactly(other);
        assertThat(repository.findDue(VariableCleanupType.AUDIT, cutoff)).containsExactly(audit);
    }
}
