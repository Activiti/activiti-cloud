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
package org.activiti.cloud.services.query.events.handlers.cleanup.variable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import jakarta.persistence.EntityManager;
import java.util.Map;
import org.activiti.cloud.common.cleanup.config.VariableCleanupAutoConfiguration;
import org.activiti.cloud.common.cleanup.config.VariableCleanupProperties;
import org.activiti.cloud.common.properties.VariableRetentionPolicy;
import org.activiti.cloud.services.query.app.repository.ApplicationRepository;
import org.activiti.cloud.services.query.events.config.EventHandlersAutoConfiguration;
import org.activiti.cloud.services.query.events.handlers.cleanup.variable.transientpolicy.QueryTransientRuntimeVariableCleanup;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.SystemEnvironmentPropertySource;

class QueryRuntimeVariableCleanupConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(VariableCleanupAutoConfiguration.class))
        .withUserConfiguration(EventHandlersAutoConfiguration.class)
        .withBean(EntityManager.class, () -> mock(EntityManager.class))
        .withBean(ApplicationRepository.class, () -> mock(ApplicationRepository.class));

    @Test
    void should_defaultToPersistent_whenPolicyIsAbsent() {
        var replacement = mock(QueryRuntimeVariableCleanup.class);
        runner
            .withBean("replacementCleanup", QueryRuntimeVariableCleanup.class, () -> replacement)
            .run(context -> {
                assertThat(context).hasNotFailed().hasSingleBean(QueryRuntimeVariableCleanup.class);
                assertThat(context.getBean(VariableCleanupProperties.class).retentionPolicy()).isEqualTo(
                    VariableRetentionPolicy.PERSISTENT
                );
            });
    }

    @Test
    void should_createCleanup_whenPolicyIsTransient() {
        runner
            .withPropertyValues("activiti.cloud.processing-data.variables.retention-policy=TRANSIENT")
            .run(context -> {
                assertThat(context).hasNotFailed().hasSingleBean(QueryRuntimeVariableCleanup.class);
                var cleanup = context.getBean(QueryRuntimeVariableCleanup.class);
                assertThat(cleanup).isInstanceOf(QueryTransientRuntimeVariableCleanup.class);
                assertThat(cleanup.supports(VariableRetentionPolicy.TRANSIENT)).isTrue();
            });
    }

    @Test
    void should_createCleanup_whenPolicyIsPersistent() {
        runner
            .withPropertyValues("activiti.cloud.processing-data.variables.retention-policy=PERSISTENT")
            .run(context -> {
                assertThat(context).hasNotFailed().hasSingleBean(QueryRuntimeVariableCleanup.class);
                var cleanup = context.getBean(QueryRuntimeVariableCleanup.class);
                assertThat(cleanup).isInstanceOf(QueryTransientRuntimeVariableCleanup.class);
                assertThat(cleanup.supports(VariableRetentionPolicy.PERSISTENT)).isFalse();
            });
    }

    @ParameterizedTest
    @EnumSource(VariableRetentionPolicy.class)
    void should_bindConfiguredPolicy(VariableRetentionPolicy policy) {
        var replacement = mock(QueryRuntimeVariableCleanup.class);
        runner
            .withBean("replacementCleanup", QueryRuntimeVariableCleanup.class, () -> replacement)
            .withPropertyValues("activiti.cloud.processing-data.variables.retention-policy=" + policy.name())
            .run(context -> {
                assertThat(context).hasNotFailed().hasSingleBean(QueryRuntimeVariableCleanup.class);
                assertThat(context.getBean(VariableCleanupProperties.class).retentionPolicy()).isEqualTo(policy);
            });
    }

    @ParameterizedTest
    @ValueSource(strings = { "UNKNOWN", "KEEP", "TRANSIENT_EXTRA" })
    void should_rejectUnknownRetentionPolicy(String policy) {
        runner
            .withPropertyValues("activiti.cloud.processing-data.variables.retention-policy=" + policy)
            .run(context -> {
                assertThat(context).hasFailed();
                assertThat(context.getStartupFailure())
                    .hasRootCauseInstanceOf(IllegalArgumentException.class)
                    .hasStackTraceContaining("VariableRetentionPolicy");
            });
    }

    @Test
    void should_readRetentionPolicyFromEnvironment() {
        var replacement = mock(QueryRuntimeVariableCleanup.class);
        runner
            .withBean("replacementCleanup", QueryRuntimeVariableCleanup.class, () -> replacement)
            .withInitializer(context -> {
                var environment = context.getEnvironment();
                environment
                    .getPropertySources()
                    .addFirst(
                        new SystemEnvironmentPropertySource(
                            "systemEnvironment",
                            Map.of("ACTIVITI_CLOUD_PROCESSINGDATA_VARIABLES_RETENTIONPOLICY", "TRANSIENT")
                        )
                    );
                ConfigurationPropertySources.attach(environment);
            })
            .run(context -> {
                assertThat(context).hasNotFailed();
                assertThat(context.getBean(VariableCleanupProperties.class).retentionPolicy()).isEqualTo(
                    VariableRetentionPolicy.TRANSIENT
                );
            });
    }

    @Test
    void should_allowReplacementStrategy() {
        var replacement = mock(QueryRuntimeVariableCleanup.class);
        runner
            .withPropertyValues("activiti.cloud.processing-data.variables.retention-policy=TRANSIENT")
            .withBean("replacementCleanup", QueryRuntimeVariableCleanup.class, () -> replacement)
            .run(context -> {
                assertThat(context).hasNotFailed().hasSingleBean(QueryRuntimeVariableCleanup.class);
                assertThat(context.getBean(QueryRuntimeVariableCleanup.class)).isSameAs(replacement);
            });
    }
}
