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

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import org.activiti.cloud.common.messaging.config.FunctionAnnotationService;
import org.activiti.cloud.common.messaging.functional.IdempotentConsumer;
import org.activiti.cloud.common.messaging.functional.InputBinding;
import org.activiti.cloud.common.messaging.functional.OutputBinding;
import org.activiti.cloud.common.messaging.spring.integration.SimpleTransactionalMetadataStore;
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
@ConditionalOnProperty(name = "activiti.cloud.messaging.idempotent-consumer.enabled", matchIfMissing = true)
public class IdempotentConsumerAutoConfiguration {

    @Configuration
    @ConditionalOnMissingBean(annotation = IdempotentConsumerMetadataStore.class)
    @ConditionalOnClass(Caffeine.class)
    @ConditionalOnProperty(
        name = "activiti.cloud.messaging.idempotent-consumer.caffeine.enabled",
        matchIfMissing = true
    )
    static class CaffeineMetadataStoreConfiguration {

        @Bean
        public Cache<String, String> idempotentConsumerMetadataStoreCache(
            @Value("${activiti.cloud.messaging.idempotent-consumer.caffeine.maximum-size:10000}") Integer maximumSize,
            @Value(
                "${activiti.cloud.messaging.idempotent-consumer.caffeine.expire-after-write:PT12H}"
            ) Duration expireAfterWrite
        ) {
            return Caffeine.newBuilder()
                .maximumSize(maximumSize)
                .expireAfterWrite(expireAfterWrite.toMillis(), TimeUnit.MILLISECONDS)
                .build();
        }

        @Bean
        @IdempotentConsumerMetadataStore
        ConcurrentMetadataStore idempotentConsumerMetadataStore(
            Cache<String, String> idempotentConsumerMetadataStoreCache
        ) {
            return new SimpleTransactionalMetadataStore(
                new SimpleMetadataStore(idempotentConsumerMetadataStoreCache.asMap())
            );
        }
    }

    @Bean
    IdempotentConsumerAspect idempotentConsumerAspect(
        @IdempotentConsumerMetadataStore ConcurrentMetadataStore idempotentConsumerMetadataStore,
        ObjectProvider<PlatformTransactionManager> transactionManager
    ) {
        final var transactionTemplate = new TransactionTemplate(
            transactionManager.getIfAvailable(PseudoTransactionManager::new)
        );

        return new IdempotentConsumerAspect(idempotentConsumerMetadataStore, transactionTemplate);
    }

    @Bean
    IdempotentConsumerInterceptorFactory idempotentConsumerInterceptorFactory(
        @IdempotentConsumerMetadataStore ConcurrentMetadataStore idempotentReceiverMetadataStore
    ) {
        return new IdempotentConsumerInterceptorFactory(idempotentReceiverMetadataStore);
    }

    @Bean
    public BeanPostProcessor idempotentConsumerInputBindingPostProcessor(
        FunctionAnnotationService functionAnnotationService,
        @IdempotentConsumerMetadataStore ConcurrentMetadataStore idempotentConsumerMetadataStore
    ) {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
                if (bean instanceof MessageChannel messageChannel) {
                    Optional.ofNullable(
                        functionAnnotationService.findAnnotationOnBean(beanName, InputBinding.class)
                    ).ifPresent(inputBinding ->
                        Optional.ofNullable(
                            functionAnnotationService.findAnnotationOnBean(beanName, IdempotentConsumer.class)
                        )
                            .filter(idempotentKey -> StringUtils.hasText(idempotentKey.value()))
                            .ifPresent(idempotentKey ->
                                InterceptableChannel.class
                                    .cast(messageChannel)
                                    .addInterceptor(
                                        new IdempotentConsumerInputBindingInterceptor(
                                            idempotentConsumerMetadataStore,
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
    public BeanPostProcessor idempotentConsumerOutputBindingPostProcessor(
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
                            functionAnnotationService.findAnnotationOnBean(beanName, IdempotentConsumer.class)
                        )
                            .filter(it -> StringUtils.hasText(it.value()))
                            .ifPresent(idempotentKey ->
                                directChannel.addInterceptor(
                                    new IdempotentConsumerOutputBindingInterceptor(idempotentKey)
                                )
                            )
                    );
                }
                return bean;
            }
        };
    }
}
