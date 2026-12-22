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
package org.activiti.cloud.common.cleanup.listener;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import javax.sql.DataSource;
import org.activiti.cloud.common.cleanup.config.VariableCleanupAutoConfiguration;
import org.activiti.cloud.common.model.entity.VariableCleanupType;
import org.activiti.cloud.common.model.event.VariableCleanupCandidateRequest;
import org.activiti.cloud.common.model.event.VariableCleanupCandidatesEvent;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;

class VariableCleanupCandidateRegistrationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(VariableCleanupAutoConfiguration.class))
        .withUserConfiguration(Transactions.class)
        .withBean(DataSource.class, VariableCleanupCandidateRegistrationTest::dataSource)
        .withPropertyValues("activiti.cloud.processing-data.variables.retention-policy=TRANSIENT");

    @ParameterizedTest
    @EnumSource(VariableCleanupType.class)
    void should_registerOnlyAfterSourceTransactionCommits(VariableCleanupType type) {
        runner.run(context -> {
            var jdbc = initialize(context.getBean(DataSource.class));
            var transaction = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
            var request = new VariableCleanupCandidateRequest("process", type, 1796051198510L);

            transaction.executeWithoutResult(status -> {
                jdbc.update("insert into ingestion_marker (id) values (?)", "source");
                context.publishEvent(new VariableCleanupCandidatesEvent(Set.of(request)));
                assertThat(count(jdbc)).isZero();
            });

            assertThat(count(jdbc)).isEqualTo(1);
            assertThat(jdbc.queryForObject("select count(*) from ingestion_marker", Integer.class)).isEqualTo(1);
            assertThat(
                jdbc.queryForObject("select cleanup_type from process_variable_cleanup", String.class)
            ).isEqualTo(type.name());
            assertThat(
                jdbc.queryForObject("select emitted_at from process_variable_cleanup", OffsetDateTime.class)
            ).isEqualTo(Instant.ofEpochMilli(request.emittedAt()).atOffset(ZoneOffset.UTC));
        });
    }

    @Test
    void should_discardCandidatesWhenSourceTransactionRollsBack() {
        runner.run(context -> {
            var jdbc = initialize(context.getBean(DataSource.class));
            var transaction = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
            transaction.executeWithoutResult(status -> {
                jdbc.update("insert into ingestion_marker (id) values (?)", "source");
                context.publishEvent(event("process", 1000L));
                status.setRollbackOnly();
            });

            assertThat(count(jdbc)).isZero();
            assertThat(jdbc.queryForObject("select count(*) from ingestion_marker", Integer.class)).isZero();
        });
    }

    @Test
    void should_ignoreEventsPublishedWithoutTransaction() {
        runner.run(context -> {
            var jdbc = initialize(context.getBean(DataSource.class));

            context.publishEvent(event("process", 1000L));

            assertThat(count(jdbc)).isZero();
        });
    }

    @Test
    void should_commitRegistrationIndependentlyOfCallingTransaction() {
        runner.run(context -> {
            var jdbc = initialize(context.getBean(DataSource.class));
            var transaction = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
            var registrar = context.getBean(VariableCleanupCandidateRegistrar.class);
            transaction.executeWithoutResult(status -> {
                jdbc.update("insert into ingestion_marker (id) values (?)", "source");
                registrar.register(event("process", 1000L).candidates());
                status.setRollbackOnly();
            });

            assertThat(count(jdbc)).isEqualTo(1);
            assertThat(jdbc.queryForObject("select count(*) from ingestion_marker", Integer.class)).isZero();
        });
    }

    @Test
    void should_preserveSourceCommitAndExistingEmissionTimeWhenDuplicateInsertFails() {
        runner.withPropertyValues("activiti.cloud.processing-data.variables.cleanup-batch-size=1").run(context -> {
            var jdbc = initialize(context.getBean(DataSource.class));
            var registrar = context.getBean(VariableCleanupCandidateRegistrar.class);
            registrar.register(event("existing", 1000L).candidates());
            var requests = Set.of(
                new VariableCleanupCandidateRequest("existing", VariableCleanupType.QUERY, 2000L),
                new VariableCleanupCandidateRequest("new", VariableCleanupType.QUERY, 2000L)
            );
            var transaction = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));

            assertThatCode(() ->
                transaction.executeWithoutResult(status -> {
                    jdbc.update("insert into ingestion_marker (id) values (?)", "source");
                    context.publishEvent(new VariableCleanupCandidatesEvent(requests));
                })
            ).doesNotThrowAnyException();

            assertThat(count(jdbc)).isEqualTo(1);
            assertThat(
                jdbc.queryForObject("select process_instance_id from process_variable_cleanup", String.class)
            ).isEqualTo("existing");
            assertThat(
                jdbc.queryForObject("select emitted_at from process_variable_cleanup", OffsetDateTime.class)
            ).isEqualTo(Instant.ofEpochMilli(1000L).atOffset(ZoneOffset.UTC));
            assertThat(jdbc.queryForObject("select count(*) from ingestion_marker", Integer.class)).isEqualTo(1);
        });
    }

    @Test
    void should_notFailSourceCommitWhenCandidateTableIsUnavailable() {
        runner.run(context -> {
            var jdbc = initialize(context.getBean(DataSource.class));
            jdbc.execute("drop table process_variable_cleanup");
            var transaction = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));

            assertThatCode(() ->
                transaction.executeWithoutResult(status -> {
                    jdbc.update("insert into ingestion_marker (id) values (?)", "source");
                    context.publishEvent(event("process", 1000L));
                })
            ).doesNotThrowAnyException();

            assertThat(jdbc.queryForObject("select count(*) from ingestion_marker", Integer.class)).isEqualTo(1);
        });
    }

    @ParameterizedTest
    @ValueSource(ints = { 1, 2, 100 })
    void should_persistAllCandidatesAcrossJdbcBatchBoundaries(int batchSize) {
        runner
            .withPropertyValues("activiti.cloud.processing-data.variables.cleanup-batch-size=" + batchSize)
            .run(context -> {
                var jdbc = initialize(context.getBean(DataSource.class));
                var requests = IntStream.range(0, 5)
                    .mapToObj(index ->
                        new VariableCleanupCandidateRequest("process-" + index, VariableCleanupType.QUERY, 1000L)
                    )
                    .collect(Collectors.toSet());

                context.getBean(VariableCleanupCandidateRegistrar.class).register(requests);

                assertThat(count(jdbc)).isEqualTo(5);
                assertThat(
                    jdbc.queryForList("select emitted_at from process_variable_cleanup", OffsetDateTime.class)
                ).containsOnly(Instant.ofEpochMilli(1000L).atOffset(ZoneOffset.UTC));
            });
    }

    @Test
    void should_storeIndependentQueryAndAuditRowsForSameProcess() {
        runner.run(context -> {
            var jdbc = initialize(context.getBean(DataSource.class));
            var requests = Set.of(
                new VariableCleanupCandidateRequest("process", VariableCleanupType.QUERY, 1000L),
                new VariableCleanupCandidateRequest("process", VariableCleanupType.AUDIT, 1000L)
            );

            context.getBean(VariableCleanupCandidateRegistrar.class).register(requests);

            assertThat(count(jdbc)).isEqualTo(2);
            assertThat(
                jdbc.queryForList("select cleanup_type from process_variable_cleanup", String.class)
            ).containsExactlyInAnyOrder("QUERY", "AUDIT");
        });
    }

    private static VariableCleanupCandidatesEvent event(String processId, long emittedAt) {
        return new VariableCleanupCandidatesEvent(
            Set.of(new VariableCleanupCandidateRequest(processId, VariableCleanupType.QUERY, emittedAt))
        );
    }

    private static int count(JdbcTemplate jdbc) {
        return jdbc.queryForObject("select count(*) from process_variable_cleanup", Integer.class);
    }

    private static JdbcTemplate initialize(DataSource dataSource) {
        var jdbc = new JdbcTemplate(dataSource);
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
        jdbc.execute("create table ingestion_marker (id varchar(255) primary key)");
        return jdbc;
    }

    private static DataSource dataSource() {
        var dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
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
