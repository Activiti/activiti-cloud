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
package org.activiti.cloud.common.messaging.config.test;

import static org.activiti.cloud.common.messaging.config.AbstractFunctionalBindingConfiguration.getInBinding;
import static org.activiti.cloud.common.messaging.config.FunctionRouterConfiguration.FUNCTION_DESTINATION;
import static org.activiti.cloud.common.messaging.config.InputBindingConfiguration.INPUT_BINDING;
import static org.activiti.cloud.common.messaging.config.OutputBindingConfiguration.OUTPUT_BINDING;
import static org.activiti.cloud.common.messaging.config.test.TestBindingsChannels.AUDIT_CONSUMER;
import static org.activiti.cloud.common.messaging.config.test.TestBindingsChannels.AUDIT_PRODUCER;
import static org.activiti.cloud.common.messaging.config.test.TestBindingsChannels.COMMAND_CONSUMER;
import static org.activiti.cloud.common.messaging.config.test.TestBindingsChannels.COMMAND_RESULTS;
import static org.activiti.cloud.common.messaging.config.test.TestBindingsChannels.QUERY_CONSUMER;
import static org.assertj.core.api.AssertionsForClassTypes.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.cloud.function.context.FunctionRegistration.REGISTRATION_NAME_SUFFIX;

import com.github.benmanes.caffeine.cache.Cache;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import org.activiti.cloud.common.messaging.ActivitiCloudMessagingProperties;
import org.activiti.cloud.common.messaging.config.FunctionBindingConfiguration.BindingResolver;
import org.activiti.cloud.common.messaging.config.FunctionBindingPropertySource;
import org.activiti.cloud.common.messaging.config.IdempotentReceiverMetadataStore;
import org.activiti.cloud.common.messaging.config.SimpleTransactionalMetadataStore;
import org.activiti.cloud.common.messaging.functional.FunctionBinding;
import org.activiti.cloud.common.messaging.functional.IdempotentReceiverKey;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.cloud.function.context.FunctionRegistry;
import org.springframework.cloud.stream.binder.test.EnableTestBinder;
import org.springframework.cloud.stream.binder.test.InputDestination;
import org.springframework.cloud.stream.binder.test.OutputDestination;
import org.springframework.cloud.stream.config.BindingServiceProperties;
import org.springframework.cloud.stream.function.StreamFunctionProperties;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.integration.metadata.ConcurrentMetadataStore;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageHeaders;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@SpringBootTest(
    properties = {
        "activiti.cloud.application.name=foo",
        "spring.application.name=bar",
        "activiti.cloud.messaging.destination-transformers-enabled=false",
        "spring.cloud.stream.bindings.commandConsumer.destination=commandConsumer",
        "spring.cloud.stream.bindings.commandConsumer.group=${spring.application.name}",
        "spring.cloud.stream.bindings.auditProducer.destination=engineEvents",
        "spring.cloud.stream.bindings.auditConsumer.destination=engineEvents",
        "spring.cloud.stream.bindings.queryConsumer.destination=engineEvents",
        "spring.cloud.stream.bindings.commandResults.destination=commandResults",
    }
)
@EnableTestBinder
@Import({ IdempotentFunctionBindingIT.ApplicationConfig.class })
@ExtendWith(OutputCaptureExtension.class)
public class IdempotentFunctionBindingIT {

    static final String FUNCTION_HANDLER_NAME = "queryConsumerHandler";
    static final String FUNCTION_PROCESSOR_NAME = "commandProcessorHandler";
    static final String FUNCTION_AUDIT_SUPPLIER_NAME = "auditProducer" + OUTPUT_BINDING;
    static final String FUNCTION_COMMAND_SUPPLIER_NAME = "commandResults" + OUTPUT_BINDING;
    static final String FUNCTION_COMMAND_CONSUMER_NAME = "commandConsumer" + INPUT_BINDING;
    static final String FUNCTION_AUDIT_CONSUMER_NAME = "auditConsumer" + INPUT_BINDING;
    static final String FUNCTION_QUERY_CONSUMER_NAME = "queryConsumer" + INPUT_BINDING;

    private static Message<?> consumerMessage = null;

    @Autowired
    private IdempotentTestBindingsChannels channels;

    @Autowired
    private FunctionBindingPropertySource functionBindingPropertySource;

    @Autowired
    private FunctionRegistry functionRegistry;

    @Autowired
    protected StreamFunctionProperties streamFunctionProperties;

    @Autowired
    private BindingResolver bindingResolver;

    @Autowired
    private BindingServiceProperties bindingServiceProperties;

    @Autowired
    protected ConfigurableApplicationContext context;

    @Autowired
    private InputDestination input;

    @Autowired
    private OutputDestination output;

    @Autowired
    protected ActivitiCloudMessagingProperties messagingProperties;

    @Autowired
    @IdempotentReceiverMetadataStore
    private ConcurrentMetadataStore idempotentReceiverMetadataStore;

    @Autowired
    private Cache<String, String> idempotentReceiverMetadataStoreCache;

    @TestConfiguration
    static class ApplicationConfig implements IdempotentTestBindingsChannels {

        @Bean(FUNCTION_HANDLER_NAME)
        @IdempotentReceiverKey(AUDIT_PRODUCER)
        @FunctionBinding(input = QUERY_CONSUMER)
        public TransactionalConsumer queryConsumerHandler() {
            return new TransactionalConsumer(message -> {
                consumerMessage = message;
            });
        }

        @Bean(FUNCTION_PROCESSOR_NAME)
        @FunctionBinding(input = COMMAND_CONSUMER, output = COMMAND_RESULTS)
        public Function<Message<?>, Message<?>> commandProcessorHandler(TestBindingsChannels channels) {
            return message -> {
                assertThat(message).isNotNull();
                Message outMessage = MessageBuilder.withPayload(message.getPayload())
                    .setHeader("type", "Test Send")
                    .build();
                channels.auditProducer().send(outMessage);
                return MessageBuilder.withPayload(message.getPayload()).setHeader("type", "Test Reply").build();
            };
        }

        static class TransactionalConsumer implements Consumer<Message<?>> {

            private final Consumer<Message<?>> delegate;

            TransactionalConsumer(Consumer<Message<?>> delegate) {
                this.delegate = delegate;
            }

            @Override
            @Transactional(propagation = Propagation.REQUIRES_NEW)
            public void accept(Message<?> message) {
                assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();

                delegate.accept(message);
            }
        }
    }

    @BeforeEach
    public void setUp() {
        consumerMessage = null;
        output.clear();
        idempotentReceiverMetadataStoreCache.asMap().clear();
    }

    @Test
    public void testFunctionDefinitions() {
        // given
        String functionDefinitions = (String) functionBindingPropertySource.getProperty(
            FunctionBindingPropertySource.SPRING_CLOUD_FUNCTION_DEFINITION
        );

        assertThat(functionDefinitions).isNotNull();

        String[] functions = functionDefinitions.split(";");

        // then
        assertThat(functions).doesNotContain(
            FUNCTION_AUDIT_SUPPLIER_NAME,
            FUNCTION_COMMAND_SUPPLIER_NAME,
            FUNCTION_HANDLER_NAME,
            FUNCTION_PROCESSOR_NAME
        );
    }

    @Test
    public void testOutputBindingsDefinitions() {
        // then
        assertThat(context.getBean(TestBindingsChannels.AUDIT_PRODUCER, MessageChannel.class)).isNotNull();
        assertThat(bindingServiceProperties.getOutputBindings()).contains(FUNCTION_AUDIT_SUPPLIER_NAME);
        assertThat(streamFunctionProperties.getOutputBindings(FUNCTION_AUDIT_SUPPLIER_NAME)).isEqualTo(
            Arrays.asList(TestBindingsChannels.AUDIT_PRODUCER)
        );

        assertThat(context.getBean(COMMAND_RESULTS, MessageChannel.class)).isNotNull();
        assertThat(bindingServiceProperties.getOutputBindings()).contains(FUNCTION_COMMAND_SUPPLIER_NAME);
        assertThat(streamFunctionProperties.getOutputBindings(FUNCTION_COMMAND_SUPPLIER_NAME)).isEqualTo(
            Arrays.asList(COMMAND_RESULTS)
        );
    }

    @Test
    void testInputBindingsDefinitions() {
        Assertions.assertThat(context.getBean(COMMAND_CONSUMER, MessageChannel.class)).isNotNull();
        Assertions.assertThat(bindingServiceProperties.getInputBindings()).contains(FUNCTION_COMMAND_CONSUMER_NAME);
        Assertions.assertThat(
            streamFunctionProperties.getBindings().get(getInBinding(FUNCTION_COMMAND_CONSUMER_NAME))
        ).isEqualTo(COMMAND_CONSUMER);

        Assertions.assertThat(context.getBean(AUDIT_CONSUMER, MessageChannel.class)).isNotNull();
        Assertions.assertThat(bindingServiceProperties.getInputBindings()).contains(FUNCTION_AUDIT_CONSUMER_NAME);
        Assertions.assertThat(
            streamFunctionProperties.getBindings().get(getInBinding(FUNCTION_AUDIT_CONSUMER_NAME))
        ).isEqualTo(AUDIT_CONSUMER);

        Assertions.assertThat(context.getBean(QUERY_CONSUMER, MessageChannel.class)).isNotNull();
        Assertions.assertThat(bindingServiceProperties.getInputBindings()).contains(FUNCTION_QUERY_CONSUMER_NAME);
        Assertions.assertThat(
            streamFunctionProperties.getBindings().get(getInBinding(FUNCTION_QUERY_CONSUMER_NAME))
        ).isEqualTo(QUERY_CONSUMER);
    }

    @Test
    public void testFunctionRegistry() {
        assertThat(functionRegistry.<Object>lookup(FUNCTION_HANDLER_NAME + REGISTRATION_NAME_SUFFIX)).isNotNull();
        assertThat(functionRegistry.<Object>lookup(FUNCTION_PROCESSOR_NAME + REGISTRATION_NAME_SUFFIX)).isNotNull();
        assertThat(functionRegistry.<Object>lookup(FUNCTION_AUDIT_SUPPLIER_NAME)).isNull();
        assertThat(functionRegistry.<Object>lookup(FUNCTION_COMMAND_SUPPLIER_NAME)).isNull();
    }

    @Test
    public void testStreamBindings() {
        assertThat(streamFunctionProperties.getInputBindings(FUNCTION_HANDLER_NAME)).matches(
            bindings -> bindings == null || bindings.isEmpty()
        );
        assertThat(streamFunctionProperties.getOutputBindings(FUNCTION_HANDLER_NAME)).matches(
            bindings -> bindings == null || bindings.isEmpty()
        );

        assertThat(streamFunctionProperties.getInputBindings(FUNCTION_PROCESSOR_NAME)).matches(
            bindings -> bindings == null || bindings.isEmpty()
        );
        assertThat(streamFunctionProperties.getOutputBindings(FUNCTION_PROCESSOR_NAME)).matches(
            bindings -> bindings == null || bindings.isEmpty()
        );

        assertThat(streamFunctionProperties.getInputBindings(FUNCTION_AUDIT_SUPPLIER_NAME)).matches(
            bindings -> bindings == null || bindings.isEmpty()
        );
        assertThat(streamFunctionProperties.getOutputBindings(FUNCTION_AUDIT_SUPPLIER_NAME)).matches(
            bindings -> bindings.size() == 1 && bindings.contains(TestBindingsChannels.AUDIT_PRODUCER)
        );

        assertThat(streamFunctionProperties.getInputBindings(FUNCTION_COMMAND_SUPPLIER_NAME)).matches(
            bindings -> bindings == null || bindings.isEmpty()
        );
        assertThat(streamFunctionProperties.getOutputBindings(FUNCTION_COMMAND_SUPPLIER_NAME)).matches(
            bindings -> bindings.size() == 1 && bindings.contains(COMMAND_RESULTS)
        );
    }

    @Test
    public void testConsumerBindings() {
        // given
        Message<String> message = MessageBuilder.withPayload("Test")
            .setHeader(AUDIT_PRODUCER, UUID.randomUUID().toString())
            .setHeader("type", "Test Consumer")
            .build();

        // when
        send(message, "engineEvents");

        // then
        await().untilAsserted(() -> {
            assertThat(consumerMessage).isNotNull();
            assertThat(consumerMessage.getHeaders().get("type", String.class)).isEqualTo("Test Consumer");
        });
    }

    @Test
    public void testFunctionBindings() {
        // given
        Message<String> message = MessageBuilder.withPayload("Test").setHeader("type", "Test Consumer").build();

        // when
        channels.commandConsumer().send(message);

        // then
        await().untilAsserted(() -> {
            assertThat(consumerMessage).isNotNull();
            assertThat(consumerMessage.getHeaders().get("type", String.class)).isEqualTo("Test Send");

            Message<?> outputMessage = output.receive(1000, bindingResolver.getBindingDestination(COMMAND_RESULTS));
            assertThat(outputMessage).isNotNull();
            assertThat(outputMessage.getHeaders().get("type", String.class)).isEqualTo("Test Reply");
        });
    }

    @Test
    public void testIdempotentConsumerBindings(CapturedOutput capturedOutput) {
        // given
        final var auditProducerMessageId = UUID.randomUUID().toString();

        Message<String> message = MessageBuilder.withPayload("Test")
            .setHeader(AUDIT_PRODUCER, auditProducerMessageId)
            .setHeader("type", "Test Consumer")
            .build();

        // when
        send(message, "engineEvents");

        // then
        await().untilAsserted(() -> {
            assertThat(consumerMessage).isNotNull();
            assertThat(consumerMessage.getHeaders().get("type", String.class)).isEqualTo("Test Consumer");
        });

        assertThat(
            idempotentReceiverMetadataStore.get(QUERY_CONSUMER.concat(":").concat(auditProducerMessageId))
        ).isNotNull();

        consumerMessage = null;

        send(message, "engineEvents");

        // then
        await().untilAsserted(() -> {
            assertThat(capturedOutput.getAll()).contains(
                "Discarding duplicate message for consumer %s".formatted(FUNCTION_HANDLER_NAME)
            );
        });

        await()
            .pollDelay(Duration.ofSeconds(1))
            .untilAsserted(() -> {
                assertThat(consumerMessage).isNull();
            });
    }

    @Test
    public void testIdempotentInputBindings(CapturedOutput capturedOutput) {
        // given
        final var commandConsumerMessageId = UUID.randomUUID().toString();
        Message<String> message = MessageBuilder.withPayload("Test")
            .setHeader(COMMAND_CONSUMER, commandConsumerMessageId)
            .setHeader("type", "Test Consumer")
            .build();

        // when
        channels.commandConsumer().send(message);

        // then
        await().untilAsserted(() -> {
            assertThat(consumerMessage).isNotNull();
            assertThat(consumerMessage.getHeaders().get("type", String.class)).isEqualTo("Test Send");
        });

        Message<?> outputMessage = output.receive(1000, bindingResolver.getBindingDestination(COMMAND_RESULTS));
        assertThat(outputMessage).isNotNull();
        assertThat(outputMessage.getHeaders().get("type", String.class)).isEqualTo("Test Reply");
        assertThat(outputMessage.getHeaders().get(COMMAND_CONSUMER, String.class)).isNotNull();
        assertThat(outputMessage.getHeaders().get(COMMAND_RESULTS, String.class)).isNotNull();

        assertThat(
            idempotentReceiverMetadataStore.get(COMMAND_CONSUMER.concat(":").concat(commandConsumerMessageId))
        ).isNotNull();

        consumerMessage = null;

        // when
        channels.commandConsumer().send(message);

        // then
        await().untilAsserted(() -> {
            assertThat(capturedOutput.getAll())
                .contains(
                    "Received duplicate message key %s:%s sent to %s input binding".formatted(
                        COMMAND_CONSUMER,
                        commandConsumerMessageId,
                        COMMAND_CONSUMER
                    )
                )
                .contains("Discarding duplicate message for consumer %s".formatted(FUNCTION_PROCESSOR_NAME));
        });

        await()
            .pollDelay(Duration.ofSeconds(1))
            .untilAsserted(() -> {
                assertThat(consumerMessage).isNull();
            });

        assertThat(output.receive(1000, bindingResolver.getBindingDestination(COMMAND_RESULTS))).isNull();
    }

    @Test
    void testIdempotentOutputBindings() {
        final var message = MessageBuilder.withPayload(List.of()).build();

        assertThat(channels.auditProducer().send(message)).isTrue();

        final var result = output.receive(1000, "engineEvents");

        assertThat(result)
            .isNotNull()
            .extracting(Message::getHeaders)
            .isInstanceOfSatisfying(MessageHeaders.class, messageHeaders ->
                assertThat(messageHeaders.containsKey("auditProducer")).isTrue()
            );
    }

    @Test
    void idempotentReceiverMetadataStore() {
        assertThat(idempotentReceiverMetadataStore).isInstanceOf(SimpleTransactionalMetadataStore.class);
    }

    protected void send(Message<String> message, String destination) {
        final var messageToSend = Optional.of(message)
            .filter(it -> messagingProperties.getFunctionRouter().isEnabled())
            .map(it -> MessageBuilder.fromMessage(message).setHeader(FUNCTION_DESTINATION, destination).build())
            .orElse(message);

        input.send(messageToSend, destination);
    }
}
