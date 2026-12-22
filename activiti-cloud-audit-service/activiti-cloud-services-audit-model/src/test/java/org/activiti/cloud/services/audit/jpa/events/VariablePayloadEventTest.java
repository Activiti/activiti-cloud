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
package org.activiti.cloud.services.audit.jpa.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Named.named;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import java.util.Map;
import java.util.stream.Stream;
import org.activiti.api.process.model.payloads.MessageEventPayload;
import org.activiti.api.process.model.payloads.SignalPayload;
import org.activiti.api.runtime.model.impl.BPMNMessageImpl;
import org.activiti.api.runtime.model.impl.BPMNSignalImpl;
import org.activiti.api.runtime.model.impl.IntegrationContextImpl;
import org.activiti.api.runtime.model.impl.VariableInstanceImpl;
import org.activiti.cloud.api.process.model.impl.events.CloudIntegrationRequestedEventImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class VariablePayloadEventTest {

    @ParameterizedTest
    @MethodSource("variablePayloads")
    void should_detectAndClearVariablePayloads(
        VariableInstanceImpl<?> instance,
        VariableValue<?> previous,
        boolean expectedEmpty
    ) {
        var event = new VariableUpdatedEventEntity();
        event.setVariableName("payload");
        event.setVariableType("string");
        event.setProcessInstanceId("process");
        event.setTaskId("task");
        event.setVariableInstance(instance);
        event.setPreviousValue(previous);
        assertThat(event.isVariablePayloadEmpty()).isEqualTo(expectedEmpty);

        event.clearVariablePayloads();
        event.clearVariablePayloads();

        assertThat(event.isVariablePayloadEmpty()).isTrue();
        assertThat(event.getPreviousValue()).isNull();
        assertThat(event.getVariableInstance().getName()).isEqualTo("payload");
        assertThat(event.getVariableInstance().getType()).isEqualTo("string");
        assertThat(event.getVariableInstance().getProcessInstanceId()).isEqualTo("process");
        assertThat(event.getVariableInstance().getTaskId()).isEqualTo("task");
        assertThat((Object) event.getVariableInstance().getValue()).isNull();
    }

    @Test
    void should_preserveMissingVariableInstance() {
        var event = new VariableUpdatedEventEntity();
        assertThat(event.isVariablePayloadEmpty()).isTrue();

        event.clearVariablePayloads();
        event.clearVariablePayloads();

        assertThat(event.getVariableInstance()).isNull();
        assertThat(event.getPreviousValue()).isNull();
        assertThat(event.isVariablePayloadEmpty()).isTrue();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = "previous secret")
    void should_clearPreviousValueWhenVariableInstanceIsMissing(String previousValue) {
        var event = new VariableUpdatedEventEntity();
        event.setPreviousValue(new VariableValue<>(previousValue));
        assertThat(event.isVariablePayloadEmpty()).isFalse();

        event.clearVariablePayloads();
        event.clearVariablePayloads();

        assertThat(event.getVariableInstance()).isNull();
        assertThat(event.getPreviousValue()).isNull();
        assertThat(event.isVariablePayloadEmpty()).isTrue();
    }

    @Test
    void should_clearExistingVariableWithoutReplacingItsIdentity() {
        var instance = instance("secret");
        var event = new VariableCreatedEventEntity();
        event.setVariableInstance(instance);

        event.clearVariablePayloads();
        event.clearVariablePayloads();

        assertThat(event.getVariableInstance()).isSameAs(instance);
        assertThat(instance.hasValue()).isFalse();
        assertThat(event.isVariablePayloadEmpty()).isTrue();
        assertThat(instance.getName()).isEqualTo("payload");
        assertThat(instance.getTaskId()).isEqualTo("task");
    }

    @ParameterizedTest
    @MethodSource("integrationPayloads")
    void should_detectAndClearIntegrationPayloads(IntegrationContextImpl context, boolean expectedEmpty) {
        var cloudEvent = new CloudIntegrationRequestedEventImpl(context);
        cloudEvent.setSequenceNumber(0);
        var event = new IntegrationRequestSentEventEntity(cloudEvent);
        assertThat(event.isVariablePayloadEmpty()).isEqualTo(expectedEmpty);

        event.clearVariablePayloads();
        event.clearVariablePayloads();

        assertThat(event.isVariablePayloadEmpty()).isTrue();
        assertThat(event.getIntegrationContext()).isSameAs(context);
        assertThat(context.getId()).isEqualTo("context");
    }

    @Test
    void should_preserveMissingIntegrationContext() {
        var event = new IntegrationRequestSentEventEntity();
        assertThat(event.isVariablePayloadEmpty()).isTrue();

        event.clearVariablePayloads();
        event.clearVariablePayloads();

        assertThat(event.isVariablePayloadEmpty()).isTrue();
        assertThat(event.getIntegrationContext()).isNull();
    }

    @ParameterizedTest
    @MethodSource("messagePayloads")
    void should_clearMessageVariablesAndPreserveMetadata(
        MessageEventPayload payload,
        boolean expectedEmpty,
        Map<String, Object> expectedVariables
    ) {
        var message = new BPMNMessageImpl("activity");
        message.setMessagePayload(payload);
        String id = payload.getId();
        var event = new MessageSentAuditEventEntity();
        event.setMessage(message);
        assertThat(event.isVariablePayloadEmpty()).isEqualTo(expectedEmpty);

        event.clearVariablePayloads();
        event.clearVariablePayloads();

        assertThat(event.isVariablePayloadEmpty()).isTrue();
        assertThat(event.getMessage()).isSameAs(message);
        assertThat(message.getElementId()).isEqualTo("activity");
        assertThat(message.getMessagePayload()).isSameAs(payload);
        assertThat(payload.getId()).isEqualTo(id);
        assertThat(payload.getName()).isEqualTo("notification");
        assertThat(payload.getCorrelationKey()).isEqualTo("correlation");
        assertThat(payload.getBusinessKey()).isEqualTo("business");
        assertThat(payload.getVariables()).isEqualTo(expectedVariables);
    }

    @Test
    void should_preserveMissingMessage() {
        var event = new MessageSentAuditEventEntity();
        assertThat(event.isVariablePayloadEmpty()).isTrue();

        event.clearVariablePayloads();
        event.clearVariablePayloads();

        assertThat(event.isVariablePayloadEmpty()).isTrue();
        assertThat(event.getMessage()).isNull();
    }

    @Test
    void should_preserveMessageWithoutPayload() {
        var message = new BPMNMessageImpl("activity");
        var event = new MessageSentAuditEventEntity();
        event.setMessage(message);
        assertThat(event.isVariablePayloadEmpty()).isTrue();

        event.clearVariablePayloads();
        event.clearVariablePayloads();

        assertThat(event.isVariablePayloadEmpty()).isTrue();
        assertThat(event.getMessage()).isSameAs(message);
        assertThat(message.getElementId()).isEqualTo("activity");
        assertThat(message.getMessagePayload()).isNull();
    }

    @ParameterizedTest
    @MethodSource("signalPayloads")
    void should_clearSignalVariablesAndPreserveMetadata(
        SignalPayload payload,
        boolean expectedEmpty,
        Map<String, Object> expectedVariables
    ) {
        var signal = new BPMNSignalImpl("activity");
        signal.setSignalPayload(payload);
        String id = payload.getId();
        var event = new SignalReceivedAuditEventEntity();
        event.setSignal(signal);
        assertThat(event.isVariablePayloadEmpty()).isEqualTo(expectedEmpty);

        event.clearVariablePayloads();
        event.clearVariablePayloads();

        assertThat(event.isVariablePayloadEmpty()).isTrue();
        assertThat(event.getSignal()).isSameAs(signal);
        assertThat(signal.getElementId()).isEqualTo("activity");
        assertThat(signal.getSignalPayload()).isSameAs(payload);
        assertThat(payload.getId()).isEqualTo(id);
        assertThat(payload.getName()).isEqualTo("notification");
        assertThat(payload.getVariables()).isEqualTo(expectedVariables);
    }

    @Test
    void should_preserveMissingSignal() {
        var event = new SignalReceivedAuditEventEntity();
        assertThat(event.isVariablePayloadEmpty()).isTrue();

        event.clearVariablePayloads();
        event.clearVariablePayloads();

        assertThat(event.isVariablePayloadEmpty()).isTrue();
        assertThat(event.getSignal()).isNull();
    }

    @Test
    void should_preserveSignalWithoutPayload() {
        var signal = new BPMNSignalImpl("activity");
        var event = new SignalReceivedAuditEventEntity();
        event.setSignal(signal);
        assertThat(event.isVariablePayloadEmpty()).isTrue();

        event.clearVariablePayloads();
        event.clearVariablePayloads();

        assertThat(event.isVariablePayloadEmpty()).isTrue();
        assertThat(event.getSignal()).isSameAs(signal);
        assertThat(signal.getElementId()).isEqualTo("activity");
        assertThat(signal.getSignalPayload()).isNull();
    }

    static Stream<Arguments> variablePayloads() {
        return Stream.of(
            arguments(named("current", instance("secret")), null, false),
            arguments(named("previous", instance(null)), new VariableValue<>("previous secret"), false),
            arguments(named("both", instance("secret")), new VariableValue<>("previous secret"), false),
            arguments(named("null-previous", instance(null)), new VariableValue<>(null), false),
            arguments(named("empty", instance(null)), null, true)
        );
    }

    static Stream<Arguments> integrationPayloads() {
        var nullVariables = new IntegrationContextImpl() {
            @Override
            public Map<String, Object> getInBoundVariables() {
                return null;
            }

            @Override
            public Map<String, Object> getOutBoundVariables() {
                return null;
            }
        };
        nullVariables.setId("context");
        return Stream.of(
            arguments(named("null variables", nullVariables), true),
            arguments(named("empty", integrationContext(Map.of(), Map.of())), true),
            arguments(named("inbound", integrationContext(Map.of("input", "secret"), Map.of())), false),
            arguments(named("outbound", integrationContext(Map.of(), Map.of("output", "secret"))), false),
            arguments(named("both", integrationContext(Map.of("input", "secret"), Map.of("output", "secret"))), false)
        );
    }

    static Stream<Arguments> messagePayloads() {
        return Stream.of(
            arguments(named("null variables", messagePayload(null)), true, null),
            arguments(named("empty variables", messagePayload(Map.of())), true, Map.of()),
            arguments(named("variables", messagePayload(Map.of("input", "secret"))), false, Map.of())
        );
    }

    static Stream<Arguments> signalPayloads() {
        return Stream.of(
            arguments(named("null variables", new SignalPayload("notification", null)), true, null),
            arguments(named("empty variables", new SignalPayload("notification", Map.of())), true, Map.of()),
            arguments(named("variables", new SignalPayload("notification", Map.of("input", "secret"))), false, Map.of())
        );
    }

    private static VariableInstanceImpl<String> instance(String value) {
        return new VariableInstanceImpl<>("payload", "string", value, "process", "task");
    }

    private static IntegrationContextImpl integrationContext(
        Map<String, Object> inbound,
        Map<String, Object> outbound
    ) {
        var context = new IntegrationContextImpl();
        context.setId("context");
        context.getInBoundVariables().putAll(inbound);
        context.getOutBoundVariables().putAll(outbound);
        return context;
    }

    private static MessageEventPayload messagePayload(Map<String, Object> variables) {
        return new MessageEventPayload("notification", "correlation", "business", variables);
    }
}
