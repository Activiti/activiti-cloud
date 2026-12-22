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
package org.activiti.cloud.common.properties;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.Assert;

@ConfigurationProperties("activiti.cloud.processing-data.variables")
public record VariableCleanupProperties(
    @DefaultValue("1h") Duration retentionTtl,
    @DefaultValue("PERSISTENT") VariableRetentionPolicy retentionPolicy,
    @DefaultValue("100") int cleanupBatchSize,
    @DefaultValue("10m") Duration cleanupInterval
) {
    public VariableCleanupProperties {
        Assert.notNull(cleanupInterval, "Variable cleanup interval is required");
        Assert.isTrue(cleanupInterval.isPositive(), "Variable cleanup interval must be greater than zero");
        Assert.isTrue(cleanupBatchSize > 0, "Variable cleanup batch size must be greater than zero");
        Assert.notNull(retentionPolicy, "Variable retention policy is required");
        Assert.notNull(retentionTtl, "Variable retention TTL is required");
        Assert.isTrue(!retentionTtl.isNegative(), "Variable retention TTL must not be negative");
    }
}
