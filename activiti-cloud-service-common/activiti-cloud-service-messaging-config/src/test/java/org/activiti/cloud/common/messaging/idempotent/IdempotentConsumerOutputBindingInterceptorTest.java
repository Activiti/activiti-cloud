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

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.activiti.cloud.common.messaging.functional.IdempotentConsumer;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.integration.channel.DirectChannel;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.MessageBuilder;

class IdempotentConsumerOutputBindingInterceptorTest {

    private static final String HEADER_KEY = "idempotent-key";

    private DirectChannel directChannel;
    private List<Message<?>> receivedMessages;

    @BeforeEach
    void setUp() throws NoSuchMethodException {
        receivedMessages = new ArrayList<>();
        directChannel = directChannel();
        directChannel.subscribe(receivedMessages::add);
    }

    @IdempotentConsumer(HEADER_KEY)
    private DirectChannel directChannel() throws NoSuchMethodException {
        final var method = getClass().getDeclaredMethod("directChannel");
        final var annotation = method.getAnnotation(IdempotentConsumer.class);

        DirectChannel channel = new DirectChannel();
        channel.addInterceptor(new IdempotentConsumerOutputBindingInterceptor(annotation));
        return channel;
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("messageScenarios")
    void shouldHandleIdempotentConsumerKeyHeader(
        String scenario,
        Message<String> originalMessage,
        @Nullable String expectedExistingKey,
        boolean expectSameMessageInstance
    ) {
        boolean sent = directChannel.send(originalMessage);

        assertThat(sent).isTrue();
        assertThat(receivedMessages).hasSize(1);

        Message<?> interceptedMessage = receivedMessages.getFirst();
        assertThat(interceptedMessage.getPayload()).isEqualTo(originalMessage.getPayload());
        assertThat(interceptedMessage.getHeaders()).containsEntry("other-header", "other-value");
        assertThat(interceptedMessage.getHeaders()).containsKey(HEADER_KEY);

        String actualKey = interceptedMessage.getHeaders().get(HEADER_KEY, String.class);
        assertThat(actualKey).isNotNull();

        if (expectSameMessageInstance) {
            assertThat(interceptedMessage).isSameAs(originalMessage);
            assertThat(actualKey).isEqualTo(expectedExistingKey);
        } else {
            assertThat(interceptedMessage).isNotSameAs(originalMessage);
            assertThat(UUID.fromString(actualKey)).isNotNull();
        }
    }

    @ParameterizedTest(name = "generates distinct v3 UUIDs across {0} messages")
    @ValueSource(ints = { 2, 10, 50, 100 })
    void shouldGenerateDistinctV3UuidsForMultipleMessages(int messageCount) {
        IntStream.range(0, messageCount)
            .mapToObj(i -> MessageBuilder.withPayload("payload-" + i).build())
            .forEach(message -> assertThat(directChannel.send(message)).isTrue());

        assertThat(receivedMessages).hasSize(messageCount);

        List<UUID> generatedUuids = receivedMessages
            .stream()
            .map(msg -> msg.getHeaders().get(HEADER_KEY, String.class))
            .map(UUID::fromString)
            .toList();

        assertThat(generatedUuids)
            .doesNotHaveDuplicates()
            .allSatisfy(uuid -> {
                assertThat(uuid.version()).isEqualTo(3);
                assertThat(uuid.variant()).isEqualTo(2);
            });
    }

    static Stream<Arguments> messageScenarios() {
        Message<String> messageWithoutKey = MessageBuilder.withPayload("payload-without-key")
            .setHeader("other-header", "other-value")
            .build();

        String existingKey = "existing-idempotent-id";
        Message<String> messageWithKey = MessageBuilder.withPayload("payload-with-key")
            .setHeader("other-header", "other-value")
            .setHeader(HEADER_KEY, existingKey)
            .build();

        return Stream.of(
            Arguments.of("adds generated UUID when header is missing", messageWithoutKey, null, false),
            Arguments.of("preserves existing key and message when header is present", messageWithKey, existingKey, true)
        );
    }
}
