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
package org.activiti.cloud.services.query.app;

import static java.util.Arrays.asList;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.Set;
import org.activiti.cloud.api.model.shared.events.CloudRuntimeEvent;
import org.activiti.cloud.api.process.model.impl.events.CloudProcessCompletedEventImpl;
import org.activiti.cloud.api.process.model.impl.events.CloudProcessCreatedEventImpl;
import org.activiti.cloud.api.process.model.impl.events.CloudProcessStartedEventImpl;
import org.activiti.cloud.common.model.entity.VariableCleanupType;
import org.activiti.cloud.common.model.event.VariableCleanupCandidateRequest;
import org.activiti.cloud.common.model.event.VariableCleanupCandidatesEvent;
import org.activiti.cloud.common.properties.VariableRetentionPolicy;
import org.activiti.cloud.services.query.events.handlers.QueryEventHandlerContext;
import org.activiti.cloud.services.query.events.handlers.QueryEventHandlerContextOptimizer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.integration.transaction.PseudoTransactionManager;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.transaction.support.TransactionTemplate;

@ExtendWith(MockitoExtension.class)
public class QueryConsumerMessageHandlerTest {

    private QueryConsumerMessageHandler consumer;

    @Mock
    private QueryEventHandlerContext eventHandlerContext;

    @Mock
    private QueryEventHandlerContextOptimizer optimizer;

    @Mock
    private EntityManager entityManager;

    @Mock
    private MessageChannel queryEventsChannel;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @BeforeEach
    void setUp() {
        consumer = consumer(VariableRetentionPolicy.TRANSIENT);
    }

    @Test
    void should_publishCandidatesBeforePublishingQueryEvents() {
        var event = new CloudProcessCompletedEventImpl();
        event.setProcessInstanceId("process");
        List<CloudRuntimeEvent<?, ?>> events = List.of(event);
        var message = MessageBuilder.withPayload(events).build();
        given(optimizer.optimize(events)).willReturn(events);

        new TransactionTemplate(new PseudoTransactionManager()).executeWithoutResult(tx -> consumer.accept(message));

        var order = inOrder(eventHandlerContext, entityManager, eventPublisher, queryEventsChannel);
        order.verify(eventHandlerContext).handle(event);
        order.verify(entityManager).flush();
        order.verify(entityManager).clear();
        order
            .verify(eventPublisher)
            .publishEvent(
                new VariableCleanupCandidatesEvent(
                    Set.of(
                        new VariableCleanupCandidateRequest("process", VariableCleanupType.QUERY, event.getTimestamp())
                    )
                )
            );
        order.verify(queryEventsChannel).send(message);
    }

    @Test
    void should_notPublishQueryEvents_whenCandidatePublicationFails() {
        var event = new CloudProcessCompletedEventImpl();
        event.setProcessInstanceId("process");
        List<CloudRuntimeEvent<?, ?>> events = List.of(event);
        var message = MessageBuilder.withPayload(events).build();
        given(optimizer.optimize(events)).willReturn(events);
        willThrow(new IllegalStateException("publication failed"))
            .given(eventPublisher)
            .publishEvent(any(Object.class));
        var transaction = new TransactionTemplate(new PseudoTransactionManager());

        assertThatThrownBy(() -> transaction.executeWithoutResult(_ -> consumer.accept(message)))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("publication failed");

        verify(queryEventsChannel, never()).send(any(Message.class));
    }

    @Test
    void handleMessageShouldHandleReceivedEventsAndPublishQueryEventMessage() {
        consumer = consumer(VariableRetentionPolicy.PERSISTENT);
        //given
        CloudProcessCreatedEventImpl processCreatedEvent = new CloudProcessCreatedEventImpl();
        CloudProcessStartedEventImpl processStartedEvent = new CloudProcessStartedEventImpl();

        List<CloudRuntimeEvent<?, ?>> events = asList(processCreatedEvent, processStartedEvent);
        List<CloudRuntimeEvent<?, ?>> optimizedEvents = List.of(processStartedEvent);

        final var message = MessageBuilder.withPayload(events).setHeader("foo", "bar").build();

        when(optimizer.optimize(events)).thenReturn(optimizedEvents);

        //when
        new TransactionTemplate(new PseudoTransactionManager()).executeWithoutResult(tx -> consumer.accept(message));

        //then
        verify(optimizer).optimize(events);
        verify(eventHandlerContext).handle(processStartedEvent);
        verify(entityManager).flush();
        verify(entityManager).clear();
        verify(queryEventsChannel).send(message);
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void receiveShouldNotPublishQueryEventsMessageWhenEventHandlingFails() {
        //given
        CloudProcessCreatedEventImpl processCreatedEvent = new CloudProcessCreatedEventImpl();
        List<CloudRuntimeEvent<?, ?>> events = List.of(processCreatedEvent);

        final var message = MessageBuilder.withPayload(events).setHeader("foo", "bar").build();

        when(optimizer.optimize(events)).thenReturn(events);
        doThrow(new IllegalStateException("error")).when(eventHandlerContext).handle(processCreatedEvent);

        //when
        TransactionTemplate transactionTemplate = new TransactionTemplate(new PseudoTransactionManager());
        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(tx -> consumer.accept(message)))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("error");

        //then
        verify(eventHandlerContext).handle(processCreatedEvent);
        verifyNoInteractions(eventPublisher);
        verify(entityManager, never()).flush();
        verify(entityManager).clear();
        verify(queryEventsChannel, never()).send(any(Message.class));
    }

    @Test
    void receiveShouldNotPublishQueryEventsMessageWhenTransactionIsRollback() {
        //given
        CloudProcessCreatedEventImpl processCreatedEvent = new CloudProcessCreatedEventImpl();
        List<CloudRuntimeEvent<?, ?>> events = List.of(processCreatedEvent);

        final var message = MessageBuilder.withPayload(events).setHeader("foo", "bar").build();

        when(optimizer.optimize(events)).thenReturn(events);

        //when
        TransactionTemplate transactionTemplate = new TransactionTemplate(new PseudoTransactionManager());
        assertThatThrownBy(() ->
            transactionTemplate.executeWithoutResult(tx -> {
                consumer.accept(message);

                throw new IllegalStateException("rollback");
            })
        )
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("rollback");

        //then
        verify(eventHandlerContext).handle(processCreatedEvent);
        verify(entityManager).flush();
        verify(entityManager).clear();
        verify(queryEventsChannel, never()).send(any(Message.class));
    }

    private QueryConsumerMessageHandler consumer(VariableRetentionPolicy policy) {
        return new QueryConsumerMessageHandler(
            eventHandlerContext,
            optimizer,
            entityManager,
            queryEventsChannel,
            policy,
            eventPublisher
        );
    }
}
