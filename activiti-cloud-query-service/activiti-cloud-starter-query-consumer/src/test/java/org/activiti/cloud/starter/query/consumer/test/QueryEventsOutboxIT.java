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
package org.activiti.cloud.starter.query.consumer.test;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.activiti.api.process.model.payloads.MessageEventPayload;
import org.activiti.api.process.model.payloads.SignalPayload;
import org.activiti.api.process.model.payloads.TimerPayload;
import org.activiti.api.runtime.model.impl.BPMNMessageImpl;
import org.activiti.api.runtime.model.impl.BPMNSignalImpl;
import org.activiti.api.runtime.model.impl.BPMNTimerImpl;
import org.activiti.api.runtime.model.impl.ProcessInstanceImpl;
import org.activiti.api.runtime.model.impl.VariableInstanceImpl;
import org.activiti.api.task.model.Task;
import org.activiti.api.task.model.impl.TaskImpl;
import org.activiti.cloud.api.model.shared.impl.events.CloudRuntimeEventImpl;
import org.activiti.cloud.api.model.shared.impl.events.CloudVariableCreatedEventImpl;
import org.activiti.cloud.api.process.model.impl.CloudIntegrationContextImpl;
import org.activiti.cloud.api.process.model.impl.events.CloudBPMNMessageSentEventImpl;
import org.activiti.cloud.api.process.model.impl.events.CloudBPMNSignalReceivedEventImpl;
import org.activiti.cloud.api.process.model.impl.events.CloudBPMNTimerFiredEventImpl;
import org.activiti.cloud.api.process.model.impl.events.CloudIntegrationRequestedEventImpl;
import org.activiti.cloud.api.process.model.impl.events.CloudProcessStartedEventImpl;
import org.activiti.cloud.api.task.model.impl.events.CloudTaskCreatedEventImpl;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.stream.binder.test.EnableTestBinder;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AssignableTypeFilter;
import org.springframework.integration.IntegrationMessageHeaderAccessor;
import org.springframework.integration.store.ChannelMessageStore;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.util.ClassUtils;
import tools.jackson.databind.node.JsonNodeFactory;

@SpringBootTest(
    classes = QueryConsumerTestApplication.class,
    webEnvironment = SpringBootTest.WebEnvironment.NONE,
    properties = "activiti.cloud.services.oauth2.iam-name=test"
)
@EnableTestBinder
class QueryEventsOutboxIT {

    @Autowired
    private ChannelMessageStore queryEventsChannelMessageStore;

    @ParameterizedTest
    @MethodSource({ "allEventTypes", "eventsWithEntities" })
    void should_readBackStoredMessage(CloudRuntimeEventImpl<?, ?> event) {
        String groupId = UUID.randomUUID().toString();
        Message<?> message = MessageBuilder.withPayload(new ArrayList<>(List.of(event)))
            .setHeader(IntegrationMessageHeaderAccessor.DELIVERY_ATTEMPT, new AtomicInteger(1))
            .build();

        queryEventsChannelMessageStore.addMessageToGroup(groupId, message);
        Message<?> result = queryEventsChannelMessageStore.pollMessageFromGroup(groupId);

        assertThat(result).isNotNull();
        assertThat(result.getPayload()).usingRecursiveComparison().isEqualTo(message.getPayload());
    }

    static Stream<Object> allEventTypes() {
        var scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AssignableTypeFilter(CloudRuntimeEventImpl.class));

        return scanner
            .findCandidateComponents("org.activiti.cloud.api")
            .stream()
            .map(candidate -> ClassUtils.resolveClassName(candidate.getBeanClassName(), null))
            .map(BeanUtils::instantiateClass);
    }

    static Stream<CloudRuntimeEventImpl<?, ?>> eventsWithEntities() {
        Map<String, Object> variables = Map.of("name", "value");
        var integrationContext = new CloudIntegrationContextImpl();
        integrationContext.setEphemeralVariables(false);
        var signal = new BPMNSignalImpl("signal");
        signal.setSignalPayload(new SignalPayload("signal", variables));
        var message = new BPMNMessageImpl("message");
        message.setMessagePayload(new MessageEventPayload("message", "correlationKey", "businessKey", variables));
        var timer = new BPMNTimerImpl("timer");
        timer.setTimerPayload(new TimerPayload());

        return Stream.of(
            new CloudProcessStartedEventImpl(new ProcessInstanceImpl()),
            new CloudTaskCreatedEventImpl(new TaskImpl("id", "task", Task.TaskStatus.CREATED)),
            new CloudIntegrationRequestedEventImpl(integrationContext),
            new CloudBPMNSignalReceivedEventImpl(signal, "processDefinitionId", "processInstanceId"),
            new CloudBPMNMessageSentEventImpl(message, "processDefinitionId", "processInstanceId"),
            new CloudBPMNTimerFiredEventImpl(timer, "processDefinitionId", "processInstanceId"),
            variableCreated(JsonNodeFactory.instance.objectNode().put("name", "value")),
            variableCreated(new BigDecimal("1.5")),
            variableCreated(LocalDate.of(2026, 1, 31))
        );
    }

    private static CloudVariableCreatedEventImpl variableCreated(Object value) {
        return new CloudVariableCreatedEventImpl(
            new VariableInstanceImpl<>("variable", "type", value, "processInstanceId", "taskId")
        );
    }
}
