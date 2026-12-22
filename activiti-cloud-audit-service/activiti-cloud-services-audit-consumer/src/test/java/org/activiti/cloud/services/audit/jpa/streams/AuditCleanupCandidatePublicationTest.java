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
package org.activiti.cloud.services.audit.jpa.streams;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.activiti.cloud.api.process.model.impl.events.CloudProcessCompletedEventImpl;
import org.activiti.cloud.common.model.entity.VariableCleanupType;
import org.activiti.cloud.common.model.event.VariableCleanupCandidateRequest;
import org.activiti.cloud.common.model.event.VariableCleanupCandidatesEvent;
import org.activiti.cloud.common.properties.VariableRetentionPolicy;
import org.activiti.cloud.services.audit.api.converters.APIEventToEntityConverters;
import org.activiti.cloud.services.audit.api.converters.EventToEntityConverter;
import org.activiti.cloud.services.audit.jpa.events.AuditEventEntity;
import org.activiti.cloud.services.audit.jpa.events.ProcessCancelledAuditEventEntity;
import org.activiti.cloud.services.audit.jpa.events.ProcessCompletedEventEntity;
import org.activiti.cloud.services.audit.jpa.events.ProcessCreatedAuditEventEntity;
import org.activiti.cloud.services.audit.jpa.repository.EventsRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.context.ApplicationEventPublisher;

class AuditCleanupCandidatePublicationTest {

    private final EventsRepository repository = mock(EventsRepository.class);
    private final APIEventToEntityConverters converters = mock(APIEventToEntityConverters.class);
    private final EventToEntityConverter converter = mock(EventToEntityConverter.class);
    private final ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);

    @ParameterizedTest
    @MethodSource("terminalEntities")
    void should_saveBatchBeforePublishingTerminalMetadata(AuditEventEntity entity) {
        prepareEvent(entity);

        handler(VariableRetentionPolicy.TRANSIENT).receiveCloudRuntimeEvent(
            Map.of("id", "batch"),
            new CloudProcessCompletedEventImpl()
        );

        var order = inOrder(repository, publisher);
        order.verify(repository).saveAll(List.of(entity));
        order.verify(publisher).publishEvent(expected(entity));
    }

    @ParameterizedTest
    @MethodSource("terminalEntities")
    void should_notPublishCandidates_whenPolicyIsPersistent(AuditEventEntity entity) {
        prepareEvent(entity);

        handler(VariableRetentionPolicy.PERSISTENT).receiveCloudRuntimeEvent(
            Map.of("id", "batch"),
            new CloudProcessCompletedEventImpl()
        );

        then(repository).should().saveAll(List.of(entity));
        then(publisher).shouldHaveNoInteractions();
    }

    @ParameterizedTest
    @MethodSource("terminalEntities")
    void should_ignoreTerminalEventsWithoutProcessId(AuditEventEntity entity) {
        prepareEvent(entity);
        entity.setProcessInstanceId(null);

        handler(VariableRetentionPolicy.TRANSIENT).receiveCloudRuntimeEvent(
            Map.of("id", "batch"),
            new CloudProcessCompletedEventImpl()
        );

        then(publisher).shouldHaveNoInteractions();
    }

    @Test
    void should_notPublishCandidatesForRunningProcesses() {
        prepareEvent(new ProcessCreatedAuditEventEntity());

        handler(VariableRetentionPolicy.TRANSIENT).receiveCloudRuntimeEvent(
            Map.of("id", "batch"),
            new CloudProcessCompletedEventImpl()
        );

        then(publisher).shouldHaveNoInteractions();
    }

    @Test
    void should_notPublishCandidates_whenSavingFails() {
        prepareEvent(new ProcessCompletedEventEntity());
        given(repository.saveAll(any())).willThrow(new IllegalStateException("save failed"));
        var handler = handler(VariableRetentionPolicy.TRANSIENT);
        var event = new CloudProcessCompletedEventImpl();
        Map<String, Object> headers = Map.of("id", "batch");

        assertThatThrownBy(() -> handler.receiveCloudRuntimeEvent(headers, event)).hasMessage("save failed");

        then(publisher).shouldHaveNoInteractions();
    }

    @Test
    void should_publishOneBatchForDuplicateTerminalEvents() {
        var entity = new ProcessCompletedEventEntity();
        prepareEvent(entity);
        var event = new CloudProcessCompletedEventImpl();

        handler(VariableRetentionPolicy.TRANSIENT).receiveCloudRuntimeEvent(Map.of("id", "batch"), event, event);

        then(publisher).should().publishEvent(expected(entity));
        then(publisher).shouldHaveNoMoreInteractions();
    }

    @Test
    void should_ignoreNullBatch() {
        handler(VariableRetentionPolicy.TRANSIENT).receiveCloudRuntimeEvent(
            Map.of(),
            (CloudProcessCompletedEventImpl[]) null
        );

        then(repository).shouldHaveNoInteractions();
        then(publisher).shouldHaveNoInteractions();
    }

    private void prepareEvent(AuditEventEntity entity) {
        entity.setProcessInstanceId("child");
        entity.setTimestamp(1234L);
        given(converters.getConverterByEventTypeName("PROCESS_COMPLETED")).willReturn(converter);
        given(converter.convertToEntity(any())).willReturn(entity);
    }

    private VariableCleanupCandidatesEvent expected(AuditEventEntity entity) {
        return new VariableCleanupCandidatesEvent(
            Set.of(
                new VariableCleanupCandidateRequest(
                    entity.getProcessInstanceId(),
                    VariableCleanupType.AUDIT,
                    entity.getTimestamp()
                )
            )
        );
    }

    private AuditConsumerChannelHandlerImpl handler(VariableRetentionPolicy policy) {
        return new AuditConsumerChannelHandlerImpl(repository, converters, policy, publisher);
    }

    private static Stream<AuditEventEntity> terminalEntities() {
        return Stream.of(new ProcessCompletedEventEntity(), new ProcessCancelledAuditEventEntity());
    }
}
