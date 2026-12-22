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
package org.activiti.cloud.common.cleanup.config;

import javax.sql.DataSource;
import org.activiti.cloud.common.cleanup.job.VariableCleanupCandidateProcessor;
import org.activiti.cloud.common.cleanup.listener.VariableCleanupCandidateRegistrar;
import org.activiti.cloud.common.cleanup.listener.VariableCleanupCandidateRegistrationListener;
import org.activiti.cloud.common.cleanup.repository.JdbcVariableCleanupCandidateRepository;
import org.activiti.cloud.common.properties.VariableCleanupProperties;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

@SuppressWarnings("java:S1118")
@AutoConfiguration(after = DataSourceAutoConfiguration.class)
@EnableConfigurationProperties(VariableCleanupProperties.class)
public class VariableCleanupAutoConfiguration {

    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    @ConditionalOnClass(JdbcTemplate.class)
    @ConditionalOnBean(DataSource.class)
    @ConditionalOnProperty(
        name = "activiti.cloud.processing-data.variables.retention-policy",
        havingValue = "TRANSIENT"
    )
    static class JdbcCleanupConfiguration {

        @Bean
        @ConditionalOnMissingBean
        public JdbcVariableCleanupCandidateRepository variableCleanupCandidateRepository(
            DataSource dataSource,
            VariableCleanupProperties properties
        ) {
            return new JdbcVariableCleanupCandidateRepository(
                new JdbcTemplate(dataSource),
                properties.cleanupBatchSize()
            );
        }

        @Bean
        @ConditionalOnMissingBean
        public VariableCleanupCandidateRegistrar variableCleanupCandidateRegistrar(
            JdbcVariableCleanupCandidateRepository repository
        ) {
            return new VariableCleanupCandidateRegistrar(repository);
        }

        @Bean
        @ConditionalOnMissingBean
        public VariableCleanupCandidateProcessor variableCleanupCandidateProcessor(
            JdbcVariableCleanupCandidateRepository repository
        ) {
            return new VariableCleanupCandidateProcessor(repository);
        }

        @Bean(defaultCandidate = false)
        @ConditionalOnMissingBean(name = "variableCleanupTaskScheduler")
        public ThreadPoolTaskScheduler variableCleanupTaskScheduler() {
            var scheduler = new ThreadPoolTaskScheduler();
            scheduler.setPoolSize(2);
            scheduler.setThreadNamePrefix("variable-cleanup-");
            return scheduler;
        }

        @Bean
        @ConditionalOnMissingBean
        public VariableCleanupCandidateRegistrationListener variableCleanupCandidateRegistrationListener(
            VariableCleanupCandidateRegistrar registrar
        ) {
            return new VariableCleanupCandidateRegistrationListener(registrar);
        }
    }
}
