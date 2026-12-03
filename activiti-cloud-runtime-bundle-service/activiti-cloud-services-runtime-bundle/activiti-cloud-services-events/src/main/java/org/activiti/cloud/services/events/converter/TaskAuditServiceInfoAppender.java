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
package org.activiti.cloud.services.events.converter;

import java.security.Principal;
import java.util.Optional;
import org.activiti.api.runtime.shared.security.PrincipalIdentityProvider;
import org.activiti.api.runtime.shared.security.SecurityContextPrincipalProvider;
import org.activiti.api.task.model.Task;
import org.activiti.api.task.model.events.TaskRuntimeEvent;
import org.activiti.cloud.api.model.shared.impl.events.CloudRuntimeEventImpl;
import org.activiti.cloud.api.task.model.impl.events.CloudTaskEventImpl;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class TaskAuditServiceInfoAppender {

    private static final Logger LOGGER = LoggerFactory.getLogger(TaskAuditServiceInfoAppender.class);

    private final SecurityContextPrincipalProvider securityContextPrincipalProvider;

    private final PrincipalIdentityProvider principalIdentityProvider;

    public TaskAuditServiceInfoAppender(
        SecurityContextPrincipalProvider securityContextPrincipalProvider,
        PrincipalIdentityProvider principalIdentityProvider
    ) {
        this.securityContextPrincipalProvider = securityContextPrincipalProvider;
        this.principalIdentityProvider = principalIdentityProvider;
    }

    public CloudRuntimeEventImpl<Task, TaskRuntimeEvent.TaskEvents> appendAuditServiceInfoTo(
        CloudTaskEventImpl cloudRuntimeEvent
    ) {
        securityContextPrincipalProvider.getCurrentPrincipal().ifPresent(principal -> {
            Optional.ofNullable(principal.getName()).ifPresent(cloudRuntimeEvent::setActor);
            cloudRuntimeEvent.setActorUsername(resolveUsername(principal));
        });

        return cloudRuntimeEvent;
    }

    private String resolveUsername(Principal principal) {
        try {
            return principalIdentityProvider.getUserId(principal);
        } catch (SecurityException e) {
            LOGGER.debug("Unable to resolve the username of the current principal", e);
            return null;
        }
    }
}
