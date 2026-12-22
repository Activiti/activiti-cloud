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
package org.activiti.cloud.conf;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import jakarta.persistence.EntityManager;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import org.activiti.cloud.api.model.shared.events.CloudRuntimeEvent;
import org.activiti.cloud.api.process.model.impl.events.CloudProcessCompletedEventImpl;
import org.activiti.cloud.common.cleanup.job.VariableCleanupCandidateProcessor;
import org.activiti.cloud.common.cleanup.repository.JdbcVariableCleanupCandidateRepository;
import org.activiti.cloud.common.model.entity.VariableCleanupCandidate;
import org.activiti.cloud.common.model.entity.VariableCleanupType;
import org.activiti.cloud.common.model.event.VariableCleanupCandidateRequest;
import org.activiti.cloud.common.model.event.VariableCleanupCandidatesEvent;
import org.activiti.cloud.common.properties.VariableCleanupProperties;
import org.activiti.cloud.common.properties.VariableRetentionPolicy;
import org.activiti.cloud.services.query.app.QueryConsumerMessageHandler;
import org.activiti.cloud.services.query.events.handlers.QueryEventHandlerContext;
import org.activiti.cloud.services.query.events.handlers.QueryEventHandlerContextOptimizer;
import org.activiti.cloud.services.query.events.handlers.cleanup.variable.QueryRuntimeVariableCleanup;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.integration.config.EnableIntegration;
import org.springframework.integration.dsl.IntegrationFlow;
import org.springframework.integration.test.context.SpringIntegrationTest;
import org.springframework.integration.transaction.PseudoTransactionManager;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.support.ErrorMessage;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.support.TransactionTemplate;

@SpringIntegrationTest
@SpringJUnitConfig(QueryConsumerAutoConfigurationTest.TestConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class QueryConsumerAutoConfigurationTest {

    @Autowired
    private MessageChannel partitionedQueryConsumerErrorChannel;

    @Test
    void shouldHandleErrorMessageInPartitionedQueryConsumerErrorIntegrationFlow(CapturedOutput output) {
        ErrorMessage errorMessage = new ErrorMessage(
            new MessagingException("Error message"),
            MessageBuilder.withPayload("payload").build()
        );

        assertThat(partitionedQueryConsumerErrorChannel).isNotNull();
        assertThatCode(() -> partitionedQueryConsumerErrorChannel.send(errorMessage)).doesNotThrowAnyException();
        assertThat(output).contains("Error message while handling GenericMessage [payload=payload");
    }

    @Test
    void shouldHandleUnexpectedMessageTypeInPartitionedQueryConsumerErrorIntegrationFlow(CapturedOutput output) {
        assertThatCode(() ->
            partitionedQueryConsumerErrorChannel.send(MessageBuilder.withPayload("unexpected").build())
        ).doesNotThrowAnyException();
        assertThat(output).contains(
            " Unexpected message type class org.springframework.messaging.support.GenericMessage"
        );
    }

    @Test
    void should_publishCandidates_whenPolicyIsTransient() {
        var eventPublisher = mock(ApplicationEventPublisher.class);

        var handled = handleMessage(eventPublisher, VariableRetentionPolicy.TRANSIENT);

        verify(eventPublisher).publishEvent(
            new VariableCleanupCandidatesEvent(
                Set.of(
                    new VariableCleanupCandidateRequest(
                        "process",
                        VariableCleanupType.QUERY,
                        handled.message().getPayload().getFirst().getTimestamp()
                    )
                )
            )
        );
        verify(handled.channel()).send(handled.message());
    }

    @Test
    void should_sendMessageWithoutCandidates_whenPolicyIsPersistent() {
        var eventPublisher = mock(ApplicationEventPublisher.class);

        var handled = handleMessage(eventPublisher, VariableRetentionPolicy.PERSISTENT);

        verify(handled.channel()).send(handled.message());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void should_wireScheduledJobToQueryCleanup() {
        var repository = mock(JdbcVariableCleanupCandidateRepository.class);
        var processor = mock(VariableCleanupCandidateProcessor.class);
        var cleanup = mock(QueryRuntimeVariableCleanup.class);
        var candidate = new VariableCleanupCandidate(
            "process",
            VariableCleanupType.QUERY,
            OffsetDateTime.now().minusHours(2)
        );
        given(cleanup.supports(VariableRetentionPolicy.TRANSIENT)).willReturn(true);
        given(repository.findDue(eq(VariableCleanupType.QUERY), any())).willReturn(List.of(candidate));
        var job = new QueryConsumerAutoConfiguration().queryVariableCleanupJob(
            repository,
            processor,
            new VariableCleanupProperties(
                Duration.ofHours(1),
                VariableRetentionPolicy.TRANSIENT,
                100,
                Duration.ofMinutes(10)
            ),
            cleanup
        );

        job.run();

        verify(processor).cleanup(eq(candidate), any(), same(cleanup));
    }

    private record HandledMessage(Message<List<CloudRuntimeEvent<?, ?>>> message, MessageChannel channel) {}

    private HandledMessage handleMessage(ApplicationEventPublisher eventPublisher, VariableRetentionPolicy policy) {
        var optimizer = mock(QueryEventHandlerContextOptimizer.class);
        var flow = mock(IntegrationFlow.class);
        var channel = mock(MessageChannel.class);
        given(flow.getInputChannel()).willReturn(channel);
        QueryConsumerMessageHandler handler = new QueryConsumerAutoConfiguration().queryConsumerMessageHandler(
            mock(QueryEventHandlerContext.class),
            optimizer,
            mock(EntityManager.class),
            flow,
            100,
            eventPublisher,
            new VariableCleanupProperties(Duration.ofHours(1), policy, 100, Duration.ofMinutes(10))
        );
        var event = new CloudProcessCompletedEventImpl();
        event.setProcessInstanceId("process");
        List<CloudRuntimeEvent<?, ?>> events = List.of(event);
        var message = MessageBuilder.withPayload(events).build();
        given(optimizer.optimize(events)).willReturn(events);

        new TransactionTemplate(new PseudoTransactionManager()).executeWithoutResult(tx -> handler.accept(message));

        return new HandledMessage(message, channel);
    }

    @Configuration
    @EnableIntegration
    static class TestConfiguration {

        @Bean
        IntegrationFlow partitionedQueryConsumerErrorIntegrationFlow() {
            return new QueryConsumerAutoConfiguration().partitionedQueryConsumerErrorIntegrationFlow();
        }
    }
}
