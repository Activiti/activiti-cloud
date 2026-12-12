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
package org.activiti.cloud.common.messaging.config.test;

import org.activiti.cloud.common.messaging.functional.IdempotentReceiverKey;
import org.activiti.cloud.common.messaging.functional.InputBinding;
import org.activiti.cloud.common.messaging.functional.OutputBinding;
import org.springframework.integration.dsl.MessageChannels;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.SubscribableChannel;

public interface IdempotentTestBindingsChannels extends TestBindingsChannels {
    @Override
    @InputBinding(value = COMMAND_CONSUMER)
    @IdempotentReceiverKey(COMMAND_CONSUMER)
    default SubscribableChannel commandConsumer() {
        return MessageChannels.publishSubscribe(COMMAND_CONSUMER).getObject();
    }

    @Override
    @OutputBinding(value = COMMAND_RESULTS)
    @IdempotentReceiverKey(COMMAND_RESULTS)
    default MessageChannel commandResults() {
        return MessageChannels.direct(COMMAND_RESULTS).getObject();
    }

    @Override
    @OutputBinding(value = AUDIT_PRODUCER)
    @IdempotentReceiverKey(AUDIT_PRODUCER)
    default MessageChannel auditProducer() {
        return MessageChannels.direct(AUDIT_PRODUCER).getObject();
    }
}
