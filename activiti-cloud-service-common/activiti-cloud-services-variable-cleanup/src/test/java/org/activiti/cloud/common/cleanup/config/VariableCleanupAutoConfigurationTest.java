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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.time.Duration;
import java.util.Map;
import javax.sql.DataSource;
import org.activiti.cloud.common.cleanup.RuntimeVariableCleanup;
import org.activiti.cloud.common.cleanup.job.VariableCleanupCandidateProcessor;
import org.activiti.cloud.common.cleanup.job.VariableCleanupJob;
import org.activiti.cloud.common.cleanup.listener.VariableCleanupCandidateRegistrar;
import org.activiti.cloud.common.cleanup.listener.VariableCleanupCandidateRegistrationListener;
import org.activiti.cloud.common.cleanup.repository.JdbcVariableCleanupCandidateRepository;
import org.activiti.cloud.common.model.entity.VariableCleanupType;
import org.activiti.cloud.common.properties.VariableCleanupProperties;
import org.activiti.cloud.common.properties.VariableRetentionPolicy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.annotation.ImportCandidates;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.scheduling.config.FixedDelayTask;

class VariableCleanupAutoConfigurationTest {

    private static final String PREFIX = "activiti.cloud.processing-data.variables.";
    private final ApplicationContextRunner runner = new ApplicationContextRunner().withConfiguration(
        AutoConfigurations.of(VariableCleanupAutoConfiguration.class)
    );

    @Test
    void should_discoverAutoConfigurationFromNewModule() {
        assertThat(
            ImportCandidates.load(AutoConfiguration.class, getClass().getClassLoader()).getCandidates()
        ).contains(VariableCleanupAutoConfiguration.class.getName());
    }

    @Test
    void should_bindPersistentDefaultsWithoutDatabase() {
        runner.run(context -> {
            assertThat(context)
                .hasNotFailed()
                .hasSingleBean(VariableCleanupProperties.class)
                .doesNotHaveBean(VariableCleanupCandidateRegistrationListener.class);
            var properties = context.getBean(VariableCleanupProperties.class);
            assertThat(properties.retentionPolicy()).isEqualTo(VariableRetentionPolicy.PERSISTENT);
            assertThat(properties.retentionTtl()).isEqualTo(Duration.ofHours(1));
            assertThat(properties.cleanupBatchSize()).isEqualTo(100);
            assertThat(properties.cleanupInterval()).isEqualTo(Duration.ofMinutes(10));
            assertThat(context).doesNotHaveBean("variableCleanupTaskScheduler");
        });
    }

    @Test
    void should_notRegisterCandidatesForPersistentPolicyWithDatabase() {
        runner
            .withBean(DataSource.class, () -> mock(DataSource.class))
            .run(context ->
                assertThat(context)
                    .hasNotFailed()
                    .doesNotHaveBean(JdbcVariableCleanupCandidateRepository.class)
                    .doesNotHaveBean(VariableCleanupCandidateRegistrar.class)
                    .doesNotHaveBean(VariableCleanupCandidateRegistrationListener.class)
                    .doesNotHaveBean(VariableCleanupCandidateProcessor.class)
                    .doesNotHaveBean("variableCleanupTaskScheduler")
            );
    }

    @Test
    void should_createRegistrationBeansForTransientPolicyWithDatabase() {
        runner
            .withPropertyValues(PREFIX + "retention-policy=TRANSIENT")
            .withBean(DataSource.class, () -> mock(DataSource.class))
            .run(context ->
                assertThat(context)
                    .hasNotFailed()
                    .hasSingleBean(JdbcVariableCleanupCandidateRepository.class)
                    .hasSingleBean(VariableCleanupCandidateRegistrar.class)
                    .hasSingleBean(VariableCleanupCandidateRegistrationListener.class)
                    .hasSingleBean(VariableCleanupCandidateProcessor.class)
                    .hasBean("variableCleanupTaskScheduler")
            );
    }

    @Test
    void should_skipRegistrationWithoutDatabase() {
        runner.withPropertyValues(PREFIX + "retention-policy=TRANSIENT").run(context -> {
            assertThat(context)
                .hasNotFailed()
                .hasSingleBean(VariableCleanupProperties.class)
                .doesNotHaveBean(VariableCleanupCandidateRegistrar.class);
        });
    }

    @ParameterizedTest
    @CsvSource({ "0s, PT0S", "30m, PT30M", "2h, PT2H" })
    void should_bindConfiguredTtl(String ttl, String expected) {
        runner.withPropertyValues(PREFIX + "retention-ttl=" + ttl).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(VariableCleanupProperties.class).retentionTtl()).isEqualTo(
                Duration.parse(expected)
            );
        });
    }

    @ParameterizedTest
    @ValueSource(strings = { "-1s", "-1h", "invalid" })
    void should_rejectInvalidTtl(String ttl) {
        runner.withPropertyValues(PREFIX + "retention-ttl=" + ttl).run(context -> assertThat(context).hasFailed());
    }

    @ParameterizedTest
    @ValueSource(ints = { 0, -1 })
    void should_rejectNonPositiveBatchSize(int size) {
        runner.withPropertyValues(PREFIX + "cleanup-batch-size=" + size).run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasStackTraceContaining(
                "Variable cleanup batch size must be greater than zero"
            );
        });
    }

    @ParameterizedTest
    @ValueSource(strings = { "KEEP", "UNKNOWN" })
    void should_rejectUnknownPolicy(String policy) {
        runner
            .withPropertyValues(PREFIX + "retention-policy=" + policy)
            .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void should_bindEnvironmentVariableNames() {
        runner
            .withBean(DataSource.class, () -> mock(DataSource.class))
            .withInitializer(context -> {
                var environment = context.getEnvironment();
                environment
                    .getPropertySources()
                    .addFirst(
                        new SystemEnvironmentPropertySource(
                            "systemEnvironment",
                            Map.of(
                                "ACTIVITI_CLOUD_PROCESSINGDATA_VARIABLES_RETENTIONPOLICY",
                                "TRANSIENT",
                                "ACTIVITI_CLOUD_PROCESSINGDATA_VARIABLES_RETENTIONTTL",
                                "2h",
                                "ACTIVITI_CLOUD_PROCESSINGDATA_VARIABLES_CLEANUPBATCHSIZE",
                                "7",
                                "ACTIVITI_CLOUD_PROCESSINGDATA_VARIABLES_CLEANUPINTERVAL",
                                "3m"
                            )
                        )
                    );
                ConfigurationPropertySources.attach(environment);
            })
            .run(context -> {
                assertThat(context).hasNotFailed().hasSingleBean(VariableCleanupCandidateRegistrationListener.class);
                assertThat(context.getBean(VariableCleanupProperties.class)).isEqualTo(
                    new VariableCleanupProperties(
                        Duration.ofHours(2),
                        VariableRetentionPolicy.TRANSIENT,
                        7,
                        Duration.ofMinutes(3)
                    )
                );
            });
    }

    @Test
    void should_allowRepositoryReplacement() {
        var replacement = mock(JdbcVariableCleanupCandidateRepository.class);
        runner
            .withPropertyValues(PREFIX + "retention-policy=TRANSIENT")
            .withBean(DataSource.class, () -> mock(DataSource.class))
            .withBean(JdbcVariableCleanupCandidateRepository.class, () -> replacement)
            .run(context -> {
                assertThat(context).hasNotFailed().hasSingleBean(JdbcVariableCleanupCandidateRepository.class);
                assertThat(context.getBean(JdbcVariableCleanupCandidateRepository.class)).isSameAs(replacement);
            });
    }

    @Test
    void should_allowRegistrarReplacement() {
        var replacement = mock(VariableCleanupCandidateRegistrar.class);
        runner
            .withPropertyValues(PREFIX + "retention-policy=TRANSIENT")
            .withBean(DataSource.class, () -> mock(DataSource.class))
            .withBean(VariableCleanupCandidateRegistrar.class, () -> replacement)
            .run(context -> {
                assertThat(context).hasNotFailed().hasSingleBean(VariableCleanupCandidateRegistrar.class);
                assertThat(context.getBean(VariableCleanupCandidateRegistrar.class)).isSameAs(replacement);
            });
    }

    @Test
    void should_allowListenerReplacement() {
        var replacement = mock(VariableCleanupCandidateRegistrationListener.class);
        runner
            .withPropertyValues(PREFIX + "retention-policy=TRANSIENT")
            .withBean(DataSource.class, () -> mock(DataSource.class))
            .withBean(VariableCleanupCandidateRegistrationListener.class, () -> replacement)
            .run(context -> {
                assertThat(context).hasNotFailed().hasSingleBean(VariableCleanupCandidateRegistrationListener.class);
                assertThat(context.getBean(VariableCleanupCandidateRegistrationListener.class)).isSameAs(replacement);
            });
    }

    @ParameterizedTest
    @ValueSource(strings = { "0s", "-1m", "invalid" })
    void should_rejectInvalidCleanupInterval(String interval) {
        runner
            .withPropertyValues(PREFIX + "cleanup-interval=" + interval)
            .run(context -> assertThat(context).hasFailed());
    }

    @ParameterizedTest
    @CsvSource({ "30s, PT30S", "10m, PT10M", "1h, PT1H" })
    void should_scheduleBothJobsWithConfiguredIntervalAndInitialDelay(String interval, String expected) {
        runner
            .withPropertyValues(PREFIX + "retention-policy=TRANSIENT", PREFIX + "cleanup-interval=" + interval)
            .withBean(DataSource.class, () -> mock(DataSource.class))
            .withBean("queryVariableCleanupJob", VariableCleanupJob.class, () -> job(VariableCleanupType.QUERY))
            .withBean("auditVariableCleanupJob", VariableCleanupJob.class, () -> job(VariableCleanupType.AUDIT))
            .run(context -> {
                assertThat(context).hasNotFailed();
                var tasks = context.getBean(ScheduledAnnotationBeanPostProcessor.class).getScheduledTasks();
                assertThat(tasks).hasSize(2);
                assertThat(tasks).allSatisfy(scheduled -> {
                    assertThat(scheduled.getTask()).isInstanceOf(FixedDelayTask.class);
                    var task = (FixedDelayTask) scheduled.getTask();
                    assertThat(task.getIntervalDuration()).isEqualTo(Duration.parse(expected));
                    assertThat(task.getInitialDelayDuration()).isEqualTo(Duration.parse(expected));
                });
                var scheduler = context.getBean("variableCleanupTaskScheduler", ThreadPoolTaskScheduler.class);
                assertThat(scheduler.getPoolSize()).isEqualTo(2);
                assertThat(context.getBean(VariableCleanupProperties.class).cleanupInterval()).isEqualTo(
                    Duration.parse(expected)
                );
            });
    }

    @Test
    void should_allowProcessorReplacement() {
        var replacement = mock(VariableCleanupCandidateProcessor.class);
        runner
            .withPropertyValues(PREFIX + "retention-policy=TRANSIENT")
            .withBean(DataSource.class, () -> mock(DataSource.class))
            .withBean(VariableCleanupCandidateProcessor.class, () -> replacement)
            .run(context -> {
                assertThat(context).hasNotFailed().hasSingleBean(VariableCleanupCandidateProcessor.class);
                assertThat(context.getBean(VariableCleanupCandidateProcessor.class)).isSameAs(replacement);
            });
    }

    private VariableCleanupJob job(VariableCleanupType type) {
        return new VariableCleanupJob(
            mock(JdbcVariableCleanupCandidateRepository.class),
            mock(VariableCleanupCandidateProcessor.class),
            new VariableCleanupProperties(
                Duration.ofHours(1),
                VariableRetentionPolicy.TRANSIENT,
                100,
                Duration.ofMinutes(10)
            ),
            type,
            mock(RuntimeVariableCleanup.class)
        );
    }
}
