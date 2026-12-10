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

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@ExtendWith(MockitoExtension.class)
class VariableRequestSizeLimitFilterTest {

    private static final long MAX_SIZE_BYTES = 256; // small limit for testing
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private VariableRequestSizeLimitFilter filter;

    @Mock
    private FilterChain filterChain;

    @BeforeEach
    void setUp() {
        filter = new VariableRequestSizeLimitFilter(MAX_SIZE_BYTES, MAPPER);
    }

    // --- Content-Length up-front rejection ---

    @Test
    void should_rejectWithBadRequest_when_contentLengthExceedsLimit() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("PUT", "/v1/process-instances/123/variables");
        request.setContentType("application/json");
        request.setContent(new byte[(int) MAX_SIZE_BYTES + 1]);

        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, filterChain);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(response.getContentType()).isEqualTo("application/json");

        // Same shape as RuntimeBundleExceptionHandler's ActivitiErrorMessageImpl
        JsonNode error = MAPPER.readTree(response.getContentAsString());
        assertThat(error.get("code").asInt()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(error.get("message").asString()).isEqualTo(
            "Request body exceeds the maximum allowed size of 256 bytes"
        );
        Mockito.verifyNoInteractions(filterChain);
    }

    @Test
    void should_allowRequest_when_contentLengthWithinLimit() throws Exception {
        byte[] body = "{\"var1\":\"value1\"}".getBytes();
        MockHttpServletRequest request = new MockHttpServletRequest("PUT", "/v1/process-instances/123/variables");
        request.setContentType("application/json");
        request.setContent(body);

        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, filterChain);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.OK.value());
        Mockito.verify(filterChain).doFilter(Mockito.any(), Mockito.any());
    }

    // --- Body draining: actual body size checks ---

    @Test
    void should_rejectWithBadRequest_when_actualBodyExceedsLimit() throws Exception {
        byte[] oversizedBody = ("{}" + " ".repeat((int) MAX_SIZE_BYTES)).getBytes();
        MockHttpServletRequest request = unknownContentLengthRequest(
            "PUT",
            "/v1/process-instances/123/variables",
            oversizedBody
        );

        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, filterChain);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(response.getContentAsString()).contains("exceeds the maximum allowed size of 256 bytes");
        Mockito.verify(request).getInputStream();
        Mockito.verifyNoInteractions(filterChain);
    }

    @Test
    void should_allowRequest_when_bodyExactlyAtLimit() throws Exception {
        byte[] exactBody = new byte[(int) MAX_SIZE_BYTES];
        MockHttpServletRequest request = new MockHttpServletRequest("PUT", "/v1/process-instances/123/variables");
        request.setContentType("application/json");
        request.setContent(exactBody);

        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, filterChain);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.OK.value());
    }

    // --- Buffered body is passed downstream ---

    @Test
    void should_passBufferedBodyToDownstream() throws Exception {
        byte[] body = "{\"var1\":\"value1\"}".getBytes();
        MockHttpServletRequest request = new MockHttpServletRequest("PUT", "/v1/process-instances/123/variables");
        request.setContentType("application/json");
        request.setContent(body);

        MockHttpServletResponse response = new MockHttpServletResponse();

        ArgumentCaptor<HttpServletRequest> captor = ArgumentCaptor.forClass(HttpServletRequest.class);

        filter.doFilter(request, response, filterChain);

        Mockito.verify(filterChain).doFilter(captor.capture(), Mockito.any());
        HttpServletRequest wrappedRequest = captor.getValue();

        assertThat(wrappedRequest).isInstanceOf(CachedBodyRequestWrapper.class);
        assertThat(wrappedRequest.getContentLengthLong()).isEqualTo(body.length);

        byte[] downstreamBody = wrappedRequest.getInputStream().readAllBytes();
        assertThat(downstreamBody).isEqualTo(body);
    }

    // --- Method filtering ---

    @Test
    void should_skipFilter_forGetRequests() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/v1/process-instances/123/variables");
        assertThat(filter.shouldNotFilter(request)).isTrue();
    }

    @Test
    void should_skipFilter_forDeleteRequests() {
        MockHttpServletRequest request = new MockHttpServletRequest(
            "DELETE",
            "/admin/v1/process-instances/123/variables"
        );
        assertThat(filter.shouldNotFilter(request)).isTrue();
    }

    @Test
    void should_applyFilter_forPutRequests() {
        MockHttpServletRequest request = new MockHttpServletRequest("PUT", "/v1/process-instances/123/variables");
        assertThat(filter.shouldNotFilter(request)).isFalse();
    }

    @Test
    void should_applyFilter_forPostRequests() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/v1/tasks/456/variables");
        assertThat(filter.shouldNotFilter(request)).isFalse();
    }

    // --- URL pattern matching (with gateway prefixes) ---

    @Test
    void should_applyFilter_forPrefixedVariableEndpoint() {
        MockHttpServletRequest request = new MockHttpServletRequest(
            "PUT",
            "/any-prefix/rb/v1/process-instances/123/variables"
        );
        assertThat(filter.shouldNotFilter(request)).isFalse();
    }

    @Test
    void should_applyFilter_forPrefixedAdminEndpoint() {
        MockHttpServletRequest request = new MockHttpServletRequest(
            "PUT",
            "/some-prefix/rb/admin/v1/process-instances/123/variables"
        );
        assertThat(filter.shouldNotFilter(request)).isFalse();
    }

    @Test
    void should_skipFilter_forNonVariableEndpoint() {
        MockHttpServletRequest request = new MockHttpServletRequest("PUT", "/v1/process-instances/123/status");
        assertThat(filter.shouldNotFilter(request)).isTrue();
    }

    // --- Percent-encoded URI bypass prevention ---

    @Test
    void should_applyFilter_forPercentEncodedVariableEndpoint() {
        // "process-%69nstances" decodes to "process-instances"
        MockHttpServletRequest request = new MockHttpServletRequest("PUT", "/v1/process-%69nstances/123/variables");
        assertThat(filter.shouldNotFilter(request)).isFalse();
    }

    @Test
    void should_applyFilter_forPercentEncodedStartEndpoint() {
        // "%73tart" decodes to "start"
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/v1/process-instances/123/%73tart");
        assertThat(filter.shouldNotFilter(request)).isFalse();
    }

    @Test
    void should_applyFilter_forPercentEncodedTaskVariableEndpoint() {
        // "%76ariables" decodes to "variables"
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/v1/tasks/456/%76ariables");
        assertThat(filter.shouldNotFilter(request)).isFalse();
    }

    // --- Endpoint coverage ---

    @ParameterizedTest(name = "{0} {1}")
    @CsvSource({
        "POST, /v1/tasks/456/variables",
        "POST, /v1/process-instances",
        "POST, /v1/process-instances/123/start",
        "PUT, /admin/v1/process-instances/789/variables",
        "POST, /v1/tasks/456/complete",
        "POST, /admin/v1/tasks/456/complete",
        "POST, /v1/tasks/456/save",
        "POST, /v1/process-instances/signal",
        "POST, /v1/process-instances/message",
        "PUT, /v1/process-instances/message",
        "POST, /admin/v1/process-instances/message",
        "PUT, /admin/v1/process-instances/message",
    })
    void should_rejectWithBadRequest_forOversizedBody(String method, String path) throws Exception {
        // Valid JSON padded with whitespace beyond the limit; content length reported as unknown
        // so that stage 1 (Content-Length check) is bypassed and stage 2 (body draining) is exercised.
        byte[] oversizedBody = ("{}" + " ".repeat((int) MAX_SIZE_BYTES)).getBytes();
        MockHttpServletRequest request = unknownContentLengthRequest(method, path, oversizedBody);

        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, filterChain);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        Mockito.verify(request).getInputStream();
        Mockito.verifyNoInteractions(filterChain);
    }

    private MockHttpServletRequest unknownContentLengthRequest(String method, String path, byte[] body) {
        MockHttpServletRequest request = Mockito.spy(new MockHttpServletRequest(method, path));
        request.setContentType("application/json");
        request.setContent(body);
        Mockito.doReturn(-1L).when(request).getContentLengthLong();
        return request;
    }

    @Test
    void should_applyFilter_forStartProcessEndpoint() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/v1/process-instances");
        assertThat(filter.shouldNotFilter(request)).isFalse();
    }

    @Test
    void should_applyFilter_forStartCreatedProcessEndpoint() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/v1/process-instances/123/start");
        assertThat(filter.shouldNotFilter(request)).isFalse();
    }

    @ParameterizedTest(name = "{0} {1}")
    @CsvSource({
        "POST, /v1/tasks/456/complete",
        "POST, /admin/v1/tasks/456/complete",
        "POST, /v1/tasks/456/save",
        "POST, /v1/process-instances/signal",
        "POST, /v1/process-instances/message",
        "PUT, /v1/process-instances/message",
        "POST, /admin/v1/process-instances/message",
        "PUT, /admin/v1/process-instances/message",
        "POST, /gateway-prefix/rb/v1/tasks/456/complete",
    })
    void should_applyFilter_forTaskAndEventEndpoints(String method, String path) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        assertThat(filter.shouldNotFilter(request)).isFalse();
    }

    @ParameterizedTest(name = "{0} {1}")
    @CsvSource({
        "POST, /v1/tasks/456/claim",
        "POST, /v1/tasks/456/release",
        "PUT, /v1/tasks/456",
        "POST, /v1/process-instances/123/suspend",
    })
    void should_skipFilter_forOtherTaskAndProcessEndpoints(String method, String path) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        assertThat(filter.shouldNotFilter(request)).isTrue();
    }

    @Test
    void should_applyFilter_forAdminStartProcessEndpoint() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/admin/v1/process-instances");
        assertThat(filter.shouldNotFilter(request)).isFalse();
    }

    @Test
    void should_applyFilter_forPrefixedStartProcessEndpoint() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/gateway-prefix/rb/v1/process-instances");
        assertThat(filter.shouldNotFilter(request)).isFalse();
    }

    // --- CachedBodyRequestWrapper: getInputStream() returns same instance ---

    @Test
    void should_returnSameInputStream_onMultipleCalls() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("PUT", "/v1/process-instances/123/variables");
        request.setContentType("application/json");
        request.setContent("{}".getBytes());

        CachedBodyRequestWrapper wrapper = new CachedBodyRequestWrapper(request, "{}".getBytes());

        ServletInputStream first = wrapper.getInputStream();
        ServletInputStream second = wrapper.getInputStream();

        assertThat(first).isSameAs(second);
    }

    // --- CachedBodyRequestWrapper: delegate methods ---

    @Test
    void should_delegateIsFinishedAndIsReady() throws Exception {
        byte[] body = "{}".getBytes();
        MockHttpServletRequest request = new MockHttpServletRequest("PUT", "/v1/process-instances/123/variables");

        CachedBodyRequestWrapper wrapper = new CachedBodyRequestWrapper(request, body);
        ServletInputStream is = wrapper.getInputStream();

        assertThat(is.isFinished()).isFalse();
        assertThat(is.isReady()).isTrue();

        is.readAllBytes();

        assertThat(is.isFinished()).isTrue();
    }

    // --- CachedBodyRequestWrapper: getReader() serves the buffered body ---

    @Test
    void should_readBufferedBody_throughReader_when_originalStreamConsumed() throws Exception {
        String json = "{\"var1\":\"café\"}";
        MockHttpServletRequest request = new MockHttpServletRequest("PUT", "/v1/process-instances/123/variables");
        request.setContent(json.getBytes(StandardCharsets.UTF_8));
        request.setCharacterEncoding("UTF-8");
        request.getInputStream().readAllBytes(); // simulate the filter having drained the original stream

        CachedBodyRequestWrapper wrapper = new CachedBodyRequestWrapper(request, json.getBytes(StandardCharsets.UTF_8));

        assertThat(wrapper.getReader().lines().collect(Collectors.joining())).isEqualTo(json);
    }

    @Test
    void should_defaultToUtf8_when_noCharacterEncoding() throws Exception {
        String json = "{\"var1\":\"café\"}";
        MockHttpServletRequest request = new MockHttpServletRequest("PUT", "/v1/process-instances/123/variables");

        CachedBodyRequestWrapper wrapper = new CachedBodyRequestWrapper(request, json.getBytes(StandardCharsets.UTF_8));

        assertThat(wrapper.getReader().lines().collect(Collectors.joining())).isEqualTo(json);
    }

    @Test
    void should_returnSameReader_onMultipleCalls() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("PUT", "/v1/process-instances/123/variables");

        CachedBodyRequestWrapper wrapper = new CachedBodyRequestWrapper(request, "{}".getBytes());

        assertThat(wrapper.getReader()).isSameAs(wrapper.getReader());
    }
}
