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

import org.activiti.cloud.common.model.event.VariableCleanupCandidatesEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

public class VariableCleanupCandidateRegistrationListener {

    private static final Logger LOGGER = LoggerFactory.getLogger(VariableCleanupCandidateRegistrationListener.class);

    private final VariableCleanupCandidateRegistrar registrar;

    public VariableCleanupCandidateRegistrationListener(VariableCleanupCandidateRegistrar registrar) {
        this.registrar = registrar;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void register(VariableCleanupCandidatesEvent event) {
        try {
            registrar.register(event.candidates());
        } catch (RuntimeException exception) {
            LOGGER.error(
                "Cleanup candidate batch registration failed: candidates={}",
                event.candidates().size(),
                exception
            );
        }
    }
}
