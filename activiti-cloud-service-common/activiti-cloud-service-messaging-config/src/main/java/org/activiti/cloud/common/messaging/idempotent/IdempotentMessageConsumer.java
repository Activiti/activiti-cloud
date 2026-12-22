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

import java.util.function.Consumer;
import org.activiti.cloud.common.messaging.functional.IdempotentConsumer;
import org.aopalliance.intercept.MethodInvocation;
import org.jspecify.annotations.Nullable;
import org.springframework.integration.metadata.ConcurrentMetadataStore;
import org.springframework.messaging.Message;
import org.springframework.transaction.support.TransactionTemplate;

public class IdempotentMessageConsumer extends AbstractIdempotentMessageHandler<Void> implements Consumer<Message<?>> {

    private final Consumer<Message<?>> delegate;

    public IdempotentMessageConsumer(
        Consumer<Message<?>> delegate,
        ConcurrentMetadataStore metadataStore,
        TransactionTemplate transactionTemplate,
        String beanName,
        IdempotentConsumer idempotentConsumer,
        String inputBinding
    ) {
        super(metadataStore, transactionTemplate, beanName, idempotentConsumer, inputBinding);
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
