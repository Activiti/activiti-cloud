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
package org.activiti.cloud.common.model.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.activiti.cloud.common.model.event.VariableCleanupCandidateRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class VariableCleanupCandidateTest {

    @ParameterizedTest
    @EnumSource(VariableCleanupType.class)
    void should_preserveEventEmissionTimeWithoutAddingTtl(VariableCleanupType type) {
        var request = new VariableCleanupCandidateRequest("process", type, 1796051198510L);

        var candidate = VariableCleanupCandidate.fromCompletion(request);

        assertThat(candidate.processInstanceId()).isEqualTo("process");
        assertThat(candidate.cleanupType()).isEqualTo(type);
        assertThat(candidate.emittedAt()).isEqualTo(Instant.ofEpochMilli(request.emittedAt()).atOffset(ZoneOffset.UTC));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = { " ", "\t" })
    void should_rejectMissingProcessId(String id) {
        OffsetDateTime now = OffsetDateTime.now();
        assertThatThrownBy(() -> new VariableCleanupCandidate(id, VariableCleanupType.QUERY, now))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("Process instance ID is required");
    }

    @Test
    void should_rejectMissingCleanupType() {
        OffsetDateTime now = OffsetDateTime.now();
        assertThatThrownBy(() -> new VariableCleanupCandidate("process", null, now))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("Cleanup type is required");
    }

    @Test
    void should_rejectMissingEmissionTime() {
        assertThatThrownBy(() -> new VariableCleanupCandidate("process", VariableCleanupType.QUERY, null))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("Cleanup event emission time is required");
    }
}
