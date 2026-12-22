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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.activiti.cloud.common.cleanup.RuntimeVariableCleanup;
import org.activiti.cloud.common.cleanup.repository.JdbcVariableCleanupCandidateRepository;
import org.activiti.cloud.common.model.entity.VariableCleanupCandidate;
import org.activiti.cloud.common.model.entity.VariableCleanupType;
import org.activiti.cloud.common.properties.VariableCleanupProperties;
import org.activiti.cloud.common.properties.VariableRetentionPolicy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

class VariableCleanupJobTest {

    private final JdbcVariableCleanupCandidateRepository repository = mock(
        JdbcVariableCleanupCandidateRepository.class
    );
    private final VariableCleanupCandidateProcessor processor = mock(VariableCleanupCandidateProcessor.class);
    private final RuntimeVariableCleanup cleanup = mock(RuntimeVariableCleanup.class);

    @ParameterizedTest
    @EnumSource(VariableCleanupType.class)
    void should_pollOnlyOwnCleanupType(VariableCleanupType type) {
        given(cleanup.supports(VariableRetentionPolicy.TRANSIENT)).willReturn(true);
        var candidate = new VariableCleanupCandidate("process", type, OffsetDateTime.now().minusHours(2));
        given(repository.findDue(eq(type), any())).willReturn(List.of(candidate));

        job(type, Duration.ofHours(1), VariableRetentionPolicy.TRANSIENT).run();

        var cutoff = ArgumentCaptor.forClass(OffsetDateTime.class);
        then(repository).should().findDue(eq(type), cutoff.capture());
        then(processor).should().cleanup(candidate, cutoff.getValue(), cleanup);
        then(repository).shouldHaveNoMoreInteractions();
    }

    @ParameterizedTest
    @ValueSource(strings = { "PT0S", "PT1H", "PT24H" })
    void should_calculateEligibilityAtPollTime(String ttlValue) {
        var ttl = Duration.parse(ttlValue);
        given(cleanup.supports(VariableRetentionPolicy.TRANSIENT)).willReturn(true);
        given(repository.findDue(eq(VariableCleanupType.QUERY), any())).willReturn(List.of());
        var earliest = OffsetDateTime.now(ZoneOffset.UTC).minus(ttl);

        job(VariableCleanupType.QUERY, ttl, VariableRetentionPolicy.TRANSIENT).run();

        var latest = OffsetDateTime.now(ZoneOffset.UTC).minus(ttl);
        var cutoff = ArgumentCaptor.forClass(OffsetDateTime.class);
        then(repository).should().findDue(eq(VariableCleanupType.QUERY), cutoff.capture());
        assertThat(cutoff.getValue()).isBetween(earliest, latest);
        then(processor).shouldHaveNoInteractions();
    }

    @ParameterizedTest
    @EnumSource(VariableRetentionPolicy.class)
    void should_skipUnsupportedPolicy(VariableRetentionPolicy policy) {
        job(VariableCleanupType.QUERY, Duration.ofHours(1), policy).run();

        then(cleanup).should().supports(policy);
        then(repository).shouldHaveNoInteractions();
        then(processor).shouldHaveNoInteractions();
    }

    @Test
    void should_continueWithOtherCandidatesAfterCleanupFailure() {
        given(cleanup.supports(VariableRetentionPolicy.TRANSIENT)).willReturn(true);
        var failed = candidate("failed");
        var next = candidate("next");
        given(repository.findDue(eq(VariableCleanupType.QUERY), any())).willReturn(List.of(failed, next));
        willThrow(new IllegalStateException("cleanup failed"))
            .given(processor)
            .cleanup(eq(failed), any(), same(cleanup));
        var job = job(VariableCleanupType.QUERY, Duration.ofHours(1), VariableRetentionPolicy.TRANSIENT);

        assertThatCode(job::run).doesNotThrowAnyException();

        then(processor).should().cleanup(eq(failed), any(), same(cleanup));
        then(processor).should().cleanup(eq(next), any(), same(cleanup));
    }

    @Test
    void should_retryFailedCandidateOnNextRound() {
        given(cleanup.supports(VariableRetentionPolicy.TRANSIENT)).willReturn(true);
        var candidate = candidate("process");
        given(repository.findDue(eq(VariableCleanupType.QUERY), any())).willReturn(List.of(candidate));
        willThrow(new IllegalStateException("cleanup failed"))
            .willDoNothing()
            .given(processor)
            .cleanup(eq(candidate), any(), same(cleanup));
        var job = job(VariableCleanupType.QUERY, Duration.ofHours(1), VariableRetentionPolicy.TRANSIENT);

        job.run();
        job.run();

        then(processor).should(times(2)).cleanup(eq(candidate), any(), same(cleanup));
        then(repository).should(times(2)).findDue(eq(VariableCleanupType.QUERY), any());
    }

    @Test
    void should_propagatePollingFailureToScheduler() {
        given(cleanup.supports(VariableRetentionPolicy.TRANSIENT)).willReturn(true);
        given(repository.findDue(eq(VariableCleanupType.QUERY), any())).willThrow(
            new IllegalStateException("database unavailable")
        );
        var job = job(VariableCleanupType.QUERY, Duration.ofHours(1), VariableRetentionPolicy.TRANSIENT);

        assertThatThrownBy(job::run).hasMessage("database unavailable");

        then(processor).shouldHaveNoInteractions();
    }

    private VariableCleanupJob job(VariableCleanupType type, Duration ttl, VariableRetentionPolicy policy) {
        return new VariableCleanupJob(
            repository,
            processor,
            new VariableCleanupProperties(ttl, policy, 100, Duration.ofMinutes(10)),
            type,
            cleanup
        );
    }

    private VariableCleanupCandidate candidate(String id) {
        return new VariableCleanupCandidate(id, VariableCleanupType.QUERY, OffsetDateTime.now().minusHours(2));
    }
}
