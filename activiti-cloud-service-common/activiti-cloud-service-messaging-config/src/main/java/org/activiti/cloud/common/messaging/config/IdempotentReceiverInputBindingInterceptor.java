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

import java.time.Instant;
import org.activiti.cloud.common.messaging.functional.IdempotentReceiverKey;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.integration.metadata.ConcurrentMetadataStore;
import org.springframework.integration.support.MessageBuilder;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.support.ChannelInterceptor;

public class IdempotentReceiverInputBindingInterceptor implements ChannelInterceptor {

    private static final Logger log = LoggerFactory.getLogger(IdempotentReceiverInputBindingInterceptor.class);

    private final ConcurrentMetadataStore metadataStore;
    private final String bindingName;
    private final IdempotentReceiverKey idempotentReceiverKey;

    public IdempotentReceiverInputBindingInterceptor(
        ConcurrentMetadataStore metadataStore,
        String bindingName,
        IdempotentReceiverKey idempotentReceiverKey
    ) {
        this.metadataStore = metadataStore;
        this.bindingName = bindingName;
        this.idempotentReceiverKey = idempotentReceiverKey;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        String idempotentKey = message.getHeaders().get(this.idempotentReceiverKey.value(), String.class);

        if (idempotentKey == null) {
            return message;
        } else if (
            metadataStore.putIfAbsent(
                idempotentMessageId(idempotentKey),
                String.valueOf(Instant.now().toEpochMilli())
            ) != null
        ) {
            final var duplicateMessage = MessageBuilder.fromMessage(message)
                .setHeader(DUPLICATE_MESSAGE, true)
                .setHeader("duplicateMessageId", idempotentMessageId(idempotentKey))
                .build();

            log.warn(
                "Received duplicate message key {} sent to {} input binding",
                duplicateMessage.getHeaders().get("duplicateMessageId"),
                bindingName
            );

            return duplicateMessage;
        } else {
            return message;
        }
    }

    @Override
    public void afterSendCompletion(Message<?> message, MessageChannel channel, boolean sent, Exception exception) {
        if (exception != null) {
            // Guard: Do NOT remove the key if this message was already a duplicate!
            Boolean isDuplicate = message.getHeaders().get(DUPLICATE_MESSAGE, Boolean.class);

            if (!Boolean.TRUE.equals(isDuplicate)) {
                String key = message.getHeaders().get(idempotentReceiverKey.value(), String.class);
                if (key != null) {
                    metadataStore.remove(idempotentMessageId(key));
                }
            }
        }
    }

    private String idempotentMessageId(String idempotentId) {
        return bindingName + ":" + idempotentId;
    }
}
