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

import static org.springframework.integration.IntegrationMessageHeaderAccessor.DUPLICATE_MESSAGE;
import static org.springframework.integration.handler.LoggingHandler.Level.DEBUG;

import java.lang.reflect.Type;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.activiti.cloud.common.messaging.ActivitiCloudMessagingProperties;
import org.activiti.cloud.common.messaging.functional.FunctionBinding;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.BeanExpressionContext;
import org.springframework.beans.factory.config.BeanExpressionResolver;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.cloud.function.context.FunctionRegistration;
import org.springframework.cloud.function.context.catalog.SimpleFunctionRegistry.FunctionInvocationWrapper;
import org.springframework.cloud.stream.config.BinderFactoryAutoConfiguration;
import org.springframework.cloud.stream.config.BindingProperties;
import org.springframework.cloud.stream.config.BindingServiceProperties;
import org.springframework.cloud.stream.function.FunctionConfiguration;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Role;
import org.springframework.integration.core.GenericHandler;
import org.springframework.integration.core.GenericSelector;
import org.springframework.integration.dsl.IntegrationFlow;
import org.springframework.integration.dsl.IntegrationFlowBuilder;
import org.springframework.integration.dsl.context.IntegrationFlowContext;
import org.springframework.integration.filter.ExpressionEvaluatingSelector;
import org.springframework.messaging.Message;
import org.springframework.util.StringUtils;

@AutoConfiguration(after = BinderFactoryAutoConfiguration.class, before = FunctionConfiguration.class)
@ConditionalOnClass(BindingServiceProperties.class)
public class FunctionBindingConfiguration extends AbstractFunctionalBindingConfiguration {

    public static final String FUNCTION_BINDING_SELECTOR_DISCARD_FLOW = "functionBindingSelectorDiscardFlow";
    public static final String FUNCTION_BINDING_SELECTOR_DISCARD_CHANNEL = "functionBindingSelectorDiscardChannel";
    public static final String NULL_CHANNEL = "nullChannel";
    private static final Logger log = LoggerFactory.getLogger(FunctionBindingConfiguration.class);

    @Bean
    public BindingResolver bindingResolver(
        BindingServiceProperties bindingServiceProperties,
        ActivitiCloudMessagingProperties messagingProperties
    ) {
        return bindingName ->
            Optional.of(messagingProperties.getFunctionRouter())
                .filter(ActivitiCloudMessagingProperties.FunctionRouterProperties::isEnabled)
                .map(functionRouter -> functionRouter.destinations().get(bindingName))
                .or(() ->
                    Optional.ofNullable(bindingServiceProperties.getBindings().get(bindingName)).map(
                        BindingProperties::getDestination
                    )
                )
                .orElse(bindingName);
    }

    @Bean
    public FunctionBindingPropertySource functionDefinitionPropertySource(
        ConfigurableApplicationContext applicationContext
    ) {
        return new FunctionBindingPropertySource(applicationContext.getEnvironment());
    }

    @Bean
    public FunctionAnnotationService functionAnnotationService(DefaultListableBeanFactory beanFactory) {
        return new FunctionAnnotationService(beanFactory);
    }

    @Bean("resolveExpression")
    public Function<String, String> resolveExpression(ConfigurableApplicationContext applicationContext) {
        return value -> {
            BeanExpressionResolver resolver = applicationContext.getBeanFactory().getBeanExpressionResolver();
            BeanExpressionContext expressionContext = new BeanExpressionContext(
                applicationContext.getBeanFactory(),
                null
            );

            String resolvedValue = applicationContext.getBeanFactory().resolveEmbeddedValue(value);
            if (resolvedValue.startsWith("#{") && value.endsWith("}")) {
                resolvedValue = (String) resolver.evaluate(resolvedValue, expressionContext);
            }
            return resolvedValue;
        };
    }

    @Bean(name = FUNCTION_BINDING_SELECTOR_DISCARD_FLOW)
    IntegrationFlow functionBindingSelectorDiscardFlow() {
        return IntegrationFlow.from(FUNCTION_BINDING_SELECTOR_DISCARD_CHANNEL)
            .log(DEBUG, FUNCTION_BINDING_SELECTOR_DISCARD_FLOW)
            .channel(NULL_CHANNEL)
            .get();
    }

    @Bean
    public MessageContentTypeNormalizer messageContentTypeNormalizer() {
        return new MessageContentTypeNormalizer();
    }

    @Bean(name = "functionBindingBeanPostProcessor")
    @Role(BeanDefinition.ROLE_INFRASTRUCTURE)
    public BeanPostProcessor functionBindingBeanPostProcessor(
        FunctionAnnotationService functionAnnotationService,
        IntegrationFlowContext integrationFlowContext,
        Function<String, String> resolveExpression,
        ActivitiCloudMessagingProperties messagingProperties,
        MessageContentTypeNormalizer messageContentTypeNormalizer,
        BindingServiceProperties bindingServiceProperties
    ) {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
                if (
                    Supplier.class.isInstance(bean) ||
                    Function.class.isInstance(bean) ||
                    Consumer.class.isInstance(bean)
                ) {
                    Optional.ofNullable(
                        functionAnnotationService.findAnnotationOnBean(beanName, FunctionBinding.class)
                    ).ifPresent(functionBinding -> {
                        final Type functionType = discoverFunctionType(bean, beanName);
                        final var functionRouter = messagingProperties.getFunctionRouter();

                        FunctionRegistration functionRegistration = new FunctionRegistration(bean).type(functionType);

                        final var functionDefinition = functionRouter.isEnabled()
                            ? beanName.concat("Target")
                            : beanName;

                        registerFunctionRegistration(functionDefinition, functionRegistration);

                        GenericSelector<Message<?>> selector = Optional.ofNullable(functionBinding)
                            .map(FunctionBinding::condition)
                            .filter(StringUtils::hasText)
                            .map(resolveExpression)
                            .map(ExpressionEvaluatingSelector::new)
                            .orElseGet(() -> new ExpressionEvaluatingSelector("true"));

                        if (bean instanceof Supplier) {
                            FunctionInvocationWrapper supplier = functionFromDefinition(functionDefinition);

                            IntegrationFlowBuilder supplierFlowBuilder = IntegrationFlow.fromSupplier(supplier)
                                .filter(selector, filter ->
                                    filter
                                        .discardChannel(FUNCTION_BINDING_SELECTOR_DISCARD_CHANNEL)
                                        .throwExceptionOnRejection(false)
                                )
                                .log(DEBUG, beanName + "." + functionBinding.output())
                                .channel(functionBinding.output());
                            integrationFlowContext.registration(supplierFlowBuilder.get()).register();
                        } else {
                            String expectedContentType = Optional.ofNullable(
                                bindingServiceProperties.getBindings().get(functionBinding.input())
                            )
                                .map(BindingProperties::getContentType)
                                .orElse(null);
                            GenericHandler<Message> handler = (message, headers) -> {
                                FunctionInvocationWrapper function = functionFromDefinition(functionDefinition);
                                function.setSkipOutputConversion(false);
                                if (Boolean.TRUE.equals(headers.get(DUPLICATE_MESSAGE, Boolean.class))) {
                                    log.warn(
                                        "Discarding duplicate message for consumer {} with headers {}",
                                        beanName,
                                        headers
                                    );
                                    return null; // Ignore duplicate
                                }
                                return function.apply(
                                    messageContentTypeNormalizer.normalizeToExpected(message, expectedContentType)
                                );
                            };

                            IntegrationFlowBuilder functionFlowBuilder = IntegrationFlow.from(
                                getGatewayInterface(bean instanceof Function),
                                gateway -> gateway.replyTimeout(0L)
                            )
                                .log(DEBUG, beanName + "." + functionBinding.input())
                                .filter(selector, filter ->
                                    filter
                                        .discardChannel(FUNCTION_BINDING_SELECTOR_DISCARD_CHANNEL)
                                        .throwExceptionOnRejection(false)
                                )
                                .handle(Message.class, handler);
                            if (Function.class.isInstance(bean)) {
                                functionFlowBuilder
                                    .bridge()
                                    .log(DEBUG, beanName + "." + functionBinding.output())
                                    .channel(functionBinding.output());
                            }

                            final var connectorFlow = functionFlowBuilder.get();

                            IntegrationFlow inputChannelFlow = IntegrationFlow.from(functionBinding.input())
                                .gateway(connectorFlow, spec -> spec.replyTimeout(0L))
                                .get();

                            integrationFlowContext.registration(inputChannelFlow).register();

                            if (functionRouter.isEnabled()) {
                                final var functionBeanName = registerConnectorFlowFunction(connectorFlow, beanName);

                                functionRouter.register(functionBinding.input(), functionBeanName);
                            }
                        }
                    });
                }

                return bean;
            }
        };
    }

    public interface BindingResolver extends Function<String, String> {
        default String getBindingDestination(String bindingName) {
            return apply(bindingName);
        }
    }
}
