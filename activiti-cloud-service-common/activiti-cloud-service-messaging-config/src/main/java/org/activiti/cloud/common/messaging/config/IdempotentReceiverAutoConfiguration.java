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

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import org.activiti.cloud.common.messaging.functional.IdempotentReceiverKey;
import org.activiti.cloud.common.messaging.functional.InputBinding;
import org.activiti.cloud.common.messaging.functional.OutputBinding;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.integration.channel.DirectChannel;
import org.springframework.integration.metadata.ConcurrentMetadataStore;
import org.springframework.integration.metadata.SimpleMetadataStore;
import org.springframework.integration.transaction.PseudoTransactionManager;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.support.InterceptableChannel;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

@AutoConfiguration
@ConditionalOnProperty(name = "activiti.cloud.messaging.idempotent-receiver.enabled", matchIfMissing = true)
public class IdempotentReceiverAutoConfiguration {

    @Configuration
    @ConditionalOnMissingBean(annotation = IdempotentReceiverMetadataStore.class)
    @ConditionalOnClass(Caffeine.class)
    @ConditionalOnProperty(
        name = "activiti.cloud.messaging.idempotent-receiver.caffeine.enabled",
        matchIfMissing = true
    )
    static class CaffeineMetadataStoreConfiguration {

        @Bean
        public Cache<String, String> idempotentReceiverMetadataStoreCache(
            @Value("${activiti.cloud.messaging.idempotent-receiver.caffeine.maximum-size:10000}") Integer maximumSize,
            @Value(
                "${activiti.cloud.messaging.idempotent-receiver.caffeine.expire-after-write:PT12H}"
            ) Duration expireAfterWrite
        ) {
            return Caffeine.newBuilder()
                .maximumSize(maximumSize)
                .expireAfterWrite(expireAfterWrite.toMillis(), TimeUnit.MILLISECONDS)
                .build();
        }

        @Bean
        @IdempotentReceiverMetadataStore
        ConcurrentMetadataStore idempotentReceiverMetadataStore(
            Cache<String, String> idempotentReceiverMetadataStoreCache
        ) {
            return new SimpleTransactionalMetadataStore(
                new SimpleMetadataStore(idempotentReceiverMetadataStoreCache.asMap())
            );
        }
    }

    @Bean
    IdempotentReceiverKeyAspect idempotentReceiverAspect(
        @IdempotentReceiverMetadataStore ConcurrentMetadataStore idempotentReceiverMetadataStore,
        ObjectProvider<PlatformTransactionManager> transactionManager
    ) {
        final var transactionTemplate = new TransactionTemplate(
            transactionManager.getIfAvailable(PseudoTransactionManager::new)
        );

        return new IdempotentReceiverKeyAspect(idempotentReceiverMetadataStore, transactionTemplate);
    }

    @Bean
    IdempotentReceiverInterceptorFactory idempotentReceiverInterceptorFactory(
        @IdempotentReceiverMetadataStore ConcurrentMetadataStore idempotentReceiverMetadataStore
    ) {
        return new IdempotentReceiverInterceptorFactory(idempotentReceiverMetadataStore);
    }

    @Bean
    public BeanPostProcessor idempotentReceiverInputBindingPostProcessor(
        FunctionAnnotationService functionAnnotationService,
        @IdempotentReceiverMetadataStore ConcurrentMetadataStore idempotentReceiverMetadataStore
    ) {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
                if (bean instanceof MessageChannel messageChannel) {
                    Optional.ofNullable(
                        functionAnnotationService.findAnnotationOnBean(beanName, InputBinding.class)
                    ).ifPresent(inputBinding ->
                        Optional.ofNullable(
                            functionAnnotationService.findAnnotationOnBean(beanName, IdempotentReceiverKey.class)
                        )
                            .filter(idempotentKey -> StringUtils.hasText(idempotentKey.value()))
                            .ifPresent(idempotentKey ->
                                InterceptableChannel.class
                                    .cast(messageChannel)
                                    .addInterceptor(
                                        new IdempotentReceiverInputBindingInterceptor(
                                            idempotentReceiverMetadataStore,
                                            beanName,
                                            idempotentKey
                                        )
                                    )
                            )
                    );
                }

                return bean;
            }
        };
    }

    @Bean
    public BeanPostProcessor idempotentReceiverOutputBindingPostProcessor(
        FunctionAnnotationService functionAnnotationService
    ) {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
                if (bean instanceof DirectChannel directChannel) {
                    Optional.ofNullable(
                        functionAnnotationService.findAnnotationOnBean(beanName, OutputBinding.class)
                    ).ifPresent(outputBinding ->
                        Optional.ofNullable(
                            functionAnnotationService.findAnnotationOnBean(beanName, IdempotentReceiverKey.class)
                        )
                            .filter(it -> StringUtils.hasText(it.value()))
                            .ifPresent(idempotentKey ->
                                directChannel.addInterceptor(
                                    new IdempotentReceiverOutputBindingInterceptor(idempotentKey)
                                )
                            )
                    );
                }
                return bean;
            }
        };
    }
}
