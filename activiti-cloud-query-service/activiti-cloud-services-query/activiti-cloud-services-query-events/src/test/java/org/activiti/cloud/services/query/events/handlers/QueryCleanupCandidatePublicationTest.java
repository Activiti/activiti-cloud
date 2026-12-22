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
package org.activiti.cloud.services.query.events.handlers;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;

import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.activiti.cloud.api.model.shared.events.CloudRuntimeEvent;
import org.activiti.cloud.api.model.shared.impl.events.CloudRuntimeEventImpl;
import org.activiti.cloud.api.process.model.impl.events.CloudProcessCancelledEventImpl;
import org.activiti.cloud.api.process.model.impl.events.CloudProcessCompletedEventImpl;
import org.activiti.cloud.api.process.model.impl.events.CloudProcessCreatedEventImpl;
import org.activiti.cloud.common.model.entity.VariableCleanupType;
import org.activiti.cloud.common.model.event.VariableCleanupCandidateRequest;
import org.activiti.cloud.common.model.event.VariableCleanupCandidatesEvent;
import org.activiti.cloud.common.properties.VariableRetentionPolicy;
import org.activiti.cloud.services.query.app.QueryConsumerChannelHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.context.ApplicationEventPublisher;

class QueryCleanupCandidatePublicationTest {

    private final QueryEventHandlerContext handlers = mock(QueryEventHandlerContext.class);
    private final QueryEventHandlerContextOptimizer optimizer = mock(QueryEventHandlerContextOptimizer.class);
    private final EntityManager entityManager = mock(EntityManager.class);
    private final ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);

    @BeforeEach
    void configureOptimizer() {
        given(optimizer.optimize(anyList())).willAnswer(call -> call.getArgument(0));
    }

    @Test
    void should_publishOriginalBatchCandidatesOnce_afterAllChunksAreFlushed() {
        var completed = new CloudProcessCompletedEventImpl();
        completed.setProcessInstanceId("child");
        var created = new CloudProcessCreatedEventImpl();
        List<CloudRuntimeEvent<?, ?>> events = List.of(completed, created);

        consumer(VariableRetentionPolicy.TRANSIENT).chunkSize(1).receive(events, Map.of());

        var order = inOrder(handlers, entityManager, publisher);
        order.verify(handlers).handle(created);
        order.verify(entityManager).flush();
        order.verify(entityManager).clear();
        order.verify(handlers).handle(completed);
        order.verify(entityManager).flush();
        order.verify(entityManager).clear();
        order.verify(publisher).publishEvent(expected(completed));
        then(publisher).shouldHaveNoMoreInteractions();
    }

    @ParameterizedTest
    @MethodSource("terminalEvents")
    void should_publishCompletionAndCancellationMetadata(CloudRuntimeEventImpl<?, ?> event) {
        event.setProcessInstanceId("process");

        consumer(VariableRetentionPolicy.TRANSIENT).receive(List.of(event), Map.of());

        then(publisher).should().publishEvent(expected(event));
    }

    @ParameterizedTest
    @MethodSource("terminalEvents")
    void should_notPublishCandidates_whenPolicyIsPersistent(CloudRuntimeEventImpl<?, ?> event) {
        event.setProcessInstanceId("process");

        consumer(VariableRetentionPolicy.PERSISTENT).receive(List.of(event), Map.of());

        then(handlers).should().handle(event);
        then(publisher).shouldHaveNoInteractions();
    }

    @ParameterizedTest
    @MethodSource("terminalEvents")
    void should_ignoreTerminalEventsWithoutProcessId(CloudRuntimeEventImpl<?, ?> event) {
        consumer(VariableRetentionPolicy.TRANSIENT).receive(List.of(event), Map.of());

        then(publisher).shouldHaveNoInteractions();
    }

    @Test
    void should_notPublishCandidatesForRunningProcesses() {
        var event = new CloudProcessCreatedEventImpl();
        event.setProcessInstanceId("process");

        consumer(VariableRetentionPolicy.TRANSIENT).receive(List.of(event), Map.of());

        then(publisher).shouldHaveNoInteractions();
    }

    @Test
    void should_publishOneBatchForDuplicateTerminalEvents() {
        var event = new CloudProcessCompletedEventImpl();
        event.setProcessInstanceId("process");

        consumer(VariableRetentionPolicy.TRANSIENT).receive(List.of(event, event), Map.of());

        then(publisher).should().publishEvent(expected(event));
        then(publisher).shouldHaveNoMoreInteractions();
    }

    @Test
    void should_notPublishCandidates_whenEventHandlingFails() {
        var event = new CloudProcessCompletedEventImpl();
        event.setProcessInstanceId("process");
        willThrow(new IllegalStateException("handler failed")).given(handlers).handle(event);
        var consumer = consumer(VariableRetentionPolicy.TRANSIENT);
        List<CloudRuntimeEvent<?, ?>> events = List.of(event);

        assertThatThrownBy(() -> consumer.receive(events, Map.of())).hasMessage("handler failed");

        then(publisher).shouldHaveNoInteractions();
        then(entityManager).should().clear();
    }

    private VariableCleanupCandidatesEvent expected(CloudRuntimeEvent<?, ?> event) {
        return new VariableCleanupCandidatesEvent(
            Set.of(
                new VariableCleanupCandidateRequest(
                    event.getProcessInstanceId(),
                    VariableCleanupType.QUERY,
                    event.getTimestamp()
                )
            )
        );
    }

    private QueryConsumerChannelHandler consumer(VariableRetentionPolicy policy) {
        return new QueryConsumerChannelHandler(handlers, optimizer, entityManager, policy, publisher);
    }

    private static Stream<CloudRuntimeEventImpl<?, ?>> terminalEvents() {
        return Stream.of(new CloudProcessCompletedEventImpl(), new CloudProcessCancelledEventImpl());
    }
}
