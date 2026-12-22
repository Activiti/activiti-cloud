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
package org.activiti.cloud.common.cleanup.job;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;

import java.time.OffsetDateTime;
import org.activiti.cloud.common.cleanup.RuntimeVariableCleanup;
import org.activiti.cloud.common.cleanup.repository.JdbcVariableCleanupCandidateRepository;
import org.activiti.cloud.common.model.entity.VariableCleanupCandidate;
import org.activiti.cloud.common.model.entity.VariableCleanupType;
import org.junit.jupiter.api.Test;

class VariableCleanupCandidateProcessorTest {

    private final JdbcVariableCleanupCandidateRepository repository = mock(
        JdbcVariableCleanupCandidateRepository.class
    );
    private final RuntimeVariableCleanup cleanup = mock(RuntimeVariableCleanup.class);
    private final VariableCleanupCandidateProcessor processor = new VariableCleanupCandidateProcessor(repository);
    private final OffsetDateTime cutoff = OffsetDateTime.now().minusHours(1);
    private final VariableCleanupCandidate candidate = new VariableCleanupCandidate(
        "process",
        VariableCleanupType.QUERY,
        cutoff.minusMinutes(1)
    );

    @Test
    void should_lockThenCleanThenDeleteCandidate() {
        given(repository.lockIfDue(candidate, cutoff)).willReturn(true);

        processor.cleanup(candidate, cutoff, cleanup);

        var order = inOrder(repository, cleanup);
        order.verify(repository).lockIfDue(candidate, cutoff);
        order.verify(cleanup).cleanup("process");
        order.verify(repository).delete(candidate);
    }

    @Test
    void should_skipUnavailableCandidate() {
        processor.cleanup(candidate, cutoff, cleanup);

        then(repository).should().lockIfDue(candidate, cutoff);
        then(repository).shouldHaveNoMoreInteractions();
        then(cleanup).shouldHaveNoInteractions();
    }

    @Test
    void should_propagateCleanupFailureWithoutDeletingCandidate() {
        given(repository.lockIfDue(candidate, cutoff)).willReturn(true);
        willThrow(new IllegalStateException("cleanup failed")).given(cleanup).cleanup("process");

        assertThatThrownBy(() -> processor.cleanup(candidate, cutoff, cleanup)).hasMessage("cleanup failed");

        then(repository).should().lockIfDue(candidate, cutoff);
        then(repository).shouldHaveNoMoreInteractions();
    }

    @Test
    void should_propagateCandidateDeletionFailure() {
        given(repository.lockIfDue(candidate, cutoff)).willReturn(true);
        willThrow(new IllegalStateException("delete failed")).given(repository).delete(candidate);

        assertThatThrownBy(() -> processor.cleanup(candidate, cutoff, cleanup)).hasMessage("delete failed");

        then(cleanup).should().cleanup("process");
    }
}
