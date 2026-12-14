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

import java.util.function.Function;
import org.activiti.cloud.common.messaging.functional.IdempotentConsumer;
import org.aopalliance.intercept.MethodInterceptor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.integration.core.MessageSelector;
import org.springframework.integration.handler.MessageProcessor;
import org.springframework.integration.metadata.ConcurrentMetadataStore;
import org.springframework.integration.selector.MetadataStoreSelector;
import org.springframework.messaging.Message;
import org.springframework.transaction.support.TransactionTemplate;

public abstract class AbstractIdempotentMessageHandler<R> implements MethodInterceptor {

    private static final Logger log = LoggerFactory.getLogger(AbstractIdempotentMessageHandler.class);

    private final TransactionTemplate transactionTemplate;
    private final String beanName;
    private final IdempotentConsumer idempotentConsumer;
    private final String inputBinding;

    private final MessageProcessor<String> idempotentKeyStrategy;

    private final MessageSelector messageSelector;

    protected AbstractIdempotentMessageHandler(
        ConcurrentMetadataStore metadataStore,
        TransactionTemplate transactionTemplate,
        String beanName,
        IdempotentConsumer idempotentConsumer,
        String inputBinding
    ) {
        this.transactionTemplate = transactionTemplate;
        this.beanName = beanName;
        this.idempotentConsumer = idempotentConsumer;
        this.inputBinding = inputBinding;
        this.idempotentKeyStrategy = new IdempotentConsumerInterceptorKeyStrategy(
            idempotentConsumer.value(),
            inputBinding
        );
        this.messageSelector = new MetadataStoreSelector(this.idempotentKeyStrategy, metadataStore);
    }

    @SuppressWarnings("java:S1181")
    protected final R executeIdempotently(Message<?> message, Function<Message<?>, R> action) {
        String storeKey = idempotentKeyStrategy.processMessage(message);

        if (storeKey == null && !idempotentConsumer.required()) {
            log.warn(
                "Missing idempotency header {} on {} function binding {}",
                idempotentConsumer,
                beanName,
                inputBinding
            );
            return action.apply(message);
        }

        if (isMarkedDuplicate(message)) {
            log.warn("Discarding duplicate message for function {} with headers {}", beanName, message.getHeaders());
            return null;
        }

        return transactionTemplate.execute(txStatus -> {
            final var accepted = messageSelector.accept(message);

            if (!accepted) {
                log.warn(
                    "Discarding duplicate message for consumer {} binding {} with key {}",
                    beanName,
                    inputBinding,
                    storeKey
                );
                return null; // Returning null drops message in Spring Cloud Stream
            }

            try {
                return action.apply(message);
            } catch (Throwable ex) {
                txStatus.setRollbackOnly();
                throw ex;
            }
        });
    }

    private boolean isMarkedDuplicate(Message<?> message) {
        return Boolean.TRUE.equals(message.getHeaders().get(DUPLICATE_MESSAGE, Boolean.class));
    }
}
