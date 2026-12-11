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
package org.activiti.cloud.services.rest.api.resources;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.activiti.api.model.shared.model.ActivitiErrorMessage;
import org.activiti.api.task.model.results.TaskAssignmentResult;
import org.activiti.cloud.api.task.model.CloudTask;

@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudTaskAssignmentResult {

    private String taskId;
    private TaskAssignmentResult.Status status;
    private CloudTask task;
    private ActivitiErrorMessage error;

    public CloudTaskAssignmentResult() {}

    public String getTaskId() {
        return taskId;
    }

    public void setTaskId(String taskId) {
        this.taskId = taskId;
    }

    public TaskAssignmentResult.Status getStatus() {
        return status;
    }

    public void setStatus(TaskAssignmentResult.Status status) {
        this.status = status;
    }

    public CloudTask getTask() {
        return task;
    }

    public void setTask(CloudTask task) {
        this.task = task;
    }

    public ActivitiErrorMessage getError() {
        return error;
    }

    public void setError(ActivitiErrorMessage error) {
        this.error = error;
    }
}
