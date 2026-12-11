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

import java.lang.reflect.Method;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import org.activiti.cloud.common.messaging.functional.FunctionBinding;
import org.activiti.cloud.common.messaging.functional.IdempotentReceiverKey;
import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.integration.core.MessageSelector;
import org.springframework.integration.handler.MessageProcessor;
import org.springframework.integration.metadata.ConcurrentMetadataStore;
import org.springframework.integration.selector.MetadataStoreSelector;
import org.springframework.messaging.Message;
import org.springframework.transaction.support.TransactionTemplate;

@Aspect
public class IdempotentReceiverKeyAspect {

    private final ConcurrentMetadataStore metadataStore;
    private final TransactionTemplate transactionTemplate;

    public IdempotentReceiverKeyAspect(ConcurrentMetadataStore metadataStore, TransactionTemplate transactionTemplate) {
        this.metadataStore = metadataStore;
        this.transactionTemplate = transactionTemplate;
    }

    @Around(
        value = "@annotation(idempotentReceiverKey) && @annotation(functionBinding)",
        argNames = "joinPoint,idempotentReceiverKey,functionBinding"
    )
    public Object aroundIdempotentFunctionBindingPointcut(
        ProceedingJoinPoint joinPoint,
        IdempotentReceiverKey idempotentReceiverKey,
        FunctionBinding functionBinding
    ) throws Throwable {
        final var bean = joinPoint.proceed();
        final var beanName = resolveBeanName(joinPoint);

        if (bean instanceof Consumer<?> consumer) {
            final var advice = new IdempotentMessageConsumer(
                (Consumer<Message<?>>) consumer,
                metadataStore,
                transactionTemplate,
                beanName,
                idempotentReceiverKey.value(),
                functionBinding.input()
            );

            return createProxy(bean, advice);
        }

        if (bean instanceof Function<?, ?> function) {
            final var advice = new IdempotentMessageFunction<>(
                (Function<Message<?>, Object>) function,
                metadataStore,
                transactionTemplate,
                beanName,
                idempotentReceiverKey.value(),
                functionBinding.input()
            );

            return createProxy(bean, advice);
        }

        return bean;
    }

    private Object createProxy(Object bean, MethodInterceptor advice) {
        ProxyFactory proxyFactory = new ProxyFactory(bean);
        proxyFactory.setProxyTargetClass(true);
        proxyFactory.addAdvice(advice);

        return proxyFactory.getProxy();
    }

    private String resolveBeanName(ProceedingJoinPoint joinPoint) {
        if (joinPoint.getSignature() instanceof MethodSignature methodSignature) {
            Method method = methodSignature.getMethod();
            Bean beanAnnotation = AnnotatedElementUtils.findMergedAnnotation(method, Bean.class);

            if (beanAnnotation != null && beanAnnotation.name().length > 0) {
                return beanAnnotation.name()[0]; // Covers both @Bean("myName") and @Bean(name = "myName")
            }
            return method.getName(); // Default Spring bean name when @Bean has no explicit name
        }
        return joinPoint.getSignature().getName();
    }
}

class IdempotentMessageConsumer extends AbstractIdempotentMessageHandler<Void> implements Consumer<Message<?>> {

    private final Consumer<Message<?>> delegate;

    public IdempotentMessageConsumer(
        Consumer<Message<?>> delegate,
        ConcurrentMetadataStore metadataStore,
        TransactionTemplate transactionTemplate,
        String functionName,
        String headerName,
        String bindingPrefix
    ) {
        super(metadataStore, transactionTemplate, functionName, headerName, bindingPrefix);
        this.delegate = delegate;
    }

    @Override
    public void accept(Message<?> message) {
        executeIdempotently(message, msg -> {
            delegate.accept(msg);
            return null;
        });
    }

    @Override
    public @Nullable Object invoke(MethodInvocation invocation) throws Throwable {
        if ("accept".equals(invocation.getMethod().getName())) {
            accept((Message<?>) invocation.getArguments()[0]);
            return null;
        }
        return invocation.proceed();
    }
}

class IdempotentMessageFunction<R> extends AbstractIdempotentMessageHandler<R> implements Function<Message<?>, R> {

    private final Function<Message<?>, R> delegate;

    public IdempotentMessageFunction(
        Function<Message<?>, R> delegate,
        ConcurrentMetadataStore metadataStore,
        TransactionTemplate transactionTemplate,
        String functionName,
        String headerName,
        String bindingPrefix
    ) {
        super(metadataStore, transactionTemplate, functionName, headerName, bindingPrefix);
        this.delegate = delegate;
    }

    @Override
    public R apply(Message<?> message) {
        return executeIdempotently(message, delegate);
    }

    @Override
    public @Nullable Object invoke(MethodInvocation invocation) throws Throwable {
        if ("accept".equals(invocation.getMethod().getName())) {
            return apply((Message<?>) invocation.getArguments()[0]);
        }
        return invocation.proceed();
    }
}

abstract class AbstractIdempotentMessageHandler<R> implements MethodInterceptor {

    private static final Logger log = LoggerFactory.getLogger(AbstractIdempotentMessageHandler.class);

    private final TransactionTemplate transactionTemplate;
    private final String functionName;
    private final String headerName;
    private final String bindingPrefix;

    private final MessageProcessor<String> idempotentKeyStrategy;

    private final MessageSelector messageSelector;

    protected AbstractIdempotentMessageHandler(
        ConcurrentMetadataStore metadataStore,
        TransactionTemplate transactionTemplate,
        String functionName,
        String headerName,
        String bindingPrefix
    ) {
        this.transactionTemplate = transactionTemplate;
        this.functionName = functionName;
        this.headerName = headerName;
        this.bindingPrefix = bindingPrefix;
        this.idempotentKeyStrategy = new IdempotentReceiverInterceptorKeyStrategy(headerName, functionName);
        this.messageSelector = new MetadataStoreSelector(this.idempotentKeyStrategy, metadataStore);
    }

    @SuppressWarnings("java:S1181")
    protected final R executeIdempotently(Message<?> message, Function<Message<?>, R> action) {
        String storeKey = Optional.ofNullable(idempotentKeyStrategy.processMessage(message)).orElseThrow(() ->
            new IllegalArgumentException(
                "Missing required idempotency header [" +
                    headerName +
                    "] on [" +
                    functionName +
                    "] function binding [" +
                    bindingPrefix +
                    "]"
            )
        );

        if (isMarkedDuplicate(message)) {
            log.warn(
                "Discarding duplicate message for function {} with headers {}",
                functionName,
                message.getHeaders()
            );
            return null;
        }

        return transactionTemplate.execute(status -> {
            final var accept = messageSelector.accept(message);

            if (!accept) {
                log.warn(
                    "Discarding duplicate message for consumer {} binding {} with key {}",
                    functionName,
                    bindingPrefix,
                    storeKey
                );
                return null; // Returning null drops outbound message in Spring Cloud Stream
            }

            try {
                return action.apply(message);
            } catch (Throwable ex) {
                status.setRollbackOnly();
                throw ex;
            }
        });
    }

    private boolean isMarkedDuplicate(Message<?> message) {
        return Boolean.TRUE.equals(message.getHeaders().get(DUPLICATE_MESSAGE, Boolean.class));
    }
}
