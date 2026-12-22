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
package org.activiti.cloud.services.audit.jpa.streams;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.activiti.cloud.api.model.shared.events.CloudRuntimeEvent;
import org.activiti.cloud.api.model.shared.impl.events.CloudRuntimeEventImpl;
import org.activiti.cloud.common.model.entity.VariableCleanupType;
import org.activiti.cloud.common.model.event.VariableCleanupCandidateRequest;
import org.activiti.cloud.common.model.event.VariableCleanupCandidatesEvent;
import org.activiti.cloud.common.properties.VariableRetentionPolicy;
import org.activiti.cloud.services.audit.api.converters.APIEventToEntityConverters;
import org.activiti.cloud.services.audit.api.converters.EventToEntityConverter;
import org.activiti.cloud.services.audit.api.streams.AuditConsumerChannelHandler;
import org.activiti.cloud.services.audit.jpa.events.AuditEventEntity;
import org.activiti.cloud.services.audit.jpa.repository.EventsRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.messaging.MessageHeaders;
import org.springframework.messaging.handler.annotation.Headers;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@SuppressWarnings("rawtypes")
@Transactional(propagation = Propagation.REQUIRES_NEW)
public class AuditConsumerChannelHandlerImpl implements AuditConsumerChannelHandler {

    private static Logger LOGGER = LoggerFactory.getLogger(AuditConsumerChannelHandlerImpl.class);

    private final EventsRepository eventsRepository;

    private final APIEventToEntityConverters eventConverters;
    private final ApplicationEventPublisher eventPublisher;
    private final VariableRetentionPolicy policy;

    public AuditConsumerChannelHandlerImpl(
        EventsRepository eventsRepository,
        APIEventToEntityConverters eventConverters,
        VariableRetentionPolicy policy,
        ApplicationEventPublisher eventPublisher
    ) {
        this.eventsRepository = eventsRepository;
        this.eventConverters = eventConverters;
        this.eventPublisher = eventPublisher;
        this.policy = policy;
    }

    @SuppressWarnings("unchecked")
    @Override
    public void receiveCloudRuntimeEvent(@Headers Map<String, Object> headers, CloudRuntimeEvent<?, ?>... events) {
        if (events != null) {
            var entities = convertAndSaveEvents(headers, events);
            if (policy != VariableRetentionPolicy.PERSISTENT) {
                publishCleanupCandidates(entities);
            }
        }
    }

    private void publishCleanupCandidates(List<AuditEventEntity> events) {
        var candidates = new HashSet<VariableCleanupCandidateRequest>();
        for (AuditEventEntity event : events) {
            if (event.endsProcessInstance() && event.getProcessInstanceId() != null) {
                candidates.add(
                    new VariableCleanupCandidateRequest(
                        event.getProcessInstanceId(),
                        VariableCleanupType.AUDIT,
                        event.getTimestamp()
                    )
                );
            }
        }
        if (!candidates.isEmpty()) {
            eventPublisher.publishEvent(new VariableCleanupCandidatesEvent(candidates));
        }
    }

    private List<AuditEventEntity> convertAndSaveEvents(Map<String, Object> headers, CloudRuntimeEvent<?, ?>[] events) {
        var counter = new AtomicInteger(0);
        List<AuditEventEntity> entities = new ArrayList<>();
        for (CloudRuntimeEvent event : events) {
            EventToEntityConverter converter = eventConverters.getConverterByEventTypeName(event.getEventType().name());
            if (converter != null) {
                ((CloudRuntimeEventImpl) event).setMessageId(headers.get(MessageHeaders.ID).toString());
                ((CloudRuntimeEventImpl) event).setSequenceNumber(counter.getAndIncrement());
                entities.add((AuditEventEntity) converter.convertToEntity(event));
            } else {
                LOGGER.warn(">>> Ignoring CloudRuntimeEvents type: {}", event.getEventType().name());
            }
        }
        eventsRepository.saveAll(entities);

        return entities;
    }
}
