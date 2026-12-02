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
package org.activiti.cloud.api.task.model;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.activiti.cloud.api.model.shared.CloudVariableInstance;

public interface QueryCloudTask extends CloudTask {
    String getProcessDefinitionName();

    List<TaskPermissions> getPermissions();

    void setPermissions(List<TaskPermissions> User);

    Set<? extends CloudVariableInstance> getProcessVariables();

    String getRootProcessInstanceId();

    enum TaskPermissions {
        VIEW,
        CLAIM,
        RELEASE,
        UPDATE,
    }

    default Instant getLastVariableCleanup() {
        return null;
    }
}
