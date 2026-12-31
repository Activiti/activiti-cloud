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
package org.activiti.cloud.services.query.rest.payload;

import org.activiti.cloud.services.query.model.TaskAssignmentHistoryEntity;
import org.springframework.hateoas.server.core.Relation;

@Relation(collectionRelation = "assignmentHistory")
public record TaskAssignmentHistoryResponse(
    String id,
    String taskId,
    String actor,
    String actorUsername,
    String previousAssignee,
    String newAssignee,
    String action,
    Long timestamp,
    String reason
) {
    public static TaskAssignmentHistoryResponse from(TaskAssignmentHistoryEntity entity) {
        return new TaskAssignmentHistoryResponse(
            entity.getId(),
            entity.getTaskId(),
            entity.getActor(),
            entity.getActorUsername(),
            entity.getPreviousAssignee(),
            entity.getNewAssignee(),
            entity.getAction(),
            entity.getTimestamp(),
            entity.getReason()
        );
    }
}
