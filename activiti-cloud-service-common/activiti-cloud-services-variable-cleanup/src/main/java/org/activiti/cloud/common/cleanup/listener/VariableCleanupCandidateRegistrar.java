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

import java.util.HashSet;
import java.util.Set;
import org.activiti.cloud.common.cleanup.repository.JdbcVariableCleanupCandidateRepository;
import org.activiti.cloud.common.model.entity.VariableCleanupCandidate;
import org.activiti.cloud.common.model.entity.VariableCleanupType;
import org.activiti.cloud.common.model.event.VariableCleanupCandidateRequest;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

public class VariableCleanupCandidateRegistrar {

    private final JdbcVariableCleanupCandidateRepository repository;

    public VariableCleanupCandidateRegistrar(JdbcVariableCleanupCandidateRepository repository) {
        this.repository = repository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void register(Set<VariableCleanupCandidateRequest> events) {
        var candidateIds = new HashSet<CandidateId>();
        var candidates = events
            .stream()
            .filter(event -> candidateIds.add(new CandidateId(event)))
            .map(VariableCleanupCandidate::fromCompletion)
            .toList();

        repository.insertAll(candidates);
    }

    private record CandidateId(String processInstanceId, VariableCleanupType cleanupType) {
        public CandidateId(VariableCleanupCandidateRequest event) {
            this(event.processInstanceId(), event.cleanupType());
        }
    }
}
