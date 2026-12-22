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
package org.activiti.cloud.common.cleanup.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.activiti.cloud.common.cleanup.RuntimeVariableCleanup;
import org.activiti.cloud.common.cleanup.config.VariableCleanupAutoConfiguration;
import org.activiti.cloud.common.cleanup.repository.JdbcVariableCleanupCandidateRepository;
import org.activiti.cloud.common.model.entity.VariableCleanupCandidate;
import org.activiti.cloud.common.model.entity.VariableCleanupType;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;

class VariableCleanupCandidateProcessorPersistenceTest {

    private final OffsetDateTime cutoff = OffsetDateTime.parse("2026-12-01T10:00:00Z");
    private final DataSource dataSource = dataSource();
    private final JdbcTemplate jdbc = new JdbcTemplate(dataSource);
    private final RuntimeVariableCleanup cleanup = mock(RuntimeVariableCleanup.class);
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(VariableCleanupAutoConfiguration.class))
        .withUserConfiguration(Transactions.class)
        .withBean(DataSource.class, () -> dataSource)
        .withPropertyValues("activiti.cloud.processing-data.variables.retention-policy=TRANSIENT");

    @BeforeEach
    void initialize() {
        jdbc.execute(
            """
            create table process_variable_cleanup (
                process_instance_id varchar(255) not null,
                cleanup_type varchar(16) not null,
                emitted_at timestamp(6) with time zone not null,
                primary key (process_instance_id, cleanup_type)
            )
            """
        );
        jdbc.execute("create table runtime_payload (id varchar(255) primary key, payload varchar(255))");
        jdbc.execute("insert into runtime_payload values ('process', 'secret')");
        jdbc.execute("create table ingestion_marker (id varchar(255) primary key)");
    }

    @AfterEach
    void closeDatabase() {
        jdbc.execute("shutdown");
    }

    @ParameterizedTest
    @EnumSource(VariableCleanupType.class)
    void should_commitCleanupAndCandidateDeletionTogether(VariableCleanupType type) {
        runner.run(context -> {
            var candidate = candidate(type);
            context.getBean(JdbcVariableCleanupCandidateRepository.class).insertAll(List.of(candidate));
            willAnswer(call -> {
                clearPayload();
                return null;
            })
                .given(cleanup)
                .cleanup("process");

            context.getBean(VariableCleanupCandidateProcessor.class).cleanup(candidate, cutoff, cleanup);

            assertThat(count()).isZero();
            assertThat(payload()).isNull();
        });
    }

    @Test
    void should_rollbackPartialCleanupAndKeepCandidateForRetry() {
        runner.run(context -> {
            var candidate = candidate(VariableCleanupType.QUERY);
            context.getBean(JdbcVariableCleanupCandidateRepository.class).insertAll(List.of(candidate));
            willAnswer(call -> {
                clearPayload();
                throw new IllegalStateException("cleanup failed");
            })
                .willAnswer(call -> {
                    clearPayload();
                    return null;
                })
                .given(cleanup)
                .cleanup("process");
            var processor = context.getBean(VariableCleanupCandidateProcessor.class);

            assertThatThrownBy(() -> processor.cleanup(candidate, cutoff, cleanup)).hasMessage("cleanup failed");

            assertThat(count()).isEqualTo(1);
            assertThat(payload()).isEqualTo("secret");

            processor.cleanup(candidate, cutoff, cleanup);

            assertThat(count()).isZero();
            assertThat(payload()).isNull();
        });
    }

    @Test
    void should_rollbackCleanupWhenCandidateDeletionFails() {
        var candidate = candidate(VariableCleanupType.QUERY);
        var repository = spy(new JdbcVariableCleanupCandidateRepository(jdbc, 100));
        willThrow(new IllegalStateException("delete failed")).given(repository).delete(candidate);
        runner
            .withBean(JdbcVariableCleanupCandidateRepository.class, () -> repository)
            .run(context -> {
                repository.insertAll(List.of(candidate));
                willAnswer(call -> {
                    clearPayload();
                    return null;
                })
                    .given(cleanup)
                    .cleanup("process");
                var processor = context.getBean(VariableCleanupCandidateProcessor.class);

                assertThatThrownBy(() -> processor.cleanup(candidate, cutoff, cleanup)).hasMessage("delete failed");

                assertThat(count()).isEqualTo(1);
                assertThat(payload()).isEqualTo("secret");
            });
    }

    @Test
    void should_skipMissingCandidate() {
        runner.run(context -> {
            context
                .getBean(VariableCleanupCandidateProcessor.class)
                .cleanup(candidate(VariableCleanupType.QUERY), cutoff, cleanup);

            then(cleanup).shouldHaveNoInteractions();
            assertThat(payload()).isEqualTo("secret");
        });
    }

    @Test
    void should_recheckEligibilityBeforeCleanup() {
        runner.run(context -> {
            var candidate = candidate(VariableCleanupType.QUERY);
            context.getBean(JdbcVariableCleanupCandidateRepository.class).insertAll(List.of(candidate));
            jdbc.update("update process_variable_cleanup set emitted_at = ?", cutoff.plusSeconds(1));

            context.getBean(VariableCleanupCandidateProcessor.class).cleanup(candidate, cutoff, cleanup);

            then(cleanup).shouldHaveNoInteractions();
            assertThat(count()).isEqualTo(1);
        });
    }

    @Test
    void should_commitIndependentlyOfCallingTransaction() {
        runner.run(context -> {
            var candidate = candidate(VariableCleanupType.QUERY);
            context.getBean(JdbcVariableCleanupCandidateRepository.class).insertAll(List.of(candidate));
            willAnswer(call -> {
                clearPayload();
                return null;
            })
                .given(cleanup)
                .cleanup("process");
            var processor = context.getBean(VariableCleanupCandidateProcessor.class);
            var transaction = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));

            transaction.executeWithoutResult(status -> {
                jdbc.update("insert into ingestion_marker values ('source')");
                processor.cleanup(candidate, cutoff, cleanup);
                status.setRollbackOnly();
            });

            assertThat(count()).isZero();
            assertThat(payload()).isNull();
            assertThat(jdbc.queryForObject("select count(*) from ingestion_marker", Integer.class)).isZero();
        });
    }

    @Test
    void should_cleanupOnlyOnceWhenTwoWorkersProcessSameCandidate() {
        runner.run(context -> {
            var candidate = candidate(VariableCleanupType.QUERY);
            context.getBean(JdbcVariableCleanupCandidateRepository.class).insertAll(List.of(candidate));
            var entered = new CountDownLatch(1);
            var release = new CountDownLatch(1);
            var secondStarted = new CountDownLatch(1);
            var calls = new AtomicInteger();
            willAnswer(call -> {
                calls.incrementAndGet();
                entered.countDown();
                assertThat(release.await(10, TimeUnit.SECONDS)).isTrue();
                clearPayload();
                return null;
            })
                .given(cleanup)
                .cleanup("process");
            var processor = context.getBean(VariableCleanupCandidateProcessor.class);

            try (var executor = Executors.newFixedThreadPool(2)) {
                try {
                    var first = executor.submit(() -> processor.cleanup(candidate, cutoff, cleanup));
                    assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
                    var second = executor.submit(() -> {
                        secondStarted.countDown();
                        processor.cleanup(candidate, cutoff, cleanup);
                    });
                    assertThat(secondStarted.await(5, TimeUnit.SECONDS)).isTrue();
                    release.countDown();
                    first.get(5, TimeUnit.SECONDS);
                    second.get(5, TimeUnit.SECONDS);
                } finally {
                    release.countDown();
                }
            }

            assertThat(calls.get()).isEqualTo(1);
            assertThat(count()).isZero();
            assertThat(payload()).isNull();
        });
    }

    @Test
    void should_lockQueryAndAuditIndependentlyForSameProcess() {
        runner.run(context -> {
            var query = candidate(VariableCleanupType.QUERY);
            var audit = candidate(VariableCleanupType.AUDIT);
            context.getBean(JdbcVariableCleanupCandidateRepository.class).insertAll(List.of(query, audit));
            var entered = new CountDownLatch(1);
            var release = new CountDownLatch(1);
            var auditCleanup = mock(RuntimeVariableCleanup.class);
            willAnswer(call -> {
                entered.countDown();
                assertThat(release.await(10, TimeUnit.SECONDS)).isTrue();
                return null;
            })
                .given(cleanup)
                .cleanup("process");
            var processor = context.getBean(VariableCleanupCandidateProcessor.class);

            try (var executor = Executors.newFixedThreadPool(2)) {
                try {
                    var queryTask = executor.submit(() -> processor.cleanup(query, cutoff, cleanup));
                    assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
                    var auditTask = executor.submit(() -> processor.cleanup(audit, cutoff, auditCleanup));
                    auditTask.get(5, TimeUnit.SECONDS);
                    assertThat(count()).isEqualTo(1);
                    release.countDown();
                    queryTask.get(5, TimeUnit.SECONDS);
                } finally {
                    release.countDown();
                }
            }

            then(auditCleanup).should().cleanup("process");
            assertThat(count()).isZero();
        });
    }

    private void clearPayload() {
        jdbc.update("update runtime_payload set payload = null where id = 'process'");
    }

    private String payload() {
        return jdbc.queryForObject("select payload from runtime_payload where id = 'process'", String.class);
    }

    private int count() {
        return jdbc.queryForObject("select count(*) from process_variable_cleanup", Integer.class);
    }

    private VariableCleanupCandidate candidate(VariableCleanupType type) {
        return new VariableCleanupCandidate("process", type, cutoff.minusSeconds(1));
    }

    private static DataSource dataSource() {
        var dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=5000");
        return dataSource;
    }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement
    static class Transactions {

        @Bean
        PlatformTransactionManager transactionManager(DataSource dataSource) {
            return new DataSourceTransactionManager(dataSource);
        }
    }
}
