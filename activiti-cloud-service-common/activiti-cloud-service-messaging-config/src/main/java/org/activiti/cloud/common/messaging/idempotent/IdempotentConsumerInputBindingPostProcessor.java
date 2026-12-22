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

import java.util.Optional;
import org.activiti.cloud.common.messaging.config.FunctionAnnotationService;
import org.activiti.cloud.common.messaging.functional.IdempotentConsumer;
import org.activiti.cloud.common.messaging.functional.InputBinding;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.integration.metadata.ConcurrentMetadataStore;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.support.InterceptableChannel;
import org.springframework.util.StringUtils;

public class IdempotentConsumerInputBindingPostProcessor implements BeanPostProcessor {

    private final FunctionAnnotationService functionAnnotationService;
    private final ConcurrentMetadataStore idempotentConsumerMetadataStore;

    public IdempotentConsumerInputBindingPostProcessor(
        FunctionAnnotationService functionAnnotationService,
        ConcurrentMetadataStore idempotentConsumerMetadataStore
    ) {
        this.functionAnnotationService = functionAnnotationService;
        this.idempotentConsumerMetadataStore = idempotentConsumerMetadataStore;
    }

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
        if (bean instanceof MessageChannel messageChannel) {
            Optional.ofNullable(functionAnnotationService.findAnnotationOnBean(beanName, InputBinding.class)).ifPresent(
                inputBinding ->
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
}
