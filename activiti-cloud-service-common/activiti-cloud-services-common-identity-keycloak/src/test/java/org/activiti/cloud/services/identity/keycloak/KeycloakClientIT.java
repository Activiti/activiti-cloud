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
package org.activiti.cloud.services.identity.keycloak;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;
import org.activiti.cloud.services.identity.keycloak.client.KeycloakClient;
import org.activiti.cloud.services.identity.keycloak.model.KeycloakClientRepresentation;
import org.activiti.cloud.services.identity.keycloak.model.KeycloakGroup;
import org.activiti.cloud.services.identity.keycloak.model.KeycloakMappingsRepresentation;
import org.activiti.cloud.services.identity.keycloak.model.KeycloakRoleMapping;
import org.activiti.cloud.services.identity.keycloak.model.KeycloakUser;
import org.activiti.cloud.services.test.containers.KeycloakContainerApplicationInitializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.info.BuildProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.shaded.org.awaitility.Awaitility;

@SpringBootTest(
    classes = { KeycloakClientApplication.class },
    properties = {
        "keycloak.realm=activiti",
        "keycloak.use-resource-role-mappings=false",
        "identity.client.cache.cacheExpireAfterWrite=PT1s",
    }
)
@ContextConfiguration(initializers = { KeycloakContainerApplicationInitializer.class })
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class KeycloakClientIT {

    public static final String HR_GROUP_ID = "60c6753b-4f1c-498a-96d2-be6790fae09c";
    public static final String TEST_GROUP_NAME = "testgroup";
    public static final String ADMIN_USER_ID = "5f682999-d11d-4a42-bc42-86b7e6752223";
    public static final String ACTIVITI_USER_GROUP_ID = "60c6753b-4f1c-498a-96d2-be6790fae09c";
    public static final String ACTIVITI_MODELER = "ACTIVITI_MODELER";
    public static final String ACTIVITI_CLIENT_ID = "activiti";
    public static final String ACTIVITI_ADMIN = "ACTIVITI_ADMIN";
    public static final String DYNAMIC_GROUP_ID = "51331bf0-00e4-4eff-ad88-bad9511ac919";
    public static final String DYNAMIC_GROUP_NAME = "dynamic";
    public static final String DYNAMIC_ROLE_NAME = "DYNAMIC_ROLE";
    public static final String TEST_USER_PREFIX = "testKeycloakUser";
    private static final int DYNAMIC_USER_COUNT = 101;
    private static final int PARALLEL_CALLS = 10;

    @Autowired
    private KeycloakClient keycloakClient;

    @Autowired
    private TestKeycloakClient testKeycloakClient;

    @Autowired
    private CacheManager cacheManager;

    @MockitoBean
    private BuildProperties buildProperties;

    private final String ACTIVITI_USER_ROLE = "ACTIVITI_USER";
    private final String ACTIVITI_ADMIN_ROLE = ACTIVITI_ADMIN;

    @BeforeAll
    void addDynamicUsers() {
        deleteDynamicUsers();
        runInParallel(
            IntStream.range(0, DYNAMIC_USER_COUNT)
                .mapToObj(i -> (Runnable) () -> testKeycloakClient.addUser(newDynamicUser(TEST_USER_PREFIX + i)))
                .toList()
        );

        String clientId = getIdOfClient(ACTIVITI_CLIENT_ID);
        KeycloakRoleMapping dynamicRole = testKeycloakClient
            .getClientRoles(clientId)
            .stream()
            .filter(kRole -> kRole.getName().equals(DYNAMIC_ROLE_NAME))
            .findFirst()
            .get();
        runInParallel(
            findDynamicUsers()
                .stream()
                .map(
                    user ->
                        (Runnable) () ->
                            testKeycloakClient.addUserClientRoleMapping(user.getId(), clientId, List.of(dynamicRole))
                )
                .toList()
        );
    }

    @AfterAll
    void deleteDynamicUsers() {
        runInParallel(
            findDynamicUsers()
                .stream()
                .map(user -> (Runnable) () -> testKeycloakClient.deleteUser(user.getId()))
                .toList()
        );
    }

    @Test
    public void should_searchUsers() {
        List<KeycloakUser> users = keycloakClient.searchUsers("hr", 0, 50);

        assertThat(users).hasSize(3);
        assertThat(users).extracting("username").contains("hruser");
        assertThat(users).extracting("username").contains("hradmin");
        assertThat(users).extracting("username").contains("userdisabled");
    }

    @Test
    public void should_searchUsers_by_username() {
        List<KeycloakUser> users = keycloakClient.searchUsersByUsername("activiti-keycloak");

        assertThat(users).hasSize(1);
        assertThat(users).extracting("username").contains("service-account-activiti-keycloak");
    }

    @Test
    public void should_searchUsers_when_paginated() {
        List<KeycloakUser> usersPage1 = keycloakClient.searchUsers("hr", 0, 1);

        assertThat(usersPage1).hasSize(1);
        assertThat(usersPage1).extracting("username").contains("hradmin");

        List<KeycloakUser> usersPage2 = keycloakClient.searchUsers("hr", 1, 1);

        assertThat(usersPage2).hasSize(1);
        assertThat(usersPage2).extracting("username").contains("hruser");
    }

    @Test
    public void should_getUserGroups() {
        List<KeycloakUser> users = keycloakClient.searchUsers("hruser", 0, 50);
        List<KeycloakGroup> groups = keycloakClient.getUserGroups(users.getFirst().getId());

        assertThat(users).hasSize(1);
        assertThat(groups).extracting("name").contains("hr");
    }

    @Test
    public void should_searchGroups() {
        List<KeycloakGroup> groups = keycloakClient.searchGroups(TEST_GROUP_NAME, 0, 50);

        assertThat(groups).hasSize(1);
        assertThat(groups).extracting("name").contains("testgroup");
    }

    @Test
    public void should_searchGroups_when_paginated() {
        List<KeycloakGroup> groupsPage1 = keycloakClient.searchGroups("group", 0, 1);

        assertThat(groupsPage1).hasSize(1);
        assertThat(groupsPage1).extracting("name").contains("salesgroup");

        List<KeycloakGroup> groupsPage2 = keycloakClient.searchGroups("group", 1, 1);

        assertThat(groupsPage2).hasSize(1);
        assertThat(groupsPage2).extracting("name").contains("testgroup");
    }

    @Test
    public void should_getUserRoles() {
        List<KeycloakUser> users = keycloakClient.searchUsers("hruser", 0, 50);
        List<KeycloakRoleMapping> roles = keycloakClient.getUserRoleMapping(users.getFirst().getId());

        assertThat(roles).hasSize(1);
        assertThat(roles).extracting("name").contains(ACTIVITI_USER_ROLE);
    }

    @Test
    public void should_getGroupRoles() {
        List<KeycloakGroup> users = keycloakClient.searchGroups("salesgroup", 0, 50);
        List<KeycloakRoleMapping> roles = keycloakClient.getGroupRoleMapping(users.getFirst().getId());

        assertThat(roles).hasSize(1);
        assertThat(roles).extracting("name").contains(ACTIVITI_USER_ROLE);
    }

    @Test
    void shouldGetGroupRolesFromCache() {
        Cache cache = cacheManager.getCache("groupRoleMapping");
        cache.clear();
        List<KeycloakGroup> users = keycloakClient.searchGroups("salesgroup", 0, 50);
        String key = users.getFirst().getId();
        assertThat(cache.get(key)).isNull();

        List<KeycloakRoleMapping> roles = keycloakClient.getGroupRoleMapping(key);

        assertThat(roles).hasSize(1);
        assertThat(roles).extracting("name").contains("ACTIVITI_USER");

        assertThat(cache.get(key)).isNotNull();
        //check if the cache expires
        Awaitility.await().untilAsserted(() -> assertThat(cache.get(key)).isNull());
    }

    @Test
    void shouldGetUserGroupsCache() {
        Cache cache = cacheManager.getCache("userGroups");
        cache.clear();
        List<KeycloakUser> users = keycloakClient.searchUsers("hruser", 0, 50);
        String key = users.getFirst().getId();

        assertThat(cache.get(key)).isNull();

        List<KeycloakGroup> groups = keycloakClient.getUserGroups(key);

        assertThat(users).hasSize(1);
        assertThat(groups).extracting("name").contains("hr");

        assertThat(cache.get(key)).isNotNull();
        //check if the cache expires
        Awaitility.await().untilAsserted(() -> assertThat(cache.get(key)).isNull());
    }

    @Test
    void shouldGetUserRolesCache() {
        Cache cache = cacheManager.getCache("userRoleMapping");
        cache.clear();
        List<KeycloakUser> users = keycloakClient.searchUsers("hruser", 0, 50);
        String key = users.getFirst().getId();
        assertThat(cache.get(key)).isNull();

        List<KeycloakRoleMapping> roles = keycloakClient.getUserRoleMapping(key);

        assertThat(roles).hasSize(1);
        assertThat(roles).extracting("name").contains("ACTIVITI_USER");

        assertThat(cache.get(key)).isNotNull();
        //check if the cache expires
        Awaitility.await().untilAsserted(() -> assertThat(cache.get(key)).isNull());
    }

    @Test
    public void should_getClients() {
        List<KeycloakClientRepresentation> clients = keycloakClient.searchClients(null, 0, 50);

        assertThat(clients).extracting("clientId").contains(ACTIVITI_CLIENT_ID);
        assertThat(clients).extracting("clientId").contains("activiti-keycloak");
    }

    @Test
    public void should_getClients_when_paginated() {
        List<KeycloakClientRepresentation> clientPage1 = keycloakClient.searchClients(null, 0, 1);
        assertThat(clientPage1).hasSize(1);
        assertThat(clientPage1).extracting("clientId").contains("account");

        List<KeycloakClientRepresentation> clientPage2 = keycloakClient.searchClients(null, 1, 1);

        assertThat(clientPage2).hasSize(1);
        assertThat(clientPage2).extracting("clientId").contains("account-console");
    }

    @Test
    public void should_getClientsFilteredByClientId() {
        List<KeycloakClientRepresentation> clients = keycloakClient.searchClients("activiti-keycloak", 0, 50);

        assertThat(clients).hasSize(1);
        assertThat(clients).extracting("clientId").contains("activiti-keycloak");
    }

    @Test
    public void should_getUserClientRoles() {
        List<KeycloakUser> users = keycloakClient.searchUsers("testActivitiAdmin", 0, 50);
        List<KeycloakClientRepresentation> clients = keycloakClient.searchClients(ACTIVITI_CLIENT_ID, 0, 50);

        List<KeycloakRoleMapping> roles = keycloakClient.getUserClientRoleMapping(
            users.getFirst().getId(),
            clients.getFirst().getId()
        );

        assertThat(roles).hasSize(1);
        assertThat(roles).extracting("name").contains(ACTIVITI_ADMIN_ROLE);
    }

    @Test
    public void should_getGroupClientRoles() {
        List<KeycloakGroup> groups = keycloakClient.searchGroups("salesgroup", 0, 50);
        List<KeycloakClientRepresentation> clients = keycloakClient.searchClients(ACTIVITI_CLIENT_ID, 0, 50);

        List<KeycloakRoleMapping> roles = keycloakClient.getGroupClientRoleMapping(
            groups.getFirst().getId(),
            clients.getFirst().getId()
        );

        assertThat(roles).hasSize(1);
        assertThat(roles).extracting("name").contains(ACTIVITI_USER_ROLE);
    }

    @Test
    public void should_getClientRoles() {
        List<KeycloakClientRepresentation> clients = keycloakClient.searchClients(ACTIVITI_CLIENT_ID, 0, 50);
        List<KeycloakRoleMapping> roles = keycloakClient.getClientRoles(clients.getFirst().getId());
        assertThat(roles).isNotEmpty();
    }

    @Test
    public void should_addAndRemoveUserClientRoleMapping() {
        List<KeycloakClientRepresentation> clients = keycloakClient.searchClients(ACTIVITI_CLIENT_ID, 0, 50);
        String clientId = clients.getFirst().getId();
        List<KeycloakRoleMapping> kRoles = keycloakClient.getClientRoles(clients.getFirst().getId());
        KeycloakRoleMapping kRoleToAdd = kRoles
            .stream()
            .filter(kRole -> kRole.getName().equals(ACTIVITI_ADMIN_ROLE))
            .findFirst()
            .get();

        assertThat(userHasClientRole(ADMIN_USER_ID, clientId, ACTIVITI_ADMIN_ROLE)).isFalse();

        keycloakClient.addUserClientRoleMapping(ADMIN_USER_ID, clientId, List.of(kRoleToAdd));

        assertThat(userHasClientRole(ADMIN_USER_ID, clientId, ACTIVITI_ADMIN_ROLE)).isTrue();

        keycloakClient.removeUserClientRoleMapping(ADMIN_USER_ID, clientId, List.of(kRoleToAdd));
        assertThat(userHasClientRole(ADMIN_USER_ID, clientId, ACTIVITI_ADMIN_ROLE)).isFalse();
    }

    @Test
    public void should_addAndRemoveGroupClientRoleMapping() {
        List<KeycloakClientRepresentation> clients = keycloakClient.searchClients(ACTIVITI_CLIENT_ID, 0, 50);
        String clientId = clients.getFirst().getId();
        List<KeycloakRoleMapping> kRoles = keycloakClient.getClientRoles(clients.getFirst().getId());
        KeycloakRoleMapping kRoleToAdd = kRoles
            .stream()
            .filter(kRole -> kRole.getName().equals(ACTIVITI_USER_ROLE))
            .findFirst()
            .get();

        assertThat(groupHasClientRole(HR_GROUP_ID, clientId, ACTIVITI_USER_ROLE)).isFalse();

        keycloakClient.addGroupClientRoleMapping(HR_GROUP_ID, clientId, List.of(kRoleToAdd));

        assertThat(groupHasClientRole(HR_GROUP_ID, clientId, ACTIVITI_USER_ROLE)).isTrue();

        keycloakClient.removeGroupClientRoleMapping(HR_GROUP_ID, clientId, List.of(kRoleToAdd));
        assertThat(groupHasClientRole(HR_GROUP_ID, clientId, ACTIVITI_USER_ROLE)).isFalse();
    }

    private boolean userHasClientRole(String userId, String clientId, String roleName) {
        return keycloakClient
            .getUserClientRoleMapping(userId, clientId)
            .stream()
            .anyMatch(kRole -> kRole.getName().equals(roleName));
    }

    private boolean groupHasClientRole(String groupId, String clientId, String roleName) {
        return keycloakClient
            .getGroupClientRoleMapping(groupId, clientId)
            .stream()
            .anyMatch(kRole -> kRole.getName().equals(roleName));
    }

    @Test
    public void should_getUsersClientRoleMapping() {
        List<KeycloakClientRepresentation> clients = keycloakClient.searchClients(ACTIVITI_CLIENT_ID, 0, 50);
        String clientId = clients.getFirst().getId();
        List<KeycloakUser> users = keycloakClient.getUsersClientRoleMapping(clientId, ACTIVITI_ADMIN_ROLE);

        assertThat(users).hasSize(1);
        assertThat(users).extracting("username").contains("testactivitiadmin");
    }

    @Test
    public void should_getGroupsClientRoleMapping() {
        List<KeycloakClientRepresentation> clients = keycloakClient.searchClients(ACTIVITI_CLIENT_ID, 0, 50);
        String clientId = clients.getFirst().getId();
        List<KeycloakGroup> groups = keycloakClient.getGroupsClientRoleMapping(clientId, ACTIVITI_USER_ROLE);

        assertThat(groups).hasSize(1);
        assertThat(groups).extracting("name").contains("salesgroup");
    }

    @Test
    public void should_getUsers_by_groupId() {
        List<KeycloakUser> users = keycloakClient.getUsersByGroupId(HR_GROUP_ID);

        assertThat(users).hasSizeGreaterThanOrEqualTo(1);
    }

    @Test
    public void should_get101Users_by_groupId() {
        List<KeycloakUser> users = keycloakClient.getUsersByGroupId(DYNAMIC_GROUP_ID, 0, Integer.MAX_VALUE);

        assertThat(users).hasSize(101);
    }

    @Test
    public void should_get101Users_by_Role() {
        String clientId = getIdOfClient(ACTIVITI_CLIENT_ID);

        List<KeycloakUser> users = keycloakClient.getUsersClientRoleMapping(
            clientId,
            DYNAMIC_ROLE_NAME,
            0,
            Integer.MAX_VALUE
        );

        assertThat(users).hasSize(101);
    }

    private List<KeycloakUser> findDynamicUsers() {
        return testKeycloakClient.searchUsers(TEST_USER_PREFIX, 0, Integer.MAX_VALUE);
    }

    private TestKeycloakUser newDynamicUser(String username) {
        TestKeycloakUser user = new TestKeycloakUser();
        user.setUsername(username);
        user.setGroups(List.of(DYNAMIC_GROUP_NAME));
        return user;
    }

    private void runInParallel(List<Runnable> calls) {
        try (ExecutorService executor = Executors.newFixedThreadPool(PARALLEL_CALLS)) {
            calls
                .stream()
                .map(call -> CompletableFuture.runAsync(call, executor))
                .toList()
                .forEach(CompletableFuture::join);
        }
    }

    @Test
    public void should_getUserRoleMappingAvailable_by_userId() {
        List<KeycloakRoleMapping> roleMappings = keycloakClient.getUserRoleMappingAvailable(ADMIN_USER_ID);

        assertThat(roleMappings).hasSizeGreaterThanOrEqualTo(1);
    }

    @Test
    public void should_addUserRoleMapping() {
        KeycloakMappingsRepresentation userRoles = keycloakClient.getUserRoles(ADMIN_USER_ID);
        assertThat(userRoles.getRealmMappings())
            .extracting(KeycloakRoleMapping::getName)
            .doesNotContain(ACTIVITI_MODELER);

        List<KeycloakRoleMapping> roleMappings = keycloakClient.getUserRoleMappingAvailable(ADMIN_USER_ID);
        KeycloakRoleMapping activitiModelerRole = roleMappings
            .stream()
            .filter(role -> ACTIVITI_MODELER.equals(role.getName()))
            .findFirst()
            .get();

        keycloakClient.addRealmLevelUserRoleMapping(ADMIN_USER_ID, List.of(activitiModelerRole));

        Awaitility.await().untilAsserted(() ->
            assertThat(keycloakClient.getUserRoles(ADMIN_USER_ID).getRealmMappings())
                .extracting(KeycloakRoleMapping::getName)
                .contains(ACTIVITI_MODELER)
        );
    }

    @Test
    public void should_getAllGroupRoleMapping_by_groupId() {
        KeycloakMappingsRepresentation roleMappings = keycloakClient.getAllGroupRoleMapping(ACTIVITI_USER_GROUP_ID);

        assertThat(roleMappings.getRealmMappings()).hasSizeGreaterThanOrEqualTo(1);
        assertThat(roleMappings.getClientMappings()).isNullOrEmpty();
    }

    @Test
    public void should_getServiceAccountUserOfClient_by_clientId() {
        String idOfClient = getIdOfClient("activiti-keycloak");
        KeycloakUser userOfClient = keycloakClient.getServiceAccountUserOfClient(idOfClient);
        assertThat(userOfClient).isNotNull();
    }

    @Test
    public void should_searchClient() {
        List<KeycloakClientRepresentation> clients = keycloakClient.findByClientId(ACTIVITI_CLIENT_ID);
        assertThat(clients).hasSize(1);

        String idOfClient = clients.getFirst().getId();
        KeycloakClientRepresentation clientById = keycloakClient.getClientById(idOfClient);

        assertThat(clientById).isNotNull();
        assertThat(clientById.getClientId()).isEqualTo(ACTIVITI_CLIENT_ID);
    }

    @Test
    public void should_searchGroup() {
        List<KeycloakGroup> allGroups = keycloakClient.getAllGroups();

        assertThat(allGroups).hasSizeGreaterThan(0);

        KeycloakGroup groupById = keycloakClient.getGroupById(allGroups.getFirst().getId());
        assertThat(groupById).isNotNull();
    }

    @Test
    public void should_getGroup_By_Path() {
        String path = "hr";
        KeycloakGroup groupByPath = keycloakClient.getGroupByPath(path);

        assertThat(groupByPath).isNotNull();
        assertThat(groupByPath.getPath()).isEqualTo("/" + path);
    }

    @Test
    public void should_getUsers() {
        Integer countAllUsers = keycloakClient.countAllUsers();
        List<KeycloakUser> allUsers = keycloakClient.getAllUsers(countAllUsers);

        assertThat(allUsers).hasSizeGreaterThan(0);

        KeycloakUser userById = keycloakClient.getUserById(allUsers.getFirst().getId());
        assertThat(userById).isNotNull();
        assertThat(countAllUsers).isEqualTo(allUsers.size());
    }

    private String getIdOfClient(String clientId) {
        List<KeycloakClientRepresentation> clients = keycloakClient.findByClientId(clientId);
        return clients.getFirst().getId();
    }

    @Test
    public void should_countAllUser() {
        Integer countAllUsers = keycloakClient.countAllUsers();
        List<KeycloakUser> users = keycloakClient.searchUsers(null, 0, countAllUsers);

        assertThat(countAllUsers).isGreaterThan(0);
        assertThat(countAllUsers).isEqualTo(users.size());
    }
}
