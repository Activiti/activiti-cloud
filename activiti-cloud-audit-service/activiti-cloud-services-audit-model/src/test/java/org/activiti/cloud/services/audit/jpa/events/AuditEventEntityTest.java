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
package org.activiti.cloud.services.audit.jpa.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Named.named;

import java.util.stream.Stream;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class AuditEventEntityTest {

    @ParameterizedTest
    @MethodSource("terminalEvents")
    void should_endProcessInstance_forCompletionAndCancellation(AuditEventEntity event) {
        assertThat(event.endsProcessInstance()).isTrue();
    }

    @ParameterizedTest
    @MethodSource("otherEvents")
    void should_notEndProcessInstance_forOtherEventTypes(AuditEventEntity event) {
        assertThat(event.endsProcessInstance()).isFalse();
    }

    static Stream<Named<AuditEventEntity>> terminalEvents() {
        return Stream.of(
            named("process completed", new ProcessCompletedEventEntity()),
            named("process cancelled", new ProcessCancelledAuditEventEntity())
        );
    }

    static Stream<Named<AuditEventEntity>> otherEvents() {
        return Stream.of(
            named("process created", new ProcessCreatedAuditEventEntity()),
            named("process started", new ProcessStartedAuditEventEntity()),
            named("process suspended", new ProcessSuspendedAuditEventEntity()),
            named("process deleted", new ProcessDeletedAuditEventEntity()),
            named("task completed", new TaskCompletedEventEntity()),
            named("variable updated", new VariableUpdatedEventEntity()),
            named("integration result received", new IntegrationResultReceivedEventEntity())
        );
    }
}
