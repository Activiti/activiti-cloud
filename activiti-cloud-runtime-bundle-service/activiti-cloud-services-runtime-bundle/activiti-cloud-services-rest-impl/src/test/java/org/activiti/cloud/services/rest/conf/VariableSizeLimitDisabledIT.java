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

import static org.activiti.cloud.services.rest.controllers.ProcessInstanceSamples.defaultProcessInstance;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import org.activiti.api.process.model.builders.ProcessPayloadBuilder;
import org.activiti.api.process.model.payloads.StartProcessPayload;
import org.activiti.api.process.runtime.ProcessAdminRuntime;
import org.activiti.api.process.runtime.ProcessRuntime;
import org.activiti.api.runtime.model.impl.ProcessInstanceImpl;
import org.activiti.api.runtime.shared.security.PrincipalIdentityProvider;
import org.activiti.api.runtime.shared.security.SecurityContextPrincipalProvider;
import org.activiti.api.task.runtime.TaskAdminRuntime;
import org.activiti.cloud.alfresco.config.AlfrescoWebAutoConfiguration;
import org.activiti.cloud.services.core.ProcessDefinitionsSyncService;
import org.activiti.cloud.services.core.ProcessDiagramGeneratorWrapper;
import org.activiti.cloud.services.core.conf.ServicesCoreAutoConfiguration;
import org.activiti.cloud.services.events.ProcessEngineChannels;
import org.activiti.cloud.services.events.configuration.CloudEventsAutoConfiguration;
import org.activiti.cloud.services.events.configuration.ProcessEngineChannelsConfiguration;
import org.activiti.cloud.services.events.configuration.RuntimeBundleProperties;
import org.activiti.cloud.services.events.listeners.CloudProcessDeployedProducer;
import org.activiti.cloud.services.rest.assemblers.CollectionModelAssembler;
import org.activiti.cloud.services.rest.config.StreamConfig;
import org.activiti.cloud.services.rest.controllers.ProcessInstanceControllerImpl;
import org.activiti.cloud.services.rest.controllers.ProcessInstanceVariableControllerImpl;
import org.activiti.common.util.conf.ActivitiCoreCommonUtilAutoConfiguration;
import org.activiti.engine.ManagementService;
import org.activiti.engine.RepositoryService;
import org.activiti.engine.RuntimeService;
import org.activiti.spring.process.ProcessExtensionService;
import org.activiti.spring.process.conf.ProcessExtensionsAutoConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.cache.autoconfigure.CacheAutoConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.data.web.config.EnableSpringDataWebSupport;
import org.springframework.messaging.MessageChannel;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

// The size-limit checks are opt-in: without activiti.cloud.services.variables.size-limit.enabled
// neither the filter nor the advice is registered. The limits below are deliberately tiny, so any
// request in this class would be rejected if either check were active.
@WebMvcTest({ ProcessInstanceControllerImpl.class, ProcessInstanceVariableControllerImpl.class })
@EnableSpringDataWebSupport
@AutoConfigureMockMvc
@Import({
    RuntimeBundleProperties.class,
    CloudEventsAutoConfiguration.class,
    ProcessEngineChannelsConfiguration.class,
    ActivitiCoreCommonUtilAutoConfiguration.class,
    ProcessExtensionsAutoConfiguration.class,
    ServicesRestWebMvcAutoConfiguration.class,
    ServicesCoreAutoConfiguration.class,
    AlfrescoWebAutoConfiguration.class,
    StreamConfig.class,
    CacheAutoConfiguration.class,
    VariableRequestSizeLimitAutoConfiguration.class,
})
@TestPropertySource(
    properties = {
        "activiti.cloud.services.variables.max-request-size-bytes=256",
        "activiti.cloud.services.variables.max-variable-values-total-size-bytes=100",
    }
)
class VariableSizeLimitDisabledIT {

    private static final int MAX_REQUEST_SIZE_BYTES = 256;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper mapper;

    @Autowired
    private ApplicationContext context;

    @MockitoBean
    private ProcessRuntime processRuntime;

    @MockitoBean
    private RepositoryService repositoryService;

    @MockitoBean
    private TaskAdminRuntime taskAdminRuntime;

    @MockitoBean
    private ProcessAdminRuntime processAdminRuntime;

    @MockitoBean(name = ProcessEngineChannels.COMMAND_RESULTS)
    private MessageChannel commandResults;

    @MockitoBean
    private ProcessDiagramGeneratorWrapper processDiagramGenerator;

    @MockitoBean
    private CloudProcessDeployedProducer processDeployedProducer;

    @MockitoBean
    private ProcessExtensionService processExtensionService;

    @MockitoBean
    private SecurityContextPrincipalProvider securityContextPrincipalProvider;

    @MockitoBean
    private RuntimeService runtimeService;

    @MockitoBean
    private PrincipalIdentityProvider principalIdentityProvider;

    @MockitoBean
    private ManagementService managementService;

    @MockitoBean
    private ProcessDefinitionsSyncService processDefinitionsSyncService;

    @MockitoSpyBean
    private CollectionModelAssembler collectionModelAssembler;

    @Autowired
    private ProcessEngineChannels processEngineChannels;

    @Test
    void should_notRegisterFilterOrAdvice_when_propertyMissing() {
        assertThat(context.containsBean("variableRequestSizeLimitFilterRegistration")).isFalse();
        assertThat(context.getBeansOfType(VariableValueSizeValidationAdvice.class)).isEmpty();
    }

    @Test
    void should_allowOversizedBody_when_propertyMissing() throws Exception {
        when(processRuntime.start(any(StartProcessPayload.class))).thenReturn(defaultProcessInstance());

        StartProcessPayload cmd = ProcessPayloadBuilder.start().withProcessDefinitionId("1").build();
        // Valid JSON padded with whitespace so the body exceeds max-request-size-bytes
        String oversizedBody = mapper.writeValueAsString(cmd) + " ".repeat(MAX_REQUEST_SIZE_BYTES);

        mockMvc
            .perform(post("/v1/process-instances").contentType(APPLICATION_JSON).content(oversizedBody))
            .andExpect(status().isOk());
    }

    @Test
    void should_allowVariableAbove8KB_when_propertyMissing() throws Exception {
        ProcessInstanceImpl processInstance = new ProcessInstanceImpl();
        processInstance.setId("1");
        processInstance.setProcessDefinitionKey("1");
        processInstance.setAppVersion("1");
        when(processRuntime.processInstance(any())).thenReturn(processInstance);

        Map<String, Object> variables = Map.of("bigVar", "x".repeat(9000));

        mockMvc
            .perform(
                put("/v1/process-instances/{processInstanceId}/variables", "1")
                    .contentType(APPLICATION_JSON)
                    .content(
                        mapper.writeValueAsString(
                            ProcessPayloadBuilder.setVariables()
                                .withProcessInstanceId("1")
                                .withVariables(variables)
                                .build()
                        )
                    )
            )
            .andExpect(status().isOk());
    }
}
