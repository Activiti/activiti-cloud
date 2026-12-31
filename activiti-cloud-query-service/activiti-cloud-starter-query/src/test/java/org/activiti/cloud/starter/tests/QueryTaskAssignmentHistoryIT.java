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
package org.activiti.cloud.starter.tests;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.awaitility.Awaitility.await;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import org.activiti.api.process.model.ProcessInstance;
import org.activiti.api.task.model.Task;
import org.activiti.api.task.model.impl.TaskImpl;
import org.activiti.cloud.api.model.shared.events.CloudRuntimeEvent;
import org.activiti.cloud.api.process.model.impl.events.CloudProcessCompletedEventImpl;
import org.activiti.cloud.api.process.model.impl.events.CloudProcessDeletedEventImpl;
import org.activiti.cloud.api.task.model.impl.events.CloudTaskAssignedEventImpl;
import org.activiti.cloud.api.task.model.impl.events.CloudTaskCreatedEventImpl;
import org.activiti.cloud.services.query.app.QueryConsumerChannelHandler;
import org.activiti.cloud.services.query.app.repository.ProcessInstanceRepository;
import org.activiti.cloud.services.query.app.repository.TaskAssignmentEventReceiptRepository;
import org.activiti.cloud.services.query.app.repository.TaskAssignmentHistoryRepository;
import org.activiti.cloud.services.query.app.repository.TaskRepository;
import org.activiti.cloud.services.query.model.QueryException;
import org.activiti.cloud.services.query.model.TaskAssignmentHistoryEntity;
import org.activiti.cloud.services.query.model.TaskEntity;
import org.activiti.cloud.services.query.rest.payload.TaskAssignmentHistoryResponse;
import org.activiti.cloud.services.test.containers.KeycloakContainerApplicationInitializer;
import org.activiti.cloud.services.test.identity.IdentityTokenProducer;
import org.activiti.cloud.starters.test.EventsAggregator;
import org.activiti.cloud.starters.test.MyProducer;
import org.activiti.cloud.starters.test.builder.ProcessInstanceEventContainedBuilder;
import org.activiti.cloud.starters.test.builder.TaskEventContainedBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.stream.binder.test.TestChannelBinderConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.hateoas.EntityModel;
import org.springframework.hateoas.PagedModel;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;

@AutoConfigureTestRestTemplate
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource("classpath:application-test.properties")
@ContextConfiguration(initializers = KeycloakContainerApplicationInitializer.class)
@Import(TestChannelBinderConfiguration.class)
@DirtiesContext
class QueryTaskAssignmentHistoryIT {

    private static final ParameterizedTypeReference<
        PagedModel<EntityModel<TaskAssignmentHistoryResponse>>
    > HISTORY_RESPONSE_TYPE = new ParameterizedTypeReference<>() {};

    private static final String HISTORY_URL = "/admin/v1/tasks/{taskId}/assignment-history";

    @Autowired
    private MyProducer producer;

    @Autowired
    private QueryConsumerChannelHandler queryConsumer;

    @Autowired
    private TaskRepository taskRepository;

    @Autowired
    private ProcessInstanceRepository processInstanceRepository;

    @Autowired
    private TaskAssignmentHistoryRepository historyRepository;

    @Autowired
    private TaskAssignmentEventReceiptRepository receiptRepository;

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private IdentityTokenProducer identityTokenProducer;

    @BeforeEach
    void setUp() {
        identityTokenProducer.withTestUser("testadmin");
    }

    @AfterEach
    void tearDown() {
        historyRepository.deleteAll();
        receiptRepository.deleteAll();
        taskRepository.deleteAll();
        processInstanceRepository.deleteAll();
    }

    @Test
    void shouldPersistAssignmentEventsAndReturnHistoryNewestFirst() {
        String taskId = createTask(null);
        String otherTaskId = createTask(null);
        CloudTaskAssignedEventImpl first = assignment("a", 100L, taskId, "user-1", "ASSIGNED", "Initial assignment");
        CloudTaskAssignedEventImpl unchanged = assignment("noop", 150L, taskId, "user-1", "ASSIGNED", "No change");
        CloudTaskAssignedEventImpl claimed = assignment("b", 200L, taskId, "user-2", "CLAIMED", "Workload");
        CloudTaskAssignedEventImpl released = assignment("c", 200L, taskId, null, "RELEASED", null);
        producer.send(first, unchanged, claimed, released, assignment("other", 300L, otherTaskId, "other", null, null));

        await().untilAsserted(() -> {
            ResponseEntity<PagedModel<EntityModel<TaskAssignmentHistoryResponse>>> response = history(taskId);
            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(historyEntries(response))
                .extracting(
                    TaskAssignmentHistoryResponse::id,
                    TaskAssignmentHistoryResponse::timestamp,
                    TaskAssignmentHistoryResponse::previousAssignee,
                    TaskAssignmentHistoryResponse::newAssignee,
                    TaskAssignmentHistoryResponse::action,
                    TaskAssignmentHistoryResponse::reason
                )
                .containsExactly(
                    tuple("c", 200L, "user-2", null, "RELEASED", null),
                    tuple("b", 200L, "user-1", "user-2", "CLAIMED", "Workload"),
                    tuple("a", 100L, null, "user-1", "ASSIGNED", "Initial assignment")
                );
            assertThat(historyEntries(response)).extracting(TaskAssignmentHistoryResponse::actor).containsOnly("admin");
            assertThat(historyEntries(response))
                .extracting(TaskAssignmentHistoryResponse::actorUsername)
                .containsOnly("admin-user");
            assertThat(historyEntries(response)).extracting(TaskAssignmentHistoryResponse::taskId).containsOnly(taskId);
        });

        queryConsumer.receive(List.of(first, unchanged, claimed, released), Map.of());
        assertThat(historyRepository.findByTaskIdOrderByTimestampDescIdDesc(taskId)).hasSize(3);
        assertThat(taskRepository.findById(taskId).orElseThrow().getAssignee()).isNull();
    }

    @Test
    void shouldCaptureInitialAutomaticAssignmentOnlyOnce() {
        String taskId = createTask("automatic-user");
        CloudTaskAssignedEventImpl initial = assignment("initial-assigned", 2L, taskId, "automatic-user", null, null);
        producer.send(initial);

        await().untilAsserted(() -> {
            assertThat(receiptRepository.existsById(initial.getId())).isTrue();
            List<TaskAssignmentHistoryResponse> entries = historyEntries(taskId);
            assertThat(entries).hasSize(1);
            assertThat(entries.getFirst())
                .returns(null, TaskAssignmentHistoryResponse::previousAssignee)
                .returns("automatic-user", TaskAssignmentHistoryResponse::newAssignee)
                .returns("ASSIGNED", TaskAssignmentHistoryResponse::action)
                .returns("service_user", TaskAssignmentHistoryResponse::actor)
                .returns(null, TaskAssignmentHistoryResponse::actorUsername)
                .returns(null, TaskAssignmentHistoryResponse::reason);
        });
        queryConsumer.receive(List.of(assignment("later", 3L, taskId, "next-user", null, null)), Map.of());
        queryConsumer.receive(List.of(initial), Map.of());
        assertThat(historyEntries(taskId)).hasSize(2);
        assertThat(taskRepository.findById(taskId).orElseThrow().getAssignee()).isEqualTo("next-user");
    }

    @Test
    void shouldAcceptAssignmentEventsWithoutNewMetadata() {
        String taskId = createTask(null);
        producer.send(
            assignment("legacy-assign", 100L, taskId, "user", null, null),
            assignment("legacy-release", 200L, taskId, null, null, null)
        );

        await().untilAsserted(() -> {
            assertThat(historyEntries(taskId))
                .extracting(TaskAssignmentHistoryResponse::action, TaskAssignmentHistoryResponse::reason)
                .containsExactly(tuple("RELEASED", null), tuple("ASSIGNED", null));
        });
    }

    @Test
    void shouldRecordASingleEntryWhenAReassignmentIsExecutedAsReleaseAndClaim() {
        String taskId = createTask("ddo-test-user");
        CloudTaskAssignedEventImpl release = assignment("reassign-release", 715L, taskId, null, "ASSIGNED", "Handover");
        CloudTaskAssignedEventImpl claim = assignment(
            "reassign-claim",
            728L,
            taskId,
            "new-user",
            "ASSIGNED",
            "Handover"
        );
        release.setCommandId("release-command");
        claim.setCommandId("claim-command");
        release.setReassignmentId("reassignment-id");
        claim.setReassignmentId("reassignment-id");
        producer.send(release);
        producer.send(claim);

        await().untilAsserted(() ->
            assertThat(historyEntries(taskId))
                .extracting(
                    TaskAssignmentHistoryResponse::id,
                    TaskAssignmentHistoryResponse::timestamp,
                    TaskAssignmentHistoryResponse::previousAssignee,
                    TaskAssignmentHistoryResponse::newAssignee,
                    TaskAssignmentHistoryResponse::action,
                    TaskAssignmentHistoryResponse::reason
                )
                .containsExactly(
                    tuple("reassign-release", 715L, "ddo-test-user", "new-user", "ASSIGNED", "Handover"),
                    tuple("created-" + taskId, 1L, null, "ddo-test-user", "ASSIGNED", null)
                )
        );

        queryConsumer.receive(List.of(release, claim), Map.of());
        assertThat(historyRepository.findByTaskIdOrderByTimestampDescIdDesc(taskId)).hasSize(2);
        assertThat(taskRepository.findById(taskId).orElseThrow().getAssignee()).isEqualTo("new-user");
    }

    @Test
    void shouldKeepTheNewAssigneeWhenAReassignmentClaimArrivesBeforeItsRelease() {
        String taskId = createTask("ddo-test-user");
        CloudTaskAssignedEventImpl release = assignment("reassign-release", 715L, taskId, null, "ASSIGNED", "Handover");
        CloudTaskAssignedEventImpl claim = assignment(
            "reassign-claim",
            728L,
            taskId,
            "new-user",
            "ASSIGNED",
            "Handover"
        );
        release.setCommandId("release-command");
        claim.setCommandId("claim-command");
        release.setReassignmentId("reassignment-id");
        claim.setReassignmentId("reassignment-id");
        producer.send(claim);
        producer.send(release);

        await().untilAsserted(() -> {
            assertThat(receiptRepository.existsById(release.getId())).isTrue();
            assertThat(historyEntries(taskId))
                .extracting(
                    TaskAssignmentHistoryResponse::id,
                    TaskAssignmentHistoryResponse::previousAssignee,
                    TaskAssignmentHistoryResponse::newAssignee,
                    TaskAssignmentHistoryResponse::action,
                    TaskAssignmentHistoryResponse::reason
                )
                .containsExactly(
                    tuple("reassign-claim", "ddo-test-user", "new-user", "ASSIGNED", "Handover"),
                    tuple("created-" + taskId, null, "ddo-test-user", "ASSIGNED", null)
                );
        });

        assertThat(taskRepository.findById(taskId).orElseThrow())
            .returns("new-user", TaskEntity::getAssignee)
            .returns(Task.TaskStatus.ASSIGNED, TaskEntity::getStatus);
    }

    @Test
    void shouldReturnEmptyHistoryForUnassignedTaskAndNotFoundForUnknownTask() {
        assertThat(historyEntries(createTask(null))).isEmpty();
        assertThat(historyStatus("missing-task")).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void shouldPaginateHistoryAndCapTheRequestedPageSize() {
        String taskId = createTask(null);
        historyRepository.saveAll(
            IntStream.range(0, 105)
                .mapToObj(index ->
                    new TaskAssignmentHistoryEntity(
                        "history-" + index,
                        taskId,
                        "actor",
                        null,
                        "assignee-" + index,
                        "ASSIGNED",
                        (long) index
                    )
                )
                .toList()
        );

        ResponseEntity<PagedModel<EntityModel<TaskAssignmentHistoryResponse>>> firstPage = history(taskId, 0, 1000);
        assertThat(firstPage.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(firstPage.getBody().getContent()).hasSize(100);
        assertThat(firstPage.getBody().getMetadata().getSize()).isEqualTo(100);
        assertThat(firstPage.getBody().getMetadata().getTotalElements()).isEqualTo(105);
        assertThat(historyEntries(firstPage))
            .extracting(TaskAssignmentHistoryResponse::timestamp)
            .containsExactlyElementsOf(
                IntStream.range(0, 100)
                    .mapToObj(index -> 104L - index)
                    .toList()
            );

        assertThat(history(taskId, 100, 1000).getBody().getContent()).hasSize(5);
        assertThat(historyEntries(history(taskId, 3, 2)))
            .extracting(TaskAssignmentHistoryResponse::timestamp)
            .containsExactly(101L, 100L);
    }

    @Test
    void shouldRejectNonAdminEvenWhenAssignedToTheTask() {
        String taskId = createTask("testuser");
        identityTokenProducer.withTestUser("testuser");

        assertThat(historyStatus(taskId)).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void shouldRollBackHistoryWithTheTaskProjectionWhenAnEventFails() {
        String taskId = createTask(null);

        List<CloudRuntimeEvent<?, ?>> events = List.of(
            assignment("before-failure", 100L, taskId, "user", null, null),
            assignment("failure", 200L, "missing-task", "user", null, null)
        );
        Map<String, Object> headers = Map.of();

        assertThatThrownBy(() -> queryConsumer.receive(events, headers)).isInstanceOf(QueryException.class);

        assertThat(historyRepository.findByTaskIdOrderByTimestampDescIdDesc(taskId)).isEmpty();
        assertThat(receiptRepository.existsById("before-failure")).isFalse();
        assertThat(taskRepository.findById(taskId).orElseThrow().getAssignee()).isNull();
    }

    @Test
    void shouldDeleteHistoryWhenDeletingItsTask() {
        String taskId = createTask("automatic-user");
        queryConsumer.receive(List.of(assignment("delete-receipt", 2L, taskId, "next-user", null, null)), Map.of());

        ResponseEntity<Void> response = restTemplate.exchange(
            "/admin/v1/tasks?id={taskId}",
            HttpMethod.DELETE,
            identityTokenProducer.entityWithAuthorizationHeader(),
            Void.class,
            taskId
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(historyRepository.findByTaskIdOrderByTimestampDescIdDesc(taskId)).isEmpty();
        assertThat(receiptRepository.findByTaskIdIn(List.of(taskId))).isEmpty();
        assertThat(historyStatus(taskId)).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void shouldDeleteHistoryAndReceiptsWhenDeletingItsProcessViaRest() {
        EventsAggregator events = new EventsAggregator(producer);
        ProcessInstance process = new ProcessInstanceEventContainedBuilder(events).aRunningProcessInstance(
            "history-process"
        );
        Task task = new TaskEventContainedBuilder(events).anAssignedTask("history-task", "user", process);
        events.sendAll();
        await().untilAsserted(() -> assertThat(receiptRepository.findByTaskIdIn(List.of(task.getId()))).hasSize(1));

        ResponseEntity<Void> response = restTemplate.exchange(
            "/admin/v1/process-instances?id={processInstanceId}",
            HttpMethod.DELETE,
            identityTokenProducer.entityWithAuthorizationHeader(),
            Void.class,
            process.getId()
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(historyRepository.findByTaskIdOrderByTimestampDescIdDesc(task.getId())).isEmpty();
        assertThat(receiptRepository.findByTaskIdIn(List.of(task.getId()))).isEmpty();
        assertThat(taskRepository.existsById(task.getId())).isFalse();
    }

    @Test
    void shouldDeleteHistoryAndReceiptsWhenReceivingAProcessDeletedEvent() {
        EventsAggregator events = new EventsAggregator(producer);
        ProcessInstance process = new ProcessInstanceEventContainedBuilder(events).aRunningProcessInstance(
            "history-process"
        );
        Task task = new TaskEventContainedBuilder(events).anAssignedTask("history-task", "user", process);
        events.sendAll();
        await().untilAsserted(() -> assertThat(receiptRepository.findByTaskIdIn(List.of(task.getId()))).hasSize(1));

        producer.send(new CloudProcessCompletedEventImpl(process), new CloudProcessDeletedEventImpl(process));

        await().untilAsserted(() -> {
            assertThat(taskRepository.existsById(task.getId())).isFalse();
            assertThat(historyRepository.findByTaskIdOrderByTimestampDescIdDesc(task.getId())).isEmpty();
            assertThat(receiptRepository.findByTaskIdIn(List.of(task.getId()))).isEmpty();
        });
    }

    private String createTask(String assignee) {
        String id = UUID.randomUUID().toString();
        TaskImpl task = task(id, assignee);
        producer.send(new CloudTaskCreatedEventImpl("created-" + id, 1L, task));
        await().untilAsserted(() -> assertThat(taskRepository.findById(id)).isPresent());
        return id;
    }

    private static TaskImpl task(String taskId, String assignee) {
        TaskImpl task = new TaskImpl(
            taskId,
            "Assignment history task",
            assignee == null ? Task.TaskStatus.CREATED : Task.TaskStatus.ASSIGNED
        );
        task.setAssignee(assignee);
        return task;
    }

    private static CloudTaskAssignedEventImpl assignment(
        String id,
        Long timestamp,
        String taskId,
        String assignee,
        String action,
        String reason
    ) {
        CloudTaskAssignedEventImpl event = new CloudTaskAssignedEventImpl(id, timestamp, task(taskId, assignee));
        event.setActor("admin");
        event.setActorUsername("admin-user");
        event.setAssignmentAction(action);
        event.setReason(reason);
        return event;
    }

    private List<TaskAssignmentHistoryResponse> historyEntries(String taskId) {
        return historyEntries(history(taskId));
    }

    private static List<TaskAssignmentHistoryResponse> historyEntries(
        ResponseEntity<PagedModel<EntityModel<TaskAssignmentHistoryResponse>>> response
    ) {
        return response.getBody().getContent().stream().map(EntityModel::getContent).toList();
    }

    private ResponseEntity<PagedModel<EntityModel<TaskAssignmentHistoryResponse>>> history(String taskId) {
        return restTemplate.exchange(
            HISTORY_URL,
            HttpMethod.GET,
            identityTokenProducer.entityWithAuthorizationHeader(),
            HISTORY_RESPONSE_TYPE,
            taskId
        );
    }

    private ResponseEntity<PagedModel<EntityModel<TaskAssignmentHistoryResponse>>> history(
        String taskId,
        long skipCount,
        int maxItems
    ) {
        return restTemplate.exchange(
            HISTORY_URL + "?skipCount={skipCount}&maxItems={maxItems}",
            HttpMethod.GET,
            identityTokenProducer.entityWithAuthorizationHeader(),
            HISTORY_RESPONSE_TYPE,
            taskId,
            skipCount,
            maxItems
        );
    }

    private HttpStatusCode historyStatus(String taskId) {
        return restTemplate
            .exchange(
                HISTORY_URL,
                HttpMethod.GET,
                identityTokenProducer.entityWithAuthorizationHeader(),
                Void.class,
                taskId
            )
            .getStatusCode();
    }
}
