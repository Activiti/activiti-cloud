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

package org.activiti.cloud.common.messaging.idempotent;

import java.lang.reflect.Method;
import java.util.function.Consumer;
import java.util.function.Function;
import org.activiti.cloud.common.messaging.functional.FunctionBinding;
import org.activiti.cloud.common.messaging.functional.IdempotentConsumer;
import org.aopalliance.intercept.MethodInterceptor;
import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.core.ResolvableType;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.integration.metadata.ConcurrentMetadataStore;
import org.springframework.messaging.Message;
import org.springframework.transaction.support.TransactionTemplate;

@Aspect
public class IdempotentConsumerAspect {

    private final ConcurrentMetadataStore metadataStore;
    private final TransactionTemplate transactionTemplate;

    public IdempotentConsumerAspect(ConcurrentMetadataStore metadataStore, TransactionTemplate transactionTemplate) {
        this.metadataStore = metadataStore;
        this.transactionTemplate = transactionTemplate;
    }

    @Around(
        value = "execution(java.util.function.Consumer+ *(..))" +
            "&& @annotation(idempotentConsumer)" +
            "&& @annotation(functionBinding)"
    )
    public Object aroundIdempotentConsumerBindingPointcut(
        ProceedingJoinPoint joinPoint,
        IdempotentConsumer idempotentConsumer,
        FunctionBinding functionBinding
    ) throws Throwable {
        final Class<?> genericArg = resolveGenericArg(joinPoint, Consumer.class);
        final var consumer = joinPoint.proceed();

        if (Message.class.isAssignableFrom(genericArg)) {
            final var beanName = resolveBeanName(joinPoint);
            final var advice = new IdempotentMessageConsumer(
                (Consumer<Message<?>>) consumer,
                metadataStore,
                transactionTemplate,
                beanName,
                idempotentConsumer.value(),
                functionBinding.input()
            );

            return createProxy(consumer, advice);
        }

        return consumer;
    }

    @Around(
        value = "execution(java.util.function.Function+ *(..))" +
            "&& @annotation(idempotentConsumer)" +
            "&& @annotation(functionBinding)"
    )
    public Object aroundIdempotentFunctionBindingPointcut(
        ProceedingJoinPoint joinPoint,
        IdempotentConsumer idempotentConsumer,
        FunctionBinding functionBinding
    ) throws Throwable {
        final Class<?> genericArg = resolveGenericArg(joinPoint, Function.class);
        final var function = joinPoint.proceed();
        final var beanName = resolveBeanName(joinPoint);

        if (Message.class.isAssignableFrom(genericArg)) {
            final var advice = new IdempotentMessageFunction<>(
                (Function<Message<?>, Object>) function,
                metadataStore,
                transactionTemplate,
                beanName,
                idempotentConsumer.value(),
                functionBinding.input()
            );

            return createProxy(function, advice);
        }

        return function;
    }

    private Class<?> resolveGenericArg(JoinPoint joinPoint, Class<?> clazz) {
        final var method = ((MethodSignature) joinPoint.getSignature()).getMethod();
        return ResolvableType.forMethodReturnType(method).as(clazz).getGeneric(0).resolve(Object.class);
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
