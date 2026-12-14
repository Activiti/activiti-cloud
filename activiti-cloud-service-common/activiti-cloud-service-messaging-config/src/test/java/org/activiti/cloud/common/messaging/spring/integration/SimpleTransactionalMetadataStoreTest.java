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

package org.activiti.cloud.common.messaging.spring.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import java.util.stream.Stream;
import org.activiti.cloud.common.messaging.spring.integration.SimpleTransactionalMetadataStore.MetadataRollbackSynchronization;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.integration.metadata.ConcurrentMetadataStore;
import org.springframework.integration.metadata.SimpleMetadataStore;
import org.springframework.integration.transaction.PseudoTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

class SimpleTransactionalMetadataStoreTest {

    private ConcurrentMetadataStore delegate;
    private SimpleTransactionalMetadataStore subject;
    private TransactionTemplate transactionTemplate;

    @BeforeEach
    void setUp() {
        delegate = new SimpleMetadataStore();
        subject = new SimpleTransactionalMetadataStore(delegate);

        PlatformTransactionManager transactionManager = new PseudoTransactionManager();
        transactionTemplate = new TransactionTemplate(transactionManager);
    }

    static Stream<Arguments> transactionOutcomes() {
        return Stream.of(
            arguments("commits normally", false, "newVal"),
            arguments("rolls back via setRollbackOnly", true, null)
        );
    }

    @ParameterizedTest(name = "When transaction {0}, new key is {2}")
    @MethodSource("transactionOutcomes")
    void putIfAbsent_withinSpringTransaction_handlesCommitAndRollback(
        String scenario,
        boolean rollbackOnly,
        String expectedNewKeyValue
    ) {
        delegate.put("existingKey", "initialVal");

        transactionTemplate.executeWithoutResult(status -> {
            assertThat(TransactionSynchronizationManager.isSynchronizationActive()).isTrue();

            String previousExisting = subject.putIfAbsent("existingKey", "overwrittenVal");
            String previousNew = subject.putIfAbsent("newKey", "newVal");

            assertThat(previousExisting).isEqualTo("initialVal");
            assertThat(previousNew).isNull();
            assertThat(subject.get("newKey")).isEqualTo("newVal");

            if (rollbackOnly) {
                status.setRollbackOnly();
            }
        });

        assertThat(TransactionSynchronizationManager.isSynchronizationActive()).isFalse();
        assertThat(subject.get("existingKey")).isEqualTo("initialVal");
        assertThat(subject.get("newKey")).isEqualTo(expectedNewKeyValue);
    }

    @Test
    void putIfAbsent_whenRuntimeExceptionThrown_rollsBackInsertedKeys() {
        delegate.put("existingKey", "initialVal");

        assertThatThrownBy(() ->
            transactionTemplate.executeWithoutResult(status -> {
                subject.putIfAbsent("existingKey", "overwrittenVal");
                subject.putIfAbsent("key1", "val1");
                subject.putIfAbsent("key2", "val2");
                throw new IllegalStateException("Simulated business failure");
            })
        ).isInstanceOf(IllegalStateException.class);

        assertThat(subject.get("existingKey")).isEqualTo("initialVal");
        assertThat(subject.get("key1")).isNull();
        assertThat(subject.get("key2")).isNull();
    }

    @Test
    void putIfAbsent_withoutActiveTransaction_persistsImmediately() {
        String existing = subject.putIfAbsent("key1", "val1");

        assertThat(existing).isNull();
        assertThat(subject.get("key1")).isEqualTo("val1");
        assertThat(delegate.get("key1")).isEqualTo("val1");
    }

    @Test
    void putIfAbsent_multipleCallsInSameTransaction_registersSingleSynchronization() {
        transactionTemplate.executeWithoutResult(status -> {
            subject.putIfAbsent("key1", "val1");
            subject.putIfAbsent("key2", "val2");
            subject.putIfAbsent("key1", "val1-duplicate");

            assertThat(TransactionSynchronizationManager.getSynchronizations())
                .hasSize(1)
                .first()
                .isInstanceOfSatisfying(MetadataRollbackSynchronization.class, sync ->
                    assertThat(sync.getInsertedKeys()).containsOnly("key1", "key2")
                );
        });
    }

    @Test
    void standardOperations_delegateDirectly() {
        subject.put("k1", "v1");
        assertThat(subject.get("k1")).isEqualTo("v1");

        boolean replaced = subject.replace("k1", "v1", "v2");
        assertThat(replaced).isTrue();
        assertThat(subject.get("k1")).isEqualTo("v2");

        String removed = subject.remove("k1");
        assertThat(removed).isEqualTo("v2");
        assertThat(subject.get("k1")).isNull();
    }
}
