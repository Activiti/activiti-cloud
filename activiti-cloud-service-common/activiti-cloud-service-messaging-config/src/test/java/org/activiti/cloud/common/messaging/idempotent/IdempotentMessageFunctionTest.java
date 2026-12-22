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
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.integration.IntegrationMessageHeaderAccessor.DUPLICATE_MESSAGE;

import java.lang.annotation.Annotation;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.activiti.cloud.common.messaging.functional.IdempotentConsumer;
import org.activiti.cloud.common.messaging.spring.integration.SimpleTransactionalMetadataStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.integration.metadata.ConcurrentMetadataStore;
import org.springframework.integration.metadata.SimpleMetadataStore;
import org.springframework.integration.transaction.PseudoTransactionManager;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

class IdempotentMessageFunctionTest {

    private static final String FUNCTION_NAME = "processOrder";
    private static final String HEADER_NAME = "idempotency-key";
    private static final String BINDING_PREFIX = "processOrder-in-0";

    private ConcurrentMetadataStore metadataStore;
    private RecordingTransactionManager transactionManager;
    private TransactionTemplate transactionTemplate;

    @BeforeEach
    void setUp() {
        metadataStore = new SimpleTransactionalMetadataStore(new SimpleMetadataStore());
        transactionManager = new RecordingTransactionManager();
        transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @FunctionalInterface
    interface HandlerFactory {
        Function<Message<?>, String> create(
            Function<Message<?>, String> delegate,
            ConcurrentMetadataStore store,
            TransactionTemplate txTemplate
        );
    }

    static Stream<Arguments> handlerTypes() {
        HandlerFactory functionFactory = (delegate, store, tx) ->
            new IdempotentMessageFunction<>(
                delegate,
                store,
                tx,
                FUNCTION_NAME,
                idempotentConsumer(HEADER_NAME),
                BINDING_PREFIX
            );

        HandlerFactory consumerFactory = (delegate, store, tx) -> {
            IdempotentMessageConsumer consumer = new IdempotentMessageConsumer(
                delegate::apply,
                store,
                tx,
                FUNCTION_NAME,
                idempotentConsumer(HEADER_NAME),
                BINDING_PREFIX
            );
            return msg -> {
                consumer.accept(msg);
                return null; // Consumer always produces no outbound value
            };
        };

        return Stream.of(
            Arguments.of("IdempotentMessageFunction", functionFactory, true),
            Arguments.of("IdempotentMessageConsumer", consumerFactory, false)
        );
    }

    @ParameterizedTest(name = "[{index}] {0} | key={1}, duplicateHeader={2} -> shouldExecute={3}")
    @MethodSource("executionScenarios")
    void shouldHandleIdempotencyHeadersAndDuplicateFlags(
        String handlerType,
        HandlerFactory factory,
        boolean returnsOutput,
        Object headerKey,
        Boolean duplicateFlag,
        boolean shouldExecute
    ) {
        AtomicInteger callCount = new AtomicInteger();
        var handler = factory.create(
            msg -> {
                callCount.incrementAndGet();
                return "processed:" + msg.getPayload();
            },
            metadataStore,
            transactionTemplate
        );

        MessageBuilder<String> builder = MessageBuilder.withPayload("order-1").setHeader(HEADER_NAME, headerKey);
        if (duplicateFlag != null) {
            builder.setHeader(DUPLICATE_MESSAGE, duplicateFlag);
        }

        String result = handler.apply(builder.build());

        assertThat(result).isEqualTo(shouldExecute && returnsOutput ? "processed:order-1" : null);
        assertThat(callCount.get()).isEqualTo(shouldExecute ? 1 : 0);
        assertThat(transactionManager.getBeginCount()).isEqualTo(shouldExecute ? 1 : 0);
        assertThat(transactionManager.getCommitCount()).isEqualTo(shouldExecute ? 1 : 0);

        String storedTimestamp = metadataStore.get(BINDING_PREFIX + ":" + headerKey);
        if (shouldExecute) {
            assertThat(storedTimestamp).isNotNull();
        } else {
            assertThat(storedTimestamp).isNull();
        }
    }

    static Stream<Arguments> executionScenarios() {
        UUID uuidKey = UUID.fromString("123e4567-e89b-12d3-a456-426614174000");
        return handlerTypes().flatMap(handlerArgs -> {
            Object[] h = handlerArgs.get();
            return Stream.of(
                Arguments.of(h[0], h[1], h[2], "key-123", null, true),
                Arguments.of(h[0], h[1], h[2], "key-123", false, true),
                Arguments.of(h[0], h[1], h[2], uuidKey, null, true),
                Arguments.of(h[0], h[1], h[2], "key-123", true, false)
            );
        });
    }

    @ParameterizedTest(name = "[{index}] {0} | failure={2} -> rolls back and allows retry")
    @MethodSource("failureScenarios")
    void shouldRollbackAndAllowRetryOnAnyThrowable(
        String handlerType,
        HandlerFactory factory,
        boolean returnsOutput,
        String failureName,
        Supplier<Throwable> failureSupplier
    ) {
        AtomicInteger attempts = new AtomicInteger();
        var handler = factory.create(
            msg -> {
                if (attempts.incrementAndGet() == 1) {
                    sneakyThrow(failureSupplier.get());
                }
                return "recovered";
            },
            metadataStore,
            transactionTemplate
        );

        Message<String> message = MessageBuilder.withPayload("order-1").setHeader(HEADER_NAME, "key-retry").build();

        // 1. First attempt fails -> rolls back transaction and reverts putIfAbsent
        assertThatThrownBy(() -> handler.apply(message)).isInstanceOf(failureSupplier.get().getClass());

        assertThat(transactionManager.getRollbackCount()).isEqualTo(1);
        assertThat(transactionManager.getCommitCount()).isZero();
        assertThat(metadataStore.get(BINDING_PREFIX + ":key-retry")).isNull();

        // 2. Second attempt succeeds and commits
        String retryResult = handler.apply(message);

        assertThat(retryResult).isEqualTo(returnsOutput ? "recovered" : null);
        assertThat(attempts.get()).isEqualTo(2);
        assertThat(transactionManager.getCommitCount()).isEqualTo(1);
        assertThat(metadataStore.get(BINDING_PREFIX + ":key-retry")).isNotNull();
    }

    static Stream<Arguments> failureScenarios() {
        return handlerTypes().flatMap(handlerArgs -> {
            Object[] h = handlerArgs.get();
            return Stream.of(
                Arguments.of(
                    h[0],
                    h[1],
                    h[2],
                    "RuntimeException",
                    (Supplier<Throwable>) () -> new IllegalStateException("DB timeout")
                ),
                Arguments.of(
                    h[0],
                    h[1],
                    h[2],
                    "CustomRuntimeException",
                    (Supplier<Throwable>) () -> new IllegalArgumentException("Bad payload")
                ),
                Arguments.of(h[0], h[1], h[2], "Error", (Supplier<Throwable>) () -> new AssertionError("Fatal error"))
            );
        });
    }

    @ParameterizedTest(name = "[{index}] {0} | calls={3} for same key -> delegate runs once")
    @MethodSource("duplicateDeliveryScenarios")
    void shouldSuppressRepeatedDeliveriesForSameKey(
        String handlerType,
        HandlerFactory factory,
        boolean returnsOutput,
        int deliveryCount
    ) {
        AtomicInteger executionCount = new AtomicInteger();
        var handler = factory.create(
            msg -> {
                executionCount.incrementAndGet();
                return "ok";
            },
            metadataStore,
            transactionTemplate
        );

        Message<String> message = MessageBuilder.withPayload("order-1").setHeader(HEADER_NAME, "dedup-key").build();

        for (int i = 0; i < deliveryCount; i++) {
            String result = handler.apply(message);
            if (i == 0 && returnsOutput) {
                assertThat(result).isEqualTo("ok");
            } else {
                assertThat(result).isNull();
            }
        }

        assertThat(executionCount.get()).isEqualTo(1);
        assertThat(transactionManager.getCommitCount()).isEqualTo(deliveryCount);
    }

    static Stream<Arguments> duplicateDeliveryScenarios() {
        return handlerTypes().flatMap(handlerArgs -> {
            Object[] h = handlerArgs.get();
            return Stream.of(1, 2, 5).map(count -> Arguments.of(h[0], h[1], h[2], count));
        });
    }

    @ParameterizedTest(name = "[{index}] {0} -> not throws when header missing")
    @MethodSource("handlerTypes")
    void shouldNotThrowWhenIdempotencyHeaderIsMissing(
        String handlerType,
        HandlerFactory factory,
        boolean returnsOutput
    ) {
        final var result = new AtomicReference<String>();
        var handler = factory.create(
            msg -> {
                result.set("ok");
                return result.get();
            },
            metadataStore,
            transactionTemplate
        );
        Message<String> message = MessageBuilder.withPayload("order-1").build();

        assertThatCode(() -> handler.apply(message)).doesNotThrowAnyException();

        assertThat(transactionManager.getBeginCount()).isZero();
        assertThat(result).hasValue("ok");
    }

    @Test
    void shouldRevertStoreAutomaticallyOnTransactionRollbackEvenWithoutExplicitRemove() {
        assertThatThrownBy(() ->
            transactionTemplate.executeWithoutResult(status -> {
                metadataStore.putIfAbsent("tx-key", "12345");
                assertThat(metadataStore.get("tx-key")).isEqualTo("12345");
                throw new IllegalStateException("Simulated DB failure after putIfAbsent");
            })
        ).isInstanceOf(IllegalStateException.class);
        assertThat(transactionManager.getRollbackCount()).isEqualTo(1);
        assertThat(metadataStore.get("tx-key")).isNull();
    }

    @SuppressWarnings("unchecked")
    private static <E extends Throwable> void sneakyThrow(Throwable e) throws E {
        throw (E) e;
    }

    private static class RecordingTransactionManager extends PseudoTransactionManager {

        private final AtomicInteger beginCount = new AtomicInteger();
        private final AtomicInteger commitCount = new AtomicInteger();
        private final AtomicInteger rollbackCount = new AtomicInteger();

        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
            beginCount.incrementAndGet();
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
            commitCount.incrementAndGet();
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
            rollbackCount.incrementAndGet();
        }

        int getBeginCount() {
            return beginCount.get();
        }

        int getCommitCount() {
            return commitCount.get();
        }

        int getRollbackCount() {
            return rollbackCount.get();
        }
    }

    private static IdempotentConsumer idempotentConsumer(String headerName) {
        return new IdempotentConsumer() {
            @Override
            public Class<? extends Annotation> annotationType() {
                return IdempotentConsumer.class;
            }

            @Override
            public String value() {
                return headerName;
            }

            @Override
            public boolean required() {
                return false;
            }
        };
    }
}
