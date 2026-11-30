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
package org.activiti.cloud.services.notifications.graphql.ws;

import static org.assertj.core.api.Assertions.assertThat;

import io.netty.handler.codec.http.websocketx.WebSocketCloseStatus;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.activiti.cloud.services.notifications.graphql.ws.handler.DecoratingGraphQlWebSocketHandler;
import org.activiti.cloud.services.notifications.graphql.ws.liveness.GraphQlWebSocketLivenessMonitor;
import org.activiti.cloud.services.notifications.graphql.ws.liveness.GraphQlWebSocketLivenessProperties;
import org.activiti.cloud.services.notifications.graphql.ws.liveness.LivenessGraphQlWebSocketHandler;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.graphql.server.webmvc.GraphQlWebSocketHandler;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.handler.WebSocketHandlerDecorator;
import org.springframework.web.socket.server.support.OriginHandshakeInterceptor;
import org.springframework.web.socket.server.support.WebSocketHandlerMapping;
import org.springframework.web.socket.server.support.WebSocketHttpRequestHandler;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.netty.http.client.HttpClient;
import reactor.netty.http.client.WebsocketClientSpec;
import reactor.netty.http.websocket.WebsocketInbound;
import reactor.netty.http.websocket.WebsocketOutbound;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(
    classes = GraphQlWebSocketLivenessIT.TestApplication.class,
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = {
        "spring.graphql.websocket.keep-alive=PT1S",
        "spring.graphql.cors.allowed-origins=https://example.org",
        "spring.activiti.cloud.services.notifications.graphql.ws.liveness.timeout=PT3S",
        "spring.activiti.cloud.services.notifications.graphql.ws.liveness.check-interval=PT0.2S",
    }
)
class GraphQlWebSocketLivenessIT {

    private static final String WEBSOCKET_PATH = "/v2/ws/graphql";
    private static final String CONNECTION_INIT = "{\"type\":\"connection_init\",\"payload\":{}}";
    private static final String PONG = "{\"type\":\"pong\"}";
    private static final Duration MAX_WAIT = Duration.ofSeconds(10);
    private static final JsonMapper JSON = new JsonMapper();

    @LocalServerPort
    private int port;

    @Autowired
    @Qualifier("graphQlWebSocketMapping")
    private WebSocketHandlerMapping graphQlWebSocketMapping;

    @Autowired
    private GraphQlWebSocketHandler graphQlWebSocketHandler;

    @Autowired
    private GraphQlWebSocketLivenessProperties livenessProperties;

    @Test
    void should_routeEndpointThroughLivenessCheckAndKeepBootSettings_when_applicationStarts() {
        WebSocketHttpRequestHandler endpoint = (WebSocketHttpRequestHandler) graphQlWebSocketMapping
            .getUrlMap()
            .get(WEBSOCKET_PATH);
        List<WebSocketHandler> decorators = new ArrayList<>();
        WebSocketHandler innermost = endpoint.getWebSocketHandler();
        while (innermost instanceof WebSocketHandlerDecorator decorator) {
            decorators.add(decorator);
            innermost = decorator.getDelegate();
        }

        assertThat(decorators).hasAtLeastOneElementOfType(LivenessGraphQlWebSocketHandler.class);
        assertThat(innermost).isSameAs(graphQlWebSocketHandler).isInstanceOf(DecoratingGraphQlWebSocketHandler.class);
        assertThat(endpoint.getHandshakeInterceptors())
            .filteredOn(OriginHandshakeInterceptor.class::isInstance)
            .singleElement()
            .extracting(interceptor -> ((OriginHandshakeInterceptor) interceptor).getAllowedOrigins())
            .asInstanceOf(InstanceOfAssertFactories.COLLECTION)
            .containsExactly("https://example.org");
    }

    @Test
    void should_closeSessionWithPingTimeoutStatus_when_clientStopsAnsweringPings() {
        Duration timeout = livenessProperties.getTimeout();
        long startedAt = System.nanoTime();

        WebSocketCloseStatus closeStatus = connect((in, out) ->
            Mono.when(out.sendString(Mono.just(CONNECTION_INIT)), in.receive().then()).then(Mono.never())
        ).block(MAX_WAIT);

        assertThat(Duration.ofNanos(System.nanoTime() - startedAt)).isGreaterThanOrEqualTo(timeout);
        assertThat(closeStatus).isNotNull();
        assertThat(closeStatus.code()).isEqualTo(GraphQlWebSocketLivenessMonitor.PING_TIMEOUT_STATUS.getCode());
        assertThat(closeStatus.reasonText()).isEqualTo(GraphQlWebSocketLivenessMonitor.PING_TIMEOUT_STATUS.getReason());
    }

    @Test
    void should_keepSessionOpen_when_clientAnswersPings() {
        Duration timeout = livenessProperties.getTimeout();
        AtomicInteger pingsAnswered = new AtomicInteger();

        Optional<WebSocketCloseStatus> closeStatus = connect((in, out) ->
            out
                .sendString(
                    Flux.concat(
                        Mono.just(CONNECTION_INIT),
                        in
                            .receive()
                            .asString()
                            .filter(message -> "ping".equals(JSON.readTree(message).path("type").asString()))
                            .doOnNext(ping -> pingsAnswered.incrementAndGet())
                            .map(ping -> PONG)
                    )
                )
                .then()
                .then(Mono.never())
        )
            .take(timeout.plusSeconds(2))
            .blockOptional(MAX_WAIT);

        assertThat(closeStatus).isEmpty();
        assertThat(pingsAnswered.get()).isGreaterThanOrEqualTo(1);
    }

    private Mono<WebSocketCloseStatus> connect(ClientBehaviour behaviour) {
        return HttpClient.create()
            .websocket(WebsocketClientSpec.builder().protocols("graphql-transport-ws").build())
            .uri("ws://localhost:" + port + WEBSOCKET_PATH)
            .handle((in, out) ->
                Flux.merge(
                    behaviour.apply(in, out),
                    in
                        .receiveCloseStatus()
                        .switchIfEmpty(
                            Mono.error(new IllegalStateException("Connection terminated without close frame"))
                        )
                )
            )
            .next();
    }

    @FunctionalInterface
    private interface ClientBehaviour {
        Mono<WebSocketCloseStatus> apply(WebsocketInbound in, WebsocketOutbound out);
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    static class TestApplication {}
}
