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
package org.activiti.cloud.common.model.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashSet;
import java.util.Set;
import org.activiti.cloud.common.model.entity.VariableCleanupType;
import org.junit.jupiter.api.Test;

class VariableCleanupCandidatesEventTest {

    @Test
    void should_preservePublishedSnapshotWhenSourceSetChanges() {
        var request = new VariableCleanupCandidateRequest("process", VariableCleanupType.QUERY, 1000L);
        var requests = new HashSet<>(Set.of(request));
        var event = new VariableCleanupCandidatesEvent(requests);

        requests.clear();

        Set<VariableCleanupCandidateRequest> candidates = event.candidates();
        assertThat(candidates).containsExactly(request);
        assertThatThrownBy(candidates::clear).isInstanceOf(UnsupportedOperationException.class);
    }
}
