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
package org.activiti.cloud.common.cleanup.listener;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.activiti.cloud.common.cleanup.repository.JdbcVariableCleanupCandidateRepository;
import org.activiti.cloud.common.model.entity.VariableCleanupCandidate;
import org.activiti.cloud.common.model.entity.VariableCleanupType;
import org.activiti.cloud.common.model.event.VariableCleanupCandidateRequest;
import org.junit.jupiter.api.Test;

class VariableCleanupCandidateRegistrarTest {

    private final JdbcVariableCleanupCandidateRepository repository = mock(
        JdbcVariableCleanupCandidateRepository.class
    );
    private final VariableCleanupCandidateRegistrar registrar = new VariableCleanupCandidateRegistrar(repository);

    @Test
    void should_keepFirstEmissionTimeForDuplicateProcessAndCleanupType() {
        var first = new VariableCleanupCandidateRequest("process", VariableCleanupType.QUERY, 1000L);
        var duplicate = new VariableCleanupCandidateRequest("process", VariableCleanupType.QUERY, 2000L);
        var events = new LinkedHashSet<>(List.of(first, duplicate));

        registrar.register(events);

        then(repository)
            .should()
            .insertAll(List.of(VariableCleanupCandidate.fromCompletion(first)));
    }

    @Test
    void should_preserveIndependentQueryAndAuditCandidatesForSameProcess() {
        var query = new VariableCleanupCandidateRequest("process", VariableCleanupType.QUERY, 1000L);
        var audit = new VariableCleanupCandidateRequest("process", VariableCleanupType.AUDIT, 1000L);

        registrar.register(new LinkedHashSet<>(List.of(query, audit)));

        then(repository)
            .should()
            .insertAll(
                List.of(VariableCleanupCandidate.fromCompletion(query), VariableCleanupCandidate.fromCompletion(audit))
            );
    }

    @Test
    void should_preserveCandidatesForDifferentProcesses() {
        var first = new VariableCleanupCandidateRequest("first", VariableCleanupType.QUERY, 1000L);
        var second = new VariableCleanupCandidateRequest("second", VariableCleanupType.QUERY, 1000L);

        registrar.register(new LinkedHashSet<>(List.of(first, second)));

        then(repository)
            .should()
            .insertAll(
                List.of(VariableCleanupCandidate.fromCompletion(first), VariableCleanupCandidate.fromCompletion(second))
            );
    }

    @Test
    void should_propagateInsertFailureForTransactionRollback() {
        var events = Set.of(new VariableCleanupCandidateRequest("process", VariableCleanupType.QUERY, 1000L));
        willThrow(new IllegalStateException("insert failed")).given(repository).insertAll(any());

        assertThatThrownBy(() -> registrar.register(events)).hasMessage("insert failed");
    }
}
