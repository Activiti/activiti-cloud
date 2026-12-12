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
package org.activiti.cloud.common.messaging.config;

import static org.springframework.integration.handler.LoggingHandler.Level.DEBUG;

import java.lang.reflect.Type;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Map;
import java.util.Optional;
import java.util.Timer;
import java.util.TimerTask;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import org.activiti.cloud.common.messaging.ActivitiCloudMessagingProperties;
import org.activiti.cloud.common.messaging.functional.Connector;
import org.activiti.cloud.common.messaging.functional.ConnectorBinding;
import org.activiti.cloud.common.messaging.functional.ConsumerConnector;
import org.activiti.cloud.common.messaging.functional.IdempotentConsumer;
import org.activiti.cloud.common.messaging.idempotent.IdempotentConsumerHandleMessageAdvice;
import org.activiti.cloud.common.messaging.idempotent.IdempotentConsumerInterceptorFactory;
import org.aopalliance.aop.Advice;
import org.aopalliance.intercept.MethodInterceptor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.task.SimpleAsyncTaskExecutorBuilder;
import org.springframework.cloud.function.context.FunctionCatalog;
import org.springframework.cloud.function.context.FunctionRegistration;
import org.springframework.cloud.function.context.catalog.SimpleFunctionRegistry;
import org.springframework.cloud.function.context.catalog.SimpleFunctionRegistry.FunctionInvocationWrapper;
import org.springframework.cloud.stream.config.BinderFactoryAutoConfiguration;
import org.springframework.cloud.stream.config.BindingProperties;
import org.springframework.cloud.stream.config.BindingServiceProperties;
import org.springframework.cloud.stream.function.FunctionConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.core.env.Environment;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.integration.core.GenericHandler;
import org.springframework.integration.core.GenericSelector;
import org.springframework.integration.dsl.IntegrationFlow;
import org.springframework.integration.dsl.IntegrationFlowDefinition;
import org.springframework.integration.dsl.context.IntegrationFlowContext;
import org.springframework.integration.filter.ExpressionEvaluatingSelector;
import org.springframework.integration.transaction.PseudoTransactionManager;
import org.springframework.integration.transaction.TransactionInterceptorBuilder;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageHeaders;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.support.ErrorMessage;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.util.StringUtils;

@AutoConfiguration(
    after = { BinderFactoryAutoConfiguration.class, FunctionBindingConfiguration.class },
    before = FunctionConfiguration.class
)
public class ConnectorConfiguration extends AbstractFunctionalBindingConfiguration {

    private static final Logger LOGGER = LoggerFactory.getLogger(ConnectorConfiguration.class);

    public static final String CONNECTOR_BINDING_SELECTOR_DISCARD_FLOW = "connectorBindingSelectorDiscardFlow";
    public static final String CONNECTOR_BINDING_SELECTOR_DISCARD_CHANNEL = "connectorBindingSelectorDiscardChannel";
    public static final String NULL_CHANNEL = "nullChannel";
    public static final String RETRY_COUNT = "x-retry-count";
    public static final String INTEGRATION_RESULT_TIMEOUT = "integrationResultTimeout";

    private final Map<String, Timer> retryTimers = new ConcurrentHashMap<>();

    @Bean(name = CONNECTOR_BINDING_SELECTOR_DISCARD_FLOW)
    IntegrationFlow functionBindingSelectorDiscardFlow() {
        return IntegrationFlow.from(CONNECTOR_BINDING_SELECTOR_DISCARD_CHANNEL)
            .log(DEBUG, CONNECTOR_BINDING_SELECTOR_DISCARD_FLOW)
            .channel(NULL_CHANNEL)
            .get();
    }

    @Bean
    @ConditionalOnMissingBean(name = "connectorAsyncTaskExecutor")
    AsyncTaskExecutor connectorAsyncTaskExecutor(
        @Value("${activiti.connector.async-executor.task-termination-timeout:20s}") Duration taskTerminationTimeout,
        @Value(
            "${activiti.connector.async-executor.cancel-remaining-tasks-on-close:true}"
        ) Boolean cancelRemainingTasksOnClose,
        @Value("${activiti.connector.async-executor.virtual-threads:true}") Boolean virtualThreads
    ) {
        return new SimpleAsyncTaskExecutorBuilder()
            .threadNamePrefix("connectorAsyncTaskExecutor-")
            .taskTerminationTimeout(taskTerminationTimeout)
            .cancelRemainingTasksOnClose(cancelRemainingTasksOnClose)
            .virtualThreads(virtualThreads)
            .build();
    }

    @Bean(name = "connectorBindingPostProcessor")
    public BeanPostProcessor connectorBindingPostProcessor(
        FunctionAnnotationService functionAnnotationService,
        IntegrationFlowContext integrationFlowContext,
        Function<String, String> resolveExpression,
        ActivitiCloudMessagingProperties messagingProperties,
        Function<
            ConnectorBinding,
            Optional<SimpleFunctionRegistry.FunctionInvocationWrapper>
        > connectorErrorHandlerDefinitionResolver,
        AsyncTaskExecutor connectorAsyncTaskExecutor,
        BiFunction<Message<?>, ConnectorBinding, Duration> connectorIntegrationResultTimeoutResolver,
        @Value("${activiti.connector.retry.default.max:-1}") int defaultMaxRetry,
        @Value("${activiti.connector.retry.default.delay:0}") Long defaultRetryDelay,
        ObjectProvider<PlatformTransactionManager> transactionManagerObjectProvider,
        IdempotentConsumerInterceptorFactory idempotentConsumerInterceptorFactory
    ) {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
                if (
                    Connector.class.isInstance(bean) ||
                    ConsumerConnector.class.isInstance(bean) ||
                    Consumer.class.isInstance(bean)
                ) {
                    Optional.ofNullable(
                        functionAnnotationService.findAnnotationOnBean(beanName, ConnectorBinding.class)
                    ).ifPresent(connectorBinding -> {
                        final Type functionType = discoverFunctionType(bean, beanName);
                        final var functionRouter = messagingProperties.getFunctionRouter();

                        FunctionRegistration<Object> functionRegistration = new FunctionRegistration<>(bean).type(
                            functionType
                        );

                        final var functionDefinition = functionRouter.isEnabled()
                            ? beanName.concat("Target")
                            : beanName;

                        registerFunctionRegistration(functionDefinition, functionRegistration);

                        final var advices = new ArrayList<MethodInterceptor>();

                        Optional.ofNullable(
                            functionAnnotationService.findAnnotationOnBean(beanName, IdempotentConsumer.class)
                        ).ifPresent(idempotentConsumer -> {
                            final var transactionManager = transactionManagerObjectProvider.getIfAvailable(
                                PseudoTransactionManager::new
                            );
                            advices.add(
                                new TransactionInterceptorBuilder(true).transactionManager(transactionManager).build()
                            );
                            advices.add(
                                idempotentConsumerInterceptorFactory.apply(
                                    idempotentConsumer.value(),
                                    connectorBinding.input()
                                )
                            );
                        });

                        advices.add(new IdempotentConsumerHandleMessageAdvice(beanName));

                        GenericHandler<Message> handler = (message, headers) -> {
                            FunctionInvocationWrapper function = functionFromDefinition(functionDefinition);
                            function.setSkipOutputConversion(true);

                            Message<?> response = null;

                            final var integrationResultTimeout = connectorIntegrationResultTimeoutResolver.apply(
                                message,
                                connectorBinding
                            );

                            try {
                                Future<Object> future = connectorAsyncTaskExecutor.submit(() ->
                                    function.apply(
                                        MessageBuilder.fromMessage(message)
                                            .setHeader(INTEGRATION_RESULT_TIMEOUT, integrationResultTimeout)
                                            .build()
                                    )
                                );

                                try {
                                    Object result = future.get(
                                        integrationResultTimeout.toMillis(),
                                        TimeUnit.MILLISECONDS
                                    );

                                    if (result != null) {
                                        if (result instanceof Message<?> msg) {
                                            result = msg.getPayload();
                                        }

                                        response = MessageBuilder.withPayload(result).build();

                                        String destination = headers.get(connectorBinding.outputHeader(), String.class);

                                        if (StringUtils.hasText(destination)) {
                                            getStreamBridge().send(destination, response);
                                            return null;
                                        }
                                    }
                                } catch (InterruptedException interruptedException) {
                                    future.cancel(true);
                                    Thread.currentThread().interrupt();
                                    throw new RuntimeException(
                                        "Interrupted while waiting for result",
                                        interruptedException
                                    );
                                } catch (TimeoutException timeoutException) {
                                    future.cancel(true);
                                    throw new RuntimeException(
                                        "Timeout after " + integrationResultTimeout + " while waiting for result",
                                        timeoutException
                                    );
                                } catch (ExecutionException executionException) {
                                    final var cause = NestedExceptionUtils.getMostSpecificCause(executionException);
                                    throw new RuntimeException(cause.getMessage(), cause);
                                }
                            } catch (Exception connectorError) {
                                connectorErrorHandlerDefinitionResolver.apply(connectorBinding).ifPresentOrElse(
                                    errorHandlerDefinition -> {
                                        final var errorMessage =
                                            connectorError instanceof MessagingException messagingException
                                                ? new ErrorMessage(messagingException, message)
                                                : new ErrorMessage(
                                                      new MessagingException(message, connectorError),
                                                      message
                                                  );

                                        errorHandlerDefinition.accept(errorMessage);
                                    },
                                    () -> {
                                        throw connectorError;
                                    }
                                );
                            }

                            return response;
                        };

                        GenericSelector<Message<?>> selector = Optional.ofNullable(connectorBinding)
                            .map(ConnectorBinding::condition)
                            .filter(StringUtils::hasText)
                            .map(resolveExpression)
                            .map(ExpressionEvaluatingSelector::new)
                            .orElseGet(() -> new ExpressionEvaluatingSelector("true"));

                        GenericSelector<Message<?>> connectorType = Optional.ofNullable(connectorBinding)
                            .map(ConnectorBinding::connectorType)
                            .filter(StringUtils::hasText)
                            .map(resolveExpression)
                            .map(it -> "headers.containsKey('connectorType') && headers['connectorType']=='" + it + "'")
                            .map(ExpressionEvaluatingSelector::new)
                            .orElseGet(() -> new ExpressionEvaluatingSelector("true"));

                        IntegrationRequestExpirationSelector notExpired = new IntegrationRequestExpirationSelector(
                            beanName,
                            Clock.systemUTC()
                        );

                        IntegrationFlow connectorFlow = IntegrationFlow.from(
                            getGatewayInterface(Function.class.isInstance(bean)),
                            gateway -> gateway.replyTimeout(0L)
                        )
                            .log(DEBUG, beanName + ".integrationRequest")
                            .filter(selector, filter -> {
                                int retry = connectorBinding.retry() != 0 ? connectorBinding.retry() : defaultMaxRetry;
                                if (retry > 0) {
                                    long retryDelay =
                                        connectorBinding.retryDelay() == 0
                                            ? defaultRetryDelay
                                            : connectorBinding.retryDelay();
                                    LOGGER.info(
                                        "Configure filter retry count to {} with delay {} for bean {}",
                                        retry,
                                        retryDelay,
                                        beanName
                                    );
                                    filter
                                        .discardFlow(flow ->
                                            handleRetryDiscardFlow(flow, retry, retryDelay, notExpired)
                                        )
                                        .throwExceptionOnRejection(false);
                                } else {
                                    LOGGER.debug("Configure default discard for bean {}", beanName);
                                    filter
                                        .discardChannel(CONNECTOR_BINDING_SELECTOR_DISCARD_CHANNEL)
                                        .throwExceptionOnRejection(false);
                                }
                            })
                            .filter(connectorType, filter ->
                                filter
                                    .discardChannel(CONNECTOR_BINDING_SELECTOR_DISCARD_CHANNEL)
                                    .throwExceptionOnRejection(false)
                            )
                            .filter(notExpired, filter ->
                                filter
                                    .discardChannel(CONNECTOR_BINDING_SELECTOR_DISCARD_CHANNEL)
                                    .throwExceptionOnRejection(false)
                            )
                            .handle(Message.class, handler, spec -> spec.advice(advices.toArray(Advice[]::new)))
                            .log(DEBUG, beanName + ".integrationResult")
                            .bridge()
                            .get();

                        String inputChannel = connectorBinding.input();

                        IntegrationFlow inputChannelFlow = IntegrationFlow.from(inputChannel)
                            .gateway(connectorFlow, spec -> spec.replyTimeout(0L))
                            .get();

                        integrationFlowContext.registration(inputChannelFlow).register();

                        if (functionRouter.isEnabled()) {
                            final var functionBeanName = registerConnectorFlowFunction(connectorFlow, beanName);

                            Optional.ofNullable(connectorBinding.connectorType())
                                .filter(StringUtils::hasText)
                                .map(resolveExpression)
                                .ifPresentOrElse(
                                    connectorTypeName ->
                                        functionRouter.register(
                                            connectorBinding.input(),
                                            functionBeanName,
                                            connectorTypeName
                                        ),
                                    () -> functionRouter.register(connectorBinding.input(), functionBeanName)
                                );
                        }
                    });
                }
                return bean;
            }
        };
    }

    @Bean
    BiFunction<Message<?>, ConnectorBinding, Duration> connectorIntegrationResultTimeoutResolver(
        @Value("${activiti.connector.integration-result-timeout:PT25M}") Duration defaultResultTimeout,
        Function<String, String> resolveExpression
    ) {
        final var ISO8601DurationPattern = Pattern.compile("^PT(?=.*\\d)(?:\\d+H)?(?:\\d+M)?(?:\\d+S)?$");
        final Function<String, Duration> toDuration = value ->
            Optional.of(value)
                .filter(Predicate.not(String::isBlank))
                .map(resolveExpression)
                .filter(it -> ISO8601DurationPattern.matcher(it).matches())
                .map(Duration::parse)
                .orElse(null);

        return (message, connectorBinding) ->
            Optional.ofNullable(message.getHeaders().get(INTEGRATION_RESULT_TIMEOUT))
                .map(it -> it instanceof Duration ? (Duration) it : toDuration.apply(it.toString()))
                .or(() -> Optional.of(connectorBinding.integrationResultTimeout()).map(toDuration))
                .filter(it -> it.compareTo(defaultResultTimeout) <= 0)
                .orElse(defaultResultTimeout);
    }

    @Bean
    Function<
        ConnectorBinding,
        Optional<SimpleFunctionRegistry.FunctionInvocationWrapper>
    > connectorErrorHandlerDefinitionResolver(
        ActivitiCloudMessagingProperties messagingProperties,
        BindingServiceProperties bindingServiceProperties,
        @Lazy FunctionCatalog functionCatalog,
        Environment environment
    ) {
        return connectorBinding ->
            Optional.of(messagingProperties.getFunctionRouter())
                .filter(ActivitiCloudMessagingProperties.FunctionRouterProperties::isEnabled)
                .map(functionRouter ->
                    Optional.ofNullable(functionRouter.bindings().get(connectorBinding.input()))
                        .map(BindingProperties::getErrorHandlerDefinition)
                        .filter(StringUtils::hasText)
                        .orElseGet(() ->
                            environment.getProperty(
                                "spring.cloud.stream.default.error-handler-definition",
                                String.class
                            )
                        )
                )
                .filter(StringUtils::hasText)
                .or(() ->
                    Optional.of(bindingServiceProperties.getBindings())
                        .map(bindings -> bindings.get(connectorBinding.input()))
                        .map(BindingProperties::getErrorHandlerDefinition)
                        .filter(StringUtils::hasText)
                )
                .map(functionCatalog::lookup)
                .map(SimpleFunctionRegistry.FunctionInvocationWrapper.class::cast);
    }

    private void handleRetryDiscardFlow(
        IntegrationFlowDefinition<?> flow,
        int maxRetry,
        long retryDelay,
        IntegrationRequestExpirationSelector notExpired
    ) {
        flow.handle(Message.class, (message, headers) -> {
            Object payload = message.getPayload();
            Message<?> request =
                payload instanceof MessagingException exception && exception.getFailedMessage() != null
                    ? exception.getFailedMessage()
                    : message;
            if (notExpired.isExpired(request)) {
                LOGGER.debug(
                    "Not retrying expired integration request {}",
                    request.getHeaders().get(IntegrationRequestExpirationSelector.INTEGRATION_CONTEXT_ID)
                );
                return null;
            }
            Message<?> newMessage = handleMessagingExceptionIfPossible(payload, headers).orElse(
                buildNewMessage(headers, payload)
            );
            final var destination = headers.get("spring.cloud.function.destination", String.class);
            if (destination != null) {
                int retryCount = getRetryCount(headers);
                if (retryCount < maxRetry - 1) {
                    final var retryTimer = retryTimers.computeIfAbsent(destination, Timer::new);
                    retryTimer.schedule(new StreamBridgeSendTask(destination, newMessage), retryDelay);
                } else {
                    LOGGER.error("Cannot retry message because retry limited exceeded: {}", maxRetry);
                }
            } else {
                LOGGER.error("Cannot retry message because destination from headers is null: {}", headers);
            }
            return null;
        });
    }

    private class StreamBridgeSendTask extends TimerTask {

        private final String destination;
        private final Message<?> message;

        private StreamBridgeSendTask(String destination, Message<?> message) {
            this.destination = destination;
            this.message = message;
        }

        @Override
        public void run() {
            getStreamBridge().send(destination, message);
        }
    }

    private Optional<Message<?>> handleMessagingExceptionIfPossible(Object payload, MessageHeaders headers) {
        if (payload instanceof MessagingException messagingException) {
            Object failedMessage = messagingException.getFailedMessage();
            if (failedMessage instanceof Message<?> originalMessage) {
                LOGGER.debug("Handling failed message for {}", payload);
                return Optional.of(buildNewMessage(headers, originalMessage.getPayload()));
            }
        }
        LOGGER.debug("Handled message exception for {}", payload);
        return Optional.empty();
    }

    private Message<?> buildNewMessage(MessageHeaders headers, Object payload) {
        int retryCount = handleRetryCount(headers);
        Message<Object> message = MessageBuilder.withPayload(payload)
            .copyHeaders(headers)
            .setHeader(RETRY_COUNT, retryCount)
            .build();
        LOGGER.info("New message for retry #{}: {}", retryCount, message);
        return message;
    }

    private int handleRetryCount(MessageHeaders headers) {
        int retryCount = getRetryCount(headers);
        retryCount++;
        return retryCount;
    }

    private static int getRetryCount(MessageHeaders headers) {
        return headers.getOrDefault(RETRY_COUNT, 0) instanceof Integer count ? count : 0;
    }
}
