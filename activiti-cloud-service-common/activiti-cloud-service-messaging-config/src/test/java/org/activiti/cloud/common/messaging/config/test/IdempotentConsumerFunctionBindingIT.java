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

import static org.activiti.cloud.common.messaging.config.FunctionRouterConfiguration.FUNCTION_DESTINATION;
import static org.activiti.cloud.common.messaging.config.test.TestBindingsChannels.AUDIT_PRODUCER;
import static org.activiti.cloud.common.messaging.config.test.TestBindingsChannels.COMMAND_CONSUMER;
import static org.activiti.cloud.common.messaging.config.test.TestBindingsChannels.COMMAND_RESULTS;
import static org.activiti.cloud.common.messaging.config.test.TestBindingsChannels.INTEGRATION_REQUESTS;
import static org.activiti.cloud.common.messaging.config.test.TestBindingsChannels.INTEGRATION_RESULTS;
import static org.activiti.cloud.common.messaging.config.test.TestBindingsChannels.QUERY_CONSUMER;
import static org.activiti.cloud.common.messaging.config.test.TestBindingsChannels.SCRIPT_RUNTIME_CONSUMER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.github.benmanes.caffeine.cache.Cache;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Stream;
import org.activiti.cloud.common.messaging.ActivitiCloudMessagingProperties;
import org.activiti.cloud.common.messaging.config.FunctionBindingConfiguration.BindingResolver;
import org.activiti.cloud.common.messaging.functional.Connector;
import org.activiti.cloud.common.messaging.functional.ConnectorBinding;
import org.activiti.cloud.common.messaging.functional.ConsumerConnector;
import org.activiti.cloud.common.messaging.functional.FunctionBinding;
import org.activiti.cloud.common.messaging.functional.IdempotentConsumer;
import org.activiti.cloud.common.messaging.functional.InputBinding;
import org.activiti.cloud.common.messaging.functional.OutputBinding;
import org.activiti.cloud.common.messaging.idempotent.IdempotentConsumerInterceptorFactory;
import org.activiti.cloud.common.messaging.idempotent.IdempotentConsumerMetadataStore;
import org.activiti.cloud.common.messaging.idempotent.IdempotentMessageConsumer;
import org.activiti.cloud.common.messaging.idempotent.IdempotentMessageFunction;
import org.activiti.cloud.common.messaging.spring.integration.SimpleTransactionalMetadataStore;
import org.aopalliance.aop.Advice;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.aop.Advisor;
import org.springframework.aop.framework.Advised;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.cloud.stream.binder.test.EnableTestBinder;
import org.springframework.cloud.stream.binder.test.InputDestination;
import org.springframework.cloud.stream.binder.test.OutputDestination;
import org.springframework.cloud.stream.function.StreamBridge;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.integration.dsl.MessageChannels;
import org.springframework.integration.handler.advice.IdempotentReceiverInterceptor;
import org.springframework.integration.metadata.ConcurrentMetadataStore;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageHeaders;
import org.springframework.messaging.SubscribableChannel;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.stereotype.Component;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@SpringBootTest(
    properties = {
        "activiti.cloud.application.name=foo",
        "spring.application.name=bar",
        "application.min.version=1",
        "application.max.version=17",
        "activiti.cloud.messaging.destination-transformers-enabled=false",
        "spring.cloud.stream.bindings.commandConsumer.destination=commandConsumer",
        "spring.cloud.stream.bindings.commandConsumer.group=${spring.application.name}",
        "spring.cloud.stream.bindings.auditProducer.destination=engineEvents",
        "spring.cloud.stream.bindings.auditConsumer.destination=engineEvents",
        "spring.cloud.stream.bindings.integrationRequests.destination=auditConnector",
        "spring.cloud.stream.bindings.integrationResults.destination=integrationResults",
        "spring.cloud.stream.bindings.queryConsumer.destination=engineEvents",
        "spring.cloud.stream.bindings.commandResults.destination=commandResults",
        "spring.cloud.stream.bindings.scriptRuntimeConsumer.destination=script.EXECUTE",
        "spring.cloud.stream.bindings.scriptRuntimeConsumer.group=${spring.application.name}",
    }
)
@EnableTestBinder
@Import({
    IdempotentConsumerFunctionBindingIT.ApplicationConfig.class,
    IdempotentConsumerFunctionBindingIT.ComponentMessageConsumer.class,
})
@ExtendWith(OutputCaptureExtension.class)
public class IdempotentConsumerFunctionBindingIT {

    static final String FUNCTION_HANDLER_NAME = "queryConsumerHandler";
    static final String FUNCTION_PROCESSOR_NAME = "commandProcessorHandler";

    private static Message<?> consumerMessage = null;

    @Autowired
    private ApplicationContext applicationContext;

    @Autowired
    private IdempotentTestBindingsChannels channels;

    @Autowired
    private BindingResolver bindingResolver;

    @Autowired
    protected ConfigurableApplicationContext context;

    @Autowired
    private InputDestination input;

    @Autowired
    private OutputDestination output;

    @Autowired
    protected ActivitiCloudMessagingProperties messagingProperties;

    @Autowired
    @IdempotentConsumerMetadataStore
    private ConcurrentMetadataStore idempotentReceiverMetadataStore;

    @Autowired
    private Cache<String, String> idempotentReceiverMetadataStoreCache;

    @Autowired
    private IdempotentConsumerInterceptorFactory idempotentConsumerInterceptorFactory;

    @Autowired
    private StreamBridge streamBridge;

    @TestConfiguration
    static class ApplicationConfig implements IdempotentTestBindingsChannels {

        @Bean
        @IdempotentConsumer(AUDIT_PRODUCER)
        @FunctionBinding(input = QUERY_CONSUMER)
        public Consumer<Message<?>> queryConsumerHandler() {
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

        @Bean
        @IdempotentConsumer(AUDIT_PRODUCER)
        @ConnectorBinding(input = INTEGRATION_REQUESTS, output = INTEGRATION_RESULTS, connectorType = "auditConnector")
        public Connector<?, ?> auditProcessorConnector() {
            return payload -> {
                return "TestReply";
            };
        }

        @Bean
        @IdempotentConsumer("script.EXECUTE")
        @ConnectorBinding(input = SCRIPT_RUNTIME_CONSUMER, connectorType = "script.EXECUTE")
        public ConsumerConnector<Message<?>> scriptConnectorConsumer(TestBindingsChannels channels) {
            return message -> {
                channels.integrationResults().send(message);
            };
        }

        @Bean
        @IdempotentConsumer("default-consumer-key")
        @FunctionBinding(input = "defaultConsumerInput")
        public Consumer<Message<String>> defaultNamedMessageConsumer() {
            return new ConcreteMessageConsumer();
        }

        @Bean(name = "explicitNamedMessageConsumer")
        @IdempotentConsumer("explicit-consumer-key")
        @FunctionBinding(input = "explicitConsumerInput")
        public Consumer<Message<String>> factoryMethodWithDifferentName() {
            return new ConcreteMessageConsumer();
        }

        @Bean
        @IdempotentConsumer("concrete-consumer-key")
        @FunctionBinding(input = "concreteConsumerInput")
        public ConcreteMessageConsumer concreteConsumerBean() {
            return new ConcreteMessageConsumer();
        }

        @Bean
        @IdempotentConsumer("concrete-function-key")
        @FunctionBinding(input = "concreteFunctionInput", output = "nullChannel")
        public ConcreteMessageFunction concreteFunctionBean() {
            return new ConcreteMessageFunction();
        }

        @SuppressWarnings("java:S9357")
        @Bean
        @IdempotentConsumer("wildcard-consumer-key")
        @FunctionBinding(input = "wildcardConsumerInput")
        public Consumer<Message<?>> wildcardMessageConsumer() {
            return new Consumer<>() {
                @Override
                public void accept(Message<?> message) {
                    //noop
                }
            };
        }

        @Bean
        @IdempotentConsumer("default-function-key")
        @FunctionBinding(input = "defaultFunctionInput", output = "nullChannel")
        public Function<Message<String>, String> defaultNamedMessageFunction() {
            return new ConcreteMessageFunction();
        }

        @SuppressWarnings("java:S9357")
        @Bean
        @IdempotentConsumer("raw-key")
        @FunctionBinding(input = "rawInput")
        public Consumer<String> rawPayloadConsumer() {
            return new Consumer<>() {
                @Override
                public void accept(String payload) {
                    //noop
                }
            };
        }

        @Bean
        @FunctionBinding(input = "unannotatedInput")
        public Consumer<Message<String>> missingAnnotationConsumer() {
            return new ConcreteMessageConsumer();
        }

        static class TransactionalConsumer implements Consumer<Message<?>> {

            private final Consumer<Message<?>> delegate;

            TransactionalConsumer(Consumer<Message<?>> delegate) {
                this.delegate = delegate;
            }

            @Override
            @Transactional(propagation = Propagation.REQUIRES_NEW)
            public void accept(Message<?> message) {
                delegate.accept(
                    MessageBuilder.fromMessage(message)
                        .setHeader(
                            "isActualTransactionActive",
                            TransactionSynchronizationManager.isActualTransactionActive()
                        )
                        .build()
                );
            }
        }
    }

    @BeforeEach
    void setUp() {
        consumerMessage = null;
        output.clear();
        idempotentReceiverMetadataStoreCache.asMap().clear();
    }

    @Test
    void idempotentConnectorBindings(CapturedOutput capturedOutput) {
        // given
        final var auditProducerKey = UUID.randomUUID().toString();

        Message<String> message = MessageBuilder.withPayload("TestRequest")
            .setHeader(AUDIT_PRODUCER, auditProducerKey)
            .setHeader("connectorType", "auditConnector")
            .setHeader("appVersion", "1")
            .setHeader("resultDestination", INTEGRATION_RESULTS)
            .build();

        // when
        input.send(message, "auditConnector");

        // then
        Message<byte[]> reply = output.receive(1000, bindingResolver.getBindingDestination(INTEGRATION_RESULTS));
        assertThat(reply)
            .isNotNull()
            .satisfies(it -> assertThat(it.getHeaders()).containsKey(INTEGRATION_RESULTS))
            .satisfies(it -> assertThat(it.getPayload()).isEqualTo("TestReply".getBytes(StandardCharsets.UTF_8)));

        assertThat(
            idempotentReceiverMetadataStore.get(INTEGRATION_REQUESTS.concat(":").concat(auditProducerKey))
        ).isNotNull();

        // when
        input.send(message, "auditConnector");

        // then
        assertThat(output.receive(1000, bindingResolver.getBindingDestination(INTEGRATION_RESULTS))).isNull();

        // then
        await().untilAsserted(() -> {
            assertThat(capturedOutput.getAll()).contains(
                "Discarding duplicate message for %s".formatted("auditProcessorConnector")
            );
        });
    }

    @Test
    void idempotentDynamicConnectorBindings(CapturedOutput capturedOutput) {
        // given
        Message<String> message = MessageBuilder.withPayload("console.log('hello, world!');")
            .setHeader(FUNCTION_DESTINATION, "script.EXECUTE")
            .setHeader("connectorType", "script.EXECUTE")
            .setHeader("appVersion", "1")
            .setHeader("resultDestination", INTEGRATION_RESULTS)
            .build();

        // when
        streamBridge.send("script.EXECUTE", message);

        // then
        Message<byte[]> reply = output.receive(1000, bindingResolver.getBindingDestination(INTEGRATION_RESULTS));
        assertThat(reply)
            .isNotNull()
            .satisfies(it -> assertThat(it.getHeaders()).containsKey("script.EXECUTE"));

        assertThat(
            idempotentReceiverMetadataStore.get(
                SCRIPT_RUNTIME_CONSUMER.concat(":").concat(reply.getHeaders().get("script.EXECUTE", String.class))
            )
        ).isNotNull();

        // when
        input.send(
            MessageBuilder.fromMessage(message)
                .setHeader("script.EXECUTE", reply.getHeaders().get("script.EXECUTE", String.class))
                .build(),
            "script.EXECUTE"
        );

        // then
        assertThat(output.receive(1000, bindingResolver.getBindingDestination(INTEGRATION_RESULTS))).isNull();

        // then
        await().untilAsserted(() -> {
            assertThat(capturedOutput.getAll()).contains(
                "Discarding duplicate message for %s".formatted("scriptConnectorConsumer")
            );
        });
    }

    @Test
    void testConsumerBindings() {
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
    void testFunctionBindings() {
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
    void testIdempotentConsumerBindings(CapturedOutput capturedOutput) {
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
            assertThat(consumerMessage.getHeaders())
                .containsEntry("type", "Test Consumer")
                .containsEntry("isActualTransactionActive", true);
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
    void testIdempotentInputBindings(CapturedOutput capturedOutput) {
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
                .contains("Discarding duplicate message for %s".formatted(FUNCTION_PROCESSOR_NAME));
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
                assertThat(messageHeaders).containsKey("auditProducer")
            );
    }

    @Test
    void idempotentReceiverMetadataStore() {
        assertThat(idempotentReceiverMetadataStore).isInstanceOf(SimpleTransactionalMetadataStore.class);
    }

    @Test
    void idempotentConsumerInterceptorFactory() {
        assertThat(idempotentConsumerInterceptorFactory.apply("key", "auditProducer")).isInstanceOf(
            IdempotentReceiverInterceptor.class
        );
    }

    record ProxiedBeanCase(
        String beanName,
        Class<? extends Advice> expectedAdviceType,
        String expectedResolvedBeanName,
        String expectedHeaderName,
        String expectedInputBinding
    ) {}

    static Stream<ProxiedBeanCase> proxiedBeans() {
        return Stream.of(
            new ProxiedBeanCase(
                "defaultNamedMessageConsumer",
                IdempotentMessageConsumer.class,
                "defaultNamedMessageConsumer",
                "default-consumer-key",
                "defaultConsumerInput"
            ),
            new ProxiedBeanCase(
                "explicitNamedMessageConsumer",
                IdempotentMessageConsumer.class,
                "explicitNamedMessageConsumer",
                "explicit-consumer-key",
                "explicitConsumerInput"
            ),
            new ProxiedBeanCase(
                "concreteConsumerBean",
                IdempotentMessageConsumer.class,
                "concreteConsumerBean",
                "concrete-consumer-key",
                "concreteConsumerInput"
            ),
            new ProxiedBeanCase(
                "wildcardMessageConsumer",
                IdempotentMessageConsumer.class,
                "wildcardMessageConsumer",
                "wildcard-consumer-key",
                "wildcardConsumerInput"
            ),
            new ProxiedBeanCase(
                "defaultNamedMessageFunction",
                IdempotentMessageFunction.class,
                "defaultNamedMessageFunction",
                "default-function-key",
                "defaultFunctionInput"
            ),
            new ProxiedBeanCase(
                "concreteFunctionBean",
                IdempotentMessageFunction.class,
                "concreteFunctionBean",
                "concrete-function-key",
                "concreteFunctionInput"
            )
        );
    }

    static Stream<String> unproxiedBeans() {
        return Stream.of("rawPayloadConsumer", "missingAnnotationConsumer", "componentMessageConsumer");
    }

    @ParameterizedTest(name = "[{index}] {0} -> wrapped with {1}")
    @MethodSource("proxiedBeans")
    void shouldWrapEligibleBeansWithExpectedAdviceAndMetadata(ProxiedBeanCase testCase) {
        Object bean = applicationContext.getBean(testCase.beanName());

        assertThat(AopUtils.isCglibProxy(bean)).isTrue();
        assertThat(bean).isInstanceOf(Advised.class);

        Advice advice = Arrays.stream(((Advised) bean).getAdvisors())
            .map(Advisor::getAdvice)
            .filter(testCase.expectedAdviceType()::isInstance)
            .findFirst()
            .orElse(null);

        assertThat(advice).isNotNull();
        assertThat(ReflectionTestUtils.getField(advice, "beanName")).isEqualTo(testCase.expectedResolvedBeanName());
        assertThat(ReflectionTestUtils.getField(advice, "idempotentConsumer")).isInstanceOfSatisfying(
            IdempotentConsumer.class,
            idempotentConsumer -> assertThat(idempotentConsumer.value()).isEqualTo(testCase.expectedHeaderName())
        );
        assertThat(ReflectionTestUtils.getField(advice, "inputBinding")).isEqualTo(testCase.expectedInputBinding());
    }

    @ParameterizedTest(name = "[{index}] {0} -> not proxied")
    @MethodSource("unproxiedBeans")
    void shouldNotProxyIneligibleBeans(String beanName) {
        Object bean = applicationContext.getBean(beanName);

        assertThat(AopUtils.isAopProxy(bean)).isFalse();
    }

    // --- Concrete Implementations ---

    public static class ConcreteMessageConsumer implements Consumer<Message<String>> {

        @Override
        public void accept(Message<String> message) {
            //noop
        }
    }

    public static class ConcreteMessageFunction implements Function<Message<String>, String> {

        @Override
        public String apply(Message<String> message) {
            return message.getPayload();
        }
    }

    @Component("componentMessageConsumer")
    public static class ComponentMessageConsumer implements Consumer<Message<String>> {

        @Override
        @IdempotentConsumer("component-consumer-key")
        @FunctionBinding(input = "componentConsumerInput")
        public void accept(Message<String> message) {
            //noop
        }
    }

    protected void send(Message<String> message, String destination) {
        final var messageToSend = Optional.of(message)
            .filter(it -> messagingProperties.getFunctionRouter().isEnabled())
            .map(it -> MessageBuilder.fromMessage(message).setHeader(FUNCTION_DESTINATION, destination).build())
            .orElse(message);

        input.send(messageToSend, destination);
    }

    interface IdempotentTestBindingsChannels extends TestBindingsChannels {
        @Override
        @InputBinding(COMMAND_CONSUMER)
        @IdempotentConsumer(COMMAND_CONSUMER)
        default SubscribableChannel commandConsumer() {
            return MessageChannels.publishSubscribe(COMMAND_CONSUMER).getObject();
        }

        @Override
        @OutputBinding(COMMAND_RESULTS)
        @IdempotentConsumer(COMMAND_RESULTS)
        default MessageChannel commandResults() {
            return MessageChannels.direct(COMMAND_RESULTS).getObject();
        }

        @Override
        @OutputBinding(AUDIT_PRODUCER)
        @IdempotentConsumer(AUDIT_PRODUCER)
        default MessageChannel auditProducer() {
            return MessageChannels.direct(AUDIT_PRODUCER).getObject();
        }

        @Override
        @OutputBinding(INTEGRATION_RESULTS)
        @IdempotentConsumer(INTEGRATION_RESULTS)
        default MessageChannel integrationResults() {
            return MessageChannels.direct(INTEGRATION_RESULTS).getObject();
        }
    }
}
