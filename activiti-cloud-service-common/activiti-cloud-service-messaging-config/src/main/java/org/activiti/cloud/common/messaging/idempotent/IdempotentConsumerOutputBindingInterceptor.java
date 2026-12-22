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

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.UUID;
import org.activiti.cloud.common.messaging.functional.IdempotentConsumer;
import org.jspecify.annotations.Nullable;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageBuilder;

public class IdempotentConsumerOutputBindingInterceptor implements ChannelInterceptor {

    private final IdempotentConsumer idempotentConsumer;
    private final byte[] prefixBytes;

    public IdempotentConsumerOutputBindingInterceptor(IdempotentConsumer idempotentConsumer) {
        this.idempotentConsumer = idempotentConsumer;
        this.prefixBytes = (idempotentConsumer.value() + ":").getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public @Nullable Message<?> preSend(Message<?> message, MessageChannel channel) {
        if (!message.getHeaders().containsKey(idempotentConsumer.value())) {
            return MessageBuilder.fromMessage(message)
                .setHeader(idempotentConsumer.value(), generateUUID().toString())
                .build();
        }

        return message;
    }

    private UUID generateUUID() {
        UUID uuid = UUID.randomUUID();
        byte[] buffer = Arrays.copyOf(prefixBytes, prefixBytes.length + Long.BYTES * 2);

        ByteBuffer.wrap(buffer, prefixBytes.length, Long.BYTES * 2)
            .putLong(uuid.getMostSignificantBits())
            .putLong(uuid.getLeastSignificantBits());

        return UUID.nameUUIDFromBytes(buffer);
    }
}
