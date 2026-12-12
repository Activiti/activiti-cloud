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

import java.util.LinkedHashSet;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.integration.metadata.ConcurrentMetadataStore;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Simulates a JDBC/JPA-backed ConcurrentMetadataStore by registering a Spring
 * TransactionSynchronization that reverts putIfAbsent writes if the transaction rolls back.
 */
public class SimpleTransactionalMetadataStore implements ConcurrentMetadataStore {

    private final ConcurrentMetadataStore delegate;

    public SimpleTransactionalMetadataStore(ConcurrentMetadataStore delegate) {
        this.delegate = delegate;
    }

    @Override
    public String putIfAbsent(String key, String value) {
        String existing = delegate.putIfAbsent(key, value);
        if (existing == null && TransactionSynchronizationManager.isSynchronizationActive()) {
            registerRollbackCleanup(key);
        }
        return existing;
    }

    @Override
    public boolean replace(String key, String oldValue, String newValue) {
        return delegate.replace(key, oldValue, newValue);
    }

    @Override
    public void put(String key, String value) {
        delegate.put(key, value);
    }

    @Override
    public String get(String key) {
        return delegate.get(key);
    }

    @Override
    public @Nullable String remove(String key) {
        return delegate.remove(key);
    }

    private void registerRollbackCleanup(String key) {
        Set<String> insertedKeys = getOrCreateTxInsertedKeys();
        insertedKeys.add(key);
    }

    private Set<String> getOrCreateTxInsertedKeys() {
        for (TransactionSynchronization sync : TransactionSynchronizationManager.getSynchronizations()) {
            if (sync instanceof MetadataRollbackSynchronization metadataSync) {
                return metadataSync.getInsertedKeys();
            }
        }
        final var metadataSync = new MetadataRollbackSynchronization();
        TransactionSynchronizationManager.registerSynchronization(metadataSync);
        return metadataSync.getInsertedKeys();
    }

    class MetadataRollbackSynchronization implements TransactionSynchronization {

        private final Set<String> insertedKeys;

        MetadataRollbackSynchronization() {
            this.insertedKeys = new LinkedHashSet<>();
        }

        public Set<String> getInsertedKeys() {
            return insertedKeys;
        }

        @Override
        public void afterCompletion(int status) {
            if (status == STATUS_ROLLED_BACK) {
                insertedKeys.forEach(delegate::remove);
            }
        }
    }
}
