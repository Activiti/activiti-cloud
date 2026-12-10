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

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.activiti.api.runtime.model.impl.ActivitiErrorMessageImpl;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.util.AntPathMatcher;
import org.springframework.util.PathMatcher;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

public class VariableRequestSizeLimitFilter extends OncePerRequestFilter {

    private static final Logger LOGGER = LoggerFactory.getLogger(VariableRequestSizeLimitFilter.class);
    private static final PathMatcher PATH_MATCHER = new AntPathMatcher();
    private static final String MESSAGE_FORMAT = "Request body exceeds the maximum allowed size of %d bytes";

    private static final List<String> VARIABLE_ENDPOINT_PATTERNS = List.of(
        "/**/v1/process-instances",
        "/**/v1/process-instances/*/start",
        "/**/v1/process-instances/*/variables",
        "/**/v1/process-instances/*/variables/**",
        "/**/v1/tasks/*/variables",
        "/**/v1/tasks/*/variables/**",
        "/**/v1/tasks/*/complete",
        "/**/v1/tasks/*/save",
        "/**/v1/process-instances/signal",
        "/**/v1/process-instances/message"
    );

    private final long maxContentLengthBytes;
    private final ObjectMapper objectMapper;

    public VariableRequestSizeLimitFilter(long maxContentLengthBytes, ObjectMapper objectMapper) {
        this.maxContentLengthBytes = maxContentLengthBytes;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
        throws ServletException, IOException
    {
        long declaredLength = request.getContentLengthLong();
        if (exceedsLimit(declaredLength)) {
            reject(request, response, declaredLength);
            return;
        }
        byte[] body = readBody(request);
        if (exceedsLimit(body.length)) {
            reject(request, response, body.length);
            return;
        }
        filterChain.doFilter(new CachedBodyRequestWrapper(request, body), response);
    }

    private boolean exceedsLimit(long size) {
        return size > maxContentLengthBytes;
    }

    private byte[] readBody(HttpServletRequest request) throws IOException {
        int readLimit = (int) Math.min(maxContentLengthBytes + 1, Integer.MAX_VALUE);
        return request.getInputStream().readNBytes(readLimit);
    }

    private void reject(HttpServletRequest request, HttpServletResponse response, long size) throws IOException {
        LOGGER.warn(
            "{} {} rejected: request body of {} bytes exceeds the maximum allowed size of {} bytes",
            request.getMethod(),
            request.getRequestURI(),
            size,
            maxContentLengthBytes
        );
        writeBadRequest(response);
    }

    // Same error shape as RuntimeBundleExceptionHandler (ActivitiErrorMessageImpl: code + message).
    private void writeBadRequest(HttpServletResponse response) throws IOException {
        response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(
            response.getOutputStream(),
            new ActivitiErrorMessageImpl(
                HttpServletResponse.SC_BAD_REQUEST,
                MESSAGE_FORMAT.formatted(maxContentLengthBytes)
            )
        );
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String method = request.getMethod();
        if (!HttpMethod.PUT.matches(method) && !HttpMethod.POST.matches(method)) {
            return true;
        }
        // Decode percent-encoded URIs so that e.g. /v1/process-%69nstances matches
        // the same patterns that Spring MVC's decoded path matching would reach.
        String uri = URLDecoder.decode(request.getRequestURI(), StandardCharsets.UTF_8);
        return VARIABLE_ENDPOINT_PATTERNS.stream().noneMatch(pattern -> PATH_MATCHER.match(pattern, uri));
    }
}
