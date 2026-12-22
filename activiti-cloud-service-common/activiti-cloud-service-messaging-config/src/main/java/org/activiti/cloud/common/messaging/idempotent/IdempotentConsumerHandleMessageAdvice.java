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

import static org.springframework.integration.IntegrationMessageHeaderAccessor.DUPLICATE_MESSAGE;

import org.aopalliance.intercept.MethodInvocation;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.integration.core.GenericSelector;
import org.springframework.integration.handler.advice.AbstractHandleMessageAdvice;
import org.springframework.messaging.Message;

public class IdempotentConsumerHandleMessageAdvice extends AbstractHandleMessageAdvice {

    private static final Logger log = LoggerFactory.getLogger(IdempotentConsumerHandleMessageAdvice.class);

    private final GenericSelector<Message<?>> isDuplicateMessage = message ->
        Boolean.TRUE.equals(message.getHeaders().get(DUPLICATE_MESSAGE, Boolean.class));
    private final String beanName;

    public IdempotentConsumerHandleMessageAdvice(String beanName) {
        this.beanName = beanName;
    }

    @Override
    protected @Nullable Object doInvoke(MethodInvocation invocation, Message<?> message) throws Throwable {
        if (isDuplicateMessage.accept(message)) {
            log.warn("Discarding duplicate message for {} with headers {}", beanName, message.getHeaders());
            return null;
        }

        return invocation.proceed();
    }

    @Override
    public String getComponentType() {
        return "idempotent-consumer-interceptor";
    }
}
