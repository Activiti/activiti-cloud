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

package org.activiti.cloud.common.messaging.idempotent;

import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.integration.handler.MessageProcessor;
import org.springframework.messaging.Message;

public class IdempotentConsumerInterceptorKeyStrategy implements MessageProcessor<String> {

    private final String headerName;
    private final String bindingPrefix;

    public IdempotentConsumerInterceptorKeyStrategy(String headerName, String bindingPrefix) {
        this.headerName = headerName;
        this.bindingPrefix = bindingPrefix;
    }

    @Override
    public @Nullable String processMessage(Message<?> message) {
        return Optional.ofNullable(message.getHeaders().get(headerName))
            .map(headerValue -> bindingPrefix + ":" + headerValue)
            .orElse(null);
    }
}
