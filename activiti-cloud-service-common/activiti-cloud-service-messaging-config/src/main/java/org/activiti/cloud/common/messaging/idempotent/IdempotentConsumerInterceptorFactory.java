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

import java.util.function.BiFunction;
import org.springframework.integration.handler.MessageProcessor;
import org.springframework.integration.handler.advice.IdempotentReceiverInterceptor;
import org.springframework.integration.metadata.ConcurrentMetadataStore;
import org.springframework.integration.selector.MetadataStoreSelector;
import org.springframework.messaging.Message;

public class IdempotentConsumerInterceptorFactory implements BiFunction<String, String, IdempotentReceiverInterceptor> {

    private final ConcurrentMetadataStore metadataStore;

    public IdempotentConsumerInterceptorFactory(ConcurrentMetadataStore metadataStore) {
        this.metadataStore = metadataStore;
    }

    @Override
    public IdempotentReceiverInterceptor apply(String idempotentKey, String bindingName) {
        final var metadataStoreSelector = new PassthroughMetadataStoreSelector(
            new IdempotentConsumerInterceptorKeyStrategy(idempotentKey, bindingName),
            metadataStore
        );

        final var interceptor = new IdempotentReceiverInterceptor(metadataStoreSelector);
        interceptor.setThrowExceptionOnRejection(false);

        return interceptor;
    }

    static class PassthroughMetadataStoreSelector extends MetadataStoreSelector {

        private final MessageProcessor<String> keyStrategy;

        public PassthroughMetadataStoreSelector(
            MessageProcessor<String> keyStrategy,
            ConcurrentMetadataStore metadataStore
        ) {
            super(keyStrategy, metadataStore);

            this.keyStrategy = keyStrategy;
        }

        @Override
        public boolean accept(Message<?> message) {
            if (keyStrategy.processMessage(message) != null) {
                return super.accept(message);
            }
            return true;
        }
    }
}
