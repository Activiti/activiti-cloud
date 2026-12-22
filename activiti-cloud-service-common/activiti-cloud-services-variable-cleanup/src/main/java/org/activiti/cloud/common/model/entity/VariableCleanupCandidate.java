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

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.activiti.cloud.common.model.event.VariableCleanupCandidateRequest;
import org.springframework.util.Assert;

public record VariableCleanupCandidate(
    String processInstanceId,
    VariableCleanupType cleanupType,
    OffsetDateTime emittedAt
) {
    public VariableCleanupCandidate {
        Assert.hasText(processInstanceId, "Process instance ID is required");
        Assert.notNull(cleanupType, "Cleanup type is required");
        Assert.notNull(emittedAt, "Cleanup event emission time is required");
    }

    public static VariableCleanupCandidate fromCompletion(VariableCleanupCandidateRequest event) {
        return new VariableCleanupCandidate(
            event.processInstanceId(),
            event.cleanupType(),
            Instant.ofEpochMilli(event.emittedAt()).atOffset(ZoneOffset.UTC)
        );
    }
}
