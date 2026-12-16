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
package org.activiti.cloud.starter.audit.tests.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import org.activiti.api.task.model.Task;
import org.activiti.api.task.model.impl.TaskImpl;
import org.activiti.cloud.api.task.model.impl.events.CloudTaskAssignedEventImpl;
import org.activiti.cloud.services.audit.api.converters.APIEventToEntityConverters;
import org.activiti.cloud.services.audit.jpa.events.AuditEventEntity;
import org.activiti.cloud.services.audit.jpa.events.TaskAssignedEventEntity;
import org.activiti.cloud.services.audit.jpa.repository.EventsRepository;
import org.activiti.cloud.services.test.containers.KeycloakContainerApplicationInitializer;
import org.activiti.cloud.starters.test.MyProducer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.stream.binder.test.TestChannelBinderConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ContextConfiguration;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestChannelBinderConfiguration.class)
@ContextConfiguration(initializers = { KeycloakContainerApplicationInitializer.class })
class TaskAssignedEventMetadataIT {

    @Autowired
    private EventsRepository repository;

    @Autowired
    private APIEventToEntityConverters eventConverters;

    @Autowired
    private MyProducer producer;

    @AfterEach
    void cleanUp() {
        repository.deleteAll();
    }

    @Test
    void shouldPersistAssignmentMetadataAndRestoreItFromAuditEvent() {
        CloudTaskAssignedEventImpl event = assignmentEvent();

        producer.send(event);

        await().untilAsserted(() -> {
            AuditEventEntity storedEvent = (AuditEventEntity) repository.findByEventId(event.getId()).orElseThrow();
            assertThat(storedEvent).isInstanceOf(TaskAssignedEventEntity.class);

            CloudTaskAssignedEventImpl restored = (CloudTaskAssignedEventImpl) eventConverters
                .getConverterByEventTypeName(event.getEventType().name())
                .convertToAPI(storedEvent);

            assertThat(restored)
                .returns("admin-id", CloudTaskAssignedEventImpl::getActor)
                .returns("admin-user", CloudTaskAssignedEventImpl::getActorUsername)
                .returns("handover", CloudTaskAssignedEventImpl::getReason)
                .returns("ASSIGNED", CloudTaskAssignedEventImpl::getAssignmentAction)
                .returns("reassignment-id", CloudTaskAssignedEventImpl::getReassignmentId);
        });
    }

    private static CloudTaskAssignedEventImpl assignmentEvent() {
        TaskImpl task = new TaskImpl("task-id", "Task", Task.TaskStatus.ASSIGNED);
        task.setAssignee("user-id");

        CloudTaskAssignedEventImpl event = new CloudTaskAssignedEventImpl("assignment-event-id", 100L, task);
        event.setActor("admin-id");
        event.setActorUsername("admin-user");
        event.setReason("handover");
        event.setAssignmentAction("ASSIGNED");
        event.setReassignmentId("reassignment-id");
        return event;
    }
}
