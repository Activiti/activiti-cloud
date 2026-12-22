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
package org.activiti.cloud.services.audit.jpa.cleanup.variable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.withSettings;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.activiti.api.runtime.model.impl.VariableInstanceImpl;
import org.activiti.cloud.common.cleanup.config.VariableCleanupAutoConfiguration;
import org.activiti.cloud.common.cleanup.job.VariableCleanupCandidateProcessor;
import org.activiti.cloud.common.cleanup.job.VariableCleanupJob;
import org.activiti.cloud.common.cleanup.repository.JdbcVariableCleanupCandidateRepository;
import org.activiti.cloud.common.model.entity.VariableCleanupCandidate;
import org.activiti.cloud.common.model.entity.VariableCleanupType;
import org.activiti.cloud.common.properties.VariableCleanupProperties;
import org.activiti.cloud.common.properties.VariableRetentionPolicy;
import org.activiti.cloud.services.audit.api.converters.APIEventToEntityConverters;
import org.activiti.cloud.services.audit.jpa.cleanup.variable.transientpolicy.EventsTransientRuntimeVariableCleanup;
import org.activiti.cloud.services.audit.jpa.cleanup.variable.transientpolicy.payload.IntegrationPayloadUpdateStrategy;
import org.activiti.cloud.services.audit.jpa.cleanup.variable.transientpolicy.payload.MessagePayloadUpdateStrategy;
import org.activiti.cloud.services.audit.jpa.cleanup.variable.transientpolicy.payload.PayloadBatchWriter;
import org.activiti.cloud.services.audit.jpa.cleanup.variable.transientpolicy.payload.PayloadUpdateStrategy;
import org.activiti.cloud.services.audit.jpa.cleanup.variable.transientpolicy.payload.SignalPayloadUpdateStrategy;
import org.activiti.cloud.services.audit.jpa.cleanup.variable.transientpolicy.payload.VariablePayloadUpdateStrategy;
import org.activiti.cloud.services.audit.jpa.events.AuditEventEntity;
import org.activiti.cloud.services.audit.jpa.events.VariableCreatedEventEntity;
import org.activiti.cloud.services.audit.jpa.repository.EventsRepository;
import org.activiti.cloud.services.audit.jpa.streams.config.AuditJPAStreamsAutoConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.Ordered;
import org.springframework.core.env.SystemEnvironmentPropertySource;

class EventsRuntimeVariableCleanupConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(VariableCleanupAutoConfiguration.class))
        .withUserConfiguration(AuditJPAStreamsAutoConfiguration.class)
        .withBean(DataSource.class, () -> mock(DataSource.class))
        .withBean(EntityManager.class, () -> mock(EntityManager.class))
        .withBean(EventsRepository.class, () -> mock(EventsRepository.class))
        .withBean(APIEventToEntityConverters.class, () -> mock(APIEventToEntityConverters.class));

    @Test
    void should_defaultToPersistent_whenPolicyIsAbsent() {
        var replacement = mock(EventsRuntimeVariableCleanup.class);
        runner
            .withBean("replacementCleanup", EventsRuntimeVariableCleanup.class, () -> replacement)
            .run(context -> {
                assertThat(context).hasNotFailed().hasSingleBean(EventsRuntimeVariableCleanup.class);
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
                assertThat(context).hasNotFailed().hasSingleBean(EventsRuntimeVariableCleanup.class);
                var cleanup = context.getBean(EventsRuntimeVariableCleanup.class);
                assertThat(cleanup).isInstanceOf(EventsTransientRuntimeVariableCleanup.class);
                assertThat(cleanup.supports(VariableRetentionPolicy.TRANSIENT)).isTrue();
                assertThat(context).hasSingleBean(PayloadBatchWriter.class);
                assertThat(context.getBeansOfType(PayloadUpdateStrategy.class)).hasSize(4);
            });
    }

    @Test
    void should_createCleanup_whenPolicyIsPersistent() {
        runner
            .withPropertyValues("activiti.cloud.processing-data.variables.retention-policy=PERSISTENT")
            .run(context -> {
                assertThat(context).hasNotFailed().hasSingleBean(EventsRuntimeVariableCleanup.class);
                var cleanup = context.getBean(EventsRuntimeVariableCleanup.class);
                assertThat(cleanup).isInstanceOf(EventsTransientRuntimeVariableCleanup.class);
                assertThat(cleanup.supports(VariableRetentionPolicy.PERSISTENT)).isFalse();
                assertThat(context).doesNotHaveBean("auditVariableCleanupJob");
                assertThat(context).hasSingleBean(PayloadBatchWriter.class);
                assertThat(context.getBeansOfType(PayloadUpdateStrategy.class)).hasSize(4);
            });
    }

    @ParameterizedTest
    @EnumSource(VariableRetentionPolicy.class)
    void should_bindConfiguredPolicy(VariableRetentionPolicy policy) {
        var replacement = mock(EventsRuntimeVariableCleanup.class);
        runner
            .withBean("replacementCleanup", EventsRuntimeVariableCleanup.class, () -> replacement)
            .withPropertyValues("activiti.cloud.processing-data.variables.retention-policy=" + policy.name())
            .run(context -> {
                assertThat(context).hasNotFailed().hasSingleBean(EventsRuntimeVariableCleanup.class);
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
        var replacement = mock(EventsRuntimeVariableCleanup.class);
        runner
            .withBean("replacementCleanup", EventsRuntimeVariableCleanup.class, () -> replacement)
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
        var replacement = mock(EventsRuntimeVariableCleanup.class);
        runner
            .withPropertyValues("activiti.cloud.processing-data.variables.retention-policy=TRANSIENT")
            .withBean("replacementCleanup", EventsRuntimeVariableCleanup.class, () -> replacement)
            .run(context -> {
                assertThat(context).hasNotFailed().hasSingleBean(EventsRuntimeVariableCleanup.class);
                assertThat(context.getBean(EventsRuntimeVariableCleanup.class)).isSameAs(replacement);
            });
    }

    @Test
    void should_useReplacementBatchWriter() {
        var replacement = mock(PayloadBatchWriter.class);
        runner
            .withPropertyValues("activiti.cloud.processing-data.variables.retention-policy=TRANSIENT")
            .withBean("replacementWriter", PayloadBatchWriter.class, () -> replacement)
            .run(context -> {
                assertThat(context)
                    .hasNotFailed()
                    .hasSingleBean(PayloadBatchWriter.class)
                    .hasSingleBean(EventsRuntimeVariableCleanup.class);
                assertThat(context.getBean(PayloadBatchWriter.class)).isSameAs(replacement);
                var event = cleanVariablePayload(
                    context.getBean(EntityManager.class),
                    context.getBean(EventsRuntimeVariableCleanup.class)
                );

                then(replacement)
                    .should()
                    .update(
                        eq("update audit_event set variable_instance = ?, variable_previous_value = null where id = ?"),
                        eq(List.of(event)),
                        anyList()
                    );
                assertThat(event.isVariablePayloadEmpty()).isTrue();
            });
    }

    @Test
    void should_registerBuiltInPayloadStrategies_whenPolicyIsTransient() {
        runner
            .withPropertyValues("activiti.cloud.processing-data.variables.retention-policy=TRANSIENT")
            .run(context -> {
                assertThat(context)
                    .hasNotFailed()
                    .hasSingleBean(VariablePayloadUpdateStrategy.class)
                    .hasSingleBean(IntegrationPayloadUpdateStrategy.class)
                    .hasSingleBean(MessagePayloadUpdateStrategy.class)
                    .hasSingleBean(SignalPayloadUpdateStrategy.class);
                assertThat(context.getBeansOfType(PayloadUpdateStrategy.class)).hasSize(4);
            });
    }

    @Test
    void should_useAdditionalPayloadStrategy_withHigherPriority() {
        var additional = mock(PayloadUpdateStrategy.class, withSettings().extraInterfaces(Ordered.class));
        given(((Ordered) additional).getOrder()).willReturn(Ordered.HIGHEST_PRECEDENCE);
        given(additional.supports(any())).willReturn(true);

        runner
            .withPropertyValues("activiti.cloud.processing-data.variables.retention-policy=TRANSIENT")
            .withBean("additionalStrategy", PayloadUpdateStrategy.class, () -> additional)
            .run(context -> {
                assertThat(context).hasNotFailed();
                assertThat(context.getBeansOfType(PayloadUpdateStrategy.class)).hasSize(5);

                var event = cleanVariablePayload(
                    context.getBean(EntityManager.class),
                    context.getBean(EventsRuntimeVariableCleanup.class)
                );

                then(additional).should().update(List.of(event));
                assertThat(event.isVariablePayloadEmpty()).isTrue();
            });
    }

    @Test
    void should_replaceOnlyMatchingPayloadStrategy() {
        var replacement = mock(VariablePayloadUpdateStrategy.class);
        given(replacement.supports(any())).willReturn(true);

        runner
            .withPropertyValues("activiti.cloud.processing-data.variables.retention-policy=TRANSIENT")
            .withBean("replacementStrategy", VariablePayloadUpdateStrategy.class, () -> replacement)
            .run(context -> {
                assertThat(context)
                    .hasNotFailed()
                    .hasSingleBean(VariablePayloadUpdateStrategy.class)
                    .hasSingleBean(IntegrationPayloadUpdateStrategy.class)
                    .hasSingleBean(MessagePayloadUpdateStrategy.class)
                    .hasSingleBean(SignalPayloadUpdateStrategy.class);
                assertThat(context.getBeansOfType(PayloadUpdateStrategy.class)).hasSize(4);
                assertThat(context.getBean(VariablePayloadUpdateStrategy.class)).isSameAs(replacement);

                var event = cleanVariablePayload(
                    context.getBean(EntityManager.class),
                    context.getBean(EventsRuntimeVariableCleanup.class)
                );

                then(replacement).should().update(List.of(event));
                assertThat(event.isVariablePayloadEmpty()).isTrue();
            });
    }

    @ParameterizedTest
    @ValueSource(ints = { 1, 7, 250 })
    void should_applyConfiguredCleanupBatchSize(int batchSize) {
        runner
            .withPropertyValues(
                "activiti.cloud.processing-data.variables.retention-policy=TRANSIENT",
                "activiti.cloud.processing-data.variables.cleanup-batch-size=" + batchSize
            )
            .run(context -> {
                assertThat(context).hasNotFailed();
                var entityManager = context.getBean(EntityManager.class);
                TypedQuery<AuditEventEntity> query = mock(TypedQuery.class);
                given(entityManager.createQuery(anyString(), eq(AuditEventEntity.class))).willReturn(query);
                given(query.setParameter(anyString(), any())).willReturn(query);
                given(query.setMaxResults(batchSize)).willReturn(query);
                given(query.getResultList()).willReturn(List.of());

                context.getBean(EventsRuntimeVariableCleanup.class).cleanup("process");

                then(query).should().setMaxResults(batchSize);
            });
    }

    @ParameterizedTest
    @ValueSource(ints = { 0, -1 })
    void should_rejectNonPositiveCleanupBatchSize(int batchSize) {
        runner
            .withPropertyValues(
                "activiti.cloud.processing-data.variables.retention-policy=TRANSIENT",
                "activiti.cloud.processing-data.variables.cleanup-batch-size=" + batchSize
            )
            .run(context -> {
                assertThat(context).hasFailed();
                assertThat(context.getStartupFailure())
                    .hasRootCauseInstanceOf(IllegalArgumentException.class)
                    .hasStackTraceContaining("Variable cleanup batch size must be greater than zero");
            });
    }

    @Test
    void should_wireScheduledJobToAuditCleanup() {
        var repository = mock(JdbcVariableCleanupCandidateRepository.class);
        var processor = mock(VariableCleanupCandidateProcessor.class);
        var cleanup = mock(EventsRuntimeVariableCleanup.class);
        var candidate = new VariableCleanupCandidate(
            "process",
            VariableCleanupType.AUDIT,
            OffsetDateTime.now().minusHours(2)
        );
        given(cleanup.supports(VariableRetentionPolicy.TRANSIENT)).willReturn(true);
        given(repository.findDue(eq(VariableCleanupType.AUDIT), any())).willReturn(List.of(candidate));

        runner
            .withPropertyValues("activiti.cloud.processing-data.variables.retention-policy=TRANSIENT")
            .withBean(JdbcVariableCleanupCandidateRepository.class, () -> repository)
            .withBean(VariableCleanupCandidateProcessor.class, () -> processor)
            .withBean("replacementCleanup", EventsRuntimeVariableCleanup.class, () -> cleanup)
            .run(context -> {
                assertThat(context)
                    .hasNotFailed()
                    .hasSingleBean(VariableCleanupJob.class)
                    .hasBean("auditVariableCleanupJob");

                context.getBean("auditVariableCleanupJob", VariableCleanupJob.class).run();

                then(processor).should().cleanup(eq(candidate), any(), same(cleanup));
            });
    }

    private VariableCreatedEventEntity cleanVariablePayload(
        EntityManager entityManager,
        EventsRuntimeVariableCleanup cleanup
    ) {
        TypedQuery<AuditEventEntity> query = mock(TypedQuery.class);
        given(entityManager.createQuery(anyString(), eq(AuditEventEntity.class))).willReturn(query);
        given(query.setParameter(anyString(), any())).willReturn(query);
        given(query.setMaxResults(100)).willReturn(query);
        var event = new VariableCreatedEventEntity();
        event.setId(1L);
        event.setVariableInstance(new VariableInstanceImpl<>("payload", "string", "secret", "process", null));
        given(query.getResultList()).willReturn(List.of(event));

        cleanup.cleanup("process");

        return event;
    }
}
