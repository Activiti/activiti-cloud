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
package org.activiti.cloud.services.rest.controllers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.activiti.api.model.shared.model.ActivitiErrorMessage;
import org.activiti.cloud.services.rest.conf.VariableValueTooLargeException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.slf4j.LoggerFactory;
import org.springframework.hateoas.EntityModel;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;

@Isolated
class RuntimeBundleExceptionHandlerTest {

    private Logger handlerLogger;
    private Level originalLevel;
    private boolean originalAdditive;
    private ListAppender<ILoggingEvent> listAppender;
    private final RuntimeBundleExceptionHandler handler = new RuntimeBundleExceptionHandler();

    @BeforeEach
    void setUp() {
        handlerLogger = (Logger) LoggerFactory.getLogger(RuntimeBundleExceptionHandler.class);
        originalLevel = handlerLogger.getLevel();
        originalAdditive = handlerLogger.isAdditive();
        handlerLogger.setAdditive(false);
        handlerLogger.setLevel(Level.INFO);
        listAppender = new ListAppender<>();
        listAppender.start();
        handlerLogger.addAppender(listAppender);
    }

    @AfterEach
    void tearDown() {
        handlerLogger.detachAppender(listAppender);
        listAppender.stop();
        handlerLogger.setLevel(originalLevel);
        handlerLogger.setAdditive(originalAdditive);
    }

    @Test
    void logFailedRequestLogsInfoWithMethodAndUri() {
        HttpServletRequest request = mock(HttpServletRequest.class);
        given(request.getMethod()).willReturn("POST");
        given(request.getRequestURI()).willReturn("/v1/tasks/task-1/complete");
        HttpServletResponse response = mock(HttpServletResponse.class);
        IllegalStateException exception = new IllegalStateException("task already completed");

        handler.handleAppException(exception, request, response);

        assertThat(listAppender.list)
            .hasSize(1)
            .first()
            .satisfies(event -> {
                assertThat(event.getLevel()).isEqualTo(Level.INFO);
                assertThat(event.getFormattedMessage()).isEqualTo("POST /v1/tasks/task-1/complete failed");
                assertThat(event.getThrowableProxy())
                    .isNotNull()
                    .satisfies(throwable -> {
                        assertThat(throwable.getClassName()).isEqualTo(IllegalStateException.class.getName());
                        assertThat(throwable.getMessage()).isEqualTo("task already completed");
                    });
            });
    }

    @Test
    void variableValueTooLargeReturnsBadRequestErrorMessage() {
        HttpServletRequest request = mock(HttpServletRequest.class);
        given(request.getMethod()).willReturn("PUT");
        given(request.getRequestURI()).willReturn("/v1/process-instances/1/variables");
        HttpServletResponse response = mock(HttpServletResponse.class);

        EntityModel<ActivitiErrorMessage> result = handler.handleAppException(
            new VariableValueTooLargeException(9000, 8192),
            request,
            response
        );

        assertThat(result.getContent()).isNotNull();
        assertThat(result.getContent().getCode()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(result.getContent().getMessage()).isEqualTo(
            "Non-whitelisted variable data of 9000 bytes exceeds the maximum allowed size of 8192 bytes"
        );
        verify(response).setContentType(MediaType.APPLICATION_JSON_VALUE);
        assertThat(listAppender.list)
            .hasSize(1)
            .first()
            .satisfies(event ->
                assertThat(event.getFormattedMessage()).isEqualTo("PUT /v1/process-instances/1/variables failed")
            );
    }
}
