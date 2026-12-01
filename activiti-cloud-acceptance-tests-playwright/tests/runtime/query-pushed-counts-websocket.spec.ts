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

import { activiti, expect } from '../../fixtures/services.fixture';
import { pollOptions } from '../../config/runtime/timeouts';
import { startCatalogProcessWithFirstTask } from '../../flows/start-process-with-first-task';
import type { PushedCountsSubscription } from '../../services/notifications';
import { openPushedCountsSubscription } from '../../services/notifications';

activiti.describe('Runtime — Query Pushed Counts WebSocket Subscription', { tag: ['@destructive'] }, () => {
    let activeSubscription: PushedCountsSubscription | undefined;
    let processIds: string[] = [];

    activiti.afterEach(async ({ runtimeBundleServiceTestUser }) => {
        activeSubscription?.close();
        activeSubscription = undefined;
        for (const processId of processIds) {
            await runtimeBundleServiceTestUser.processInstances.deleteProcessInstance(processId);
        }
        processIds = [];
    });

    activiti(
        'should push count increases as processes are started and their tasks are claimed',
        async ({
            runtimeBundleServiceTestUser,
            taskServiceTestUser,
            testUserContext,
        }) => {
            let taskIds: string[] = [];
            let runningCountBeforeStart = 0;
            let assignedCountBeforeClaim = 0;
            let queuedCountBeforeStart = 0;

            await activiti.step('When the user subscribes to all pushed count types', async () => {
                activeSubscription = await openPushedCountsSubscription({
                    accessToken: testUserContext.token,
                    countTypes: ['runningProcesses', 'assignedTasks', 'queuedTasks'],
                });
            });

            await activiti.step('And records the current running process and queued task counts', async () => {
                const startTime = Date.now();
                while (Date.now() - startTime < 30_000) {
                    const counts = activeSubscription!.getLatestCounts();
                    if (counts.runningProcesses && counts.queuedTasks && counts.assignedTasks) {
                        runningCountBeforeStart = counts.runningProcesses.count;
                        queuedCountBeforeStart = counts.queuedTasks.count;
                        break;
                    }
                    await new Promise((resolve) => setTimeout(resolve, 100));
                }
            });

            await activiti.step('When 3 processes with unassigned tasks are started', async () => {
                for (let i = 0; i < 3; i++) {
                    const { processInstance, task } = await startCatalogProcessWithFirstTask(
                        runtimeBundleServiceTestUser,
                        taskServiceTestUser,
                        'PROCESS_INSTANCE_WITH_SINGLE_TASK_AND_USER_CANDIDATES'
                    );
                    processIds.push(processInstance.id);
                    taskIds.push(task.id);
                }
            });

            await activiti.step('Then the running process count increases', async () => {
                await expect
                    .poll(
                        () => activeSubscription!.getLatestCounts().runningProcesses?.count ?? -1,
                        pollOptions()
                    )
                    .toBeGreaterThan(runningCountBeforeStart);
            });

            await activiti.step('And the queued task count increases', async () => {
                await expect
                    .poll(
                        () => activeSubscription!.getLatestCounts().queuedTasks?.count ?? -1,
                        pollOptions()
                    )
                    .toBeGreaterThan(queuedCountBeforeStart);
                assignedCountBeforeClaim = activeSubscription!.getLatestCounts().assignedTasks?.count ?? 0;
            });

            await activiti.step('When the user claims all tasks', async () => {
                for (const taskId of taskIds) {
                    const response = await taskServiceTestUser.tasks.claimTask(taskId);
                    expect(response.httpStatus).toBeLessThan(300);
                }
            });

            await activiti.step('Then the assigned task count increases', async () => {
                await expect
                    .poll(
                        () => activeSubscription!.getLatestCounts().assignedTasks?.count ?? -1,
                        pollOptions()
                    )
                    .toBeGreaterThan(assignedCountBeforeClaim);
            });
        }
    );
});
