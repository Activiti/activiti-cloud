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
package org.activiti.cloud.common.messaging.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.integration.dispatcher.UnicastingDispatcher;
import org.springframework.integration.dispatcher.UnicastingDispatcherAccessor;
import org.springframework.messaging.MessageHandler;

class UnicastingDispatcherAccessorTest {

    @Test
    void shouldReturnEmptySetWhenDispatcherHasNoHandlers() {
        UnicastingDispatcher dispatcher = new UnicastingDispatcher();

        Set<MessageHandler> handlers = UnicastingDispatcherAccessor.getHandlers(dispatcher);

        assertThat(handlers).isEmpty();
    }

    @Test
    void shouldReturnRegisteredHandlersFromDispatcher() {
        UnicastingDispatcher dispatcher = new UnicastingDispatcher();
        MessageHandler handler1 = message -> {};
        MessageHandler handler2 = message -> {};
        dispatcher.addHandler(handler1);
        dispatcher.addHandler(handler2);

        Set<MessageHandler> handlers = UnicastingDispatcherAccessor.getHandlers(dispatcher);

        assertThat(handlers).containsExactlyInAnyOrder(handler1, handler2);
    }

    @Test
    void shouldThrowIllegalArgumentExceptionWhenDispatcherIsNull() {
        assertThatThrownBy(() -> UnicastingDispatcherAccessor.getHandlers(null)).isInstanceOf(
            IllegalArgumentException.class
        );
    }
}
