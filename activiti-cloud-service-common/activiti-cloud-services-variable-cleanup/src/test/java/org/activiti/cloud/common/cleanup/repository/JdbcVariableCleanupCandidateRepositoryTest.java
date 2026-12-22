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

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;

class JdbcVariableCleanupCandidateRepositoryTest {

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);

    @Test
    void should_avoidDatabaseAccessForEmptyBatch() {
        var repository = new JdbcVariableCleanupCandidateRepository(jdbc, 100);

        repository.insertAll(List.of());

        then(jdbc).shouldHaveNoInteractions();
    }

    @ParameterizedTest
    @ValueSource(ints = { 0, -1 })
    void should_rejectNonPositiveBatchSize(int batchSize) {
        assertThatThrownBy(() -> new JdbcVariableCleanupCandidateRepository(jdbc, batchSize))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("Cleanup registration batch size must be greater than zero");
    }
}
