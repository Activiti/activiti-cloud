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
package org.activiti.cloud.services.audit.jpa.streams.config;

import jakarta.persistence.EntityManager;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import org.activiti.cloud.api.model.shared.events.CloudRuntimeEvent;
import org.activiti.cloud.common.cleanup.job.VariableCleanupCandidateProcessor;
import org.activiti.cloud.common.cleanup.job.VariableCleanupJob;
import org.activiti.cloud.common.cleanup.repository.JdbcVariableCleanupCandidateRepository;
import org.activiti.cloud.common.messaging.functional.FunctionBinding;
import org.activiti.cloud.common.messaging.functional.IdempotentConsumer;
import org.activiti.cloud.common.model.entity.VariableCleanupType;
import org.activiti.cloud.common.properties.VariableCleanupProperties;
import org.activiti.cloud.services.audit.api.converters.APIEventToEntityConverters;
import org.activiti.cloud.services.audit.api.streams.AuditConsumerChannelHandler;
import org.activiti.cloud.services.audit.api.streams.AuditConsumerChannels;
import org.activiti.cloud.services.audit.jpa.cleanup.variable.EventsRuntimeVariableCleanup;
import org.activiti.cloud.services.audit.jpa.cleanup.variable.transientpolicy.EventsTransientRuntimeVariableCleanup;
import org.activiti.cloud.services.audit.jpa.cleanup.variable.transientpolicy.payload.IntegrationPayloadUpdateStrategy;
import org.activiti.cloud.services.audit.jpa.cleanup.variable.transientpolicy.payload.MessagePayloadUpdateStrategy;
import org.activiti.cloud.services.audit.jpa.cleanup.variable.transientpolicy.payload.PayloadBatchWriter;
import org.activiti.cloud.services.audit.jpa.cleanup.variable.transientpolicy.payload.PayloadUpdateStrategy;
import org.activiti.cloud.services.audit.jpa.cleanup.variable.transientpolicy.payload.SignalPayloadUpdateStrategy;
import org.activiti.cloud.services.audit.jpa.cleanup.variable.transientpolicy.payload.VariablePayloadUpdateStrategy;
import org.activiti.cloud.services.audit.jpa.repository.EventsRepository;
import org.activiti.cloud.services.audit.jpa.streams.AuditConsumerChannelHandlerImpl;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.integration.core.GenericHandler;
import org.springframework.integration.dsl.IntegrationFlow;
import org.springframework.integration.dsl.MessageChannels;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageHandlingException;
import org.springframework.messaging.support.ErrorMessage;

@AutoConfiguration
public class AuditJPAStreamsAutoConfiguration {

    private static final Logger LOGGER = LoggerFactory.getLogger(AuditJPAStreamsAutoConfiguration.class);
    public static final String PARTITIONED_AUDIT_CONSUMER_INTEGRATION_FLOW_INPUT =
        "partitionedAuditConsumerIntegrationFlowInput";
    public static final String PARTITIONED_AUDIT_CONSUMER_ERROR_CHANNEL = "partitionedAuditConsumerErrorChannel";

    @Bean
    @ConditionalOnMissingBean(name = "auditVariableCleanupJob")
    @ConditionalOnProperty(
        name = "activiti.cloud.processing-data.variables.retention-policy",
        havingValue = "TRANSIENT"
    )
    public VariableCleanupJob auditVariableCleanupJob(
        JdbcVariableCleanupCandidateRepository repository,
        VariableCleanupCandidateProcessor processor,
        VariableCleanupProperties properties,
        EventsRuntimeVariableCleanup cleanup
    ) {
        return new VariableCleanupJob(repository, processor, properties, VariableCleanupType.AUDIT, cleanup);
    }

    @Bean
    @ConditionalOnMissingBean
    public AuditConsumerChannelHandler auditConsumerChannelHandler(
        EventsRepository eventsRepository,
        APIEventToEntityConverters eventConverters,
        ApplicationEventPublisher eventPublisher,
        VariableCleanupProperties cleanupProperties
    ) {
        return new AuditConsumerChannelHandlerImpl(
            eventsRepository,
            eventConverters,
            cleanupProperties.retentionPolicy(),
            eventPublisher
        );
    }

    @Bean
    @ConditionalOnMissingBean
    public PayloadBatchWriter auditPayloadBatchWriter(EntityManager entityManager) {
        return new PayloadBatchWriter(entityManager);
    }

    @Bean
    @ConditionalOnMissingBean(VariablePayloadUpdateStrategy.class)
    public VariablePayloadUpdateStrategy auditVariablePayloadUpdateStrategy(PayloadBatchWriter payloadBatchWriter) {
        return new VariablePayloadUpdateStrategy(payloadBatchWriter);
    }

    @Bean
    @ConditionalOnMissingBean(IntegrationPayloadUpdateStrategy.class)
    public IntegrationPayloadUpdateStrategy auditIntegrationPayloadUpdateStrategy(
        PayloadBatchWriter payloadBatchWriter
    ) {
        return new IntegrationPayloadUpdateStrategy(payloadBatchWriter);
    }

    @Bean
    @ConditionalOnMissingBean(MessagePayloadUpdateStrategy.class)
    public MessagePayloadUpdateStrategy auditMessagePayloadUpdateStrategy(PayloadBatchWriter payloadBatchWriter) {
        return new MessagePayloadUpdateStrategy(payloadBatchWriter);
    }

    @Bean
    @ConditionalOnMissingBean(SignalPayloadUpdateStrategy.class)
    public SignalPayloadUpdateStrategy auditSignalPayloadUpdateStrategy(PayloadBatchWriter payloadBatchWriter) {
        return new SignalPayloadUpdateStrategy(payloadBatchWriter);
    }

    @Bean
    @ConditionalOnMissingBean(EventsRuntimeVariableCleanup.class)
    public EventsRuntimeVariableCleanup auditPayloadCleanup(
        EntityManager entityManager,
        @Value("${activiti.cloud.processing-data.variables.cleanup-batch-size:100}") int pageSize,
        List<PayloadUpdateStrategy> payloadUpdateStrategies
    ) {
        return new EventsTransientRuntimeVariableCleanup(entityManager, payloadUpdateStrategies, pageSize);
    }

    @Bean
    @IdempotentConsumer("auditProducer")
    @FunctionBinding(input = AuditConsumerChannels.AUDIT_CONSUMER)
    public Consumer<Message<List<CloudRuntimeEvent<?, ?>>>> auditConsumerChannelHandlerConsumer(
        IntegrationFlow partitionedAuditConsumerIntegrationFlow
    ) {
        return message -> partitionedAuditConsumerIntegrationFlow.getInputChannel().send(message);
    }

    @Bean
    public IntegrationFlow partitionedAuditConsumerIntegrationFlow(
        AuditConsumerPartitionedChannelCountProvider auditConsumerPartitionedChannelCountProvider,
        AuditConsumerPartitionedChannelKeySelector auditConsumerPartitionedChannelKeySelector,
        GenericHandler<List<CloudRuntimeEvent<?, ?>>> genericAuditConsumerChannelHandlerAdapter,
        @Value("${activiti.cloud.query.consumer.worker-queue-size:10}") Integer workerQueueSize
    ) {
        LOGGER.info(
            "Initializing AuditJPAStreamsAutoConfiguration with {} partitioned channel count using worker-queue size {}",
            auditConsumerPartitionedChannelCountProvider.get(),
            workerQueueSize
        );
        return IntegrationFlow.from(PARTITIONED_AUDIT_CONSUMER_INTEGRATION_FLOW_INPUT)
            .gateway(
                request ->
                    request
                        .enrichHeaders(headers -> headers.errorChannel(PARTITIONED_AUDIT_CONSUMER_ERROR_CHANNEL, true))
                        .channel(
                            MessageChannels.partitioned(auditConsumerPartitionedChannelCountProvider.get())
                                .partitionKey(auditConsumerPartitionedChannelKeySelector)
                                .workerQueueSize(workerQueueSize)
                        )
                        .handle(genericAuditConsumerChannelHandlerAdapter),
                gatewayEndpointSpec -> gatewayEndpointSpec.requiresReply(false).replyTimeout(0L)
            )
            .get();
    }

    @Bean
    public IntegrationFlow partitionedAuditConsumerErrorIntegrationFlow() {
        return IntegrationFlow.from(PARTITIONED_AUDIT_CONSUMER_ERROR_CHANNEL)
            .handle(message -> {
                if (message instanceof ErrorMessage errorMessage) {
                    final var exception = errorMessage.getPayload();
                    final var failedMessage =
                        exception instanceof MessageHandlingException
                            ? ((MessageHandlingException) exception).getFailedMessage()
                            : errorMessage.getOriginalMessage();

                    LOGGER.error(
                        "{} while handling {} for partition thread {}",
                        exception.getMessage(),
                        failedMessage,
                        Thread.currentThread().getName(),
                        Optional.ofNullable(exception.getCause()).orElse(exception)
                    );
                } else {
                    LOGGER.error(
                        "Unexpected message type {} on {}: {}",
                        message.getClass(),
                        PARTITIONED_AUDIT_CONSUMER_ERROR_CHANNEL,
                        message
                    );
                }
            })
            .get();
    }

    @Bean
    @ConditionalOnMissingBean
    AuditConsumerPartitionedChannelCountProvider auditConsumerPartitionedChannelCountProvider() {
        return () -> Runtime.getRuntime().availableProcessors() * 2;
    }

    @Bean
    AuditConsumerPartitionedChannelKeySelector auditConsumerPartitionedChannelKeySelector() {
        return new DefaultConsumerPartitionedChannelKeySelector();
    }

    @Bean
    GenericHandler<List<CloudRuntimeEvent<?, ?>>> genericAuditConsumerChannelHandlerAdapter(
        AuditConsumerChannelHandler auditConsumerChannelHandler
    ) {
        return (payload, headers) -> {
            final var events = Optional.ofNullable(payload)
                .orElseGet(Collections::emptyList)
                .toArray(CloudRuntimeEvent[]::new);

            LOGGER.debug(
                "Handling {} events with root process instance id {} on partition thread: {}",
                events.length,
                headers.get(AuditConsumerPartitionedChannelKeySelector.ROOT_PROCESS_INSTANCE_ID),
                Thread.currentThread().getName()
            );

            auditConsumerChannelHandler.receiveCloudRuntimeEvent(headers, events);

            return null;
        };
    }
}
