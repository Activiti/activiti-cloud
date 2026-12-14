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
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;

import jakarta.persistence.EntityManager;
import java.util.Map;
import org.activiti.cloud.common.properties.VariableRetentionPolicy;
import org.activiti.cloud.services.query.app.repository.ApplicationRepository;
import org.activiti.cloud.services.query.events.config.EventHandlersAutoConfiguration;
import org.activiti.cloud.services.query.events.handlers.cleanup.variable.transientpolicy.TransientRuntimeVariableCleanup;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.SystemEnvironmentPropertySource;

class RuntimeVariableCleanupConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
        .withUserConfiguration(EventHandlersAutoConfiguration.class)
        .withBean(EntityManager.class, () -> mock(EntityManager.class))
        .withBean(ApplicationRepository.class, () -> mock(ApplicationRepository.class));

    @Test
    void should_defaultToKeep_whenPolicyIsAbsent() {
        var replacement = mock(RuntimeVariableCleanup.class);
        runner
            .withBean("replacementCleanup", RuntimeVariableCleanup.class, () -> replacement)
            .run(context -> {
                assertThat(context).hasNotFailed().hasSingleBean(RuntimeVariableCleanup.class);
                then(replacement).should().supports(VariableRetentionPolicy.KEEP);
            });
    }

    @Test
    void should_createCleanup_whenPolicyIsTransient() {
        runner
            .withPropertyValues("activiti.cloud.processing-data.variables.retention-policy=TRANSIENT")
            .run(context -> {
                assertThat(context).hasNotFailed().hasSingleBean(RuntimeVariableCleanup.class);
                var cleanup = context.getBean(RuntimeVariableCleanup.class);
                assertThat(cleanup).isInstanceOf(TransientRuntimeVariableCleanup.class);
                assertThat(cleanup.supports(VariableRetentionPolicy.TRANSIENT)).isTrue();
            });
    }

    @Test
    void should_createCleanup_whenPolicyIsKeep() {
        runner.withPropertyValues("activiti.cloud.processing-data.variables.retention-policy=KEEP").run(context -> {
            assertThat(context).hasNotFailed().hasSingleBean(RuntimeVariableCleanup.class);
            var cleanup = context.getBean(RuntimeVariableCleanup.class);
            assertThat(cleanup).isInstanceOf(TransientRuntimeVariableCleanup.class);
            assertThat(cleanup.supports(VariableRetentionPolicy.KEEP)).isFalse();
        });
    }

    @ParameterizedTest
    @EnumSource(VariableRetentionPolicy.class)
    void should_passConfiguredPolicyToStrategy(VariableRetentionPolicy policy) {
        var replacement = mock(RuntimeVariableCleanup.class);
        runner
            .withBean("replacementCleanup", RuntimeVariableCleanup.class, () -> replacement)
            .withPropertyValues("activiti.cloud.processing-data.variables.retention-policy=" + policy.name())
            .run(context -> {
                assertThat(context).hasNotFailed().hasSingleBean(RuntimeVariableCleanup.class);
                then(replacement).should().supports(policy);
            });
    }

    @ParameterizedTest
    @ValueSource(strings = { "UNKNOWN", "TRANSIENT_EXTRA" })
    void should_rejectUnknownRetentionPolicy(String policy) {
        runner
            .withPropertyValues("activiti.cloud.processing-data.variables.retention-policy=" + policy)
            .run(context -> {
                assertThat(context).hasFailed();
                assertThat(context.getStartupFailure())
                    .hasMessageContaining("Failed to convert value")
                    .hasMessageContaining("VariableRetentionPolicy");
            });
    }

    @Test
    void should_readRetentionPolicyFromEnvironment() {
        var replacement = mock(RuntimeVariableCleanup.class);
        runner
            .withBean("replacementCleanup", RuntimeVariableCleanup.class, () -> replacement)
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
                then(replacement).should().supports(VariableRetentionPolicy.TRANSIENT);
            });
    }

    @Test
    void should_allowReplacementStrategy() {
        var replacement = mock(RuntimeVariableCleanup.class);
        runner
            .withPropertyValues("activiti.cloud.processing-data.variables.retention-policy=TRANSIENT")
            .withBean("replacementCleanup", RuntimeVariableCleanup.class, () -> replacement)
            .run(context -> {
                assertThat(context).hasNotFailed().hasSingleBean(RuntimeVariableCleanup.class);
                assertThat(context.getBean(RuntimeVariableCleanup.class)).isSameAs(replacement);
            });
    }
}
