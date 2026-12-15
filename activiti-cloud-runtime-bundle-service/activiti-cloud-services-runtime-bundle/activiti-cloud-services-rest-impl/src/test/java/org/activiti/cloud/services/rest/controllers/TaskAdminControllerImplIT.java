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
package org.activiti.cloud.services.rest.controllers;

import static org.activiti.cloud.services.rest.controllers.PageConverterTestUtils.setupPageConverterStub;
import static org.activiti.cloud.services.rest.controllers.TaskSamples.buildDefaultAssignedTask;
import static org.activiti.cloud.services.rest.controllers.TaskSamples.buildTask;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.activiti.api.process.runtime.ProcessAdminRuntime;
import org.activiti.api.runtime.shared.query.Page;
import org.activiti.api.runtime.shared.security.PrincipalIdentityProvider;
import org.activiti.api.runtime.shared.security.SecurityContextPrincipalProvider;
import org.activiti.api.task.model.Task;
import org.activiti.api.task.model.builders.TaskPayloadBuilder;
import org.activiti.api.task.model.payloads.AssignTaskPayload;
import org.activiti.api.task.model.payloads.AssignTasksPayload;
import org.activiti.api.task.model.payloads.UpdateTaskPayload;
import org.activiti.api.task.model.results.TaskAssignmentResult;
import org.activiti.api.task.runtime.TaskAdminRuntime;
import org.activiti.cloud.alfresco.config.AlfrescoWebAutoConfiguration;
import org.activiti.cloud.services.core.pageable.SpringPageConverter;
import org.activiti.cloud.services.events.ProcessEngineChannels;
import org.activiti.cloud.services.events.assignment.TaskAssignmentHistoryContext;
import org.activiti.cloud.services.events.configuration.CloudEventsAutoConfiguration;
import org.activiti.cloud.services.events.configuration.ProcessEngineChannelsConfiguration;
import org.activiti.cloud.services.events.configuration.RuntimeBundleProperties;
import org.activiti.cloud.services.events.listeners.CloudProcessDeployedProducer;
import org.activiti.cloud.services.rest.api.payload.AssignTaskWithReasonPayload;
import org.activiti.cloud.services.rest.api.payload.AssignTasksWithReasonPayload;
import org.activiti.cloud.services.rest.api.payload.AssignmentReasonPayload;
import org.activiti.cloud.services.rest.conf.ServicesRestWebMvcAutoConfiguration;
import org.activiti.cloud.services.rest.config.StreamConfig;
import org.activiti.common.util.conf.ActivitiCoreCommonUtilAutoConfiguration;
import org.activiti.engine.ManagementService;
import org.activiti.engine.RepositoryService;
import org.activiti.engine.RuntimeService;
import org.activiti.runtime.api.query.impl.PageImpl;
import org.activiti.spring.process.conf.ProcessExtensionsAutoConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.cache.autoconfigure.CacheAutoConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.web.config.EnableSpringDataWebSupport;
import org.springframework.hateoas.MediaTypes;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.ObjectMapper;

@WebMvcTest(TaskAdminControllerImpl.class)
@EnableSpringDataWebSupport
@AutoConfigureMockMvc
@Import({
    RuntimeBundleProperties.class,
    CloudEventsAutoConfiguration.class,
    ProcessEngineChannelsConfiguration.class,
    TaskSamples.class,
    ActivitiCoreCommonUtilAutoConfiguration.class,
    ProcessExtensionsAutoConfiguration.class,
    ServicesRestWebMvcAutoConfiguration.class,
    AlfrescoWebAutoConfiguration.class,
    StreamConfig.class,
    CacheAutoConfiguration.class,
})
class TaskAdminControllerImplIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper mapper;

    @MockitoBean
    private TaskAdminRuntime taskAdminRuntime;

    @MockitoBean
    private RepositoryService repositoryService;

    @MockitoBean
    private SpringPageConverter pageConverter;

    @Autowired
    private ProcessEngineChannels processEngineChannels;

    @MockitoBean
    private CloudProcessDeployedProducer processDeployedProducer;

    @MockitoBean
    private SecurityContextPrincipalProvider securityContextPrincipalProvider;

    @MockitoBean
    private RuntimeService runtimeService;

    @MockitoBean
    private PrincipalIdentityProvider principalIdentityProvider;

    @MockitoBean
    private ProcessAdminRuntime processAdminRuntime;

    @MockitoBean
    private ManagementService managementService;

    @BeforeEach
    void setUp() {
        assertThat(pageConverter).isNotNull();
        assertThat(processEngineChannels).isNotNull();
        assertThat(processDeployedProducer).isNotNull();

        setupPageConverterStub(pageConverter);
    }

    @Test
    void getTasks() throws Exception {
        List<Task> taskList = Collections.singletonList(buildDefaultAssignedTask());
        Page<Task> tasks = new PageImpl<>(taskList, taskList.size());
        when(taskAdminRuntime.tasks(any())).thenReturn(tasks);

        this.mockMvc
            .perform(get("/admin/v1/tasks?page=0&size=10").accept(MediaTypes.HAL_JSON_VALUE))
            .andExpect(status().isOk());
    }

    @Test
    void getTasksShouldUseAlfrescoGuidelineWhenMediaTypeIsApplicationJson() throws Exception {
        List<Task> taskList = Collections.singletonList(buildDefaultAssignedTask());
        Page<Task> taskPage = new PageImpl<>(taskList, taskList.size());
        when(taskAdminRuntime.tasks(any())).thenReturn(taskPage);

        this.mockMvc
            .perform(get("/admin/v1/tasks?skipCount=10&maxItems=10").accept(MediaType.APPLICATION_JSON))
            .andExpect(status().isOk());
    }

    @Test
    void deleteTask() throws Exception {
        given(taskAdminRuntime.delete(any())).willReturn(buildDefaultAssignedTask());
        this.mockMvc.perform(delete("/admin/v1/tasks/{taskId}", 1)).andExpect(status().isOk());
    }

    @Test
    void updateTask() throws Exception {
        given(taskAdminRuntime.update(any())).willReturn(buildDefaultAssignedTask());
        UpdateTaskPayload updateTaskCmd = TaskPayloadBuilder.update()
            .withTaskId("1")
            .withName("update-task")
            .withDescription("update-description")
            .build();

        this.mockMvc
            .perform(
                put("/admin/v1/tasks/{taskId}", 1)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(mapper.writeValueAsString(updateTaskCmd))
            )
            .andExpect(status().isOk());
    }

    @Test
    void completeTask() throws Exception {
        given(taskAdminRuntime.complete(any())).willReturn(buildDefaultAssignedTask());
        this.mockMvc.perform(post("/admin/v1/tasks/{taskId}/complete", 1)).andExpect(status().isOk());
    }

    @Test
    void releaseTask() throws Exception {
        given(taskAdminRuntime.release(any())).willReturn(buildTask("my task", Task.TaskStatus.CREATED));
        this.mockMvc.perform(post("/admin/v1/tasks/{taskId}/release", 1)).andExpect(status().isOk());
    }

    @Test
    void releaseTaskWithReason() throws Exception {
        given(taskAdminRuntime.release(any())).willReturn(buildTask("my task", Task.TaskStatus.CREATED));
        AssignmentReasonPayload assignmentReasonPayload = new AssignmentReasonPayload();
        assignmentReasonPayload.setReason("Work is complete");

        this.mockMvc
            .perform(
                post("/admin/v1/tasks/{taskId}/release", 1)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(mapper.writeValueAsString(assignmentReasonPayload))
            )
            .andExpect(status().isOk());
    }

    @Test
    void assignTask() throws Exception {
        given(taskAdminRuntime.assign(any())).willReturn(buildDefaultAssignedTask());
        AssignTaskPayload assignTaskCmd = TaskPayloadBuilder.assign().withTaskId("1").withAssignee("assignee").build();

        this.mockMvc
            .perform(
                post("/admin/v1/tasks/{taskId}/assign", 1)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(mapper.writeValueAsString(assignTaskCmd))
            )
            .andExpect(status().isOk());
    }

    @Test
    void assignTaskWithReason() throws Exception {
        given(taskAdminRuntime.assign(any())).willReturn(buildDefaultAssignedTask());
        AssignTaskWithReasonPayload assignTaskCmd = new AssignTaskWithReasonPayload();
        assignTaskCmd.setTaskId("1");
        assignTaskCmd.setAssignee("assignee");
        assignTaskCmd.setReason("Reassigning work");

        this.mockMvc
            .perform(
                post("/admin/v1/tasks/{taskId}/assign", 1)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(mapper.writeValueAsString(assignTaskCmd))
            )
            .andExpect(status().isOk());
    }

    @Test
    void assignMultipleTasks() throws Exception {
        given(taskAdminRuntime.assignMultiple(any())).willReturn(new PageImpl(List.of(buildDefaultAssignedTask()), 1));
        AssignTasksPayload assignTasksCmd = TaskPayloadBuilder.assignMultiple()
            .withTaskId("1")
            .withAssignee("assignee")
            .build();

        this.mockMvc
            .perform(
                post("/admin/v1/tasks/assign")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(mapper.writeValueAsString(assignTasksCmd))
            )
            .andExpect(status().isOk());
    }

    @Test
    void assignMultipleTasksWithReason() throws Exception {
        given(taskAdminRuntime.assignMultiple(any())).willReturn(new PageImpl(List.of(buildDefaultAssignedTask()), 1));
        AssignTasksWithReasonPayload assignTasksCmd = new AssignTasksWithReasonPayload();
        assignTasksCmd.setTaskIds(List.of("1"));
        assignTasksCmd.setAssignee("assignee");
        assignTasksCmd.setReason("Team workload change");

        this.mockMvc
            .perform(
                post("/admin/v1/tasks/assign")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(mapper.writeValueAsString(assignTasksCmd))
            )
            .andExpect(status().isOk());
    }

    @Test
    void bulkAssignShouldReturnOneResultPerTaskInRuntimeOrder() throws Exception {
        Task assignedTask = buildDefaultAssignedTask();
        given(taskAdminRuntime.assignMultipleWithResults(any())).willReturn(
            List.of(
                TaskAssignmentResult.success(assignedTask.getId(), assignedTask),
                TaskAssignmentResult.failure(
                    "missing-task",
                    TaskAssignmentResult.ErrorType.NOT_FOUND,
                    "Unable to find task for the given id: missing-task"
                ),
                TaskAssignmentResult.failure(
                    "rejected-task",
                    TaskAssignmentResult.ErrorType.INVALID_ARGUMENT,
                    "Task rejected-task cannot be assigned to assignee"
                ),
                TaskAssignmentResult.failure(
                    "completed-task",
                    TaskAssignmentResult.ErrorType.INVALID_STATE,
                    "Task completed-task is already completed"
                ),
                TaskAssignmentResult.failure(
                    "broken-task",
                    TaskAssignmentResult.ErrorType.UNEXPECTED,
                    "Unexpected error while assigning task broken-task"
                )
            )
        );

        this.mockMvc
            .perform(
                bulkAssign(
                    List.of(assignedTask.getId(), "missing-task", "rejected-task", "completed-task", "broken-task"),
                    "assignee",
                    null
                )
            )
            .andExpect(status().isOk())
            .andExpect(jsonPath("list.entries[0].entry.taskId", is(assignedTask.getId())))
            .andExpect(jsonPath("list.entries[0].entry.status", is("SUCCESS")))
            .andExpect(jsonPath("list.entries[0].entry.task.id", is(assignedTask.getId())))
            .andExpect(jsonPath("list.entries[0].entry.error").doesNotExist())
            .andExpect(jsonPath("list.entries[1].entry.taskId", is("missing-task")))
            .andExpect(jsonPath("list.entries[1].entry.status", is("FAILED")))
            .andExpect(jsonPath("list.entries[1].entry.task").doesNotExist())
            .andExpect(jsonPath("list.entries[1].entry.error.code", is(404)))
            .andExpect(
                jsonPath(
                    "list.entries[1].entry.error.message",
                    is("Unable to find task for the given id: missing-task")
                )
            )
            .andExpect(jsonPath("list.entries[2].entry.taskId", is("rejected-task")))
            .andExpect(jsonPath("list.entries[2].entry.error.code", is(409)))
            .andExpect(jsonPath("list.entries[3].entry.taskId", is("completed-task")))
            .andExpect(jsonPath("list.entries[3].entry.error.code", is(400)))
            .andExpect(jsonPath("list.entries[4].entry.taskId", is("broken-task")))
            .andExpect(jsonPath("list.entries[4].entry.error.code", is(500)))
            .andExpect(
                jsonPath("list.entries[4].entry.error.message", is("Unexpected error while assigning task broken-task"))
            );
    }

    @Test
    void bulkAssignShouldRecordReasonForRequestedTasksInAssignmentHistory() throws Exception {
        AtomicReference<TaskAssignmentHistoryContext.Change> changeSeenByRuntime = new AtomicReference<>();
        given(taskAdminRuntime.assignMultipleWithResults(any())).willAnswer(invocation -> {
            changeSeenByRuntime.set(TaskAssignmentHistoryContext.currentChange());
            return List.of();
        });

        this.mockMvc
            .perform(bulkAssign(List.of("task-1", "task-2"), "assignee", "Team workload change"))
            .andExpect(status().isOk());

        assertThat(changeSeenByRuntime.get())
            .returns("ASSIGNED", TaskAssignmentHistoryContext.Change::action)
            .returns("Team workload change", TaskAssignmentHistoryContext.Change::reason)
            .returns(Set.of("task-1", "task-2"), TaskAssignmentHistoryContext.Change::taskIds);
    }

    @ParameterizedTest
    @MethodSource("invalidBulkAssignRequests")
    void bulkAssignShouldReturnBadRequestWithoutAssigningWhenRequestIsInvalid(
        List<String> taskIds,
        String assignee,
        String expectedMessage
    ) throws Exception {
        this.mockMvc
            .perform(bulkAssign(taskIds, assignee, null))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("entry.code", is(400)))
            .andExpect(jsonPath("entry.message", is(expectedMessage)));

        then(taskAdminRuntime).shouldHaveNoInteractions();
    }

    @Test
    void bulkAssignShouldReturnBadRequestWithoutAssigningWhenReasonIsLongerThan255Characters() throws Exception {
        this.mockMvc
            .perform(bulkAssign(List.of("task-1"), "assignee", "x".repeat(256)))
            .andExpect(status().isBadRequest());

        then(taskAdminRuntime).shouldHaveNoInteractions();
    }

    @Test
    void bulkAssignShouldAcceptExactlyTheDefaultLimit() throws Exception {
        given(taskAdminRuntime.assignMultipleWithResults(any())).willReturn(List.of());

        this.mockMvc.perform(bulkAssign(taskIds(1000), "assignee", null)).andExpect(status().isOk());

        then(taskAdminRuntime).should().assignMultipleWithResults(any());
    }

    @Nested
    @TestPropertySource(properties = "activiti.cloud.rest.bulk-assign.max-items.enabled=false")
    class BulkAssignWithoutMaxItemsLimit {

        @Test
        void bulkAssignShouldAcceptMoreTaskIdsThanTheDefaultLimit() throws Exception {
            given(taskAdminRuntime.assignMultipleWithResults(any())).willReturn(List.of());

            mockMvc.perform(bulkAssign(taskIds(1001), "assignee", null)).andExpect(status().isOk());

            then(taskAdminRuntime).should().assignMultipleWithResults(any());
        }
    }

    private static Stream<Arguments> invalidBulkAssignRequests() {
        return Stream.of(
            Arguments.of(null, "assignee", "taskIds must not be empty"),
            Arguments.of(List.of(), "assignee", "taskIds must not be empty"),
            Arguments.of(Arrays.asList("task-1", null), "assignee", "taskIds must not contain null or blank values"),
            Arguments.of(List.of("task-1", " "), "assignee", "taskIds must not contain null or blank values"),
            Arguments.of(taskIds(1001), "assignee", "Exceeded max limit of 1000 elements"),
            Arguments.of(Collections.nCopies(1001, "task-1"), "assignee", "Exceeded max limit of 1000 elements"),
            Arguments.of(List.of("task-1"), null, "assignee must not be blank"),
            Arguments.of(List.of("task-1"), " ", "assignee must not be blank")
        );
    }

    private static List<String> taskIds(int count) {
        return IntStream.rangeClosed(1, count)
            .mapToObj(index -> "task-" + index)
            .toList();
    }

    private MockHttpServletRequestBuilder bulkAssign(List<String> taskIds, String assignee, String reason) {
        AssignTasksWithReasonPayload payload = new AssignTasksWithReasonPayload();
        payload.setTaskIds(taskIds);
        payload.setAssignee(assignee);
        payload.setReason(reason);
        return post("/admin/v1/tasks/bulk-assign")
            .contentType(MediaType.APPLICATION_JSON)
            .accept(MediaType.APPLICATION_JSON)
            .content(mapper.writeValueAsString(payload));
    }
}
