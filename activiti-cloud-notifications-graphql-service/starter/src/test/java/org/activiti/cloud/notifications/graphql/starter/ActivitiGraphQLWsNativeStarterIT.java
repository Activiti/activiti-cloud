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
package org.activiti.cloud.notifications.graphql.starter;

import static java.net.http.HttpClient.newHttpClient;
import static org.assertj.core.api.Assertions.assertThat;

import com.introproventures.graphql.jpa.query.web.GraphQLController.GraphQLQueryRequest;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.websocketx.WebSocketClientHandshakeException;
import io.netty.handler.codec.http.websocketx.WebSocketCloseStatus;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import org.activiti.api.process.model.payloads.TimerPayload;
import org.activiti.api.runtime.model.impl.BPMNMessageImpl;
import org.activiti.api.runtime.model.impl.BPMNSignalImpl;
import org.activiti.api.runtime.model.impl.BPMNTimerImpl;
import org.activiti.cloud.api.model.shared.events.CloudRuntimeEvent;
import org.activiti.cloud.api.process.model.events.CloudBPMNMessageEvent;
import org.activiti.cloud.api.process.model.events.CloudBPMNSignalReceivedEvent;
import org.activiti.cloud.api.process.model.events.CloudBPMNTimerCancelledEvent;
import org.activiti.cloud.api.process.model.events.CloudBPMNTimerExecutedEvent;
import org.activiti.cloud.api.process.model.events.CloudBPMNTimerFailedEvent;
import org.activiti.cloud.api.process.model.events.CloudBPMNTimerFiredEvent;
import org.activiti.cloud.api.process.model.events.CloudBPMNTimerRetriesDecrementedEvent;
import org.activiti.cloud.api.process.model.events.CloudBPMNTimerScheduledEvent;
import org.activiti.cloud.api.process.model.events.CloudProcessCompletedEvent;
import org.activiti.cloud.api.process.model.events.CloudProcessCreatedEvent;
import org.activiti.cloud.api.process.model.events.CloudProcessDeployedEvent;
import org.activiti.cloud.api.process.model.events.CloudProcessStartedEvent;
import org.activiti.cloud.api.process.model.impl.events.CloudBPMNMessageReceivedEventImpl;
import org.activiti.cloud.api.process.model.impl.events.CloudBPMNMessageSentEventImpl;
import org.activiti.cloud.api.process.model.impl.events.CloudBPMNMessageWaitingEventImpl;
import org.activiti.cloud.api.process.model.impl.events.CloudBPMNSignalReceivedEventImpl;
import org.activiti.cloud.api.process.model.impl.events.CloudBPMNTimerCancelledEventImpl;
import org.activiti.cloud.api.process.model.impl.events.CloudBPMNTimerExecutedEventImpl;
import org.activiti.cloud.api.process.model.impl.events.CloudBPMNTimerFailedEventImpl;
import org.activiti.cloud.api.process.model.impl.events.CloudBPMNTimerFiredEventImpl;
import org.activiti.cloud.api.process.model.impl.events.CloudBPMNTimerRetriesDecrementedEventImpl;
import org.activiti.cloud.api.process.model.impl.events.CloudBPMNTimerScheduledEventImpl;
import org.activiti.cloud.api.process.model.impl.events.CloudProcessCompletedEventImpl;
import org.activiti.cloud.api.process.model.impl.events.CloudProcessCreatedEventImpl;
import org.activiti.cloud.api.process.model.impl.events.CloudProcessDeployedEventImpl;
import org.activiti.cloud.api.process.model.impl.events.CloudProcessStartedEventImpl;
import org.activiti.cloud.notifications.graphql.GrapqhQLApplication;
import org.activiti.cloud.notifications.graphql.config.EngineEvents;
import org.activiti.cloud.notifications.graphql.config.EngineEventsConfiguration;
import org.activiti.cloud.services.notifications.graphql.web.api.GraphQLQueryResult;
import org.activiti.cloud.services.notifications.graphql.ws.handler.DecoratingGraphQlWebSocketHandler;
import org.activiti.cloud.services.notifications.graphql.ws.liveness.GraphQlWebSocketLivenessProperties;
import org.activiti.cloud.services.notifications.graphql.ws.liveness.LivenessGraphQlWebSocketHandler;
import org.activiti.cloud.services.query.model.ProcessDefinitionEntity;
import org.activiti.cloud.services.test.containers.KeycloakContainerApplicationInitializer;
import org.activiti.cloud.services.test.identity.IdentityTokenProducer;
import org.activiti.cloud.services.test.identity.JwtGraphQlClientInterceptor;
import org.assertj.core.util.Arrays;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.info.BuildProperties;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.cloud.stream.binder.test.TestChannelBinderConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.graphql.server.support.GraphQlWebSocketMessage;
import org.springframework.graphql.server.support.GraphQlWebSocketMessageType;
import org.springframework.graphql.server.webmvc.GraphQlWebSocketHandler;
import org.springframework.graphql.test.tester.WebSocketGraphQlTester;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.reactive.socket.client.ReactorNettyWebSocketClient;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.handler.WebSocketHandlerDecorator;
import org.springframework.web.socket.server.support.WebSocketHandlerMapping;
import org.springframework.web.socket.server.support.WebSocketHttpRequestHandler;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.ReplayProcessor;
import reactor.netty.http.client.HttpClient;
import reactor.netty.http.client.WebsocketClientSpec;
import reactor.netty.http.websocket.WebsocketOutbound;
import reactor.test.StepVerifier;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@AutoConfigureTestRestTemplate
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    classes = { GrapqhQLApplication.class },
    properties = {
        "spring.graphql.websocket.keep-alive=PT1S",
        "spring.activiti.cloud.services.notifications.graphql.ws.liveness.timeout=PT3S",
        "spring.activiti.cloud.services.notifications.graphql.ws.liveness.check-interval=PT0.2S",
        "spring.graphql.cors.allowed-origins=" +
            ActivitiGraphQLWsNativeStarterIT.ALLOWED_ORIGINS +
            "," +
            ActivitiGraphQLWsNativeStarterIT.GRAPHQL_ONLY_ORIGIN,
        "cors.allowedOrigins=" +
            ActivitiGraphQLWsNativeStarterIT.ALLOWED_ORIGINS +
            "," +
            ActivitiGraphQLWsNativeStarterIT.SECURITY_ONLY_ORIGIN,
    }
)
@ContextConfiguration(
    classes = { EngineEventsConfiguration.class },
    initializers = { KeycloakContainerApplicationInitializer.class }
)
@Import(TestChannelBinderConfiguration.class)
class ActivitiGraphQLWsNativeStarterIT {

    static final String WS_GRAPHQL_URI = "/v2/ws/graphql";
    static final String FIRST_ALLOWED_ORIGIN = "https://app1.example.com";
    static final String SECOND_ALLOWED_ORIGIN = "https://app2.example.com";
    static final String THIRD_ALLOWED_ORIGIN = "https://app3.example.com";
    static final String ALLOWED_ORIGINS =
        FIRST_ALLOWED_ORIGIN + "," + SECOND_ALLOWED_ORIGIN + "," + THIRD_ALLOWED_ORIGIN;
    static final String GRAPHQL_ONLY_ORIGIN = "https://graphql-only.example.com";
    static final String SECURITY_ONLY_ORIGIN = "https://security-only.example.com";
    private static final String GRAPHQL_WS = "graphql-transport-ws";
    private static final String HRUSER = "hruser";
    private static final String AUTHORIZATION = "Authorization";
    private static final String TESTADMIN = "testadmin";
    private static final String TESTDEVOPS = "testdevops";
    private static final String TASK_NAME = "task1";
    private static final String GRAPHQL_URL = "/graphql";
    private static final Duration TIMEOUT = Duration.ofSeconds(20);
    private static final Duration WEB_SOCKET_STOP_TIMEOUT = Duration.ofSeconds(5);

    private static final WebsocketClientSpec graphqlWsClientSpec = WebsocketClientSpec.builder()
        .protocols(GRAPHQL_WS)
        .build();

    @LocalServerPort
    private String port;

    @Autowired
    private IdentityTokenProducer identityTokenProducer;

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private EngineEvents producerChannel;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private GraphQlWebSocketHandler graphQlWebSocketHandler;

    @Autowired
    @Qualifier("graphQlWebSocketMapping")
    private WebSocketHandlerMapping graphQlWebSocketMapping;

    @Autowired
    private GraphQlWebSocketLivenessProperties graphQlWebSocketLivenessProperties;

    @MockitoBean
    private BuildProperties buildProperties;

    private HttpHeaders authHeaders;

    @BeforeEach
    void setUp() {
        identityTokenProducer.withTestUser(TESTADMIN);
        authHeaders = identityTokenProducer.authorizationHeaders();
        authHeaders.add(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE);
    }

    protected URI getUrl(String path) throws URISyntaxException {
        return new URI("ws://localhost:" + this.port + path);
    }

    @Test
    void testGraphqlWsSubprotocolConnectionInitXAuthorizationSupported() throws JacksonException {
        testConnectionInit(TESTADMIN);
    }

    @Test
    void testGraphqlWsSubprotocolServerWithUserRoleAuthorized() throws JacksonException {
        testConnectionInit(HRUSER);
    }

    private void testConnectionInit(String user) throws JacksonException {
        ReplayProcessor<String> output = ReplayProcessor.create();

        identityTokenProducer.withTestUser(user);
        final String accessToken = identityTokenProducer.authorizationHeaders().getFirst(AUTHORIZATION);

        Map<String, Object> payload = new StringObjectMapBuilder().put("Authorization", accessToken).get();

        var initMessage = objectMapper.writeValueAsString(GraphQlWebSocketMessage.connectionInit(payload));

        HttpClient.create()
            .baseUrl("ws://localhost:" + port)
            .wiretap(true)
            .websocket(graphqlWsClientSpec)
            .uri(WS_GRAPHQL_URI)
            .handle((i, o) -> {
                o.sendString(Mono.just(initMessage)).then().log("client-send").subscribe();

                return i
                    .aggregateFrames()
                    .receive()
                    .asString()
                    .doOnCancel(() -> {
                        closeWebSocketAnCompleteDataProcessor(output, o);
                    });
            })
            .log("client-received")
            .take(2)
            .subscribeWith(output)
            .collectList()
            .subscribe();

        var ackMessage = objectMapper.writeValueAsString(GraphQlWebSocketMessage.connectionAck(null));

        var kaMessage = objectMapper.writeValueAsString(GraphQlWebSocketMessage.ping(null));

        StepVerifier.create(output).expectNext(ackMessage).expectNext(kaMessage).expectComplete().verify(TIMEOUT);
    }

    @Test
    void testGraphqlWsSubprotocolServerWithUserRoleUnauthorized() throws JacksonException {
        ReplayProcessor<String> output = ReplayProcessor.create();

        identityTokenProducer.withTestUser(TESTDEVOPS);
        final String accessToken = identityTokenProducer.authorizationHeaders().getFirst(AUTHORIZATION);

        Map<String, Object> payload = new StringObjectMapBuilder().put("Authorization", accessToken).get();

        var initMessage = objectMapper.writeValueAsString(GraphQlWebSocketMessage.connectionInit(payload));

        HttpClient.create()
            .baseUrl("ws://localhost:" + port)
            .wiretap(true)
            .websocket(graphqlWsClientSpec)
            .uri(WS_GRAPHQL_URI)
            .handle((i, o) -> {
                o.sendString(Mono.just(initMessage)).then().log("client-send").subscribe();

                return i
                    .aggregateFrames()
                    .receive()
                    .asString()
                    .doOnCancel(() -> {
                        closeWebSocketAnCompleteDataProcessor(output, o);
                    });
            })
            .log("client-received")
            .take(1)
            .subscribeWith(output)
            .collectList()
            .subscribe();

        StepVerifier.create(output).expectComplete().verify(); //TODO add timeout
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "https://evil.example.com",
            "http://app1.example.com",
            "https://app1.example.com:8443",
            GRAPHQL_ONLY_ORIGIN,
            SECURITY_ONLY_ORIGIN,
        }
    )
    void should_rejectHandshake_when_originIsNotAllowed(String origin) {
        Mono<String> firstMessage = connectWithOrigin(origin);

        StepVerifier.create(firstMessage)
            .expectErrorSatisfies(error ->
                assertThat(error)
                    .isInstanceOf(WebSocketClientHandshakeException.class)
                    .extracting(exception -> ((WebSocketClientHandshakeException) exception).response().status())
                    .isEqualTo(HttpResponseStatus.FORBIDDEN)
            )
            .verify(TIMEOUT);
    }

    @ParameterizedTest
    @ValueSource(strings = { FIRST_ALLOWED_ORIGIN, SECOND_ALLOWED_ORIGIN, THIRD_ALLOWED_ORIGIN })
    void should_acceptHandshake_when_originIsAllowed(String origin) {
        String ackMessage = objectMapper.writeValueAsString(GraphQlWebSocketMessage.connectionAck(null));

        StepVerifier.create(connectWithOrigin(origin)).expectNext(ackMessage).expectComplete().verify(TIMEOUT);
    }

    @Test
    void should_acceptHandshake_when_originHeaderIsMissing() throws Exception {
        String ackMessage = objectMapper.writeValueAsString(GraphQlWebSocketMessage.connectionAck(null));
        CompletableFuture<String> firstMessage = new CompletableFuture<>();

        WebSocket webSocket = newHttpClient()
            .newWebSocketBuilder()
            .subprotocols(GRAPHQL_WS)
            .buildAsync(
                getUrl(WS_GRAPHQL_URI),
                new WebSocket.Listener() {
                    @Override
                    public CompletionStage<?> onText(WebSocket socket, CharSequence data, boolean last) {
                        firstMessage.complete(data.toString());
                        return null;
                    }

                    @Override
                    public void onError(WebSocket socket, Throwable error) {
                        firstMessage.completeExceptionally(error);
                    }
                }
            )
            .get(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
        webSocket.sendText(connectionInitMessage(TESTADMIN), true);

        assertThat(firstMessage).succeedsWithin(TIMEOUT).isEqualTo(ackMessage);
    }

    @Test
    void should_acceptHandshake_when_originIsSameAsServer() {
        String ackMessage = objectMapper.writeValueAsString(GraphQlWebSocketMessage.connectionAck(null));

        StepVerifier.create(connectWithOrigin("http://localhost:" + port))
            .expectNext(ackMessage)
            .expectComplete()
            .verify(TIMEOUT);
    }

    @Test
    void should_notIssueSessionCookie_when_httpRequestIsAuthenticated() {
        GraphQLQueryRequest query = new GraphQLQueryRequest("{ Tasks { select { id } } }");

        ResponseEntity<GraphQLQueryResult> entity = rest.postForEntity(
            GRAPHQL_URL,
            new HttpEntity<>(query, authHeaders),
            GraphQLQueryResult.class
        );

        assertThat(entity.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(entity.getHeaders().containsHeader(HttpHeaders.SET_COOKIE)).isFalse();
    }

    @Test
    void should_closeSessionAsUnauthorized_when_credentialsAreOnlyInHandshake() {
        identityTokenProducer.withTestUser(TESTADMIN);
        String accessToken = identityTokenProducer.authorizationHeaders().getFirst(AUTHORIZATION);
        String initMessage = objectMapper.writeValueAsString(GraphQlWebSocketMessage.connectionInit(null));

        Mono<WebSocketCloseStatus> closeStatus = HttpClient.create()
            .baseUrl("ws://localhost:" + port)
            .headers(headers -> headers.set(HttpHeaders.AUTHORIZATION, accessToken))
            .websocket(graphqlWsClientSpec)
            .uri(WS_GRAPHQL_URI)
            .handle((i, o) ->
                Flux.merge(
                    o.sendString(Mono.just(initMessage)).then().then(Mono.<WebSocketCloseStatus>never()),
                    i.receive().then(Mono.<WebSocketCloseStatus>never()),
                    i.receiveCloseStatus()
                )
            )
            .next();

        StepVerifier.create(closeStatus)
            .assertNext(status -> assertThat(status.code()).isEqualTo(4401))
            .expectComplete()
            .verify(TIMEOUT);
    }

    @Test
    void should_routeWebSocketEndpointThroughLivenessCheck_when_applicationStarts() {
        WebSocketHttpRequestHandler endpoint = (WebSocketHttpRequestHandler) graphQlWebSocketMapping
            .getUrlMap()
            .get(WS_GRAPHQL_URI);

        WebSocketHandler innermost = endpoint.getWebSocketHandler();
        List<WebSocketHandler> chain = new ArrayList<>();
        while (innermost instanceof WebSocketHandlerDecorator decorator) {
            chain.add(decorator);
            innermost = decorator.getDelegate();
        }

        assertThat(chain).hasAtLeastOneElementOfType(LivenessGraphQlWebSocketHandler.class);
        assertThat(innermost).isSameAs(graphQlWebSocketHandler).isInstanceOf(DecoratingGraphQlWebSocketHandler.class);
    }

    @Test
    void should_keepSessionOpen_when_subscriptionStreamsEventsContinuously() {
        String initMessage = connectionInitMessage(TESTADMIN);
        String subscribeMessage = objectMapper.writeValueAsString(
            Map.of(
                "id",
                "1",
                "type",
                "subscribe",
                "payload",
                Map.of(
                    "query",
                    "subscription { engineEvents(appName: [\"default-app\"], eventType: PROCESS_DEPLOYED) " +
                        "{ processDefinitionKey eventType } }"
                )
            )
        );
        String pongMessage = objectMapper.writeValueAsString(GraphQlWebSocketMessage.pong(null));
        Duration livenessTimeout = graphQlWebSocketLivenessProperties.getTimeout();
        AtomicInteger eventsReceived = new AtomicInteger();
        AtomicInteger pingsAnswered = new AtomicInteger();

        Mono<WebSocketCloseStatus> closeStatus = HttpClient.create()
            .baseUrl("ws://localhost:" + port)
            .websocket(graphqlWsClientSpec)
            .uri(WS_GRAPHQL_URI)
            .handle((i, o) ->
                Flux.merge(
                    o
                        .sendString(
                            Flux.concat(
                                Mono.just(initMessage),
                                Mono.just(subscribeMessage),
                                i
                                    .receive()
                                    .asString()
                                    .doOnNext(message -> {
                                        if (hasType(message, GraphQlWebSocketMessageType.NEXT)) {
                                            eventsReceived.incrementAndGet();
                                        }
                                    })
                                    .filter(message -> hasType(message, GraphQlWebSocketMessageType.PING))
                                    .doOnNext(ping -> pingsAnswered.incrementAndGet())
                                    .map(ping -> pongMessage)
                            )
                        )
                        .then()
                        .then(Mono.<WebSocketCloseStatus>never()),
                    i
                        .receiveCloseStatus()
                        .switchIfEmpty(
                            Mono.<WebSocketCloseStatus>error(
                                new IllegalStateException("Connection terminated without close frame")
                            )
                        )
                )
            )
            .next();
        Disposable eventPublisher = Flux.interval(Duration.ofMillis(100), Duration.ofMillis(250)).subscribe(tick ->
            sendEvents(processDeployedEvent()).run()
        );

        try {
            StepVerifier.create(closeStatus)
                .expectSubscription()
                .expectNoEvent(livenessTimeout.plusSeconds(2))
                .thenCancel()
                .verify(livenessTimeout.plus(TIMEOUT));
        } finally {
            eventPublisher.dispose();
        }

        assertThat(eventsReceived.get()).isGreaterThanOrEqualTo((int) livenessTimeout.toSeconds() * 2);
        assertThat(pingsAnswered.get()).isGreaterThanOrEqualTo(2);
    }

    private boolean hasType(String message, GraphQlWebSocketMessageType type) {
        return objectMapper.readValue(message, GraphQlWebSocketMessage.class).resolvedType() == type;
    }

    private Runnable sendEvents(CloudRuntimeEvent... events) {
        return () ->
            producerChannel
                .output()
                .send(
                    MessageBuilder.withPayload(Arrays.array(events)).setHeader("routingKey", "eventProducer").build()
                );
    }

    private static CloudProcessDeployedEventImpl processDeployedEvent() {
        CloudProcessDeployedEventImpl event = new CloudProcessDeployedEventImpl(
            "id",
            new Date().getTime(),
            new ProcessDefinitionEntity()
        );
        event.setAppName("default-app");
        event.setServiceName("rb-my-app");
        event.setServiceFullName("serviceFullName");
        event.setServiceType("runtime-bundle");
        event.setServiceVersion("");
        event.setProcessDefinitionId("processDefinitionId");
        event.setProcessDefinitionKey("processDefinitionKey");
        event.setProcessDefinitionVersion(1);
        event.setBusinessKey("businessKey");
        return event;
    }

    private String connectionInitMessage(String user) {
        identityTokenProducer.withTestUser(user);
        String accessToken = identityTokenProducer.authorizationHeaders().getFirst(AUTHORIZATION);
        Map<String, Object> payload = new StringObjectMapBuilder().put("Authorization", accessToken).get();
        return objectMapper.writeValueAsString(GraphQlWebSocketMessage.connectionInit(payload));
    }

    private Mono<String> connectWithOrigin(String origin) {
        String initMessage = connectionInitMessage(TESTADMIN);
        return HttpClient.create()
            .baseUrl("ws://localhost:" + port)
            .headers(headers -> headers.set(HttpHeaders.ORIGIN, origin))
            .websocket(graphqlWsClientSpec)
            .uri(WS_GRAPHQL_URI)
            .handle((i, o) -> o.sendString(Mono.just(initMessage)).then().thenMany(i.receive().asString()))
            .next();
    }

    private void closeWebSocketAnCompleteDataProcessor(
        ReplayProcessor<String> data,
        WebsocketOutbound webSocketOutbound
    ) {
        webSocketOutbound.sendClose().doOnTerminate(data::onComplete).subscribe();
    }

    @Nested
    class EngineEventsSubscriptionTests {

        private WebSocketGraphQlTester graphQlTester;

        @BeforeEach
        void setUpGraphQlTester() throws Exception {
            URI url = getUrl(WS_GRAPHQL_URI);
            graphQlTester = WebSocketGraphQlTester.builder(url, new ReactorNettyWebSocketClient())
                .interceptor(new JwtGraphQlClientInterceptor(identityTokenProducer.withTestUser(TESTADMIN)))
                .build();
            graphQlTester.start().block(TIMEOUT);
        }

        @AfterEach
        void tearDownGraphQlTester() {
            if (graphQlTester != null) {
                graphQlTester.stop().block(WEB_SOCKET_STOP_TIMEOUT);
            }
        }

        @Test
        void testGraphqlSubscription_PROCESS_CREATED_and_PROCESS_STARTED() {
            Map<String, Object> variables = mapBuilder()
                .put("appName", "default-app")
                .put("eventTypes", Arrays.array("PROCESS_CREATED", "PROCESS_STARTED"))
                .get();

            var document = """
            subscription($appName: String!, $eventTypes: [EngineEventType!]) {
              engineEvents(appName: [$appName], eventType: $eventTypes) {
                processInstanceId
                eventType
              }
            }""";

            CloudProcessCreatedEvent event1 = new CloudProcessCreatedEventImpl() {
                {
                    setAppName("default-app");
                    setServiceName("rb-my-app");
                    setServiceFullName("serviceFullName");
                    setServiceType("runtime-bundle");
                    setServiceVersion("");
                    setProcessInstanceId("processInstanceId");
                    setProcessDefinitionId("processDefinitionId");
                    setProcessDefinitionKey("processDefinitionKey");
                    setProcessDefinitionVersion(1);
                    setBusinessKey("businessKey");
                }
            };

            CloudProcessStartedEvent event2 = new CloudProcessStartedEventImpl() {
                {
                    setAppName("default-app");
                    setServiceName("rb-my-app");
                    setServiceType("runtime-bundle");
                    setServiceFullName("serviceFullName");
                    setServiceType("runtime-bundle");
                    setServiceVersion("");
                    setProcessInstanceId("processInstanceId");
                    setProcessDefinitionId("processDefinitionId");
                    setProcessDefinitionKey("processDefinitionKey");
                    setProcessDefinitionVersion(1);
                    setBusinessKey("businessKey");
                }
            };

            var messages = List.of(
                Map.of("processInstanceId", "processInstanceId", "eventType", "PROCESS_CREATED"),
                Map.of("processInstanceId", "processInstanceId", "eventType", "PROCESS_STARTED")
            );

            Flux<List> flux = graphQlTester
                .document(document)
                .variables(variables)
                .executeSubscription()
                .toFlux("engineEvents", List.class);

            StepVerifier.create(flux)
                .expectSubscription()
                .thenAwait(Duration.ofMillis(300))
                .then(sendEvents(event1, event2))
                .expectNext(messages)
                .thenCancel()
                .verify(TIMEOUT);
        }

        @Test
        void testGraphqlSubscriptionPROCESS_DEPLOYED() {
            Map<String, Object> variables = new StringObjectMapBuilder().put("appName", "default-app").get();

            var document = """
            subscription($appName: String!) {
              engineEvents(appName: [$appName], eventType: PROCESS_DEPLOYED) {
                processDefinitionKey
                eventType
              }
            }""";

            CloudProcessDeployedEvent event1 = new CloudProcessDeployedEventImpl(
                "id",
                new Date().getTime(),
                new ProcessDefinitionEntity()
            ) {
                {
                    setAppName("default-app");
                    setServiceName("rb-my-app");
                    setServiceFullName("serviceFullName");
                    setServiceType("runtime-bundle");
                    setServiceVersion("");
                    setProcessDefinitionId("processDefinitionId");
                    setProcessDefinitionKey("processDefinitionKey");
                    setProcessDefinitionVersion(1);
                    setProcessModelContent("processModelContent");
                    setBusinessKey("businessKey");
                }
            };

            Flux<List> flux = graphQlTester
                .document(document)
                .variables(variables)
                .executeSubscription()
                .toFlux("engineEvents", List.class);

            var messages = List.of(
                Map.of("processDefinitionKey", "processDefinitionKey", "eventType", "PROCESS_DEPLOYED")
            );
            StepVerifier.create(flux)
                .expectSubscription()
                .thenAwait(Duration.ofMillis(300))
                .then(sendEvents(event1))
                .expectNext(messages)
                .thenCancel()
                .verify(TIMEOUT);
        }

        @Test
        void testGraphqlSubscriptionSIGNAL_RECEIVED() {
            Map<String, Object> variables = new StringObjectMapBuilder()
                .put("appName", "default-app")
                .put("eventType", "SIGNAL_RECEIVED")
                .get();

            var document = """
            subscription($appName: String!, $eventType: EngineEventType!) {
              engineEvents(appName: [$appName], eventType: [$eventType]) {
                processInstanceId
                processDefinitionId
                eventType
              }
            }""";

            CloudBPMNSignalReceivedEvent event1 = new CloudBPMNSignalReceivedEventImpl(
                "id",
                new Date().getTime(),
                new BPMNSignalImpl("elementId"),
                "processDefinitionId",
                "processInstanceId"
            ) {
                {
                    setAppName("default-app");
                    setServiceName("rb-my-app");
                    setServiceFullName("serviceFullName");
                    setServiceType("runtime-bundle");
                    setServiceVersion("");
                    setProcessDefinitionId("processDefinitionId");
                    setProcessDefinitionKey("processDefinitionKey");
                    setProcessDefinitionVersion(1);
                    setBusinessKey("businessKey");
                }
            };
            Flux<List> flux = graphQlTester
                .document(document)
                .variables(variables)
                .executeSubscription()
                .toFlux("engineEvents", List.class);

            var messages = List.of(
                Map.of(
                    "processInstanceId",
                    "processInstanceId",
                    "processDefinitionId",
                    "processDefinitionId",
                    "eventType",
                    "SIGNAL_RECEIVED"
                )
            );
            StepVerifier.create(flux)
                .expectSubscription()
                .thenAwait(Duration.ofMillis(300))
                .then(sendEvents(event1))
                .expectNext(messages)
                .thenCancel()
                .verify(TIMEOUT);
        }

        @Test
        void testGraphqlSubscriptionShouldFilterEmptyResults() {
            Map<String, Object> variables = new StringObjectMapBuilder()
                .put("appName", "default-app")
                .put("eventType", "PROCESS_STARTED")
                .get();

            var document = """
            subscription($appName: String!, $eventType: EngineEventType!) {
              engineEvents(appName: [$appName], eventType: [$eventType]) {
                processInstanceId
                processDefinitionId
                eventType
              }
            }""";

            CloudBPMNSignalReceivedEvent event1 = new CloudBPMNSignalReceivedEventImpl(
                "id",
                new Date().getTime(),
                new BPMNSignalImpl("elementId"),
                "processDefinitionId",
                "processInstanceId"
            ) {
                {
                    setAppName("default-app");
                    setServiceName("rb-my-app");
                    setServiceFullName("serviceFullName");
                    setServiceType("runtime-bundle");
                    setServiceVersion("");
                    setProcessDefinitionId("processDefinitionId");
                    setProcessDefinitionKey("processDefinitionKey");
                    setProcessDefinitionVersion(1);
                    setBusinessKey("businessKey");
                }
            };

            Flux<List> flux = graphQlTester
                .document(document)
                .variables(variables)
                .executeSubscription()
                .toFlux("engineEvents", List.class);
            StepVerifier.create(flux)
                .expectSubscription()
                .thenAwait(Duration.ofMillis(300))
                .then(sendEvents(event1))
                .expectNoEvent(Duration.ofSeconds(2))
                .thenCancel()
                .verify(TIMEOUT);
        }

        @Test
        void testGraphqlSubscriptionCloudBPMNTimerEvents() {
            Map<String, Object> variables = new StringObjectMapBuilder()
                .put("appName", "default-app")
                .put(
                    "eventTypes",
                    Arrays.array(
                        "TIMER_SCHEDULED",
                        "TIMER_FIRED",
                        "TIMER_EXECUTED",
                        "TIMER_CANCELLED",
                        "TIMER_FAILED",
                        "TIMER_RETRIES_DECREMENTED"
                    )
                )
                .get();

            var document = """
            subscription($appName: String!, $eventTypes: [EngineEventType!]) {
              engineEvents(appName: [$appName], eventType: $eventTypes) {
                processInstanceId
                processDefinitionId
                entity
                eventType
              }
            }""";

            var bpmnTimer = new BPMNTimerImpl("timerId");
            bpmnTimer.setTimerPayload(new TimerPayload());
            CloudBPMNTimerScheduledEvent event1 = new CloudBPMNTimerScheduledEventImpl(
                "id",
                new Date().getTime(),
                bpmnTimer,
                "processDefinitionId",
                "processInstanceId"
            ) {
                {
                    setAppName("default-app");
                    setServiceName("rb-my-app");
                    setServiceFullName("serviceFullName");
                    setServiceType("runtime-bundle");
                    setServiceVersion("");
                    setProcessDefinitionId("processDefinitionId");
                    setProcessDefinitionKey("processDefinitionKey");
                    setProcessDefinitionVersion(1);
                    setBusinessKey("businessKey");
                }
            };

            CloudBPMNTimerFiredEvent event2 = new CloudBPMNTimerFiredEventImpl(
                "id",
                new Date().getTime(),
                bpmnTimer,
                "processDefinitionId",
                "processInstanceId"
            ) {
                {
                    setAppName("default-app");
                    setServiceName("rb-my-app");
                    setServiceFullName("serviceFullName");
                    setServiceType("runtime-bundle");
                    setServiceVersion("");
                    setProcessDefinitionId("processDefinitionId");
                    setProcessDefinitionKey("processDefinitionKey");
                    setProcessDefinitionVersion(1);
                    setBusinessKey("businessKey");
                }
            };

            CloudBPMNTimerExecutedEvent event3 = new CloudBPMNTimerExecutedEventImpl(
                "id",
                new Date().getTime(),
                bpmnTimer,
                "processDefinitionId",
                "processInstanceId"
            ) {
                {
                    setAppName("default-app");
                    setServiceName("rb-my-app");
                    setServiceFullName("serviceFullName");
                    setServiceType("runtime-bundle");
                    setServiceVersion("");
                    setProcessDefinitionId("processDefinitionId");
                    setProcessDefinitionKey("processDefinitionKey");
                    setProcessDefinitionVersion(1);
                    setBusinessKey("businessKey");
                }
            };

            CloudBPMNTimerCancelledEvent event4 = new CloudBPMNTimerCancelledEventImpl(
                "id",
                new Date().getTime(),
                bpmnTimer,
                "processDefinitionId",
                "processInstanceId"
            ) {
                {
                    setAppName("default-app");
                    setServiceName("rb-my-app");
                    setServiceFullName("serviceFullName");
                    setServiceType("runtime-bundle");
                    setServiceVersion("");
                    setProcessDefinitionId("processDefinitionId");
                    setProcessDefinitionKey("processDefinitionKey");
                    setProcessDefinitionVersion(1);
                    setBusinessKey("businessKey");
                }
            };

            CloudBPMNTimerFailedEvent event5 = new CloudBPMNTimerFailedEventImpl(
                "id",
                new Date().getTime(),
                bpmnTimer,
                "processDefinitionId",
                "processInstanceId"
            ) {
                {
                    setAppName("default-app");
                    setServiceName("rb-my-app");
                    setServiceFullName("serviceFullName");
                    setServiceType("runtime-bundle");
                    setServiceVersion("");
                    setProcessDefinitionId("processDefinitionId");
                    setProcessDefinitionKey("processDefinitionKey");
                    setProcessDefinitionVersion(1);
                    setBusinessKey("businessKey");
                }
            };

            CloudBPMNTimerRetriesDecrementedEvent event6 = new CloudBPMNTimerRetriesDecrementedEventImpl(
                "id",
                new Date().getTime(),
                bpmnTimer,
                "processDefinitionId",
                "processInstanceId"
            ) {
                {
                    setAppName("default-app");
                    setServiceName("rb-my-app");
                    setServiceFullName("serviceFullName");
                    setServiceType("runtime-bundle");
                    setServiceVersion("");
                    setProcessDefinitionId("processDefinitionId");
                    setProcessDefinitionKey("processDefinitionKey");
                    setProcessDefinitionVersion(1);
                    setBusinessKey("businessKey");
                }
            };

            var messages = List.of(
                Map.of(
                    "processInstanceId",
                    "processInstanceId",
                    "processDefinitionId",
                    "processDefinitionId",
                    "entity",
                    bpmnTimer,
                    "eventType",
                    "TIMER_SCHEDULED"
                ),
                Map.of(
                    "processInstanceId",
                    "processInstanceId",
                    "processDefinitionId",
                    "processDefinitionId",
                    "entity",
                    bpmnTimer,
                    "eventType",
                    "TIMER_FIRED"
                ),
                Map.of(
                    "processInstanceId",
                    "processInstanceId",
                    "processDefinitionId",
                    "processDefinitionId",
                    "entity",
                    bpmnTimer,
                    "eventType",
                    "TIMER_EXECUTED"
                ),
                Map.of(
                    "processInstanceId",
                    "processInstanceId",
                    "processDefinitionId",
                    "processDefinitionId",
                    "entity",
                    bpmnTimer,
                    "eventType",
                    "TIMER_CANCELLED"
                ),
                Map.of(
                    "processInstanceId",
                    "processInstanceId",
                    "processDefinitionId",
                    "processDefinitionId",
                    "entity",
                    bpmnTimer,
                    "eventType",
                    "TIMER_FAILED"
                ),
                Map.of(
                    "processInstanceId",
                    "processInstanceId",
                    "processDefinitionId",
                    "processDefinitionId",
                    "entity",
                    bpmnTimer,
                    "eventType",
                    "TIMER_RETRIES_DECREMENTED"
                )
            );

            Flux<List> flux = graphQlTester
                .document(document)
                .variables(variables)
                .executeSubscription()
                .toFlux("engineEvents", List.class);
            StepVerifier.create(flux)
                .expectSubscription()
                .thenAwait(Duration.ofMillis(300))
                .then(sendEvents(event1, event2, event3, event4, event5, event6))
                .expectNextMatches(messageMatches(messages))
                .thenCancel()
                .verify(TIMEOUT);
        }

        @Test
        void testGraphqlSubscriptionCloudBPMNMessageEvents() {
            Map<String, Object> variables = new StringObjectMapBuilder()
                .put("appName", "default-app")
                .put("eventTypes", Arrays.array("MESSAGE_SENT", "MESSAGE_WAITING", "MESSAGE_RECEIVED"))
                .get();

            var document = """
            subscription($appName: String!, $eventTypes: [EngineEventType!]) {
              engineEvents(appName: [$appName], eventType: $eventTypes) {
                processInstanceId
                processDefinitionId
                eventType
              }
            }""";

            var bpmnMessage = new BPMNMessageImpl("messageId");
            CloudBPMNMessageEvent event1 = new CloudBPMNMessageSentEventImpl(
                "id",
                new Date().getTime(),
                bpmnMessage,
                "processDefinitionId",
                "processInstanceId"
            ) {
                {
                    setAppName("default-app");
                    setServiceName("rb-my-app");
                    setServiceFullName("serviceFullName");
                    setServiceType("runtime-bundle");
                    setServiceVersion("");
                    setProcessDefinitionId("processDefinitionId");
                    setProcessDefinitionKey("processDefinitionKey");
                    setProcessDefinitionVersion(1);
                    setBusinessKey("businessKey");
                }
            };

            CloudBPMNMessageEvent event2 = new CloudBPMNMessageWaitingEventImpl(
                "id",
                new Date().getTime(),
                bpmnMessage,
                "processDefinitionId",
                "processInstanceId"
            ) {
                {
                    setAppName("default-app");
                    setServiceName("rb-my-app");
                    setServiceFullName("serviceFullName");
                    setServiceType("runtime-bundle");
                    setServiceVersion("");
                    setProcessDefinitionId("processDefinitionId");
                    setProcessDefinitionKey("processDefinitionKey");
                    setProcessDefinitionVersion(1);
                    setBusinessKey("businessKey");
                }
            };

            CloudBPMNMessageEvent event3 = new CloudBPMNMessageReceivedEventImpl(
                "id",
                new Date().getTime(),
                bpmnMessage,
                "processDefinitionId",
                "processInstanceId"
            ) {
                {
                    setAppName("default-app");
                    setServiceName("rb-my-app");
                    setServiceFullName("serviceFullName");
                    setServiceType("runtime-bundle");
                    setServiceVersion("");
                    setProcessDefinitionId("processDefinitionId");
                    setProcessDefinitionKey("processDefinitionKey");
                    setProcessDefinitionVersion(1);
                    setBusinessKey("businessKey");
                }
            };

            var messages = List.of(
                Map.of(
                    "processInstanceId",
                    "processInstanceId",
                    "processDefinitionId",
                    "processDefinitionId",
                    "eventType",
                    "MESSAGE_SENT"
                ),
                Map.of(
                    "processInstanceId",
                    "processInstanceId",
                    "processDefinitionId",
                    "processDefinitionId",
                    "eventType",
                    "MESSAGE_WAITING"
                ),
                Map.of(
                    "processInstanceId",
                    "processInstanceId",
                    "processDefinitionId",
                    "processDefinitionId",
                    "eventType",
                    "MESSAGE_RECEIVED"
                )
            );

            Flux<List> flux = graphQlTester
                .document(document)
                .variables(variables)
                .executeSubscription()
                .toFlux("engineEvents", List.class);

            StepVerifier.create(flux)
                .expectSubscription()
                .thenAwait(Duration.ofMillis(500))
                .then(sendEvents(event1, event2, event3))
                .expectNext(messages)
                .thenCancel()
                .verify(TIMEOUT);
        }

        private static Predicate<List> messageMatches(List<Map<String, Object>> messages) {
            return m ->
                messages.stream().allMatch(message ->
                    m.stream().anyMatch(o -> {
                        var map = (Map) o;
                        return (
                            map.get("processInstanceId").equals(message.get("processInstanceId")) &&
                            map.get("processDefinitionId").equals(message.get("processDefinitionId")) &&
                            map.get("eventType").equals(message.get("eventType"))
                        );
                    })
                );
        }

        @Test
        void testGraphqlSubscription_PROCESS_COMPLETED_withActor() {
            Map<String, Object> variables = mapBuilder()
                .put("appName", "default-app")
                .put("eventTypes", Arrays.array("PROCESS_COMPLETED"))
                .put("actor", "bob")
                .get();

            var document = """
            subscription($appName: String!, $eventTypes: [EngineEventType!], $actor: String!) {
              engineEvents(appName: [$appName], eventType: $eventTypes, actor: [$actor]) {
                processInstanceId
                eventType
                actor
              }
            }""";

            CloudProcessCompletedEvent event1 = new CloudProcessCompletedEventImpl() {
                {
                    setAppName("default-app");
                    setServiceName("rb-my-app");
                    setServiceFullName("serviceFullName");
                    setServiceType("runtime-bundle");
                    setServiceVersion("");
                    setProcessInstanceId("processInstanceId");
                    setProcessDefinitionId("processDefinitionId");
                    setProcessDefinitionKey("processDefinitionKey");
                    setProcessDefinitionVersion(1);
                    setBusinessKey("businessKey");
                    setActor("bob");
                }
            };

            CloudProcessCompletedEvent event2 = new CloudProcessCompletedEventImpl() {
                {
                    setAppName("default-app");
                    setServiceName("rb-my-app");
                    setServiceType("runtime-bundle");
                    setServiceFullName("serviceFullName");
                    setServiceType("runtime-bundle");
                    setServiceVersion("");
                    setProcessInstanceId("processInstanceId");
                    setProcessDefinitionId("processDefinitionId");
                    setProcessDefinitionKey("processDefinitionKey");
                    setProcessDefinitionVersion(1);
                    setBusinessKey("businessKey");
                    setActor("bob");
                }
            };

            CloudProcessCompletedEvent event3 = new CloudProcessCompletedEventImpl() {
                {
                    setAppName("default-app");
                    setServiceName("rb-my-app");
                    setServiceType("runtime-bundle");
                    setServiceFullName("serviceFullName");
                    setServiceType("runtime-bundle");
                    setServiceVersion("");
                    setProcessInstanceId("processInstanceId");
                    setProcessDefinitionId("processDefinitionId");
                    setProcessDefinitionKey("processDefinitionKey");
                    setProcessDefinitionVersion(1);
                    setBusinessKey("businessKey");
                    setActor("fred");
                }
            };

            var messages = List.of(
                Map.of("processInstanceId", "processInstanceId", "eventType", "PROCESS_COMPLETED", "actor", "bob"),
                Map.of("processInstanceId", "processInstanceId", "eventType", "PROCESS_COMPLETED", "actor", "bob")
            );

            Flux<List> flux = graphQlTester
                .document(document)
                .variables(variables)
                .executeSubscription()
                .toFlux("engineEvents", List.class);

            StepVerifier.create(flux)
                .expectSubscription()
                .thenAwait(Duration.ofMillis(300))
                .then(sendEvents(event1, event2, event3))
                .expectNext(messages)
                .thenCancel()
                .verify(TIMEOUT);
        }
    }

    @Test
    void testGraphqlWsSubprotocolServerUnauthorized() throws JacksonException {
        ReplayProcessor<String> output = ReplayProcessor.create();

        var initMessage = objectMapper.writeValueAsString(GraphQlWebSocketMessage.connectionInit(null));

        HttpClient.create()
            .baseUrl("ws://localhost:" + port)
            .wiretap(true)
            .websocket(graphqlWsClientSpec)
            .uri(WS_GRAPHQL_URI)
            .handle((i, o) -> {
                o.sendString(Mono.just(initMessage)).then().log("client-send").subscribe();

                return i
                    .aggregateFrames()
                    .receive()
                    .asString()
                    .doOnCancel(() -> {
                        closeWebSocketAnCompleteDataProcessor(output, o);
                    });
            })
            .log("client-received")
            .take(1)
            .subscribeWith(output)
            .collectList()
            .subscribe();

        StepVerifier.create(output).expectComplete().verify(TIMEOUT);
    }

    @Test
    void testGraphql() {
        GraphQLQueryRequest query = new GraphQLQueryRequest(
            "{Tasks(where:{name:{EQ: \"" + TASK_NAME + "\"}}){select{id assignee priority}}}"
        );

        ResponseEntity<GraphQLQueryResult> entity = rest.postForEntity(
            GRAPHQL_URL,
            new HttpEntity<>(query, authHeaders),
            GraphQLQueryResult.class
        );

        assertThat(entity.getStatusCode()).describedAs(entity.toString()).isEqualTo(HttpStatus.OK);

        GraphQLQueryResult result = entity.getBody();

        assertThat(result).isNotNull();
        assertThat(result.getErrors()).isNull();

        assertThat("{Tasks={select=[{id=1, assignee=assignee, priority=5}]}}").isEqualTo(result.getData().toString());
    }

    @Test
    void testGraphqlUnauthorized() {
        GraphQLQueryRequest query = new GraphQLQueryRequest(
            "{Tasks(where:{name:{EQ: \"" + TASK_NAME + "\"}}){select{id assignee priority}}}"
        );

        identityTokenProducer.withTestUser(HRUSER);
        authHeaders = identityTokenProducer.authorizationHeaders();

        ResponseEntity<GraphQLQueryResult> entity = rest.postForEntity(
            GRAPHQL_URL,
            new HttpEntity<>(query, authHeaders),
            GraphQLQueryResult.class
        );

        assertThat(HttpStatus.FORBIDDEN).describedAs(entity.toString()).isEqualTo(entity.getStatusCode());
    }

    @Test
    void testGraphqlTasksQueryWithEQNullValues() {
        // @formatter:off
        GraphQLQueryRequest query = new GraphQLQueryRequest(
                "query {" +
                "  Tasks(" +
                "    page: { start: 1, limit: 100 }" +
                "    where: { status: { IN: [CREATED, ASSIGNED] }, dueDate: { EQ: null } }" +
                "  ) {" +
                "    select {" +
                "      id" +
                "      businessKey" +
                "      name" +
                "      status" +
                "      priority(orderBy: DESC)" +
                "      dueDate(orderBy: ASC)" +
                "      assignee" +
                "    }" +
                "  }" +
                "}");
        // @formatter:on

        ResponseEntity<GraphQLQueryResult> entity = rest.postForEntity(
            GRAPHQL_URL,
            new HttpEntity<>(query, authHeaders),
            GraphQLQueryResult.class
        );

        assertThat(entity.getStatusCode()).describedAs(entity.toString()).isEqualTo(HttpStatus.OK);

        GraphQLQueryResult result = entity.getBody();

        assertThat(result).isNotNull();
        assertThat(result.getErrors()).isNull();

        String expected =
            "{Tasks={select=[" +
            "{id=2, businessKey=null, name=task2, status=CREATED, priority=10, dueDate=null, assignee=assignee}, " +
            "{id=4, businessKey=null, name=task4, status=CREATED, priority=10, dueDate=null, assignee=assignee}, " +
            "{id=6, businessKey=bk6, name=task6, status=ASSIGNED, priority=10, dueDate=null, assignee=assignee}, " +
            "{id=3, businessKey=null, name=task3, status=CREATED, priority=5, dueDate=null, assignee=assignee}" +
            "]}}";

        assertThat(result.getData().toString()).isEqualTo(expected);
    }

    @Test
    void testGraphqlTasksQueryWithNENullValues() {
        // @formatter:off
        GraphQLQueryRequest query = new GraphQLQueryRequest(
                "query {" +
                    "  Tasks(" +
                    "    page: { start: 1, limit: 100 }" +
                    "    where: { status: { IN: [ASSIGNED, COMPLETED] }, businessKey: { NE: null } }" +
                    "  ) {" +
                    "    select {" +
                    "      id" +
                    "      businessKey" +
                    "      name" +
                    "      status" +
                    "      priority(orderBy: DESC)" +
                    "      dueDate(orderBy: ASC)" +
                    "      assignee" +
                    "    }" +
                    "  }" +
                    "}");
        // @formatter:on

        ResponseEntity<GraphQLQueryResult> entity = rest.postForEntity(
            GRAPHQL_URL,
            new HttpEntity<>(query, authHeaders),
            GraphQLQueryResult.class
        );

        assertThat(entity.getStatusCode()).describedAs(entity.toString()).isEqualTo(HttpStatus.OK);

        GraphQLQueryResult result = entity.getBody();

        assertThat(result).isNotNull();
        assertThat(result.getErrors()).isNull();

        String expected =
            "{Tasks={select=[" +
            "{id=6, businessKey=bk6, name=task6, status=ASSIGNED, priority=10, dueDate=null, assignee=assignee}, " +
            "{id=1, businessKey=bk1, name=task1, status=COMPLETED, priority=5, dueDate=null, assignee=assignee}" +
            "]}}";

        assertThat(result.getData().toString()).isEqualTo(expected);
    }

    @Test
    void testGraphqlWhere() {
        // @formatter:off
        GraphQLQueryRequest query = new GraphQLQueryRequest(
                    "query {" +
                    "	  ProcessInstances(page: {start: 1, limit: 10}," +
                    "	    where: {status : {EQ: COMPLETED }}) {" +
                    "	    pages" +
                    "	    total" +
                    "	    select {" +
                    "	      id" +
                    "	      processDefinitionId" +
                    "	      processDefinitionKey" +
                    "	      status" +
                    "	      tasks {" +
                    "	        name" +
                    "	        status" +
                    "	      }" +
                    "	    }" +
                    "	  }" +
                    "	}");
        // @formatter:on

        ResponseEntity<GraphQLQueryResult> entity = rest.postForEntity(
            GRAPHQL_URL,
            new HttpEntity<>(query, authHeaders),
            GraphQLQueryResult.class
        );

        assertThat(entity.getStatusCode()).describedAs(entity.toString()).isEqualTo(HttpStatus.OK);

        GraphQLQueryResult result = entity.getBody();

        assertThat(result).isNotNull();
        assertThat(result.getErrors()).isNull();

        assertThat(((Map<String, Object>) result.getData()).get("ProcessInstances")).isNotNull();
    }

    @Test
    void testGraphqlNesting() {
        // @formatter:off
        GraphQLQueryRequest query = new GraphQLQueryRequest(
                    "query {"
                    + "ProcessInstances {"
                    + "    select {"
                    + "      id"
                    + "      tasks {"
                    + "        id"
                    + "        name"
                    + "        variables {"
                    + "          name"
                    + "          value"
                    + "        }"
                    + "        taskCandidateUsers {"
                    + "           taskId"
                    + "           userId"
                    + "        }"
                    + "        taskCandidateGroups {"
                    + "           taskId"
                    + "           groupId"
                    + "        }"
                    + "      }"
                    + "      variables {"
                    + "        name"
                    + "        value"
                    + "      }"
                    + "    }"
                    + "  }"
                    + "}");
        // @formatter:on

        ResponseEntity<GraphQLQueryResult> entity = rest.postForEntity(
            GRAPHQL_URL,
            new HttpEntity<>(query, authHeaders),
            GraphQLQueryResult.class
        );

        assertThat(entity.getStatusCode()).describedAs(entity.toString()).isEqualTo(HttpStatus.OK);

        GraphQLQueryResult result = entity.getBody();

        assertThat(result).isNotNull();
        assertThat(result.getErrors()).isNull();

        assertThat(((Map<String, Object>) result.getData()).get("ProcessInstances")).isNotNull();
    }

    @Test
    void testGraphqlReverse() {
        // @formatter:off
        GraphQLQueryRequest query = new GraphQLQueryRequest(
                    " query {"
                    + " ProcessVariables {"
                    + "    select {"
                    + "      id"
                    + "      name"
                    + "      value"
                    + "      processInstance(where: {status: {EQ: RUNNING}}) {"
                    + "        id"
                    + "        status"
                    + "      }"
                    + "    }"
                    + "  }"
                    + "}"
            );
        // @formatter:on

        ResponseEntity<GraphQLQueryResult> entity = rest.postForEntity(
            GRAPHQL_URL,
            new HttpEntity<>(query, authHeaders),
            GraphQLQueryResult.class
        );

        assertThat(entity.getStatusCode()).describedAs(entity.toString()).isEqualTo(HttpStatus.OK);

        GraphQLQueryResult result = entity.getBody();

        assertThat(result).isNotNull();
        assertThat(result.getErrors()).isNull();

        assertThat(result.getData().get("ProcessVariables")).isNotNull();
    }

    @Test
    void testGraphqlArguments() {
        GraphQLQueryRequest query = new GraphQLQueryRequest(
            "query TasksQuery($name: String!) {Tasks(where:{name:{EQ: $name}}) {select{id assignee priority}}}"
        );

        HashMap<String, Object> variables = new HashMap<>();
        variables.put("name", TASK_NAME);

        query.setVariables(variables);

        ResponseEntity<GraphQLQueryResult> entity = rest.postForEntity(
            GRAPHQL_URL,
            new HttpEntity<>(query, authHeaders),
            GraphQLQueryResult.class
        );

        assertThat(entity.getStatusCode()).describedAs(entity.toString()).isEqualTo(HttpStatus.OK);

        GraphQLQueryResult result = entity.getBody();

        assertThat(result).isNotNull();
        assertThat(result.getErrors()).isNull();

        assertThat("{Tasks={select=[{id=1, assignee=assignee, priority=5}]}}").isEqualTo(result.getData().toString());
    }

    @Test
    void testGraphqlAggregateTaskVariablesQuery() {
        GraphQLQueryRequest query = new GraphQLQueryRequest(
            """
                query {
                  TaskVariables(
                    # Apply filter criteria
                    where: {name: {IN: ["variable1", "variable2", "variable3"]}}
                  ) {
                    aggregate {
                      # count by variables
                      variables: count
                      # Count by associated tasks
                      groupByVariableName: group {
                        name: by(field: name)
                        count
                      }
                      by {
                        groupByTaskStatus: task {
                          status: by(field: status)
                          count
                        }
                        # Count by associated tasks
                        groupByTaskAssignee: task {
                          assignee: by(field: assignee)
                          count
                        }
                      }
                    }
                  }
                }
            """
        );

        ResponseEntity<GraphQLQueryResult> entity = rest.postForEntity(
            GRAPHQL_URL,
            new HttpEntity<>(query, authHeaders),
            GraphQLQueryResult.class
        );

        assertThat(entity.getStatusCode()).describedAs(entity.toString()).isEqualTo(HttpStatus.OK);

        GraphQLQueryResult result = entity.getBody();

        assertThat(result).isNotNull();
        assertThat(result.getErrors()).isNull();

        var expected =
            "{TaskVariables={aggregate={variables=3, groupByVariableName=[{name=variable1, count=1}, {name=variable2, count=1}, {name=variable3, count=1}], by={groupByTaskStatus=[{status=COMPLETED, count=2}, {status=CREATED, count=1}], groupByTaskAssignee=[{assignee=assignee, count=3}]}}}}";

        assertThat(result.getData().toString()).isEqualTo(expected);
    }

    @Test
    void testGraphqlAggregateTasksQuery() {
        GraphQLQueryRequest query = new GraphQLQueryRequest(
            """
                query {
                  Tasks {
                    aggregate {
                      countTasks: count
                      countProcessVariables: count(of: processVariables)
                      countTaskVariables: count(of: variables)
                      countTasksGroupedByStatus: group {
                        status: by(field: status)
                        count
                      }
                      countProcessVariablesGroupedByTaskName: group {
                        name: by(field: name)
                        count(of: processVariables)
                      }
                      by {
                        countTaskProcessVariablesGroupedByVariableNameAndValue: processVariables {
                          name: by(field: name)
                          value: by(field: value)
                          count
                        }
                        countTaskVariablesGroupedByVariableName: variables {
                          name: by(field: name)
                          count
                        }
                      }
                    }
                  }
                }
            """
        );

        ResponseEntity<GraphQLQueryResult> entity = rest.postForEntity(
            GRAPHQL_URL,
            new HttpEntity<>(query, authHeaders),
            GraphQLQueryResult.class
        );

        assertThat(entity.getStatusCode()).describedAs(entity.toString()).isEqualTo(HttpStatus.OK);

        GraphQLQueryResult result = entity.getBody();

        assertThat(result).isNotNull();
        assertThat(result.getErrors()).isNull();

        var expected =
            "{Tasks={aggregate={countTasks=6, countProcessVariables=2, countTaskVariables=6, countTasksGroupedByStatus=[{status=ASSIGNED, count=1}, {status=COMPLETED, count=2}, {status=CREATED, count=3}], countProcessVariablesGroupedByTaskName=[{name=task4, count=1}, {name=task5, count=1}], by={countTaskProcessVariablesGroupedByVariableNameAndValue=[{name=initiator, value={key=[1, 2, 3, 4, 5]}, count=2}], countTaskVariablesGroupedByVariableName=[{name=variable1, count=1}, {name=variable2, count=1}, {name=variable3, count=1}, {name=variable4, count=1}, {name=variable5, count=1}, {name=variable6, count=1}]}}}}";

        assertThat(result.getData().toString()).isEqualTo(expected);
    }

    @Test
    void testGraphqlPagedQueryWithAliasedResults() {
        GraphQLQueryRequest query = new GraphQLQueryRequest(
            """
            query {
              page1: Tasks(page: {start: 1, limit: 2}) {
                select {
                  id
                  name
                }
              }
              page2: Tasks(page: {start: 3, limit: 2}) {
                select {
                  id
                  name
                }
              }
            }
            """
        );

        ResponseEntity<GraphQLQueryResult> entity = rest.postForEntity(
            GRAPHQL_URL,
            new HttpEntity<>(query, authHeaders),
            GraphQLQueryResult.class
        );

        assertThat(entity.getStatusCode()).describedAs(entity.toString()).isEqualTo(HttpStatus.OK);

        GraphQLQueryResult result = entity.getBody();

        assertThat(result).isNotNull();
        assertThat(result.getErrors()).isNull();

        var expected =
            "{page1={select=[{id=1, name=task1}, {id=2, name=task2}]}, page2={select=[{id=5, name=task5}, {id=6, name=task6}]}}";

        assertThat(result.getData().toString()).isEqualTo(expected);
    }

    @Test
    void testGraphqlQueryWithLOCATEForVariablesValue() {
        GraphQLQueryRequest query = new GraphQLQueryRequest(
            """
                query getProcessInstance {
                  Tasks
                   (where: {variables: { name: {EQ: "variable4"}, value: {LOCATE: "key"}}})
                  {
                    select {
                      id
                      name
                      variables {
                        name
                        value
                      }
                    }
                  }
                }
            """
        );

        ResponseEntity<GraphQLQueryResult> entity = rest.postForEntity(
            GRAPHQL_URL,
            new HttpEntity<>(query, authHeaders),
            GraphQLQueryResult.class
        );

        assertThat(entity.getStatusCode()).describedAs(entity.toString()).isEqualTo(HttpStatus.OK);

        GraphQLQueryResult result = entity.getBody();

        assertThat(result).isNotNull();
        assertThat(result.getErrors()).isNull();

        var expected = "{Tasks={select=[{id=2, name=task2, variables=[{name=variable4, value={key=data}}]}]}}";

        assertThat(result.getData().toString()).isEqualTo(expected);
    }

    static StringObjectMapBuilder mapBuilder() {
        return new StringObjectMapBuilder();
    }
}
