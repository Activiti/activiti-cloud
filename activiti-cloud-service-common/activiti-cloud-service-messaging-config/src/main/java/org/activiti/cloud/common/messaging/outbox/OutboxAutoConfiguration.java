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
package org.activiti.cloud.common.messaging.outbox;

import static org.springframework.beans.factory.config.BeanDefinition.ROLE_INFRASTRUCTURE;
import static org.springframework.integration.support.json.JacksonMessagingUtils.DEFAULT_TRUSTED_PACKAGES;

import com.fasterxml.jackson.annotation.JsonTypeInfo;
import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.locks.Lock;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.activiti.cloud.common.messaging.config.FunctionAnnotationService;
import org.activiti.cloud.common.messaging.config.OutputBindingConfiguration;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.actuate.endpoint.annotation.Endpoint;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.cloud.stream.function.StreamBridge;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Role;
import org.springframework.core.serializer.support.SerializingConverter;
import org.springframework.integration.channel.QueueChannel;
import org.springframework.integration.dsl.MessageChannels;
import org.springframework.integration.dsl.context.IntegrationFlowContext;
import org.springframework.integration.handler.advice.AbstractRequestHandlerAdvice;
import org.springframework.integration.jdbc.lock.DefaultLockRepository;
import org.springframework.integration.jdbc.lock.JdbcLockRegistry;
import org.springframework.integration.jdbc.lock.LockRepository;
import org.springframework.integration.jdbc.metadata.JdbcMetadataStore;
import org.springframework.integration.jdbc.store.JdbcChannelMessageStore;
import org.springframework.integration.jdbc.store.channel.ChannelMessageStorePreparedStatementSetter;
import org.springframework.integration.jdbc.store.channel.ChannelMessageStoreQueryProvider;
import org.springframework.integration.jdbc.store.channel.H2ChannelMessageStoreQueryProvider;
import org.springframework.integration.jdbc.store.channel.MessageRowMapper;
import org.springframework.integration.jdbc.store.channel.OracleChannelMessageStoreQueryProvider;
import org.springframework.integration.jdbc.store.channel.PostgresChannelMessageStoreQueryProvider;
import org.springframework.integration.store.ChannelMessageStore;
import org.springframework.integration.support.MutableMessage;
import org.springframework.integration.support.SmartLifecycleRoleController;
import org.springframework.integration.support.converter.AllowListDeserializingConverter;
import org.springframework.integration.support.json.EmbeddedHeadersJsonMessageMapper;
import org.springframework.integration.support.json.ErrorMessageJsonDeserializer;
import org.springframework.integration.support.json.GenericMessageJsonDeserializer;
import org.springframework.integration.support.json.MessageHeadersJsonSerializer;
import org.springframework.integration.support.json.MimeTypeJsonSerializer;
import org.springframework.integration.support.json.MutableMessageJsonDeserializer;
import org.springframework.integration.support.locks.DistributedLock;
import org.springframework.integration.support.locks.LockRegistry;
import org.springframework.jdbc.support.MetaDataAccessException;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.ErrorMessage;
import org.springframework.messaging.support.GenericMessage;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.util.ExceptionTypeFilter;
import tools.jackson.databind.DefaultTyping;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.jsontype.BasicPolymorphicTypeValidator;
import tools.jackson.databind.module.SimpleModule;

@AutoConfiguration(after = OutputBindingConfiguration.class)
@ConditionalOnProperty(name = "activiti.cloud.messaging.outbox.enabled")
@ConditionalOnClass({ DataSource.class, JdbcChannelMessageStore.class })
@EnableConfigurationProperties(OutboxProperties.class)
public class OutboxAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    Supplier<JsonMapper> outboxJsonObjectMapperProvider(OutboxProperties outboxProperties) {
        final var genericMessageDeserializer = new GenericMessageJsonDeserializer();
        final var mutableMessageDeserializer = new MutableMessageJsonDeserializer();
        final var errorMessageDeserializer = new ErrorMessageJsonDeserializer();

        final var messageModule = new SimpleModule("MessageModule")
            .addSerializer(new MessageHeadersJsonSerializer())
            .addSerializer(new MimeTypeJsonSerializer())
            .addDeserializer(GenericMessage.class, genericMessageDeserializer)
            .addDeserializer(MutableMessage.class, mutableMessageDeserializer)
            .addDeserializer(ErrorMessage.class, errorMessageDeserializer);

        final var basicPolymorphicTypeValidator = BasicPolymorphicTypeValidator.builder()
            .allowIfBaseType(Message.class)
            .allowIfSubType(byte[].class)
            .allowIfSubTypeIsArray()
            .allowSubTypesWithExplicitDeserializer();

        Stream.concat(DEFAULT_TRUSTED_PACKAGES.stream(), Stream.of(outboxProperties.getJsonTrustedPackages())).forEach(
            basicPolymorphicTypeValidator::allowIfSubType
        );

        var jsonMapper = JsonMapper.builder()
            .activateDefaultTyping(
                basicPolymorphicTypeValidator.build(),
                DefaultTyping.NON_FINAL,
                JsonTypeInfo.As.PROPERTY
            )
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            .configure(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES, false)
            .addModules(messageModule)
            .build();

        genericMessageDeserializer.setMapper(jsonMapper);
        mutableMessageDeserializer.setMapper(jsonMapper);
        errorMessageDeserializer.setMapper(jsonMapper);

        return () -> jsonMapper;
    }

    @Bean
    @ConditionalOnMissingBean
    EmbeddedHeadersJsonMessageMapper embeddedHeadersJsonMessageMapper(
        Supplier<JsonMapper> outboxJsonObjectMapperProvider,
        OutboxProperties outboxProperties
    ) {
        return new EmbeddedHeadersJsonMessageMapper(
            outboxJsonObjectMapperProvider.get(),
            outboxProperties.getStoreMessageHeaderPatterns()
        );
    }

    @Bean
    @ConditionalOnMissingBean
    MessageRowMapper messageRowMapperProvider(EmbeddedHeadersJsonMessageMapper embeddedHeadersJsonMessageMapper) {
        final var deserializer = new AllowListDeserializingConverter(
            new OutboxMessageDeserializer(embeddedHeadersJsonMessageMapper)
        );
        return new MessageRowMapper(deserializer);
    }

    @Bean
    @ConditionalOnMissingBean
    ChannelMessageStorePreparedStatementSetter channelMessageStorePreparedStatementSetterProvider(
        EmbeddedHeadersJsonMessageMapper embeddedHeadersJsonMessageMapper
    ) {
        final var serializer = new SerializingConverter(new OutboxMessageSerializer(embeddedHeadersJsonMessageMapper));
        return new ChannelMessageStorePreparedStatementSetter(serializer);
    }

    @Bean
    OutboxIntegrationFlowFactory outboxIntegrationFlowFactory(
        OutboxProperties outboxProperties,
        PlatformTransactionManager transactionManager,
        ObjectProvider<StreamBridge> streamBridgeProvider,
        @OutboxLockRegistry LockRegistry<? extends Lock> lockRegistry,
        @OutboxMessageHandlerAdvice AbstractRequestHandlerAdvice[] outboxMessageHandlerErrorAdvice
    ) {
        return new OutboxIntegrationFlowFactory(
            outboxProperties,
            transactionManager,
            streamBridgeProvider,
            lockRegistry,
            outboxMessageHandlerErrorAdvice
        );
    }

    @Bean
    OutboxChannelInterceptorFactory outboxChannelInterceptorFactory(
        OutboxProperties outboxProperties,
        @OutboxMessageStore ChannelMessageStore outboxChannelMessageStore,
        OutboxIntegrationFlowFactory outboxIntegrationFlowFactory,
        IntegrationFlowContext integrationFlowContext
    ) {
        return new OutboxChannelInterceptorFactory(
            outboxProperties,
            outboxChannelMessageStore,
            outboxIntegrationFlowFactory,
            integrationFlowContext
        );
    }

    @Bean
    QueueChannel outboxDeadLetterQueue(ChannelMessageStore outboxChannelMessageStore) {
        return MessageChannels.queue(outboxChannelMessageStore, "outboxDeadLetterQueue").getObject();
    }

    @Bean
    public ExceptionTypeFilter outboxExceptionsTypeFilter(OutboxProperties outboxProperties) {
        final Set<Class<? extends Throwable>> includes = outboxProperties
            .getRetryableExceptions()
            .entrySet()
            .stream()
            .filter(Map.Entry::getValue)
            .map(Map.Entry::getKey)
            .collect(Collectors.toSet());

        final Collection<Class<? extends Throwable>> excludes = outboxProperties
            .getRetryableExceptions()
            .entrySet()
            .stream()
            .filter(Predicate.not(Map.Entry::getValue))
            .map(Map.Entry::getKey)
            .collect(Collectors.toSet());

        return new ExceptionTypeFilter(includes, excludes, true);
    }

    @Bean
    @OutboxMessageHandlerAdvice
    OutboxDeadLetterRoutingAdvice outboxDeadLetterRoutingAdvice(
        ExceptionTypeFilter outboxExceptionsTypeFilter,
        QueueChannel outboxDeadLetterChannel
    ) {
        return new OutboxDeadLetterRoutingAdvice(outboxExceptionsTypeFilter, outboxDeadLetterChannel);
    }

    @Bean
    @ConditionalOnMissingBean
    OutboxChannelConfigurer outboxChannelConfigurer() {
        return new OutboxChannelConfigurer();
    }

    @Bean
    OutboxDestinationBindingCallback outboxDestinationBindingCallback(
        OutboxChannelInterceptorFactory outboxChannelInterceptorFactory,
        OutboxDestinationProvider outboxDestinationProvider,
        OutboxChannelConfigurer outboxChannelConfigurer
    ) {
        final var channelInterceptor = outboxChannelInterceptorFactory.apply("streamBridge", outboxDestinationProvider);

        return new OutboxDestinationBindingCallback(channelInterceptor, outboxChannelConfigurer);
    }

    @Bean
    @ConditionalOnMissingBean
    OutboxDestinationProvider outboxDestinationProvider(OutboxProperties outboxProperties) {
        return new OutboxDestinationProvider(outboxProperties);
    }

    @Bean
    @Role(ROLE_INFRASTRUCTURE)
    BeanPostProcessor outboxOutputBindingPostProcessor(
        FunctionAnnotationService functionAnnotationService,
        OutboxChannelInterceptorFactory outboxChannelInterceptorFactory,
        OutboxDestinationProvider outboxDestinationProvider,
        OutboxChannelConfigurer outboxChannelConfigurer
    ) {
        return new OutboxOutputBindingPostProcessor(
            functionAnnotationService,
            outboxChannelInterceptorFactory,
            outboxDestinationProvider,
            outboxChannelConfigurer
        );
    }

    @Bean
    @OutboxMessageStore
    @ConditionalOnMissingBean(annotation = OutboxMessageStore.class)
    JdbcChannelMessageStore outboxChannelMessageStore(
        DataSource dataSource,
        ChannelMessageStorePreparedStatementSetter channelMessageStorePreparedStatementSetter,
        MessageRowMapper messageRowMapper,
        ChannelMessageStoreQueryProvider channelMessageStoreQueryProvider,
        OutboxProperties outboxProperties
    ) {
        final var messageStore = new JdbcChannelMessageStore(dataSource);

        messageStore.setUsingIdCache(false);
        messageStore.setChannelMessageStoreQueryProvider(channelMessageStoreQueryProvider);
        messageStore.setCheckDatabaseOnStart(true);
        messageStore.setPreparedStatementSetter(channelMessageStorePreparedStatementSetter);
        messageStore.setMessageRowMapper(messageRowMapper);
        messageStore.setRegion(outboxProperties.getStoreRegion());

        return messageStore;
    }

    @Bean
    @ConditionalOnMissingBean
    ChannelMessageStoreQueryProvider channelMessageStoreQueryProvider(Supplier<String> jdbcDatabaseVendorNameProvider) {
        final var databaseName = jdbcDatabaseVendorNameProvider.get();
        return switch (databaseName.toLowerCase()) {
            case "postgresql" -> new PostgresChannelMessageStoreQueryProvider();
            case "h2" -> new H2ChannelMessageStoreQueryProvider();
            case "oracle" -> new OracleChannelMessageStoreQueryProvider();
            default -> throw new IllegalArgumentException("Unsupported database type: " + databaseName);
        };
    }

    @Bean
    JdbcDatabaseVendorNameProvider jdbcDatabaseVendorNameProvider(
        DataSource dataSource
    ) throws MetaDataAccessException {
        return new JdbcDatabaseVendorNameProvider(dataSource);
    }

    @Bean
    OutboxLifecycleController outboxLifecycleController(
        SmartLifecycleRoleController smartLifecycleRoleController,
        ApplicationContext applicationContext
    ) {
        return new OutboxLifecycleController(smartLifecycleRoleController, applicationContext);
    }

    @Bean
    OutboxManager outboxManager(
        OutboxLifecycleController outboxLifecycleController,
        @OutboxMetadataStore JdbcMetadataStore outboxMetadataStore,
        OutboxLifecycleReconciler outboxLifecycleReconciler
    ) {
        return new OutboxManager(outboxLifecycleController, outboxMetadataStore, outboxLifecycleReconciler);
    }

    @Bean
    OutboxLifecycleReconciler outboxLifecycleReconciler(
        OutboxProperties outboxProperties,
        @OutboxMetadataStore JdbcMetadataStore outboxMetadataStore,
        OutboxLifecycleController outboxLifecycleController,
        TaskScheduler taskScheduler
    ) {
        return new OutboxLifecycleReconciler(
            outboxProperties,
            outboxMetadataStore,
            outboxLifecycleController,
            taskScheduler
        );
    }

    @Configuration
    @ConditionalOnClass({ Endpoint.class })
    @ConditionalOnProperty(name = "activiti.cloud.messaging.outbox.actuator.enabled", matchIfMissing = true)
    static class OutboxActuatorConfiguration {

        @Bean
        OutboxActuatorEndpoint outboxActuatorEndpoint(
            OutboxLifecycleController outboxLifecycleController,
            OutboxManager outboxManager
        ) {
            return new OutboxActuatorEndpoint(outboxLifecycleController, outboxManager);
        }
    }

    @Configuration
    @ConditionalOnClass({ HealthIndicator.class })
    @ConditionalOnProperty(name = "activiti.cloud.messaging.outbox.health.enabled", matchIfMissing = true)
    static class OutboxHealthIndicatorConfiguration {

        @Bean
        OutboxHealthIndicator outboxHealthIndicator(
            JdbcChannelMessageStore outboxQueueChannelMessageStore,
            OutboxLifecycleController outboxLifecycleController
        ) {
            return new OutboxHealthIndicator(outboxQueueChannelMessageStore, outboxLifecycleController);
        }
    }

    @Bean
    @OutboxMetadataStore
    @ConditionalOnMissingBean(annotation = OutboxMetadataStore.class)
    public JdbcMetadataStore outboxMetadataStore(DataSource dataSource, OutboxProperties outboxProperties) {
        JdbcMetadataStore metadataStore = new JdbcMetadataStore(dataSource);
        metadataStore.setRegion(outboxProperties.getStoreRegion());

        return metadataStore;
    }

    @Bean
    @OutboxLockRepository
    @ConditionalOnMissingBean(annotation = OutboxLockRepository.class)
    public LockRepository outboxLockRepository(
        DataSource dataSource,
        PlatformTransactionManager transactionManager,
        OutboxProperties outboxProperties,
        JdbcDatabaseVendorNameProvider jdbcDatabaseVendorNameProvider
    ) {
        final var lockRepository = new DefaultLockRepository(dataSource);

        lockRepository.setRegion(outboxProperties.getStoreRegion());
        lockRepository.setTransactionManager(transactionManager);
        lockRepository.setCheckDatabaseOnStart(true);

        if ("postgresql".equalsIgnoreCase(jdbcDatabaseVendorNameProvider.get())) {
            lockRepository.setInsertQuery(lockRepository.getInsertQuery().concat(" ON CONFLICT DO NOTHING"));
        }

        return lockRepository;
    }

    @Bean
    @OutboxLockRegistry
    @ConditionalOnMissingBean(annotation = OutboxLockRegistry.class)
    LockRegistry<DistributedLock> outboxLockRegistry(
        @OutboxLockRepository LockRepository outboxLockRepository,
        OutboxProperties outboxProperties
    ) {
        final var jdbcLockRegistry = new JdbcLockRegistry(outboxLockRepository);

        jdbcLockRegistry.setIdleBetweenTries(outboxProperties.getPollerLockIdleBetweenTries());

        return jdbcLockRegistry;
    }
}
