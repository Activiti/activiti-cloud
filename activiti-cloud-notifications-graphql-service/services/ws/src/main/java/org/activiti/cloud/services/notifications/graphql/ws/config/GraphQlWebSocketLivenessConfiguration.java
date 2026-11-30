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
package org.activiti.cloud.services.notifications.graphql.ws.config;

import java.time.Duration;
import org.activiti.cloud.services.notifications.graphql.ws.liveness.GraphQlWebSocketLivenessMonitor;
import org.activiti.cloud.services.notifications.graphql.ws.liveness.GraphQlWebSocketLivenessProperties;
import org.activiti.cloud.services.notifications.graphql.ws.liveness.LivenessGraphQlWebSocketHandlerDecoratorFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.graphql.autoconfigure.GraphQlProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import reactor.core.scheduler.Schedulers;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(GraphQlWebSocketHandlerAutoConfiguration.WEBSOCKET_PATH_PROPERTY)
@ConditionalOnProperty(prefix = GraphQlWebSocketLivenessProperties.PREFIX, name = "enabled", matchIfMissing = true)
@EnableConfigurationProperties(GraphQlWebSocketLivenessProperties.class)
class GraphQlWebSocketLivenessConfiguration {

    private static final String KEEP_ALIVE_PROPERTY = "spring.graphql.websocket.keep-alive";

    @Bean
    @ConditionalOnMissingBean
    public GraphQlWebSocketLivenessMonitor graphQlWebSocketLivenessMonitor(
        GraphQlWebSocketLivenessProperties livenessProperties,
        GraphQlProperties graphQlProperties
    ) {
        validate(livenessProperties, graphQlProperties.getWebsocket().getKeepAlive());
        return new GraphQlWebSocketLivenessMonitor(
            livenessProperties.getTimeout(),
            livenessProperties.getCheckInterval(),
            System::nanoTime,
            Schedulers.boundedElastic()::schedule
        );
    }

    private static void validate(GraphQlWebSocketLivenessProperties livenessProperties, Duration keepAlive) {
        String prefix = GraphQlWebSocketLivenessProperties.PREFIX;
        Duration timeout = requirePositive(prefix + ".timeout", livenessProperties.getTimeout());
        Duration checkInterval = requirePositive(prefix + ".check-interval", livenessProperties.getCheckInterval());
        if (checkInterval.compareTo(timeout) >= 0) {
            throw new IllegalStateException(
                "%s.check-interval (%s) must be shorter than %s.timeout (%s)".formatted(
                    prefix,
                    checkInterval,
                    prefix,
                    timeout
                )
            );
        }
        if (keepAlive == null) {
            throw new IllegalStateException(
                "GraphQL WebSocket liveness check requires %s to be set, or set %s.enabled=false".formatted(
                    KEEP_ALIVE_PROPERTY,
                    prefix
                )
            );
        }
        if (!keepAlive.isPositive() || keepAlive.compareTo(timeout) >= 0) {
            throw new IllegalStateException(
                "%s (%s) must be positive and shorter than %s.timeout (%s)".formatted(
                    KEEP_ALIVE_PROPERTY,
                    keepAlive,
                    prefix,
                    timeout
                )
            );
        }
    }

    private static Duration requirePositive(String property, Duration value) {
        if (!value.isPositive()) {
            throw new IllegalStateException("%s must be positive, but was %s".formatted(property, value));
        }
        return value;
    }

    @Bean
    public LivenessGraphQlWebSocketHandlerDecoratorFactory livenessGraphQlWebSocketHandlerDecoratorFactory(
        GraphQlWebSocketLivenessMonitor graphQlWebSocketLivenessMonitor
    ) {
        return new LivenessGraphQlWebSocketHandlerDecoratorFactory(graphQlWebSocketLivenessMonitor);
    }
}
