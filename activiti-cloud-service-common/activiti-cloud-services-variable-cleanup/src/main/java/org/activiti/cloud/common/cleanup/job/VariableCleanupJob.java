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

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.activiti.cloud.common.cleanup.RuntimeVariableCleanup;
import org.activiti.cloud.common.cleanup.repository.JdbcVariableCleanupCandidateRepository;
import org.activiti.cloud.common.model.entity.VariableCleanupCandidate;
import org.activiti.cloud.common.model.entity.VariableCleanupType;
import org.activiti.cloud.common.properties.VariableCleanupProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

public class VariableCleanupJob {

    private static final Logger LOGGER = LoggerFactory.getLogger(VariableCleanupJob.class);

    private final JdbcVariableCleanupCandidateRepository repository;
    private final VariableCleanupCandidateProcessor processor;
    private final VariableCleanupProperties properties;
    private final VariableCleanupType cleanupType;
    private final RuntimeVariableCleanup cleanup;

    public VariableCleanupJob(
        JdbcVariableCleanupCandidateRepository repository,
        VariableCleanupCandidateProcessor processor,
        VariableCleanupProperties properties,
        VariableCleanupType cleanupType,
        RuntimeVariableCleanup cleanup
    ) {
        this.repository = repository;
        this.processor = processor;
        this.properties = properties;
        this.cleanupType = cleanupType;
        this.cleanup = cleanup;
    }

    @Scheduled(
        fixedDelayString = "${activiti.cloud.processing-data.variables.cleanup-interval:10m}",
        initialDelayString = "${activiti.cloud.processing-data.variables.cleanup-interval:10m}",
        scheduler = "variableCleanupTaskScheduler"
    )
    public void run() {
        if (cleanup.supports(properties.retentionPolicy())) {
            OffsetDateTime cutoff = OffsetDateTime.now(ZoneOffset.UTC).minus(properties.retentionTtl());
            for (VariableCleanupCandidate candidate : repository.findDue(cleanupType, cutoff)) {
                try {
                    processor.cleanup(candidate, cutoff, cleanup);
                } catch (RuntimeException exception) {
                    LOGGER.error(
                        "Variable cleanup failed for processInstanceId={} cleanupType={}; retrying on the next poll",
                        candidate.processInstanceId(),
                        cleanupType,
                        exception
                    );
                }
            }
        }
    }
}
