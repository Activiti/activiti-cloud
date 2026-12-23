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

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.integration.channel.QueueChannel;
import org.springframework.messaging.support.GenericMessage;

class QueueChannelPollSkipStrategyTest {

    private QueueChannel queueChannel;
    private QueueChannelPollSkipStrategy strategy;

    @BeforeEach
    void setUp() {
        queueChannel = new QueueChannel();
        strategy = new QueueChannelPollSkipStrategy(queueChannel);
    }

    @Test
    void skipPoll_whenQueueIsEmpty_returnsTrue() {
        assertThat(strategy.skipPoll()).isTrue();
    }

    @Test
    void skipPoll_whenQueueHasMessages_returnsFalse() {
        queueChannel.send(new GenericMessage<>("payload"));

        assertThat(strategy.skipPoll()).isFalse();
    }

    @Test
    void skipPoll_whenMessagesAreConsumed_returnsTrueAgain() {
        queueChannel.send(new GenericMessage<>("payload"));
        assertThat(strategy.skipPoll()).isFalse();

        queueChannel.receive(0);
        assertThat(strategy.skipPoll()).isTrue();
    }
}
