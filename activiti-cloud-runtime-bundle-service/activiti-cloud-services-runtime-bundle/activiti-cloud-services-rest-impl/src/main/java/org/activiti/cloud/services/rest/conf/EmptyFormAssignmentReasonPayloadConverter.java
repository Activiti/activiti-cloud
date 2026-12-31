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
package org.activiti.cloud.services.rest.conf;

import java.io.IOException;
import org.activiti.cloud.services.rest.api.payload.AssignmentReasonPayload;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.HttpOutputMessage;
import org.springframework.http.MediaType;
import org.springframework.http.converter.AbstractHttpMessageConverter;
import org.springframework.http.converter.HttpMessageNotReadableException;

final class EmptyFormAssignmentReasonPayloadConverter extends AbstractHttpMessageConverter<AssignmentReasonPayload> {

    EmptyFormAssignmentReasonPayloadConverter() {
        super(MediaType.APPLICATION_FORM_URLENCODED);
    }

    @Override
    protected boolean supports(Class<?> clazz) {
        return AssignmentReasonPayload.class.equals(clazz);
    }

    @Override
    protected AssignmentReasonPayload readInternal(
        Class<? extends AssignmentReasonPayload> clazz,
        HttpInputMessage inputMessage
    ) throws IOException {
        if (inputMessage.getBody().read() == -1) {
            return null;
        }
        throw new HttpMessageNotReadableException("Only empty form bodies are supported", inputMessage);
    }

    @Override
    protected void writeInternal(AssignmentReasonPayload payload, HttpOutputMessage outputMessage) {
        throw new UnsupportedOperationException("Assignment reason payloads are not response bodies");
    }

    @Override
    public boolean canWrite(Class<?> clazz, MediaType mediaType) {
        return false;
    }
}
