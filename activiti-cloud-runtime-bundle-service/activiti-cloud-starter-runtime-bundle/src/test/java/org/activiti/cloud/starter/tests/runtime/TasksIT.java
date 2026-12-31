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
package org.activiti.cloud.starter.tests.runtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.activiti.api.process.model.ProcessDefinition;
import org.activiti.api.task.model.Task;
import org.activiti.api.task.model.builders.TaskPayloadBuilder;
import org.activiti.api.task.model.payloads.AssignTaskPayload;
import org.activiti.api.task.model.payloads.CandidateGroupsPayload;
import org.activiti.api.task.model.payloads.CandidateUsersPayload;
import org.activiti.api.task.model.payloads.CompleteTaskPayload;
import org.activiti.api.task.model.payloads.CreateTaskPayload;
import org.activiti.api.task.model.payloads.SaveTaskPayload;
import org.activiti.api.task.model.payloads.UpdateTaskPayload;
import org.activiti.cloud.api.model.shared.CloudVariableInstance;
import org.activiti.cloud.api.model.shared.events.CloudRuntimeEvent;
import org.activiti.cloud.api.process.model.CloudProcessDefinition;
import org.activiti.cloud.api.process.model.CloudProcessInstance;
import org.activiti.cloud.api.process.model.impl.CandidateGroup;
import org.activiti.cloud.api.process.model.impl.CandidateUser;
import org.activiti.cloud.api.task.model.CloudTask;
import org.activiti.cloud.api.task.model.events.CloudTaskAssignedEvent;
import org.activiti.cloud.services.rest.api.payload.AssignTaskWithReasonPayload;
import org.activiti.cloud.services.rest.api.payload.AssignTasksWithReasonPayload;
import org.activiti.cloud.services.test.containers.KeycloakContainerApplicationInitializer;
import org.activiti.cloud.services.test.identity.IdentityTokenProducer;
import org.activiti.cloud.starter.tests.helper.ProcessDefinitionRestTemplate;
import org.activiti.cloud.starter.tests.helper.ProcessInstanceRestTemplate;
import org.activiti.cloud.starter.tests.helper.TaskRestTemplate;
import org.activiti.cloud.starter.tests.util.VariablesUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.stream.binder.test.OutputDestination;
import org.springframework.cloud.stream.binder.test.TestChannelBinderConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.hateoas.CollectionModel;
import org.springframework.hateoas.EntityModel;
import org.springframework.hateoas.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.Message;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = { "spring.jackson.deserialization.fail-on-null-for-primitives=false" }
)
@TestPropertySource({ "classpath:application-test.properties", "classpath:access-control.properties" })
@ContextConfiguration(
    classes = { RuntimeITConfiguration.class },
    initializers = { KeycloakContainerApplicationInitializer.class }
)
@Import(TestChannelBinderConfiguration.class)
@AutoConfigureTestRestTemplate
@DirtiesContext
public class TasksIT {

    private static final String SIMPLE_PROCESS = "SimpleProcess";

    @Autowired
    private ProcessInstanceRestTemplate processInstanceRestTemplate;

    @Autowired
    private TaskRestTemplate taskRestTemplate;

    @Autowired
    private ProcessDefinitionRestTemplate processDefinitionRestTemplate;

    @Autowired
    private IdentityTokenProducer identityTokenProducer;

    @Autowired
    private VariablesUtil variablesUtil;

    private Map<String, String> processDefinitionIds = new HashMap<>();
    private String assignmentHistoryTaskId;

    @Autowired
    private OutputDestination outputDestination;

    @Autowired
    private ObjectMapper objectMapper;

    @BeforeEach
    public void setUp() {
        identityTokenProducer.withTestUser("hruser");

        ResponseEntity<PagedModel<CloudProcessDefinition>> processDefinitions =
            processDefinitionRestTemplate.getProcessDefinitions();
        assertThat(processDefinitions.getStatusCode()).isEqualTo(HttpStatus.OK);

        assertThat(processDefinitions.getBody().getContent()).isNotNull();
        for (ProcessDefinition pd : processDefinitions.getBody().getContent()) {
            processDefinitionIds.put(pd.getName(), pd.getId());
        }
    }

    @AfterEach
    void cleanUpAssignmentHistoryTask() {
        if (assignmentHistoryTaskId != null) {
            identityTokenProducer.withTestUser("testadmin");
            taskRestTemplate.adminComplete(taskRestTemplate.adminGetTask(assignmentHistoryTaskId).getBody());
            assignmentHistoryTaskId = null;
        }
    }

    @Test
    public void shouldGetAvailableTasks() {
        //we are hruser who is in hr group so we can see tasks

        //given
        processInstanceRestTemplate.startProcess(processDefinitionIds.get(SIMPLE_PROCESS));
        processInstanceRestTemplate.startProcess(processDefinitionIds.get(SIMPLE_PROCESS));

        //when
        ResponseEntity<PagedModel<CloudTask>> responseEntity = taskRestTemplate.getTasks();

        //then
        assertThat(responseEntity).isNotNull();
        Collection<CloudTask> tasks = responseEntity.getBody().getContent();
        assertThat(tasks).extracting(Task::getName).contains("Perform action");
        assertThat(tasks.size()).isGreaterThanOrEqualTo(2);
    }

    @Test
    public void taskShouldHaveFormKey() {
        //given
        processInstanceRestTemplate.startProcess(processDefinitionIds.get(SIMPLE_PROCESS));

        //when
        ResponseEntity<PagedModel<CloudTask>> responseEntity = taskRestTemplate.getTasks();

        //then
        assertThat(responseEntity).isNotNull();
        Collection<CloudTask> tasks = responseEntity.getBody().getContent();
        assertThat(tasks).extracting(Task::getFormKey).contains("taskFormKey");
    }

    @Test
    public void shouldUpdateNameDescription() {
        //given
        ResponseEntity<CloudProcessInstance> processInstanceEntity = processInstanceRestTemplate.startProcess(
            processDefinitionIds.get(SIMPLE_PROCESS)
        );
        ResponseEntity<PagedModel<CloudTask>> responseEntity = processInstanceRestTemplate.getTasks(
            processInstanceEntity
        );
        assertThat(responseEntity).isNotNull();
        Collection<CloudTask> tasks = responseEntity.getBody().getContent();
        CloudTask task = tasks.iterator().next();
        taskRestTemplate.claim(task);

        UpdateTaskPayload updateTask = TaskPayloadBuilder.update()
            .withTaskId(task.getId())
            .withName("Updated name")
            .withDescription("Updated description")
            .build();

        //when
        taskRestTemplate.updateTask(updateTask);

        //then
        ResponseEntity<CloudTask> taskResponseEntity = taskRestTemplate.getTask(task.getId());

        assertThat(taskResponseEntity.getBody().getName()).isEqualTo("Updated name");
        assertThat(taskResponseEntity.getBody().getDescription()).isEqualTo("Updated description");

        //Check UpdateTaskPayload without taskId
        updateTask = TaskPayloadBuilder.update()
            .withName("New Updated name")
            .withDescription("New Updated description")
            .build();

        //when
        taskRestTemplate.updateTask(task.getId(), updateTask);

        //then
        taskResponseEntity = taskRestTemplate.getTask(task.getId());

        assertThat(taskResponseEntity.getBody().getName()).isEqualTo("New Updated name");
        assertThat(taskResponseEntity.getBody().getDescription()).isEqualTo("New Updated description");
    }

    @Test
    public void adminShouldUpdateNameDescription() {
        //given
        ResponseEntity<CloudProcessInstance> processInstanceEntity = processInstanceRestTemplate.startProcess(
            processDefinitionIds.get(SIMPLE_PROCESS)
        );
        ResponseEntity<PagedModel<CloudTask>> responseEntity = processInstanceRestTemplate.getTasks(
            processInstanceEntity
        );
        assertThat(responseEntity).isNotNull();
        Collection<CloudTask> tasks = responseEntity.getBody().getContent();
        CloudTask task = tasks.iterator().next();

        identityTokenProducer.withTestUser("testadmin");

        UpdateTaskPayload updateTask = TaskPayloadBuilder.update()
            .withTaskId(task.getId())
            .withName("Updated name")
            .withDescription("Updated description")
            .build();

        //when
        taskRestTemplate.adminUpdateTask(updateTask);

        //then
        //once admin/v1/tasks/{taskId} is available there will be no need to switch users
        identityTokenProducer.withTestUser("hruser");
        ResponseEntity<CloudTask> taskResponseEntity = taskRestTemplate.getTask(task.getId());

        assertThat(taskResponseEntity.getBody().getName()).isEqualTo("Updated name");
        assertThat(taskResponseEntity.getBody().getDescription()).isEqualTo("Updated description");

        //Check UpdateTaskPayload without taskId
        identityTokenProducer.withTestUser("testadmin");
        updateTask = TaskPayloadBuilder.update()
            .withName("New Updated name")
            .withDescription("New Updated description")
            .build();

        //when
        taskRestTemplate.adminUpdateTask(task.getId(), updateTask);

        //then
        identityTokenProducer.withTestUser("hruser");
        taskResponseEntity = taskRestTemplate.getTask(task.getId());

        assertThat(taskResponseEntity.getBody().getName()).isEqualTo("New Updated name");
        assertThat(taskResponseEntity.getBody().getDescription()).isEqualTo("New Updated description");
    }

    @Test
    public void shouldNotGetTasksWithoutPermission() {
        //given
        processInstanceRestTemplate.startProcess(processDefinitionIds.get(SIMPLE_PROCESS));
        processInstanceRestTemplate.startProcess(processDefinitionIds.get(SIMPLE_PROCESS));

        //SIMPLE_PROCESS not visible to testuser according to access-control.properties
        identityTokenProducer.withTestUser("testuser");

        //when
        ResponseEntity<PagedModel<CloudTask>> responseEntity = taskRestTemplate.getTasks();

        //then
        assertThat(responseEntity).isNotNull();
        Collection<CloudTask> tasks = responseEntity.getBody().getContent();
        assertThat(tasks.size()).isEqualTo(0);
    }

    @Test
    public void shouldNotSeeAdminTasks() {
        //given
        processInstanceRestTemplate.startProcess(processDefinitionIds.get(SIMPLE_PROCESS));
        processInstanceRestTemplate.startProcess(processDefinitionIds.get(SIMPLE_PROCESS));

        //when
        ResponseEntity<PagedModel<CloudTask>> responseEntity = taskRestTemplate.adminGetTasks();

        //then
        assertThat(responseEntity.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    public void adminShouldGetAvailableTasksAtAdminEndpoint() {
        //given
        processInstanceRestTemplate.startProcess(processDefinitionIds.get(SIMPLE_PROCESS));
        processInstanceRestTemplate.startProcess(processDefinitionIds.get(SIMPLE_PROCESS));

        identityTokenProducer.withTestUser("testadmin");

        //when
        ResponseEntity<PagedModel<CloudTask>> responseEntity = taskRestTemplate.adminGetTasks();

        //then
        assertThat(responseEntity).isNotNull();
        Collection<CloudTask> tasks = responseEntity.getBody().getContent();
        assertThat(tasks).extracting(Task::getName).contains("Perform action");
        assertThat(tasks.size()).isGreaterThanOrEqualTo(2);
    }

    @Test
    public void shouldGetTasksRelatedToTheGivenProcessInstance() {
        //given
        ResponseEntity<CloudProcessInstance> startProcessResponse = processInstanceRestTemplate.startProcess(
            processDefinitionIds.get(SIMPLE_PROCESS)
        );

        //when
        ResponseEntity<PagedModel<CloudTask>> tasksEntity = processInstanceRestTemplate.getTasks(startProcessResponse);

        //then
        assertThat(tasksEntity.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(tasksEntity.getBody().getContent()).extracting(Task::getName).containsExactly("Perform action");
    }

    @Test
    public void shouldGetSubTasks() {
        //given
        CloudTask parentTask = taskRestTemplate.createTask(
            TaskPayloadBuilder.create().withName("parent task").withDescription("This is my parent task").build()
        );

        CreateTaskPayload createSubTask = TaskPayloadBuilder.create()
            .withName("sub task")
            .withDescription("This is my sub-task")
            .withParentTaskId(parentTask.getId())
            .build();

        CloudTask subTask = taskRestTemplate.createTask(createSubTask);

        //when
        PagedModel<CloudTask> subTasks = taskRestTemplate.getSubTasks(parentTask);

        //then
        assertThat(subTasks.getContent()).extracting(CloudTask::getId).containsExactly(subTask.getId());
    }

    @Test
    public void should_createTaskWithDueDateUsingFormatWithMilliSeconds() {
        //given
        String dueDateAsString = "2020-06-22T15:26:50.936Z";

        Map<String, Object> payloadAsMap = new HashMap<>();
        payloadAsMap.put("payloadType", "CreateTaskPayload");
        payloadAsMap.put("name", "My task");
        payloadAsMap.put("dueDate", dueDateAsString);

        //when
        CloudTask createdTask = taskRestTemplate.createTask(payloadAsMap);

        //then
        assertThat(createdTask).isNotNull();
        assertThat(createdTask.getDueDate()).isEqualTo(dueDateAsString);
    }

    @Test
    public void shouldBeAbleToDeleteTask() {
        //given
        CloudTask standaloneTask = taskRestTemplate.createTask(
            TaskPayloadBuilder.create()
                .withName("parent task")
                .withDescription("This is my parent task")
                .withAssignee("hruser")
                .build()
        );
        //when
        ResponseEntity<CloudTask> delete = taskRestTemplate.delete(standaloneTask);

        //then
        assertThat(delete.getStatusCode().value()).isEqualTo(HttpStatus.OK.value());
    }

    @Test
    public void adminShouldBeAbleToDeleteTask() {
        //given
        CloudTask standaloneTask = taskRestTemplate.createTask(
            TaskPayloadBuilder.create().withName("parent task").withDescription("This is my parent task").build()
        );
        //when
        identityTokenProducer.withTestUser("testadmin");
        ResponseEntity<CloudTask> delete = taskRestTemplate.adminDelete(standaloneTask);

        //then
        assertThat(delete.getStatusCode().value()).isEqualTo(HttpStatus.OK.value());
    }

    @Test
    public void shouldGetTaskById() {
        //given
        ResponseEntity<CloudProcessInstance> processInstanceEntity = processInstanceRestTemplate.startProcess(
            processDefinitionIds.get(SIMPLE_PROCESS)
        );
        Task task = processInstanceRestTemplate.getTasks(processInstanceEntity).getBody().iterator().next();

        //when
        ResponseEntity<CloudTask> responseEntity = taskRestTemplate.getTask(task.getId());

        //then
        assertThat(responseEntity).isNotNull();
        assertThat(responseEntity.getBody().getId()).isEqualTo(task.getId());
    }

    @Test
    public void adminShouldGetTaskById() {
        //given
        ResponseEntity<CloudProcessInstance> processInstanceEntity = processInstanceRestTemplate.startProcess(
            processDefinitionIds.get(SIMPLE_PROCESS)
        );
        Task task = processInstanceRestTemplate.getTasks(processInstanceEntity).getBody().iterator().next();

        //when
        identityTokenProducer.withTestUser("testadmin");
        ResponseEntity<CloudTask> responseEntity = taskRestTemplate.adminGetTask(task.getId());

        //then
        assertThat(responseEntity).isNotNull();
        assertThat(responseEntity.getBody()).isEqualToComparingFieldByField(task);
    }

    @Test
    public void claimTaskShouldSetAssignee() {
        //given
        ResponseEntity<CloudProcessInstance> processInstanceEntity = processInstanceRestTemplate.startProcess(
            processDefinitionIds.get(SIMPLE_PROCESS)
        );
        Task task = processInstanceRestTemplate.getTasks(processInstanceEntity).getBody().iterator().next();

        //when
        ResponseEntity<CloudTask> responseEntity = taskRestTemplate.claim(task);

        //then
        assertThat(responseEntity).isNotNull();
        assertThat(responseEntity.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(responseEntity.getBody().getAssignee()).isEqualTo(identityTokenProducer.getTestUser());
    }

    @Test
    public void releaseTaskShouldSetAssigneeBackToNull() {
        //given
        ResponseEntity<CloudProcessInstance> processInstanceEntity = processInstanceRestTemplate.startProcess(
            processDefinitionIds.get(SIMPLE_PROCESS)
        );
        Task task = processInstanceRestTemplate.getTasks(processInstanceEntity).getBody().iterator().next();

        taskRestTemplate.claim(task);

        //when
        ResponseEntity<CloudTask> responseEntity = taskRestTemplate.release(task.getId());

        //then
        assertThat(responseEntity).isNotNull();
        assertThat(responseEntity.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(responseEntity.getBody().getAssignee()).isNull();
    }

    @Test
    public void shouldCompleteATask() {
        //given
        ResponseEntity<CloudProcessInstance> processInstanceEntity = processInstanceRestTemplate.startProcess(
            processDefinitionIds.get(SIMPLE_PROCESS)
        );
        Task task = processInstanceRestTemplate.getTasks(processInstanceEntity).getBody().iterator().next();
        taskRestTemplate.claim(task);

        //when
        ResponseEntity<CloudTask> responseEntity = taskRestTemplate.complete(task);

        //then
        assertThat(responseEntity.getStatusCode().value()).isEqualTo(HttpStatus.OK.value());
    }

    @Test
    public void adminShouldCompleteATask() {
        //given
        ResponseEntity<CloudProcessInstance> processInstanceEntity = processInstanceRestTemplate.startProcess(
            processDefinitionIds.get(SIMPLE_PROCESS)
        );
        Task task = processInstanceRestTemplate.getTasks(processInstanceEntity).getBody().iterator().next();

        //when
        identityTokenProducer.withTestUser("testadmin");
        ResponseEntity<CloudTask> responseEntity = taskRestTemplate.adminComplete(task);

        //then
        assertThat(responseEntity.getStatusCode().value()).isEqualTo(HttpStatus.OK.value());
    }

    @Test
    public void shouldCompleteATaskPassingInputVariables() {
        //given
        ResponseEntity<CloudProcessInstance> processInstanceEntity = processInstanceRestTemplate.startProcess(
            processDefinitionIds.get(SIMPLE_PROCESS)
        );
        Task task = processInstanceRestTemplate.getTasks(processInstanceEntity).getBody().iterator().next();
        taskRestTemplate.claim(task);

        CompleteTaskPayload completeTaskPayload = TaskPayloadBuilder.complete()
            .withTaskId(task.getId())
            .withVariables(Collections.singletonMap("myVar", "any"))
            .build();

        //when
        ResponseEntity<CloudTask> responseEntity = taskRestTemplate.complete(task, completeTaskPayload);

        //then
        assertThat(responseEntity.getStatusCode().value()).isEqualTo(HttpStatus.OK.value());
    }

    @Test
    public void adminShouldAssignUser() {
        //given
        ResponseEntity<CloudProcessInstance> processInstanceEntity = processInstanceRestTemplate.startProcess(
            processDefinitionIds.get(SIMPLE_PROCESS)
        );
        String taskId = processInstanceRestTemplate.getTasks(processInstanceEntity).getBody().iterator().next().getId();

        //when
        identityTokenProducer.withTestUser("testadmin");
        ResponseEntity<CloudTask> responseEntity = taskRestTemplate.adminGetTask(taskId);
        assertThat(responseEntity).isNotNull();

        //then
        Task task = responseEntity.getBody();
        assertThat(task.getAssignee()).isNull();

        //when
        identityTokenProducer.withTestUser("testadmin");
        AssignTaskPayload assignTaskPayload = TaskPayloadBuilder.assign()
            .withTaskId(task.getId())
            .withAssignee("hruser")
            .build();

        ResponseEntity<CloudTask> assignResponseEntity = taskRestTemplate.adminAssignTask(assignTaskPayload);

        //then
        assertThat(assignResponseEntity).isNotNull();
        assertThat(assignResponseEntity.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(assignResponseEntity.getBody().getAssignee()).isEqualTo("hruser");
    }

    @Test
    public void assignmentRequestsShouldPublishReasonAndActorForQueryHistory() {
        ResponseEntity<CloudProcessInstance> processInstanceEntity = processInstanceRestTemplate.startProcess(
            processDefinitionIds.get(SIMPLE_PROCESS)
        );
        String taskId = processInstanceRestTemplate
            .getTasks(processInstanceEntity)
            .getBody()
            .getContent()
            .iterator()
            .next()
            .getId();
        assignmentHistoryTaskId = taskId;
        identityTokenProducer.withTestUser("testadmin");
        outputDestination.clear();

        AssignTaskWithReasonPayload firstAssignment = new AssignTaskWithReasonPayload();
        firstAssignment.setTaskId(taskId);
        firstAssignment.setAssignee("assignment-history-user-1");
        firstAssignment.setReason("Initial assignment");
        assertThat(taskRestTemplate.adminAssignTask(firstAssignment).getStatusCode()).isEqualTo(HttpStatus.OK);

        AssignTaskWithReasonPayload unchangedAssignment = new AssignTaskWithReasonPayload();
        unchangedAssignment.setTaskId(taskId);
        unchangedAssignment.setAssignee("assignment-history-user-1");
        unchangedAssignment.setReason("No change");
        assertThat(taskRestTemplate.adminAssignTask(unchangedAssignment).getStatusCode()).isEqualTo(HttpStatus.OK);

        AssignTaskWithReasonPayload reassignment = new AssignTaskWithReasonPayload();
        reassignment.setTaskId(taskId);
        reassignment.setAssignee("assignment-history-user-2");
        reassignment.setReason("Reassigned work");
        assertThat(taskRestTemplate.adminAssignTask(reassignment).getStatusCode()).isEqualTo(HttpStatus.OK);

        List<CloudTaskAssignedEvent> events = new ArrayList<>();
        Message<byte[]> message;
        while ((message = outputDestination.receive(1000, "engineEvents")) != null) {
            for (CloudRuntimeEvent<?, ?> event : objectMapper.readValue(
                message.getPayload(),
                CloudRuntimeEvent[].class
            )) {
                if (event instanceof CloudTaskAssignedEvent assigned && taskId.equals(assigned.getEntity().getId())) {
                    events.add(assigned);
                }
            }
        }

        assertThat(events)
            .extracting(
                CloudTaskAssignedEvent::getAssignmentAction,
                event -> event.getEntity().getAssignee(),
                CloudTaskAssignedEvent::getReason
            )
            .containsExactly(
                tuple("ASSIGNED", "assignment-history-user-1", "Initial assignment"),
                tuple("ASSIGNED", "assignment-history-user-2", "Reassigned work")
            );
        assertThat(events)
            .extracting(CloudTaskAssignedEvent::getActor)
            .doesNotContainNull()
            .doesNotContain("service_user")
            .containsOnly(events.getFirst().getActor());
        assertThat(events).extracting(CloudTaskAssignedEvent::getActorUsername).containsOnly("testadmin");
    }

    @Test
    public void adminShouldBulkAssignTasksAndReportResultPerTask() {
        //given
        String firstTaskId = startSimpleProcessAndGetTask().getId();
        String secondTaskId = startSimpleProcessAndGetTask().getId();
        CloudTask completedTask = startSimpleProcessAndGetTask();
        identityTokenProducer.withTestUser("testadmin");
        taskRestTemplate.adminComplete(completedTask);
        outputDestination.clear();

        AssignTasksWithReasonPayload bulkAssignment = new AssignTasksWithReasonPayload();
        bulkAssignment.setTaskIds(List.of(firstTaskId, completedTask.getId(), "unknown-id", secondTaskId, firstTaskId));
        bulkAssignment.setAssignee("hruser");
        bulkAssignment.setReason("Team workload change");

        //when
        ResponseEntity<JsonNode> responseEntity = taskRestTemplate.adminBulkAssignTasks(bulkAssignment);

        //then
        assertThat(responseEntity.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(
            responseEntity
                .getBody()
                .at("/list/entries")
                .valueStream()
                .map(entry -> entry.get("entry"))
        )
            .extracting(
                entry -> entry.get("taskId").asString(),
                entry -> entry.get("status").asString(),
                entry -> entry.at("/task/assignee").asString(null),
                entry -> entry.at("/error/code").asInt(0)
            )
            .containsExactly(
                tuple(firstTaskId, "SUCCESS", "hruser", 0),
                tuple(completedTask.getId(), "FAILED", null, 404),
                tuple("unknown-id", "FAILED", null, 404),
                tuple(secondTaskId, "SUCCESS", "hruser", 0)
            );
        assertThat(taskRestTemplate.adminGetTask(firstTaskId).getBody().getAssignee()).isEqualTo("hruser");
        assertThat(taskRestTemplate.adminGetTask(secondTaskId).getBody().getAssignee()).isEqualTo("hruser");

        List<CloudTaskAssignedEvent> events = new ArrayList<>();
        Message<byte[]> message;
        while ((message = outputDestination.receive(1000, "engineEvents")) != null) {
            for (CloudRuntimeEvent<?, ?> event : objectMapper.readValue(
                message.getPayload(),
                CloudRuntimeEvent[].class
            )) {
                if (event instanceof CloudTaskAssignedEvent assigned) {
                    events.add(assigned);
                }
            }
        }
        assertThat(events)
            .extracting(event -> event.getEntity().getId(), CloudTaskAssignedEvent::getReason)
            .containsExactlyInAnyOrder(
                tuple(firstTaskId, "Team workload change"),
                tuple(secondTaskId, "Team workload change")
            );
    }

    @Test
    public void adminShouldBulkAssignALargeBatchAndReportEveryTaskInOrder() {
        //given
        List<ResponseEntity<CloudProcessInstance>> processInstances = new ArrayList<>();
        List<String> taskIds = new ArrayList<>();
        for (int index = 0; index < 150; index++) {
            ResponseEntity<CloudProcessInstance> processInstance = processInstanceRestTemplate.startProcess(
                processDefinitionIds.get(SIMPLE_PROCESS)
            );
            processInstances.add(processInstance);
            taskIds.add(processInstanceRestTemplate.getTasks(processInstance).getBody().iterator().next().getId());
        }
        identityTokenProducer.withTestUser("testadmin");
        outputDestination.clear();

        AssignTasksWithReasonPayload bulkAssignment = new AssignTasksWithReasonPayload();
        bulkAssignment.setTaskIds(taskIds);
        bulkAssignment.setAssignee("hruser");
        bulkAssignment.setReason("Team workload change");

        //when
        ResponseEntity<JsonNode> responseEntity = taskRestTemplate.adminBulkAssignTasks(bulkAssignment);

        //then
        assertThat(responseEntity.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(
            responseEntity
                .getBody()
                .at("/list/entries")
                .valueStream()
                .map(entry -> entry.get("entry"))
        )
            .extracting(
                entry -> entry.get("taskId").asString(),
                entry -> entry.get("status").asString(),
                entry -> entry.at("/task/assignee").asString(null)
            )
            .containsExactlyElementsOf(
                taskIds
                    .stream()
                    .map(taskId -> tuple(taskId, "SUCCESS", "hruser"))
                    .toList()
            );

        List<CloudTaskAssignedEvent> events = new ArrayList<>();
        Message<byte[]> message;
        while ((message = outputDestination.receive(1000, "engineEvents")) != null) {
            for (CloudRuntimeEvent<?, ?> event : objectMapper.readValue(
                message.getPayload(),
                CloudRuntimeEvent[].class
            )) {
                if (event instanceof CloudTaskAssignedEvent assigned) {
                    events.add(assigned);
                }
            }
        }
        assertThat(events)
            .extracting(event -> event.getEntity().getId())
            .containsExactlyElementsOf(taskIds);
        assertThat(events).extracting(CloudTaskAssignedEvent::getReason).containsOnly("Team workload change");
        assertThat(events)
            .extracting(CloudTaskAssignedEvent::getReassignmentId)
            .doesNotContainNull()
            .containsOnly(events.getFirst().getReassignmentId());

        processInstances.forEach(processInstanceRestTemplate::adminDelete);
    }

    @Test
    public void shouldAddUserCandidateAndClaimTaskAnotherUser() {
        //given
        ResponseEntity<CloudProcessInstance> processInstanceEntity = processInstanceRestTemplate.startProcess(
            processDefinitionIds.get(SIMPLE_PROCESS)
        );
        Task task = processInstanceRestTemplate.getTasks(processInstanceEntity).getBody().iterator().next();

        //then check that we have one candidate
        ResponseEntity<CollectionModel<EntityModel<CandidateUser>>> userCandidates = taskRestTemplate.getUserCandidates(
            task.getId()
        );
        assertThat(userCandidates).isNotNull();
        assertThat(userCandidates.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(userCandidates.getBody().getContent().size()).isEqualTo(1);
        assertThat(
            userCandidates.getBody().getContent().stream().map(EntityModel::getContent).map(CandidateUser::getUser)
        ).containsExactly("hruser");
        taskRestTemplate.claim(task);

        //when
        CandidateUsersPayload candidateusers = TaskPayloadBuilder.addCandidateUsers()
            .withTaskId(task.getId())
            .withCandidateUser("testuser")
            .build();
        ResponseEntity<Void> responseEntity = taskRestTemplate.addUserCandidates(candidateusers);

        //then
        assertThat(responseEntity).isNotNull();
        assertThat(responseEntity.getStatusCode()).isEqualTo(HttpStatus.OK);

        userCandidates = taskRestTemplate.getUserCandidates(task.getId());
        //then
        assertThat(responseEntity).isNotNull();
        assertThat(responseEntity.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(userCandidates.getBody().getContent().size()).isEqualTo(2);
        assertThat(
            userCandidates.getBody().getContent().stream().map(EntityModel::getContent).map(CandidateUser::getUser)
        ).containsExactly("hruser", "testuser");

        //when
        taskRestTemplate.release(task);

        //Claim task by another user
        identityTokenProducer.withTestUser("testuser");
        ResponseEntity<CloudTask> responseTask = taskRestTemplate.claim(task);

        //then
        assertThat(responseTask).isNotNull();
        assertThat(responseTask.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(responseTask.getBody().getAssignee()).isEqualTo("testuser");
    }

    @Test
    public void shouldAddDeleteUserCandidate() {
        //given
        ResponseEntity<CloudProcessInstance> processInstanceEntity = processInstanceRestTemplate.startProcess(
            processDefinitionIds.get(SIMPLE_PROCESS)
        );
        Task task = processInstanceRestTemplate.getTasks(processInstanceEntity).getBody().iterator().next();

        //then check that we have one candidate
        ResponseEntity<CollectionModel<EntityModel<CandidateUser>>> userCandidates = taskRestTemplate.getUserCandidates(
            task.getId()
        );
        assertThat(userCandidates).isNotNull();
        assertThat(userCandidates.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(userCandidates.getBody().getContent().size()).isEqualTo(1);
        assertThat(
            userCandidates.getBody().getContent().stream().map(EntityModel::getContent).map(CandidateUser::getUser)
        ).containsExactly("hruser");

        taskRestTemplate.claim(task);

        //when
        CandidateUsersPayload candidateusers = TaskPayloadBuilder.addCandidateUsers()
            .withTaskId(task.getId())
            .withCandidateUser("testuser")
            .build();
        ResponseEntity<Void> responseEntity = taskRestTemplate.addUserCandidates(candidateusers);

        //then
        assertThat(responseEntity).isNotNull();
        assertThat(responseEntity.getStatusCode()).isEqualTo(HttpStatus.OK);

        userCandidates = taskRestTemplate.getUserCandidates(task.getId());

        //then
        assertThat(responseEntity).isNotNull();
        assertThat(responseEntity.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(userCandidates.getBody().getContent().size()).isEqualTo(2);
        assertThat(
            userCandidates.getBody().getContent().stream().map(EntityModel::getContent).map(CandidateUser::getUser)
        ).containsExactly("hruser", "testuser");

        candidateusers = TaskPayloadBuilder.addCandidateUsers()
            .withTaskId(task.getId())
            .withCandidateUser("testuser")
            .build();
        responseEntity = taskRestTemplate.deleteUserCandidates(candidateusers);

        //then
        assertThat(responseEntity).isNotNull();
        assertThat(responseEntity.getStatusCode()).isEqualTo(HttpStatus.OK);

        userCandidates = taskRestTemplate.getUserCandidates(task.getId());
        //then
        assertThat(responseEntity).isNotNull();
        assertThat(responseEntity.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(userCandidates.getBody().getContent().size()).isEqualTo(1);
        assertThat(
            userCandidates.getBody().getContent().stream().map(EntityModel::getContent).map(CandidateUser::getUser)
        ).containsExactly("hruser");
    }

    @Test
    public void shouldDeleteAddGroupCandidate() {
        //given
        ResponseEntity<CloudProcessInstance> processInstanceEntity = processInstanceRestTemplate.startProcess(
            processDefinitionIds.get(SIMPLE_PROCESS)
        );
        Task task = processInstanceRestTemplate.getTasks(processInstanceEntity).getBody().iterator().next();

        //then check that we have no group candidate
        ResponseEntity<CollectionModel<EntityModel<CandidateGroup>>> groupCandidates =
            taskRestTemplate.getGroupCandidates(task.getId());
        assertThat(groupCandidates).isNotNull();
        assertThat(groupCandidates.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(groupCandidates.getBody().getContent().size()).isEqualTo(1);
        assertThat(
            groupCandidates.getBody().getContent().stream().map(EntityModel::getContent).map(CandidateGroup::getGroup)
        ).containsExactly("hr");

        taskRestTemplate.claim(task);

        //when
        CandidateGroupsPayload candidategroups = TaskPayloadBuilder.deleteCandidateGroups()
            .withTaskId(task.getId())
            .withCandidateGroup("hr")
            .build();
        ResponseEntity<Void> responseEntity = taskRestTemplate.deleteGroupCandidates(candidategroups);

        //then
        groupCandidates = taskRestTemplate.getGroupCandidates(task.getId());
        assertThat(responseEntity).isNotNull();
        assertThat(responseEntity.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(groupCandidates.getBody().getContent().size()).isEqualTo(0);

        //when
        candidategroups = TaskPayloadBuilder.addCandidateGroups()
            .withTaskId(task.getId())
            .withCandidateGroup("hr")
            .build();

        responseEntity = taskRestTemplate.addGroupCandidates(candidategroups);

        //then
        groupCandidates = taskRestTemplate.getGroupCandidates(task.getId());
        assertThat(responseEntity).isNotNull();
        assertThat(responseEntity.getStatusCode()).isEqualTo(HttpStatus.OK);

        assertThat(groupCandidates.getBody().getContent().size()).isEqualTo(1);
        assertThat(
            groupCandidates.getBody().getContent().stream().map(EntityModel::getContent).map(CandidateGroup::getGroup)
        ).containsExactly("hr");
    }

    @Test
    public void shouldSaveATask() throws Exception {
        //given
        ResponseEntity<CloudProcessInstance> processInstanceEntity = processInstanceRestTemplate.startProcess(
            processDefinitionIds.get(SIMPLE_PROCESS)
        );
        Task task = processInstanceRestTemplate.getTasks(processInstanceEntity).getBody().iterator().next();
        taskRestTemplate.claim(task);

        Map<String, Object> variables = new HashMap<>();
        Date date = new Date();

        variables.put("variableInt", 2);
        variables.put("variableStr", "new value");
        variables.put("variableBool", false);
        variables.put("variableDateTime", variablesUtil.getDateTimeFormattedString(date));
        variables.put("variableDate", variablesUtil.getDateFormattedString(date));

        SaveTaskPayload saveTaskPayload = TaskPayloadBuilder.save()
            .withTaskId(task.getId())
            .withVariables(variables)
            .build();
        //when
        ResponseEntity<Void> responseEntity = taskRestTemplate.save(task, saveTaskPayload);

        //then
        assertThat(responseEntity.getStatusCode().value()).isEqualTo(HttpStatus.OK.value());

        // when
        ResponseEntity<CollectionModel<CloudVariableInstance>> variablesResponse = taskRestTemplate.getVariables(
            task.getId()
        );

        // then
        assertThat(variablesResponse).isNotNull();
        assertThat(variablesResponse.getBody().getContent())
            .extracting(CloudVariableInstance::getName, CloudVariableInstance::getType, CloudVariableInstance::getValue)
            .containsExactlyInAnyOrder(
                tuple("variableInt", "integer", 2),
                tuple("variableStr", "string", "new value"),
                tuple("variableBool", "boolean", false),
                tuple("variableDateTime", "date", variablesUtil.getExpectedDateTimeFormattedString(date)),
                tuple("variableDate", "date", variablesUtil.getExpectedDateFormattedString(date))
            );
        // cleanup
        processInstanceRestTemplate.delete(processInstanceEntity);
    }

    @Test
    public void shouldNotSaveATaskWithEmptyPayload() {
        //given
        ResponseEntity<CloudProcessInstance> processInstanceEntity = processInstanceRestTemplate.startProcess(
            processDefinitionIds.get(SIMPLE_PROCESS)
        );
        Task task = processInstanceRestTemplate.getTasks(processInstanceEntity).getBody().iterator().next();
        taskRestTemplate.claim(task);

        SaveTaskPayload saveTaskPayload = null;

        //when
        ResponseEntity<Void> responseEntity = taskRestTemplate.save(task, saveTaskPayload);

        //then
        assertThat(responseEntity.getStatusCode().value()).isEqualTo(HttpStatus.BAD_REQUEST.value());

        // cleanup
        processInstanceRestTemplate.delete(processInstanceEntity);
    }

    @Test
    public void userShouldAssignCandidate() {
        //given
        CloudTask standaloneTask = taskRestTemplate.createTask(
            TaskPayloadBuilder.create().withName("task").withCandidateUsers(Arrays.asList("hruser", "testuser")).build()
        );
        taskRestTemplate.claim(standaloneTask);

        //when
        AssignTaskPayload assignTaskPayload = TaskPayloadBuilder.assign()
            .withTaskId(standaloneTask.getId())
            .withAssignee("testuser")
            .build();

        ResponseEntity<CloudTask> assignResponseEntity = taskRestTemplate.userAssignTask(assignTaskPayload);

        //then
        assertThat(assignResponseEntity).isNotNull();
        assertThat(assignResponseEntity.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(assignResponseEntity.getBody().getAssignee()).isEqualTo("testuser");
    }

    @Test
    public void shouldPersistNullVariables() {
        //given
        ResponseEntity<CloudProcessInstance> startProcessResponse = processInstanceRestTemplate.startProcess(
            processDefinitionIds.get(SIMPLE_PROCESS)
        );

        processInstanceRestTemplate.setVariables(
            startProcessResponse.getBody().getId(),
            Collections.singletonMap("numbertest", null)
        );

        //when
        ResponseEntity<CollectionModel<CloudVariableInstance>> variablesResponse =
            processInstanceRestTemplate.getVariables(startProcessResponse);
        Optional<CloudVariableInstance> optionalVariableInstance = this.getVariableInstance(
            "numbertest",
            variablesResponse.getBody()
        );

        //then
        assertThat(optionalVariableInstance).isPresent();
        CloudVariableInstance cloudVariableInstance = optionalVariableInstance.get();
        assertThat(cloudVariableInstance).isNotNull();
        Object value = cloudVariableInstance.getValue();
        assertThat(value).isNull();
    }

    @Test
    public void shouldPersistNullVariablesWhenStartingProcess() {
        //given
        ResponseEntity<CloudProcessInstance> startProcessResponse = processInstanceRestTemplate.startProcess(
            processDefinitionIds.get(SIMPLE_PROCESS),
            Collections.singletonMap("numbertest", null)
        );

        //when
        ResponseEntity<CollectionModel<CloudVariableInstance>> variablesResponse =
            processInstanceRestTemplate.getVariables(startProcessResponse);
        Optional<CloudVariableInstance> optionalVariableInstance = this.getVariableInstance(
            "numbertest",
            variablesResponse.getBody()
        );

        //then
        assertThat(optionalVariableInstance).isPresent();
        CloudVariableInstance cloudVariableInstance = optionalVariableInstance.get();
        assertThat(cloudVariableInstance).isNotNull();
        Object value = cloudVariableInstance.getValue();
        assertThat(value).isNull();
    }

    @Test
    public void shouldPersistNullVariablesWhenSavingTask() {
        //given
        ResponseEntity<CloudProcessInstance> startProcessResponse = processInstanceRestTemplate.startProcess(
            processDefinitionIds.get(SIMPLE_PROCESS)
        );
        CloudTask task = processInstanceRestTemplate.getTasks(startProcessResponse).getBody().iterator().next();
        String taskId = task.getId();
        taskRestTemplate.claim(task);
        taskRestTemplate.save(task, new SaveTaskPayload(taskId, Collections.singletonMap("numbertest", null)));

        //when
        ResponseEntity<CollectionModel<CloudVariableInstance>> variablesResponse = taskRestTemplate.getVariables(
            taskId
        );
        Optional<CloudVariableInstance> optionalVariableInstance = this.getVariableInstance(
            "numbertest",
            variablesResponse.getBody()
        );

        //then
        assertThat(optionalVariableInstance).isPresent();
        CloudVariableInstance cloudVariableInstance = optionalVariableInstance.get();
        assertThat(cloudVariableInstance).isNotNull();
        Object value = cloudVariableInstance.getValue();
        assertThat(value).isNull();
    }

    private CloudTask startSimpleProcessAndGetTask() {
        ResponseEntity<CloudProcessInstance> processInstanceEntity = processInstanceRestTemplate.startProcess(
            processDefinitionIds.get(SIMPLE_PROCESS)
        );
        return processInstanceRestTemplate.getTasks(processInstanceEntity).getBody().iterator().next();
    }

    private Optional<CloudVariableInstance> getVariableInstance(
        String name,
        CollectionModel<CloudVariableInstance> variables
    ) {
        return variables
            .getContent()
            .stream()
            .filter(v -> v.getName().equals(name))
            .findAny();
    }
}
