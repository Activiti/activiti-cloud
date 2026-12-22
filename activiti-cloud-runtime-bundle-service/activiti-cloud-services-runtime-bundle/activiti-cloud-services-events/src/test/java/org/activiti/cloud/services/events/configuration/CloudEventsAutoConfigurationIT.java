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
package org.activiti.cloud.services.events.configuration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.activiti.api.runtime.shared.identity.UserGroupManager;
import org.activiti.api.runtime.shared.security.SecurityManager;
import org.activiti.core.common.spring.security.policies.ProcessSecurityPoliciesManager;
import org.activiti.engine.ManagementService;
import org.activiti.engine.RepositoryService;
import org.activiti.engine.RuntimeService;
import org.activiti.engine.TaskService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.cloud.stream.binder.test.EnableTestBinder;
import org.springframework.cloud.stream.binder.test.OutputDestination;
import org.springframework.integration.support.MessageBuilder;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest(webEnvironment = WebEnvironment.NONE)
@EnableTestBinder
class CloudEventsAutoConfigurationIT {

    @MockitoBean
    private RuntimeService runtimeService;

    @MockitoBean
    private ManagementService managementService;

    @MockitoBean
    private TaskService taskService;

    @MockitoBean
    private UserGroupManager userGroupManager;

    @MockitoBean
    private SecurityManager securityManager;

    @MockitoBean
    private RepositoryService repositoryService;

    @MockitoBean
    private ProcessSecurityPoliciesManager processSecurityPoliciesManager;

    @Autowired
    private MessageChannel auditProducer;

    @Autowired
    private OutputDestination outputDestination;

    @SpringBootApplication
    static class MockRuntimeBundleApplication {}

    @Test
    void contextLoads() {
        // success
    }

    @Test
    void auditProducerIdempotentReceiverKey() {
        final var message = MessageBuilder.withPayload(List.of()).build();

        assertThat(auditProducer.send(message)).isTrue();

        final var result = outputDestination.receive(1000, "engineEvents");

        assertThat(result)
            .isNotNull()
            .extracting(Message::getHeaders)
            .isInstanceOfSatisfying(MessageHeaders.class, messageHeaders ->
                assertThat(messageHeaders).containsKey("auditProducer")
            );
    }
}
