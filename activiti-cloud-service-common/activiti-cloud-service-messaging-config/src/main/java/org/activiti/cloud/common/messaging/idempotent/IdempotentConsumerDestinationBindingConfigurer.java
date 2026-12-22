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

import java.lang.annotation.Annotation;
import org.activiti.cloud.common.messaging.config.NewDestinationBindingConfigurer;
import org.activiti.cloud.common.messaging.functional.IdempotentConsumer;
import org.springframework.cloud.stream.binder.ProducerProperties;
import org.springframework.core.Ordered;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.support.InterceptableChannel;

public class IdempotentConsumerDestinationBindingConfigurer implements NewDestinationBindingConfigurer, Ordered {

    @Override
    public void configure(
        String destinationName,
        MessageChannel channel,
        ProducerProperties producerProperties,
        Object extendedProducerProperties
    ) {
        if (channel instanceof InterceptableChannel messageChannel) {
            messageChannel.addInterceptor(
                new IdempotentConsumerOutputBindingInterceptor(idempotentConsumer(destinationName))
            );
        }
    }

    private IdempotentConsumer idempotentConsumer(String idempotentKey) {
        return new IdempotentConsumer() {
            @Override
            public Class<? extends Annotation> annotationType() {
                return IdempotentConsumer.class;
            }

            @Override
            public String value() {
                return idempotentKey;
            }

            @Override
            public boolean required() {
                return false;
            }
        };
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }
}
