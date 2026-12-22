package com.lifeos.bootstrap;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import javax.sql.DataSource;

import com.lifeos.identity.application.AdminBootstrap;
import com.lifeos.identity.application.InvitationRedemption;
import com.lifeos.identity.application.OperatorAdminRecovery;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

@Tag("integration")
class FoundationIntegrationTest {

    @Test
    void migratesPostgresAndServesOnlyAllowlistedRoutes() throws Exception {
        try (var postgres = new PostgreSQLContainer("postgres:18.7")) {
            postgres.start();

            var application = new SpringApplication(LifeOsApplication.class);
            application.setDefaultProperties(Map.of(
                    "LIFEOS_DATABASE_URL", postgres.getJdbcUrl(),
                    "LIFEOS_DATABASE_USER", postgres.getUsername(),
                    "LIFEOS_DATABASE_PASSWORD", postgres.getPassword(),
                    "LIFEOS_PORT", "0",
                    "LIFEOS_MANAGEMENT_PORT", "0",
                    "LIFEOS_SECURE_COOKIE", "false",
                    "LIFEOS_MODULE_PUBLISHER_EMAIL", "admin@example.test"));
            try (var original = browser(); var retained = browser(); var outsider = browser()) {
                String originalId;
                try (var context = (ServletWebServerApplicationContext) application.run("--spring.flyway.target=14")) {
                    var database = new JdbcTemplate(context.getBean(DataSource.class));
                    assertEquals(0L, database.queryForObject(
                            "SELECT row_version FROM lifeos.configuration_catalog WHERE id = 1", Long.class));
                    assertEquals(1, database.queryForObject(
                            "SELECT count(*) FROM lifeos.flyway_schema_history WHERE version = '1' AND success",
                            Integer.class));

                    assertEquals(1, database.queryForObject(
                            "SELECT count(*) FROM lifeos.flyway_schema_history WHERE version = '2' AND success",
                            Integer.class));
                    assertEquals(1, releaseReviewerPublishGrants(database));
                    verifyWorkspaceConstraints(database);
                    verifyInvitationRedemption(database, context.getBean(InvitationRedemption.class));

                    int port = context.getWebServer().getPort();
                    var status = get(port, "/api/v1/status");
                    assertEquals(200, status.statusCode());
                    assertTrue(status.body().contains("\"available\""));
                    assertEquals(401, get(port, "/api/v1/admin/modules").statusCode());
                    verifyIdentityHttp(port, database, context.getBean(AdminBootstrap.class));
                    seedDuplicateSubmissions(database, "legacy_applied_duplicate", "PUBLISHED");
                    seedDuplicateSubmissions(database, "legacy_pending_duplicate", "APPROVED");
                    seedDuplicateSubmissions(database, "legacy_solo_duplicate", "APPROVED");
                    database.update("""
                            UPDATE lifeos.module_releases SET solo_approval = TRUE
                            WHERE module_id = (SELECT id FROM lifeos.modules WHERE module_key = 'legacy_solo_duplicate')
                                AND state = 'APPROVED'
                            """);
                    int managementPort = context.getEnvironment().getRequiredProperty("local.management.port", Integer.class);
                    assertEquals(404, get(port, "/actuator/health").statusCode());
                    assertEquals(200, get(managementPort, "/actuator/health").statusCode());
                    assertEquals(401, get(managementPort, "/actuator/env").statusCode());
                    login(original, port, "admin", "fixture-admin-password");
                    originalId = field(get(original, port, "/api/v1/me/sessions").body(), "id");
                    login(retained, port, "admin", "fixture-admin-password");
                    login(outsider, port, "reader", "fixture-reader-password");
                }
                try (var context = (ServletWebServerApplicationContext) application.run()) {
                    int port = context.getWebServer().getPort();
                    String path = "/api/v1/me/sessions/" + originalId;
                    assertEquals(200, get(original, port, "/api/v1/me").statusCode());
                    assertEquals(200, get(retained, port, "/api/v1/me").statusCode());
                    assertEquals(404, delete(outsider, port, path).statusCode());
                    assertEquals(404, delete(original, port, path).statusCode());
                    assertEquals(204, delete(retained, port, path).statusCode());
                    assertEquals(401, get(original, port, "/api/v1/me").statusCode());
                    assertEquals(200, get(retained, port, "/api/v1/me").statusCode());
                    var database = new JdbcTemplate(context.getBean(DataSource.class));
                    assertEquals(1, database.queryForObject(
                            "SELECT count(*) FROM lifeos.flyway_schema_history WHERE version = '15' AND success",
                            Integer.class));
                    assertEquals(1, database.queryForObject(
                            "SELECT count(*) FROM lifeos.flyway_schema_history WHERE version = '16' AND success",
                            Integer.class));
                    assertEquals(1, database.queryForObject(
                            "SELECT count(*) FROM lifeos.flyway_schema_history WHERE version = '17' AND success",
                            Integer.class));
                    assertEquals(1, database.queryForObject(
                            "SELECT count(*) FROM lifeos.flyway_schema_history WHERE version = '18' AND success",
                            Integer.class));
                    assertEquals(1, database.queryForObject(
                            "SELECT count(*) FROM lifeos.flyway_schema_history WHERE version = '19' AND success",
                            Integer.class));
                    verifyPersonalLedger(port, retained, outsider, database);
                    assertEquals(0, releaseReviewerPublishGrants(database));
                    verifyMigratedReleaseHistory(port, retained, database);
                    verifyWorkspaceAccess(port, retained, outsider, database);
                    verifyWorkspaceManagement(port, retained, outsider, database);
                    verifyRecovery(port, retained, outsider, database);
                    verifyOperatorRecovery(port, retained, database, context.getBean(OperatorAdminRecovery.class));
                    verifyAccountAdministration(port, retained, database);
                    verifyReadingTrackerApi(port, retained, database);
                    verifyCustomGlobalRoles(port, retained, database);
                    verifyCustomWorkspaceRoles(port, retained, database);
                }
                try (var context = (ServletWebServerApplicationContext) application.run(
                        "--lifeos.releases.allow-solo-approval=true")) {
                    verifySoloPublication(context.getWebServer().getPort(), retained,
                            new JdbcTemplate(context.getBean(DataSource.class)));
                }
            }
        }
    }

    private void verifyPersonalLedger(int port, HttpClient owner, HttpClient other, JdbcTemplate database) throws Exception {
        String root = "/api/v1/finance";
        String accounts = root + "/accounts";
        String transactions = root + "/transactions";
        String ownerCsrf = csrf(owner, port);
        String cash = UUID.randomUUID().toString();
        String savings = UUID.randomUUID().toString();
        String yen = UUID.randomUUID().toString();
        String foreign = UUID.randomUUID().toString();
        String cashRequest = "{\"requestId\":\"" + cash + "\",\"name\":\"Cash\",\"currency\":\"INR\"}";
        assertEquals(401, get(port, root + "/ledger").statusCode());
        assertEquals(403, post(owner, port, accounts, "application/json", cashRequest, null).statusCode());
        assertEquals(201, post(owner, port, accounts, "application/json", cashRequest, ownerCsrf).statusCode());
        assertEquals(201, post(owner, port, accounts, "application/json", cashRequest, ownerCsrf).statusCode());
        assertEquals(409, post(owner, port, accounts, "application/json", cashRequest.replace("Cash", "Other"), ownerCsrf).statusCode());
        assertEquals(201, post(owner, port, accounts, "application/json",
                cashRequest.replace(cash, savings).replace("Cash", "Savings"), ownerCsrf).statusCode());
        assertEquals(201, post(owner, port, accounts, "application/json",
                cashRequest.replace(cash, yen).replace("Cash", "Yen").replace("INR", "JPY"), ownerCsrf).statusCode());
        assertEquals(201, post(other, port, accounts, "application/json",
                cashRequest.replace(cash, foreign).replace("Cash", "Other account"), csrf(other, port)).statusCode());

        String income = """
                {"requestId":"%s","kind":"INCOME","toAccountId":"%s","amount":"100.10","note":"Fixture income"}
                """.formatted(UUID.randomUUID(), cash);
        assertEquals(201, post(owner, port, transactions, "application/json", income, ownerCsrf).statusCode());
        String expense = """
                {"requestId":"%s","kind":"EXPENSE","fromAccountId":"%s","amount":"0.20"}
                """.formatted(UUID.randomUUID(), cash);
        assertEquals(201, post(owner, port, transactions, "application/json", expense, ownerCsrf).statusCode());
        assertEquals(422, post(owner, port, transactions, "application/json", income.replace("100.10", "0.001"), ownerCsrf).statusCode());
        assertEquals(422, post(owner, port, transactions, "application/json", income.replace(cash, yen), ownerCsrf).statusCode());
        assertEquals(404, post(owner, port, transactions, "application/json", income.replace(cash, foreign), ownerCsrf).statusCode());

        String transfer = """
                {"requestId":"%s","kind":"TRANSFER","fromAccountId":"%s","toAccountId":"%s","amount":"25.40"}
                """.formatted(UUID.randomUUID(), cash, savings);
        assertEquals(422, post(owner, port, transactions, "application/json", transfer.replace(savings, yen), ownerCsrf).statusCode());
        var request = HttpRequest.newBuilder(uri(port, transactions)).timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json").header("X-CSRF-TOKEN", ownerCsrf)
                .POST(HttpRequest.BodyPublishers.ofString(transfer)).build();
        var first = owner.sendAsync(request, HttpResponse.BodyHandlers.ofString());
        var second = owner.sendAsync(request, HttpResponse.BodyHandlers.ofString());
        assertEquals(201, first.get().statusCode(), first.get().body());
        assertEquals(201, second.get().statusCode(), second.get().body());
        assertEquals(first.get().body(), second.get().body());
        assertEquals(409, post(owner, port, transactions, "application/json", transfer.replace("25.40", "26.40"), ownerCsrf).statusCode());

        var response = get(owner, port, root + "/ledger");
        assertEquals(200, response.statusCode());
        assertEquals("no-store", response.headers().firstValue("Cache-Control").orElseThrow());
        var json = JsonMapper.builder().build();
        var ledger = json.readTree(response.body());
        assertEquals(3, ledger.get("accounts").size());
        assertEquals("74.50", ledger.at("/accounts/0/balance").asString());
        assertEquals("25.40", ledger.at("/accounts/1/balance").asString());
        assertEquals("0", ledger.at("/accounts/2/balance").asString());
        assertEquals(3, ledger.get("recentTransactions").size());
        var foreignLedger = json.readTree(get(other, port, root + "/ledger").body());
        assertEquals(1, foreignLedger.get("accounts").size());
        assertEquals(foreign, foreignLedger.at("/accounts/0/id").asString());
        assertEquals(0, foreignLedger.get("recentTransactions").size());
        assertEquals(0, database.queryForObject("""
                SELECT count(*) FROM (
                    SELECT workspace_id, transaction_id, currency FROM lifeos.finance_postings
                    GROUP BY workspace_id, transaction_id, currency
                    HAVING count(*) <> 2 OR sum(amount) <> 0
                ) unbalanced
                """, Integer.class));
        assertEquals(3, database.queryForObject("""
                SELECT count(*) FROM lifeos.audit_events
                WHERE action = 'finance.transaction.post' AND summary = '{}'::jsonb
                """, Integer.class));
    }

    private int releaseReviewerPublishGrants(JdbcTemplate database) {
        return database.queryForObject("""
                SELECT count(*) FROM lifeos.role_permissions rp
                JOIN lifeos.roles r ON r.id = rp.role_id
                JOIN lifeos.permissions p ON p.id = rp.permission_id
                WHERE r.code = 'RELEASE_ADMIN' AND p.code = 'module.publish'
                """, Integer.class);
    }

    private void seedDuplicateSubmissions(JdbcTemplate database, String key, String survivingState) {
        UUID module = UUID.randomUUID();
        UUID admin = accountId(database, "admin@example.test");
        boolean published = "PUBLISHED".equals(survivingState);
        String definition = """
                {"name":"Legacy fixture","fields":[{"id":"title","label":"Title","type":"TEXT","required":true}],
                 "form":["title"],"columns":["title"]}
                """;
        database.update("INSERT INTO lifeos.modules (id, module_key, created_by) VALUES (?, ?, ?)", module, key, admin);
        database.update("""
                INSERT INTO lifeos.module_versions (module_id, version, definition, published_at)
                VALUES (?, 1, CAST(? AS jsonb), CASE WHEN ? THEN CURRENT_TIMESTAMP END)
                """, module, definition, published);
        if (published) {
            database.update("UPDATE lifeos.modules SET active_version = 1 WHERE id = ?", module);
        }
        database.update("""
                INSERT INTO lifeos.module_releases (id, module_id, target_version, target_revision,
                    definition, kind, state, submitted_by, submitted_at, applied_at)
                SELECT gen_random_uuid(), ?, 1, 0, CAST(? AS jsonb), 'PUBLISH', state, ?,
                    CURRENT_TIMESTAMP - INTERVAL '1 minute',
                    CASE WHEN state = 'PUBLISHED' THEN CURRENT_TIMESTAMP END
                FROM (VALUES ('IN_REVIEW'), (?)) AS duplicate(state)
                """, module, definition, admin, survivingState);
    }

    private void verifyMigratedReleaseHistory(int port, HttpClient admin, JdbcTemplate database) throws Exception {
        assertEquals(4, database.queryForObject("""
                SELECT count(*) FROM lifeos.module_releases r JOIN lifeos.modules m ON m.id = r.module_id
                WHERE m.module_key IN ('legacy_applied_duplicate', 'legacy_pending_duplicate')
                """, Integer.class));
        assertEquals(2, database.queryForObject("""
                SELECT count(*) FROM lifeos.module_releases r JOIN lifeos.modules m ON m.id = r.module_id
                WHERE m.module_key IN ('legacy_applied_duplicate', 'legacy_pending_duplicate') AND r.superseded
                """, Integer.class));
        for (var fixture : Map.of("legacy_applied_duplicate", "PUBLISHED",
                                  "legacy_pending_duplicate", "APPROVED").entrySet()) {
            String key = fixture.getKey();
            String module = "/api/v1/admin/modules/" + key;
            var overview = get(admin, port, module + "/releases");
            assertEquals(200, overview.statusCode());
            assertTrue(overview.body().contains("\"state\":\"" + fixture.getValue() + "\""));
            assertFalse(overview.body().contains("IN_REVIEW"));
            UUID duplicate = database.queryForObject("""
                    SELECT r.id FROM lifeos.module_releases r JOIN lifeos.modules m ON m.id = r.module_id
                    WHERE m.module_key = ? AND r.superseded
                    """, UUID.class, key);
            assertEquals(409, releaseAction(admin, port, module, duplicate.toString(), "review",
                    "{\"decision\":\"CHANGES_REQUESTED\"}").statusCode());
            if ("APPROVED".equals(fixture.getValue())) {
                var retry = submitRelease(admin, port, module, "PUBLISH", 1, 0);
                assertEquals(201, retry.statusCode());
                assertEquals(field(overview.body(), "id"), field(retry.body(), "id"));
            }
        }
        String solo = "/api/v1/admin/modules/legacy_solo_duplicate";
        String priorApproval = field(get(admin, port, solo + "/releases").body(), "id");
        var resubmitted = submitRelease(admin, port, solo, "PUBLISH", 1, 0);
        assertEquals(201, resubmitted.statusCode());
        assertTrue(resubmitted.body().contains("\"state\":\"IN_REVIEW\""));
        assertFalse(get(admin, port, solo + "/releases").body().contains(priorApproval));
        assertEquals(Boolean.TRUE, database.queryForObject(
                "SELECT superseded FROM lifeos.module_releases WHERE id = ?", Boolean.class, UUID.fromString(priorApproval)));
    }

    private void verifyWorkspaceAccess(int port, HttpClient admin, HttpClient reader, JdbcTemplate database)
            throws Exception {
        String path = "/api/v1/workspaces";
        assertEquals(401, get(port, path).statusCode());
        UUID adminUser = database.queryForObject(
                "SELECT id FROM lifeos.users WHERE email = 'admin@example.test'", UUID.class);
        UUID readerUser = database.queryForObject(
                "SELECT id FROM lifeos.users WHERE email = 'reader@example.test'", UUID.class);
        UUID readerHome = database.queryForObject(
                "SELECT id FROM lifeos.workspaces WHERE owner_id = ? AND kind = 'PERSONAL'", UUID.class, readerUser);
        assertEquals(200, get(reader, port, path + "/" + readerHome).statusCode());
        assertEquals(404, get(admin, port, path + "/" + readerHome).statusCode());
        assertEquals(404, get(admin, port, path + "/" + UUID.randomUUID()).statusCode());
        assertFalse(get(admin, port, path).body().contains(readerHome.toString()));

        UUID shared = UUID.randomUUID();
        database.update("""
                INSERT INTO lifeos.workspaces (id, owner_id, kind, name)
                VALUES (?, ?, 'SHARED', 'Shared reading')
                """, shared, adminUser);
        database.update("INSERT INTO lifeos.workspace_members (workspace_id, user_id) VALUES (?, ?), (?, ?)",
                shared, adminUser, shared, readerUser);
        String grantViewer = """
                INSERT INTO lifeos.user_role_assignments (id, user_id, role_id, workspace_id, granted_by)
                SELECT ?, ?, id, ?, ? FROM lifeos.roles WHERE code = 'WORKSPACE_VIEWER'
                """;
        UUID globalGrant = UUID.randomUUID();
        database.update(grantViewer, globalGrant, readerUser, null, adminUser);
        assertEquals(404, get(reader, port, path + "/" + shared).statusCode());
        assertEquals(404, get(admin, port, path + "/" + shared).statusCode());
        assertFalse(get(reader, port, path).body().contains(shared.toString()));

        UUID scopedGrant = UUID.randomUUID();
        database.update(grantViewer, scopedGrant, readerUser, shared, adminUser);
        var directory = get(reader, port, path);
        assertEquals(200, directory.statusCode());
        assertTrue(directory.body().contains(shared.toString()));
        assertEquals(200, get(reader, port, path + "/" + shared).statusCode());
        assertEquals(404, get(admin, port, path + "/" + shared).statusCode());

        database.update("DELETE FROM lifeos.user_role_assignments WHERE id IN (?, ?)", scopedGrant, globalGrant);
        assertEquals(404, get(reader, port, path + "/" + shared).statusCode());
        assertFalse(get(reader, port, path).body().contains(shared.toString()));
    }

    private void verifyWorkspaceManagement(int port, HttpClient admin, HttpClient owner, JdbcTemplate database)
            throws Exception {
        var created = post(owner, port, "/api/v1/workspaces", "application/json",
                "{\"name\":\"Reading club\"}", csrf(owner, port));
        assertEquals(201, created.statusCode());
        UUID workspace = UUID.fromString(field(created.body(), "id"));
        UUID adminId = database.queryForObject(
                "SELECT id FROM lifeos.users WHERE email = 'admin@example.test'", UUID.class);
        UUID ownerId = database.queryForObject(
                "SELECT id FROM lifeos.users WHERE email = 'reader@example.test'", UUID.class);
        UUID candidateId = database.queryForObject(
                "SELECT id FROM lifeos.users WHERE email = 'member@example.test'", UUID.class);
        String path = "/api/v1/workspaces/" + workspace;
        String members = path + "/members";
        assertEquals(200, get(owner, port, members).statusCode());
        assertEquals(404, get(admin, port, members).statusCode());
        assertEquals(404, setWorkspaceRole(admin, port, members + "/" + adminId, "WORKSPACE_MANAGER").statusCode());
        assertEquals(400, setWorkspaceRole(owner, port, members + "/" + adminId, "SUPER_ADMIN").statusCode());

        assertEquals(204, setWorkspaceRole(owner, port, members + "/" + adminId, "WORKSPACE_VIEWER").statusCode());
        assertEquals(200, get(admin, port, path).statusCode());
        assertEquals(404, get(admin, port, members).statusCode());
        assertEquals(204, setWorkspaceRole(owner, port, members + "/" + adminId, "WORKSPACE_MANAGER").statusCode());
        assertEquals(200, get(admin, port, members).statusCode());
        assertEquals(403, delete(admin, port, members + "/" + ownerId).statusCode());
        assertEquals(403, setWorkspaceRole(admin, port, members + "/" + candidateId, "WORKSPACE_MANAGER").statusCode());
        assertEquals(204, setWorkspaceRole(admin, port, members + "/" + candidateId, "WORKSPACE_VIEWER").statusCode());
        assertEquals(204, delete(owner, port, members + "/" + adminId).statusCode());
        assertEquals(404, get(admin, port, path).statusCode());
        assertEquals(1, database.queryForObject("""
                SELECT count(*) FROM lifeos.audit_events
                WHERE workspace_id = ? AND action = 'workspace.member.remove' AND resource_id = ?
                """, Integer.class, workspace, adminId));
    }

    private HttpResponse<String> setWorkspaceRole(HttpClient client, int port, String path, String role)
            throws Exception {
        return putJson(client, port, path, "{\"role\":\"" + role + "\"}");
    }

    private HttpResponse<String> putJson(HttpClient client, int port, String path, String body)
            throws Exception {
        var request = HttpRequest.newBuilder(uri(port, path)).timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json").header("X-CSRF-TOKEN", csrf(client, port))
                .PUT(HttpRequest.BodyPublishers.ofString(body)).build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private void verifyRecovery(int port, HttpClient admin, HttpClient reader, JdbcTemplate database)
            throws Exception {
        String issuePath = "/api/v1/admin/password-resets";
        String target = "{\"email\":\"reader@example.test\"}";
        assertEquals(403, post(reader, port, issuePath, "application/json", target, csrf(reader, port)).statusCode());
        var expired = post(admin, port, issuePath, "application/json", target, csrf(admin, port));
        assertEquals(201, expired.statusCode());
        database.update("UPDATE lifeos.password_resets SET expires_at = CURRENT_TIMESTAMP - interval '1 minute'");
        try (var recovering = browser(); var secondReader = browser()) {
            login(secondReader, port, "reader", "fixture-reader-password");
            assertEquals(400, reset(recovering, port, field(expired.body(), "token")).statusCode());
            var issued = post(admin, port, issuePath, "application/json", target, csrf(admin, port));
            assertEquals(201, issued.statusCode());
            String code = field(issued.body(), "token");
            assertEquals(204, reset(recovering, port, code).statusCode());
            assertEquals(400, reset(recovering, port, code).statusCode());
            assertEquals(401, get(reader, port, "/api/v1/me").statusCode());
            assertEquals(401, get(secondReader, port, "/api/v1/me").statusCode());
            assertEquals(401, post(recovering, port, "/api/v1/auth/login", "application/x-www-form-urlencoded",
                    "email=reader%40example.test&password=fixture-reader-password", csrf(recovering, port)).statusCode());
            login(recovering, port, "reader", "fixture-new-password");
            login(secondReader, port, "reader", "fixture-new-password");
            assertEquals(204, delete(recovering, port, "/api/v1/me/sessions").statusCode());
            assertEquals(401, get(recovering, port, "/api/v1/me").statusCode());
            assertEquals(401, get(secondReader, port, "/api/v1/me").statusCode());
            assertEquals(200, get(admin, port, "/api/v1/me").statusCode());
        }
    }

    private void verifyOperatorRecovery(int port, HttpClient admin, JdbcTemplate database,
                                        OperatorAdminRecovery operator) throws Exception {
        String adminEmail = "admin@example.test";
        assertThrows(IllegalStateException.class,
                () -> operator.recover("reader@example.test", "fixture-recovered-password"));
        var outstanding = post(admin, port, "/api/v1/admin/password-resets", "application/json",
                "{\"email\":\"admin@example.test\"}", csrf(admin, port));
        assertEquals(201, outstanding.statusCode());

        var temporaryGrant = UUID.randomUUID();
        database.update("""
                INSERT INTO lifeos.user_role_assignments (id, user_id, role_id, granted_by)
                SELECT ?, recipient.id, role.id, administrator.id
                FROM lifeos.users recipient, lifeos.roles role, lifeos.users administrator
                WHERE recipient.email = 'reader@example.test' AND role.code = 'SUPER_ADMIN'
                    AND administrator.email = 'admin@example.test'
                """, temporaryGrant);
        assertThrows(IllegalStateException.class, () -> operator.recover(adminEmail, "fixture-recovered-password"));
        database.update("DELETE FROM lifeos.user_role_assignments WHERE id = ?", temporaryGrant);

        database.update("UPDATE lifeos.users SET status = 'DISABLED' WHERE email = ?", adminEmail);
        assertThrows(IllegalStateException.class, () -> operator.recover(adminEmail, "fixture-recovered-password"));
        database.update("UPDATE lifeos.users SET status = 'LOCKED' WHERE email = ?", adminEmail);
        operator.recover(adminEmail, "fixture-recovered-password");
        assertEquals(1, database.queryForObject("""
                SELECT count(*) FROM lifeos.audit_events
                WHERE action = 'password.reset.operator' AND actor_id IS NULL
                """, Integer.class));
        assertEquals(401, get(admin, port, "/api/v1/me").statusCode());
        assertEquals(400, reset(admin, port, field(outstanding.body(), "token")).statusCode());
        login(admin, port, "admin", "fixture-recovered-password");
    }

    private void verifyAccountAdministration(int port, HttpClient admin, JdbcTemplate database)
            throws Exception {
        String path = "/api/v1/admin/users";
        UUID adminId = accountId(database, "admin@example.test");
        UUID readerId = accountId(database, "reader@example.test");
        UUID inviteeId = accountId(database, "invitee@example.test");
        String rolePath = path + "/" + readerId + "/global-roles/USER_MANAGEMENT_ADMIN";
        String inviteeStatus = path + "/" + inviteeId + "/status";
        try (var manager = browser(); var invitee = browser()) {
            login(manager, port, "reader", "fixture-new-password");
            login(invitee, port, "invitee", "fixture-password");
            assertEquals(403, get(manager, port, path).statusCode());
            assertTrue(get(admin, port, "/api/v1/me").body().matches("(?s).*\"canManageRoles\"\\s*:\\s*true.*"));
            assertTrue(get(manager, port, "/api/v1/me").body().matches("(?s).*\"canManageUsers\"\\s*:\\s*false.*"));
            assertEquals(403, putJson(admin, port, path + "/" + adminId + "/status",
                    "{\"status\":\"DISABLED\"}").statusCode());
            assertEquals(403, delete(admin, port,
                    path + "/" + adminId + "/global-roles/SUPER_ADMIN").statusCode());
            assertEquals(204, putJson(admin, port, rolePath, "{}").statusCode());
            assertEquals(401, get(manager, port, "/api/v1/me").statusCode());

            login(manager, port, "reader", "fixture-new-password");
            assertEquals(200, get(manager, port, path + "?limit=2").statusCode());
            assertTrue(get(manager, port, "/api/v1/me").body().matches("(?s).*\"canManageUsers\"\\s*:\\s*true.*"));
            assertTrue(get(manager, port, "/api/v1/me").body().matches("(?s).*\"canManageRoles\"\\s*:\\s*false.*"));
            assertEquals(400, get(manager, port, path + "?limit=101").statusCode());
            assertEquals(403, putJson(manager, port, path + "/" + inviteeId + "/global-roles/SUPER_ADMIN",
                    "{}").statusCode());
            assertEquals(403, putJson(manager, port, path + "/" + adminId + "/status",
                    "{\"status\":\"DISABLED\"}").statusCode());

            assertEquals(204, putJson(manager, port, inviteeStatus, "{\"status\":\"DISABLED\"}").statusCode());
            assertEquals(401, get(invitee, port, "/api/v1/me").statusCode());
            assertEquals(401, post(invitee, port, "/api/v1/auth/login", "application/x-www-form-urlencoded",
                    "email=invitee%40example.test&password=fixture-password", csrf(invitee, port)).statusCode());
            assertEquals(204, putJson(manager, port, inviteeStatus, "{\"status\":\"ACTIVE\"}").statusCode());
            login(invitee, port, "invitee", "fixture-password");

            assertEquals(204, delete(admin, port, rolePath).statusCode());
            assertEquals(401, get(manager, port, "/api/v1/me").statusCode());
            login(manager, port, "reader", "fixture-new-password");
            assertEquals(403, get(manager, port, path).statusCode());
            assertEquals(4, database.queryForObject("""
                    SELECT count(*) FROM lifeos.audit_events
                    WHERE action IN ('user.status.DISABLED', 'user.status.ACTIVE',
                                     'role.grant.USER_MANAGEMENT_ADMIN', 'role.revoke.USER_MANAGEMENT_ADMIN')
                    """, Integer.class));
        }
    }

    private void verifyCustomGlobalRoles(int port, HttpClient admin, JdbcTemplate database) throws Exception {
        String roles = "/api/v1/admin/roles";
        String readerRole = "/api/v1/admin/users/" + accountId(database, "reader@example.test")
                + "/global-roles/CUSTOM_INVITER";
        String adminRole = "/api/v1/admin/users/" + accountId(database, "admin@example.test")
                + "/global-roles/CUSTOM_INVITER";
        String definition = """
                {"code":"CUSTOM_INVITER","name":"Inviter","scope":"GLOBAL","permissions":["user.invite"]}
                """;
        String change = """
                {"revision":0,"name":"Account manager","permissions":["user.manage"]}
                """;
        try (var reader = browser()) {
            login(reader, port, "reader", "fixture-new-password");
            assertEquals(401, get(port, roles).statusCode());
            assertEquals(403, get(reader, port, roles).statusCode());
            assertEquals(403, post(reader, port, roles, "application/json", definition, csrf(reader, port)).statusCode());
            assertEquals(400, post(admin, port, roles, "application/json",
                    definition.replace("user.invite", "module.publish"), csrf(admin, port)).statusCode());
            assertEquals(400, post(admin, port, roles, "application/json",
                    definition.replace("user.invite", "role.manage"), csrf(admin, port)).statusCode());
            assertEquals(400, post(admin, port, roles, "application/json",
                    definition.replace("user.invite", "record.read"), csrf(admin, port)).statusCode());
            var created = post(admin, port, roles, "application/json", definition, csrf(admin, port));
            assertEquals(201, created.statusCode(), created.body());
            UUID id = UUID.fromString(field(created.body(), "id"));
            String role = roles + "/" + id;
            assertTrue(get(admin, port, roles).body().contains("CUSTOM_INVITER"));
            assertEquals(409, post(admin, port, roles, "application/json", definition, csrf(admin, port)).statusCode());
            UUID superAdmin = database.queryForObject("SELECT id FROM lifeos.roles WHERE code = 'SUPER_ADMIN'", UUID.class);
            assertEquals(404, putJson(admin, port, roles + "/" + superAdmin, change).statusCode());
            assertEquals(403, putJson(admin, port, adminRole, "{}").statusCode());
            assertEquals(204, putJson(admin, port, readerRole, "{}").statusCode());
            assertEquals(401, get(reader, port, "/api/v1/me").statusCode());
            login(reader, port, "reader", "fixture-new-password");
            assertTrue(get(reader, port, "/api/v1/me").body().matches("(?s).*\"canInvite\"\\s*:\\s*true.*"));
            assertEquals(403, get(reader, port, "/api/v1/admin/users").statusCode());
            assertEquals(409, delete(admin, port, role + "?revision=0").statusCode());
            var updated = putJson(admin, port, role, change);
            assertEquals(200, updated.statusCode(), updated.body());
            assertEquals(409, putJson(admin, port, role, change).statusCode());
            assertEquals(401, get(reader, port, "/api/v1/me").statusCode());
            login(reader, port, "reader", "fixture-new-password");
            assertEquals(200, get(reader, port, "/api/v1/admin/users").statusCode());
            assertTrue(get(reader, port, "/api/v1/me").body().matches("(?s).*\"canInvite\"\\s*:\\s*false.*"));
            assertEquals(204, delete(admin, port, readerRole).statusCode());
            assertEquals(401, get(reader, port, "/api/v1/me").statusCode());
            assertEquals(204, delete(admin, port, role + "?revision=1").statusCode());
            assertEquals(3, database.queryForObject("""
                    SELECT count(*) FROM lifeos.audit_events
                    WHERE resource_id = ? AND resource_type = 'role' AND action LIKE 'role.definition.%'
                    """, Integer.class, id));
        }
    }

    private void verifyCustomWorkspaceRoles(int port, HttpClient admin, JdbcTemplate database) throws Exception {
        String roles = "/api/v1/admin/roles";
        String workspaceRoot = "/api/v1/workspaces";
        UUID inviteeId = accountId(database, "invitee@example.test");
        String definition = """
                {"code":"CUSTOM_CONTRIBUTOR","name":"Contributor","scope":"WORKSPACE",
                 "permissions":["workspace.read","record.read","record.write.own"]}
                """;
        String downgrade = """
                {"revision":0,"name":"Reader","permissions":["workspace.read","record.read"]}
                """;
        try (var owner = browser(); var invitee = browser()) {
            login(owner, port, "reader", "fixture-new-password");
            login(invitee, port, "invitee", "fixture-password");
            assertEquals(400, post(admin, port, roles, "application/json",
                    definition.replace("record.read", "workspace.members.manage"), csrf(admin, port)).statusCode());
            var created = post(admin, port, roles, "application/json", definition, csrf(admin, port));
            assertEquals(201, created.statusCode(), created.body());
            String role = roles + "/" + field(created.body(), "id");
            assertEquals(400, putJson(admin, port, "/api/v1/admin/users/" + inviteeId
                    + "/global-roles/CUSTOM_CONTRIBUTOR", "{}").statusCode());
            var workspace = post(owner, port, workspaceRoot, "application/json",
                    "{\"name\":\"Custom roles\"}", csrf(owner, port));
            assertEquals(201, workspace.statusCode(), workspace.body());
            String path = workspaceRoot + "/" + field(workspace.body(), "id");
            String adminMember = path + "/members/" + accountId(database, "admin@example.test");
            String inviteeMember = path + "/members/" + inviteeId;
            assertEquals(404, get(invitee, port, path + "/member-roles").statusCode());
            assertTrue(get(owner, port, path + "/member-roles").body().contains("CUSTOM_CONTRIBUTOR"));
            assertEquals(204, setWorkspaceRole(owner, port, adminMember, "WORKSPACE_MANAGER").statusCode());
            assertEquals("[]", get(admin, port, path + "/member-roles").body());
            assertEquals(403, setWorkspaceRole(admin, port, inviteeMember, "CUSTOM_CONTRIBUTOR").statusCode());
            assertEquals(204, setWorkspaceRole(owner, port, inviteeMember, "CUSTOM_CONTRIBUTOR").statusCode());
            assertTrue(get(owner, port, path + "/members").body().contains("CUSTOM_CONTRIBUTOR"));
            String records = path + "/modules/reading_tracker/records";
            String id = createReadingRecord(invitee, port, records);
            String privateWorkspace = field(get(owner, port, "/api/v1/me").body(), "personalWorkspaceId");
            assertEquals(404, get(invitee, port, workspaceRoot + "/" + privateWorkspace).statusCode());
            assertEquals(204, setWorkspaceRole(owner, port, adminMember, "CUSTOM_CONTRIBUTOR").statusCode());
            assertEquals(403, putJson(admin, port, role, downgrade).statusCode());
            assertEquals(204, delete(owner, port, adminMember).statusCode());
            var updated = putJson(admin, port, role, downgrade);
            assertEquals(200, updated.statusCode(), updated.body());
            assertEquals(200, get(invitee, port, records + "/" + id).statusCode());
            assertEquals(403, post(invitee, port, records, "application/json",
                    "{\"data\":{\"title\":\"Denied\"}}", csrf(invitee, port)).statusCode());
            assertEquals(204, delete(owner, port, inviteeMember).statusCode());
            assertEquals(404, get(invitee, port, records + "/" + id).statusCode());
            assertEquals(204, delete(admin, port, role + "?revision=1").statusCode());
        }
    }

    private void verifyReadingTrackerApi(int port, HttpClient admin, JdbcTemplate database) throws Exception {
        String module = "/api/v1/admin/modules/reading_tracker";
        String configuration = """
                {"name":"Reading Tracker","fields":[
                  {"id":"title","label":"Title","type":"TEXT","required":true},
                  {"id":"date","label":"Finished on","type":"DATE","required":false},
                  {"id":"pages","label":"Pages","type":"INTEGER","required":false},
                  {"id":"status","label":"Status","type":"SINGLE_SELECT","required":true,"options":["Reading","Finished"]}
                ],"form":["title","date","pages","status"],"columns":["title","status"]}
                """;
        String createDraft = "{\"definition\":" + configuration + "}";
        try (var reader = browser(); var other = browser(); var reviewer = browser()) {
            provisionReleaseReviewer(port, admin, reviewer, database);
            login(reader, port, "reader", "fixture-new-password");
            login(other, port, "invitee", "fixture-password");
            String root = "/api/v1/workspaces/" + field(get(reader, port, "/api/v1/me").body(), "personalWorkspaceId")
                    + "/modules";
            String otherRoot = "/api/v1/workspaces/" + field(get(other, port, "/api/v1/me").body(), "personalWorkspaceId")
                    + "/modules";
            String records = root + "/reading_tracker/records";
            String comparison = module + "/draft/comparison";
            var json = JsonMapper.builder().build();
            assertEquals(403, putJson(reader, port, module + "/draft", createDraft).statusCode());
            assertEquals(404, get(admin, port, comparison).statusCode());
            String developerRole = "/api/v1/admin/users/" + accountId(database, "invitee@example.test")
                    + "/global-roles/MODULE_DEVELOPER";
            assertEquals(204, putJson(admin, port, developerRole, "{}").statusCode());
            login(other, port, "invitee", "fixture-password");
            String developerProfile = get(other, port, "/api/v1/me").body();
            assertTrue(developerProfile.matches("(?s).*\"canConfigureModules\"\\s*:\\s*true.*"));
            assertTrue(developerProfile.matches("(?s).*\"canPublishModules\"\\s*:\\s*false.*"));
            assertEquals(200, putJson(other, port, module + "/draft", createDraft).statusCode());
            assertEquals(403, get(reader, port, comparison).statusCode());
            assertEquals(403, get(reviewer, port, comparison).statusCode());
            var firstComparison = get(other, port, comparison);
            assertEquals(200, firstComparison.statusCode());
            assertEquals("no-store", firstComparison.headers().firstValue("Cache-Control").orElseThrow());
            var firstDraft = json.readTree(firstComparison.body());
            assertEquals(1, firstDraft.get("draft").get("version").asInt());
            assertTrue(firstDraft.get("published").isNull());
            verifyConfigurationFiles(port, module, other, reader, reviewer, json);
            assertFalse(get(reader, port, root).body().contains("reading_tracker"));
            var initial = submitRelease(other, port, module, "PUBLISH", 1, 0);
            assertEquals(201, initial.statusCode());
            String release = field(initial.body(), "id");
            var retry = submitRelease(other, port, module, "PUBLISH", 1, 0);
            assertEquals(201, retry.statusCode());
            assertEquals(release, field(retry.body(), "id"));
            assertEquals(1, database.queryForObject("""
                    SELECT count(*) FROM lifeos.audit_events
                    WHERE action = 'release.submit.PUBLISH' AND resource_id = ?
                    """, Integer.class, UUID.fromString(release)));
            assertEquals(409, releaseAction(admin, port, module, release, "apply", "{}").statusCode());
            assertEquals(403, releaseAction(reader, port, module, release, "review",
                    "{\"decision\":\"APPROVED\"}").statusCode());
            assertEquals(403, releaseAction(other, port, module, release, "review",
                    "{\"decision\":\"APPROVED\"}").statusCode());
            approveRelease(admin, port, module, release);
            assertEquals(403, releaseAction(other, port, module, release, "apply", "{}").statusCode());
            assertEquals(403, releaseAction(reviewer, port, module, release, "apply", "{}").statusCode());
            assertEquals(403, submitRelease(other, port, module, "ROLLBACK", 1, 0).statusCode());
            String superAdminRole = "/api/v1/admin/users/" + accountId(database, "release-reviewer@example.test")
                    + "/global-roles/SUPER_ADMIN";
            assertEquals(204, putJson(admin, port, superAdminRole, "{}").statusCode());
            login(reviewer, port, "release-reviewer", "fixture-review-password");
            assertTrue(get(reviewer, port, "/api/v1/me").body().matches("(?s).*\"canPublishModules\"\\s*:\\s*false.*"));
            assertEquals(403, releaseAction(reviewer, port, module, release, "apply", "{}").statusCode());
            assertEquals(204, delete(admin, port, superAdminRole).statusCode());
            login(reviewer, port, "release-reviewer", "fixture-review-password");
            assertEquals(200, putJson(admin, port, module + "/draft",
                    "{\"version\":1,\"revision\":0,\"definition\":" + configuration + "}").statusCode());
            assertEquals(409, releaseAction(admin, port, module, release, "apply", "{}").statusCode());
            publishRelease(admin, reviewer, port, module, "PUBLISH", 1, 1);
            assertEquals(404, get(other, port, comparison).statusCode());
            var publishedFile = get(other, port, module + "/configuration");
            assertEquals(200, publishedFile.statusCode());
            assertEquals(firstDraft.get("draft").get("definition"), json.readTree(publishedFile.body()).get("definition"));
            assertFalse(get(admin, port, module + "/releases").body().contains(release));
            assertTrue(get(reader, port, root).body().contains("reading_tracker"));

            var invalid = post(reader, port, records, "application/json",
                    "{\"data\":{\"title\":\"Book\",\"date\":\"2026-02-30\",\"status\":\"Reading\"}}", csrf(reader, port));
            assertEquals(422, invalid.statusCode());
            var created = post(reader, port, records, "application/json",
                    "{\"data\":{\"title\":\"Book\",\"pages\":70,\"status\":\"Reading\"}}", csrf(reader, port));
            assertEquals(201, created.statusCode());
            String entry = field(created.body(), "id");
            assertEquals(404, get(other, port, records + "/" + entry).statusCode());
            assertEquals(404, get(other, port, otherRoot + "/reading_tracker/records/" + entry).statusCode());
            var found = get(reader, port, records + "?q=%20BOOk%20&limit=1");
            assertEquals(200, found.statusCode());
            assertEquals(entry, field(found.body(), "id"));
            assertEquals(entry, field(get(reader, port, records + "?q=reading").body(), "id"));
            assertEquals(entry, field(get(reader, port, records + "?field=status&value=Reading").body(), "id"));
            assertEquals("[]", get(reader, port, records + "?field=status&value=Finished").body());
            assertEquals(422, get(reader, port, records + "?field=status&value=Invalid").statusCode());
            assertEquals(422, get(reader, port, records + "?field=pages&value=70").statusCode());
            assertEquals(400, get(reader, port, records + "?field=status").statusCode());
            assertEquals("[]", get(reader, port, records + "?q=%25").body());
            assertEquals("[]", get(reader, port, records + "?q=70").body());
            assertEquals(400, get(reader, port, records + "?q=" + "x".repeat(121)).statusCode());
            assertEquals(404, get(other, port, records + "?q=book").statusCode());
            assertEquals("[]", get(other, port, otherRoot + "/reading_tracker/records?q=book").body());

            var submitted = post(reader, port, "/api/v1/feedback", "application/json",
                    "{\"title\":\"Add notes\",\"description\":\"An optional reading journal\"}", csrf(reader, port));
            assertEquals(201, submitted.statusCode());
            String feedbackId = field(submitted.body(), "id");
            String reviewPath = "/api/v1/admin/feedback/" + feedbackId + "/status";
            assertTrue(get(reader, port, "/api/v1/feedback").body().contains(feedbackId));
            assertFalse(get(other, port, "/api/v1/feedback").body().contains(feedbackId));
            assertEquals(403, get(other, port, "/api/v1/admin/feedback").statusCode());
            assertEquals(403, putJson(other, port, reviewPath,
                    "{\"revision\":0,\"status\":\"UNDER_REVIEW\"}").statusCode());
            assertEquals(200, putJson(admin, port, reviewPath,
                    "{\"revision\":0,\"status\":\"UNDER_REVIEW\"}").statusCode());
            assertTrue(get(reader, port, "/api/v1/feedback").body().contains("UNDER_REVIEW"));

            String additive = configuration.replace("],\"form", ",{\"id\":\"notes\",\"label\":\"Notes\",\"type\":\"TEXT\",\"required\":false}],\"form");
            assertEquals(200, putJson(admin, port, module + "/draft", "{\"definition\":" + additive + "}").statusCode());
            var comparisonResponse = get(other, port, comparison);
            assertEquals(200, comparisonResponse.statusCode());
            var definitions = json.readTree(comparisonResponse.body());
            assertEquals(2, definitions.get("draft").get("version").asInt());
            assertEquals(0, definitions.get("draft").get("revision").asLong());
            assertEquals(1, definitions.get("published").get("version").asInt());
            assertEquals(1, definitions.get("published").get("revision").asLong());
            var draftFields = definitions.get("draft").get("definition").get("fields");
            assertEquals(5, draftFields.size());
            assertEquals("notes", draftFields.get(4).get("id").asString());
            assertEquals(json.readTree(configuration).get("fields").size(),
                    definitions.get("published").get("definition").get("fields").size());
            assertEquals(409, putJson(admin, port, module + "/draft",
                    "{\"version\":1,\"revision\":0,\"definition\":" + configuration + "}").statusCode());
            publishRelease(admin, reviewer, port, module, "PUBLISH", 2, 0);
            String notes = "/api/v1/admin/modules/reading_notes";
            assertEquals(200, putJson(admin, port, notes + "/draft", createDraft).statusCode());
            String notesRelease = approvedRelease(admin, reviewer, port, notes, "PUBLISH", 1, 0);
            String firstRollback = approvedRelease(admin, reviewer, port, module, "ROLLBACK", 1, 1);
            UUID appliedBatch = UUID.randomUUID();
            long revisionBeforeBatch = catalogRevision(database);
            assertEquals(403, applyReleaseBatch(reader, port, appliedBatch, notesRelease, firstRollback).statusCode());
            assertEquals(403, applyReleaseBatch(reviewer, port, appliedBatch, notesRelease, firstRollback).statusCode());
            assertEquals(200, applyReleaseBatch(admin, port, appliedBatch, notesRelease, firstRollback).statusCode());
            assertEquals(revisionBeforeBatch + 1, catalogRevision(database));
            assertEquals(200, applyReleaseBatch(admin, port, appliedBatch, firstRollback, notesRelease).statusCode());
            assertEquals(revisionBeforeBatch + 1, catalogRevision(database));
            assertEquals(2, database.queryForObject(
                    "SELECT count(*) FROM lifeos.module_releases WHERE batch_id = ?", Integer.class, appliedBatch));
            assertTrue(get(reader, port, root).body().contains("reading_notes"));
            assertEquals(1, database.queryForObject(
                    "SELECT active_version FROM lifeos.modules WHERE module_key = 'reading_tracker'", Integer.class));
            assertEquals(200, get(reader, port, records + "/" + entry).statusCode());
            publishRelease(admin, reviewer, port, module, "ROLLBACK", 2, 0);
            assertEquals(200, get(reader, port, records + "/" + entry).statusCode());
            assertEquals(200, putJson(reader, port, records + "/" + entry,
                    "{\"revision\":0,\"data\":{\"title\":\"Book\",\"status\":\"Finished\",\"notes\":\"Revisit\"}}").statusCode());
            assertEquals("[]", get(reader, port, records + "?q=Revisit").body());
            assertEquals(409, post(reader, port, records + "/" + entry + "/archive", "application/json",
                    "{\"revision\":0}", csrf(reader, port)).statusCode());
            assertEquals(204, post(reader, port, records + "/" + entry + "/archive", "application/json",
                    "{\"revision\":1}", csrf(reader, port)).statusCode());
            assertEquals(404, get(reader, port, records + "/" + entry).statusCode());
            verifyArchivedRecord(port, reader, other, database, records, entry);
            assertEquals(200, putJson(admin, port, module + "/draft", createDraft).statusCode());
            assertEquals(422, submitRelease(admin, port, module, "PUBLISH", 3, 0).statusCode());
            var incompatible = submitRelease(admin, port, module, "ROLLBACK", 1, 1);
            assertEquals(201, incompatible.statusCode());
            String rollback = field(incompatible.body(), "id");
            assertEquals(403, releaseAction(admin, port, module, rollback, "review",
                    "{\"decision\":\"APPROVED\"}").statusCode());
            approveRelease(reviewer, port, module, rollback);
            String articles = "/api/v1/admin/modules/reading_articles";
            assertEquals(200, putJson(admin, port, articles + "/draft", createDraft).statusCode());
            String valid = approvedRelease(admin, reviewer, port, articles, "PUBLISH", 1, 0);
            UUID failedBatch = UUID.randomUUID();
            long revisionBeforeFailure = catalogRevision(database);
            assertEquals(422, applyReleaseBatch(admin, port, failedBatch, valid, rollback).statusCode());
            assertEquals(revisionBeforeFailure, catalogRevision(database));
            assertFalse(get(reader, port, root).body().contains("reading_articles"));
            assertEquals("APPROVED", database.queryForObject(
                    "SELECT state FROM lifeos.module_releases WHERE id = ?", String.class, UUID.fromString(valid)));
            assertEquals(0, database.queryForObject(
                    "SELECT count(*) FROM lifeos.module_release_batches WHERE id = ?", Integer.class, failedBatch));
            assertEquals(409, applyReleaseBatch(admin, port, appliedBatch, valid, rollback).statusCode());
            assertEquals(422, releaseAction(admin, port, module, rollback, "apply", "{}").statusCode());
            assertEquals(2, database.queryForObject("""
                    SELECT count(*) FROM lifeos.module_versions v JOIN lifeos.modules m ON m.id = v.module_id
                    WHERE m.module_key = 'reading_tracker' AND v.published_at IS NOT NULL
                    """, Integer.class));
            verifyModuleDependencies(port, admin, reviewer, database, configuration, additive);
            verifyRecordRelationships(port, admin, reviewer, reader, other, root, otherRoot, configuration);
            verifySharedRequiredHierarchy(port, admin, reviewer, reader, other, database, configuration);
        }
    }

    private void verifyConfigurationFiles(int port, String module, HttpClient editor, HttpClient reader,
                                          HttpClient reviewer, JsonMapper json) throws Exception {
        String exportPath = module + "/configuration";
        String clone = "/api/v1/admin/modules/reading_tracker_copy";
        String preview = clone + "/configuration/import-preview";
        assertEquals(403, get(reader, port, exportPath).statusCode());
        assertEquals(403, get(reviewer, port, exportPath).statusCode());
        var downloaded = get(editor, port, exportPath);
        assertEquals(200, downloaded.statusCode());
        assertEquals("no-store", downloaded.headers().firstValue("Cache-Control").orElseThrow());
        assertTrue(downloaded.headers().firstValue("Content-Disposition").orElseThrow().contains("reading_tracker.lifeos.json"));
        var file = (ObjectNode) json.readTree(downloaded.body());
        assertEquals(3, file.size());
        assertEquals(1, file.get("formatVersion").asInt());
        assertEquals("reading_tracker", file.get("moduleKey").asString());
        String editorCsrf = csrf(editor, port);
        assertEquals(403, post(reader, port, preview, "application/json", downloaded.body(), csrf(reader, port)).statusCode());
        assertEquals(403, post(editor, port, preview, "application/json", downloaded.body(), null).statusCode());
        assertEquals(413, post(editor, port, preview, "application/json", " ".repeat(512 * 1024 + 1), editorCsrf).statusCode());
        assertEquals(422, post(editor, port, preview, "application/json",
                downloaded.body().replace("\"formatVersion\":1", "\"formatVersion\":2"), editorCsrf).statusCode());
        assertEquals(422, post(editor, port, preview, "application/json",
                downloaded.body().replace("\"formatVersion\":1", "\"formatVersion\":1,\"formatVersion\":1"), editorCsrf).statusCode());
        assertEquals(422, post(editor, port, preview, "application/json", downloaded.body() + " {}", editorCsrf).statusCode());
        var definition = (ObjectNode) file.get("definition");
        definition.put("code", "unsupported");
        assertEquals(422, post(editor, port, preview, "application/json", file.toString(), editorCsrf).statusCode());
        definition.remove("code");
        definition.put("ownerOnlyRecords", true);
        definition.putArray("relationships").addObject().put("key", "children").put("label", "Children")
                .put("targetModule", "reading_tracker").put("cardinality", "ONE_TO_MANY").put("hierarchical", true);
        var imported = post(editor, port, preview, "application/json", file.toString(), editorCsrf);
        assertEquals(200, imported.statusCode(), imported.body());
        var copied = json.readTree(imported.body());
        assertTrue(copied.get("ownerOnlyRecords").asBoolean());
        assertEquals(definition.get("fields"), copied.get("fields"));
        assertEquals("reading_tracker_copy", copied.get("relationships").get(0).get("targetModule").asString());
        assertEquals(404, get(editor, port, clone + "/draft").statusCode());
        assertEquals(404, get(editor, port, clone + "/configuration").statusCode());
        assertEquals(200, putJson(editor, port, clone + "/draft", "{\"definition\":" + imported.body() + "}").statusCode());
        assertEquals(409, putJson(editor, port, clone + "/draft", "{\"definition\":" + imported.body() + "}").statusCode());
        assertEquals(copied, json.readTree(get(editor, port, clone + "/configuration").body()).get("definition"));
    }

    private void verifyArchivedRecord(int port, HttpClient owner, HttpClient other, JdbcTemplate database,
                                      String records, String entry) throws Exception {
        String path = records + "/" + entry;
        String archive = records + "?archived=true&limit=1";
        var listed = get(owner, port, archive);
        assertEquals(200, listed.statusCode());
        assertEquals(entry, field(listed.body(), "id"));
        assertEquals(entry, field(get(owner, port, archive + "&q=book").body(), "id"));
        assertEquals("[]", get(owner, port, records + "?q=book").body());
        assertEquals("[]", get(owner, port, archive + "&q=reading").body());
        assertEquals("[]", get(owner, port, archive + "&after=" + entry).body());
        assertEquals(404, get(other, port, archive).statusCode());
        assertEquals(404, post(other, port, path + "/restore", "application/json",
                "{\"revision\":2}", csrf(other, port)).statusCode());
        assertEquals(409, post(owner, port, path + "/restore", "application/json",
                "{\"revision\":1}", csrf(owner, port)).statusCode());

        var restore = HttpRequest.newBuilder(uri(port, path + "/restore")).timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json").header("X-CSRF-TOKEN", csrf(owner, port))
                .POST(HttpRequest.BodyPublishers.ofString("{\"revision\":2}")).build();
        var first = owner.sendAsync(restore, HttpResponse.BodyHandlers.ofString());
        var second = owner.sendAsync(restore, HttpResponse.BodyHandlers.ofString());
        int firstStatus = first.get().statusCode();
        int secondStatus = second.get().statusCode();
        assertEquals(200, Math.min(firstStatus, secondStatus));
        assertEquals(404, Math.max(firstStatus, secondStatus));
        assertEquals("[]", get(owner, port, archive).body());
        var active = get(owner, port, path);
        assertEquals(200, active.statusCode());
        assertTrue(active.body().contains("Revisit"));
        assertEquals(3L, database.queryForObject("SELECT revision FROM lifeos.records WHERE id = ?",
                Long.class, UUID.fromString(entry)));
        assertEquals(1, database.queryForObject("""
                SELECT count(*) FROM lifeos.audit_events WHERE action = 'record.restore' AND resource_id = ?
                """, Integer.class, UUID.fromString(entry)));
        assertEquals(204, post(owner, port, path + "/archive", "application/json",
                "{\"revision\":3}", csrf(owner, port)).statusCode());
    }

    private void verifyModuleDependencies(int port, HttpClient admin, HttpClient reviewer,
                                          JdbcTemplate database, String base, String additive) throws Exception {
        String notes = "/api/v1/admin/modules/reading_notes";
        String sources = "/api/v1/admin/modules/reading_sources";

        assertEquals(200, putJson(admin, port, sources + "/draft", withDependency(base, "title")).statusCode());
        publishRelease(admin, reviewer, port, sources, "PUBLISH", 1, 0);
        assertEquals(200, putJson(admin, port, sources + "/draft", withDependency(base, "notes")).statusCode());
        String dependent = approvedRelease(admin, reviewer, port, sources, "PUBLISH", 2, 0);
        var missing = releaseAction(admin, port, sources, dependent, "apply", "{}");
        assertEquals(422, missing.statusCode());
        assertTrue(missing.body().contains("reading_notes.notes"));

        assertEquals(200, putJson(admin, port, notes + "/draft", "{\"definition\":" + additive + "}").statusCode());
        String dependency = approvedRelease(admin, reviewer, port, notes, "PUBLISH", 2, 0);
        assertEquals(200, applyReleaseBatch(admin, port, UUID.randomUUID(), dependent, dependency).statusCode());

        String notesRollback = approvedRelease(admin, reviewer, port, notes, "ROLLBACK", 1, 0);
        assertEquals(422, releaseAction(admin, port, notes, notesRollback, "apply", "{}").statusCode());
        assertEquals(2, database.queryForObject(
                "SELECT active_version FROM lifeos.modules WHERE module_key = 'reading_notes'", Integer.class));
        String sourcesRollback = approvedRelease(admin, reviewer, port, sources, "ROLLBACK", 1, 0);
        assertEquals(200, applyReleaseBatch(admin, port, UUID.randomUUID(), notesRollback, sourcesRollback).statusCode());
        assertEquals(2, database.queryForObject("""
                SELECT count(*) FROM lifeos.modules
                WHERE module_key IN ('reading_notes', 'reading_sources') AND active_version = 1
                """, Integer.class));
    }

    private void verifyRecordRelationships(int port, HttpClient admin, HttpClient reviewer, HttpClient reader,
                                           HttpClient other, String root, String otherRoot, String definition) throws Exception {
        String sourceModule = "/api/v1/admin/modules/relationship_source";
        String targetModule = "/api/v1/admin/modules/relationship_target";
        String draft = "{\"definition\":" + definition + "}";
        assertEquals(200, putJson(admin, port, sourceModule + "/draft", draft).statusCode());
        publishRelease(admin, reviewer, port, sourceModule, "PUBLISH", 1, 0);
        assertEquals(200, putJson(admin, port, targetModule + "/draft", draft).statusCode());
        publishRelease(admin, reviewer, port, targetModule, "PUBLISH", 1, 0);
        String trimmed = definition.stripTrailing();
        String withLinks = "{\"definition\":" + trimmed.substring(0, trimmed.length() - 1) + """
                ,"relationships":[
                    {"key":"primary","label":"Primary","targetModule":"relationship_target","cardinality":"ONE_TO_ONE"},
                    {"key":"related","label":"Related","targetModule":"relationship_target","cardinality":"MANY_TO_MANY"}
                ]}}
                """;
        assertEquals(200, putJson(admin, port, sourceModule + "/draft", withLinks).statusCode());
        publishRelease(admin, reviewer, port, sourceModule, "PUBLISH", 2, 0);

        String sources = root + "/relationship_source/records";
        String targets = root + "/relationship_target/records";
        String source = createReadingRecord(reader, port, sources);
        String secondSource = createReadingRecord(reader, port, sources);
        String firstTarget = createReadingRecord(reader, port, targets);
        String secondTarget = createReadingRecord(reader, port, targets);
        String foreign = createReadingRecord(other, port, otherRoot + "/relationship_target/records");
        String relationship = sources + "/" + source + "/relationships/";
        String another = sources + "/" + secondSource + "/relationships/primary/";
        assertEquals(404, putJson(reader, port, relationship + "primary/" + foreign, "{}").statusCode());
        assertEquals(404, get(other, port, relationship + "primary").statusCode());
        assertEquals(404, putJson(reader, port, relationship + "primary/" + secondSource, "{}").statusCode());

        assertEquals(204, putJson(reader, port, relationship + "primary/" + firstTarget, "{}").statusCode());
        assertEquals(204, putJson(reader, port, relationship + "primary/" + firstTarget, "{}").statusCode());
        assertEquals(409, putJson(reader, port, relationship + "primary/" + secondTarget, "{}").statusCode());
        assertEquals(409, putJson(reader, port, another + firstTarget, "{}").statusCode());
        assertEquals(204, putJson(reader, port, relationship + "related/" + firstTarget, "{}").statusCode());
        assertEquals(204, putJson(reader, port, relationship + "related/" + secondTarget, "{}").statusCode());
        assertTrue(get(reader, port, relationship + "related").body().contains(secondTarget));

        String rollback = approvedRelease(admin, reviewer, port, sourceModule, "ROLLBACK", 1, 0);
        assertEquals(422, releaseAction(admin, port, sourceModule, rollback, "apply", "{}").statusCode());
        assertEquals(204, post(reader, port, targets + "/" + firstTarget + "/archive", "application/json",
                "{\"revision\":0}", csrf(reader, port)).statusCode());
        assertEquals("[]", get(reader, port, relationship + "primary").body());
        assertFalse(get(reader, port, relationship + "related").body().contains(firstTarget));
        assertEquals(204, putJson(reader, port, relationship + "primary/" + secondTarget, "{}").statusCode());
        assertEquals(204, delete(reader, port, relationship + "primary/" + secondTarget).statusCode());
        assertEquals(204, delete(reader, port, relationship + "related/" + secondTarget).statusCode());
        assertEquals(200, releaseAction(admin, port, sourceModule, rollback, "apply", "{}").statusCode());
        assertEquals(200, get(reader, port, targets + "/" + secondTarget).statusCode());
    }

    private void verifySharedRequiredHierarchy(int port, HttpClient admin, HttpClient reviewer, HttpClient owner,
                                               HttpClient viewer, JdbcTemplate database, String definition) throws Exception {
        String module = "/api/v1/admin/modules/family_nodes";
        String trimmed = definition.stripTrailing();
        String draft = "{\"definition\":" + trimmed.substring(0, trimmed.length() - 1) + """
                ,"relationships":[
                  {"key":"book","label":"Book","targetModule":"relationship_target","cardinality":"MANY_TO_ONE","required":true},
                  {"key":"children","label":"Children","targetModule":"family_nodes","cardinality":"ONE_TO_MANY","hierarchical":true}
                ]}}
                """;
        assertEquals(200, putJson(admin, port, module + "/draft", draft).statusCode());
        publishRelease(admin, reviewer, port, module, "PUBLISH", 1, 0);
        var workspace = post(owner, port, "/api/v1/workspaces", "application/json",
                "{\"name\":\"Shared hierarchy\"}", csrf(owner, port));
        assertEquals(201, workspace.statusCode());
        String id = field(workspace.body(), "id");
        String workspacePath = "/api/v1/workspaces/" + id;
        UUID managerId = accountId(database, "admin@example.test");
        UUID viewerId = accountId(database, "invitee@example.test");
        assertEquals(204, setWorkspaceRole(owner, port, workspacePath + "/members/" + managerId,
                "WORKSPACE_MANAGER").statusCode());
        assertEquals(204, setWorkspaceRole(owner, port, workspacePath + "/members/" + viewerId,
                "WORKSPACE_VIEWER").statusCode());

        String root = workspacePath + "/modules";
        String nodes = root + "/family_nodes/records";
        String books = root + "/relationship_target/records";
        String firstBook = createReadingRecord(admin, port, books);
        String secondBook = createReadingRecord(admin, port, books);
        String query = books + "?q=book&limit=1";
        String firstPage = field(get(viewer, port, query).body(), "id");
        String secondPage = field(get(viewer, port, query + "&after=" + firstPage).body(), "id");
        assertEquals(java.util.Set.of(firstBook, secondBook), java.util.Set.of(firstPage, secondPage));
        assertEquals("[]", get(viewer, port, query + "&after=" + secondPage).body());
        String unlinked = "{\"data\":{\"title\":\"Unlinked\",\"status\":\"Reading\"}}";
        assertEquals(422, post(owner, port, nodes, "application/json", unlinked, csrf(owner, port)).statusCode());
        assertEquals("[]", get(owner, port, nodes).body());

        String parent = createFamilyNode(owner, port, nodes, firstBook);
        String child = createFamilyNode(owner, port, nodes, secondBook);
        String another = createFamilyNode(owner, port, nodes, secondBook);
        assertEquals(200, get(viewer, port, nodes + "/" + parent).statusCode());
        assertEquals(403, post(viewer, port, nodes, "application/json", unlinked, csrf(viewer, port)).statusCode());
        String parentLinks = nodes + "/" + parent + "/relationships/";
        assertEquals(204, putJson(owner, port, parentLinks + "children/" + child, "{}").statusCode());
        assertEquals(200, get(viewer, port, parentLinks + "children").statusCode());
        assertEquals(403, delete(viewer, port, parentLinks + "children/" + child).statusCode());
        assertEquals(404, delete(admin, port, parentLinks + "children/" + child).statusCode());
        assertEquals(422, putJson(owner, port, nodes + "/" + child + "/relationships/children/" + parent, "{}").statusCode());
        assertEquals(409, putJson(owner, port, nodes + "/" + another + "/relationships/children/" + child, "{}").statusCode());

        assertEquals(422, delete(owner, port, parentLinks + "book/" + firstBook).statusCode());
        assertEquals(422, post(admin, port, books + "/" + firstBook + "/archive", "application/json",
                "{\"revision\":0}", csrf(admin, port)).statusCode());
        assertEquals(204, putJson(owner, port, parentLinks + "book",
                "{\"targetId\":\"" + secondBook + "\"}").statusCode());
        assertEquals(204, post(admin, port, books + "/" + firstBook + "/archive", "application/json",
                "{\"revision\":0}", csrf(admin, port)).statusCode());
        assertTrue(get(viewer, port, parentLinks + "book").body().contains(secondBook));

        String archivedNode = nodes + "/" + another;
        assertEquals(204, post(owner, port, archivedNode + "/archive", "application/json",
                "{\"revision\":0}", csrf(owner, port)).statusCode());
        assertEquals("[]", get(admin, port, nodes + "?archived=true&q=node").body());
        assertEquals(403, get(viewer, port, nodes + "?archived=true&q=node").statusCode());
        assertEquals(404, post(admin, port, archivedNode + "/restore", "application/json",
                "{\"revision\":1}", csrf(admin, port)).statusCode());
        assertEquals(403, post(viewer, port, archivedNode + "/restore", "application/json",
                "{\"revision\":1}", csrf(viewer, port)).statusCode());
        assertEquals(422, post(owner, port, archivedNode + "/restore", "application/json",
                "{\"revision\":1}", csrf(owner, port)).statusCode());
        assertEquals(404, post(owner, port, archivedNode + "/restore", "application/json",
                "{\"revision\":1,\"links\":{\"book\":[\"" + firstBook + "\"]}}", csrf(owner, port)).statusCode());
        assertTrue(get(owner, port, nodes + "?archived=true").body().contains(another));
        assertEquals(404, get(owner, port, archivedNode).statusCode());
        assertEquals(200, post(owner, port, archivedNode + "/restore", "application/json",
                "{\"revision\":1,\"links\":{\"book\":[\"" + secondBook + "\"]}}", csrf(owner, port)).statusCode());
        assertTrue(get(viewer, port, archivedNode + "/relationships/book").body().contains(secondBook));

        String extraRequired = draft.replace("\"relationships\":[", """
                "relationships":[{"key":"other_book","label":"Other book","targetModule":"relationship_target",
                "cardinality":"MANY_TO_ONE","required":true},
                """);
        assertEquals(200, putJson(admin, port, module + "/draft", extraRequired).statusCode());
        String release = approvedRelease(admin, reviewer, port, module, "PUBLISH", 2, 0);
        assertEquals(422, releaseAction(admin, port, module, release, "apply", "{}").statusCode());

        String targetModule = "/api/v1/admin/modules/relationship_target";
        String ownerField = definition.replace("\"id\":\"title\"", "\"id\":\"title\",\"ownerOnly\":true");
        assertEquals(200, putJson(admin, port, targetModule + "/draft", "{\"definition\":" + ownerField + "}").statusCode());
        publishRelease(admin, reviewer, port, targetModule, "PUBLISH", 2, 0);
        assertTrue(get(admin, port, books + "/" + secondBook).body().contains("Book"));
        var direct = get(viewer, port, books + "/" + secondBook);
        assertEquals(200, direct.statusCode());
        assertFalse(direct.body().contains("title"));
        var linked = get(viewer, port, parentLinks + "book");
        assertEquals(secondBook, field(linked.body(), "id"));
        assertFalse(linked.body().contains("title"));
        assertEquals("[]", get(viewer, port, books + "?q=Book").body());
        assertEquals("[]", get(viewer, port, books + "?field=title&value=Book").body());
        assertEquals(secondBook, field(get(admin, port, books + "?q=Book&field=title&value=Book").body(), "id"));
        assertEquals(422, submitRelease(admin, port, targetModule, "ROLLBACK", 1, 0).statusCode());

        String privateTargets = ownerField.replace("\"fields\":[", "\"ownerOnlyRecords\":true,\"fields\":[");
        assertEquals(200, putJson(admin, port, targetModule + "/draft", "{\"definition\":" + privateTargets + "}").statusCode());
        String restricted = approvedRelease(admin, reviewer, port, targetModule, "PUBLISH", 3, 0);
        assertEquals(422, releaseAction(admin, port, targetModule, restricted, "apply", "{}").statusCode());

        String privateNodes = draft.replace("\"fields\":[", "\"ownerOnlyRecords\":true,\"fields\":[");
        assertEquals(200, putJson(admin, port, module + "/draft",
                privateNodes.replace("{\"definition\":", "{\"version\":2,\"revision\":0,\"definition\":")).statusCode());
        publishRelease(admin, reviewer, port, module, "PUBLISH", 2, 1);
        assertEquals("[]", get(viewer, port, nodes).body());
        assertEquals(404, get(viewer, port, nodes + "/" + parent).statusCode());
        assertEquals(404, get(viewer, port, parentLinks + "book").statusCode());
        assertEquals(200, get(owner, port, parentLinks + "book").statusCode());
    }

    private String createFamilyNode(HttpClient user, int port, String path, String target) throws Exception {
        var response = post(user, port, path, "application/json", """
                {"data":{"title":"Node","status":"Reading"},"links":{"book":["%s"]}}
                """.formatted(target), csrf(user, port));
        assertEquals(201, response.statusCode());
        return field(response.body(), "id");
    }

    private String createReadingRecord(HttpClient user, int port, String path) throws Exception {
        var response = post(user, port, path, "application/json",
                "{\"data\":{\"title\":\"Book\",\"status\":\"Reading\"}}", csrf(user, port));
        assertEquals(201, response.statusCode());
        return field(response.body(), "id");
    }

    private String withDependency(String definition, String field) {
        String trimmed = definition.stripTrailing();
        return "{\"definition\":" + trimmed.substring(0, trimmed.length() - 1)
                + ",\"dependencies\":[{\"moduleKey\":\"reading_notes\",\"fieldId\":\"" + field
                + "\",\"type\":\"TEXT\"}]}}";
    }

    private void verifySoloPublication(int port, HttpClient admin, JdbcTemplate database) throws Exception {
        String draft = """
                {"definition":{"name":"Solo approval fixture","fields":[
                  {"id":"title","label":"Title","type":"TEXT","required":true}
                ],"form":["title"],"columns":["title"]}}
                """;
        String approval = "{\"decision\":\"APPROVED\"}";
        UUID reviewerId = accountId(database, "release-reviewer@example.test");
        String grants = "/api/v1/admin/users/" + reviewerId + "/global-roles/";
        try (var reviewer = browser()) {
            assertEquals(204, putJson(admin, port, grants + "MODULE_DEVELOPER", "{}").statusCode());
            login(reviewer, port, "release-reviewer", "fixture-review-password");
            String reviewerModule = "/api/v1/admin/modules/reviewer_solo";
            assertEquals(200, putJson(reviewer, port, reviewerModule + "/draft", draft).statusCode());
            var submitted = submitRelease(reviewer, port, reviewerModule, "PUBLISH", 1, 0);
            assertEquals(201, submitted.statusCode());
            String reviewerRelease = field(submitted.body(), "id");
            assertEquals(403, releaseAction(reviewer, port, reviewerModule, reviewerRelease, "review", approval).statusCode());

            assertEquals(204, putJson(admin, port, grants + "SUPER_ADMIN", "{}").statusCode());
            login(reviewer, port, "release-reviewer", "fixture-review-password");
            assertEquals(403, releaseAction(reviewer, port, reviewerModule, reviewerRelease, "review", approval).statusCode());

            String publisherModule = "/api/v1/admin/modules/publisher_solo";
            assertEquals(200, putJson(admin, port, publisherModule + "/draft", draft).statusCode());
            submitted = submitRelease(admin, port, publisherModule, "PUBLISH", 1, 0);
            assertEquals(201, submitted.statusCode());
            String publisherRelease = field(submitted.body(), "id");
            var approved = releaseAction(admin, port, publisherModule, publisherRelease, "review", approval);
            assertEquals(200, approved.statusCode());
            assertTrue(approved.body().matches("(?s).*\"soloApproval\"\\s*:\\s*true.*"));
            assertEquals(403, releaseAction(reviewer, port, publisherModule, publisherRelease, "apply", "{}").statusCode());
            assertEquals(200, releaseAction(admin, port, publisherModule, publisherRelease, "apply", "{}").statusCode());
            assertEquals(1, database.queryForObject("""
                    SELECT count(*) FROM lifeos.audit_events
                    WHERE resource_id = ? AND action = 'release.approve.solo'
                    """, Integer.class, UUID.fromString(publisherRelease)));
        }
    }

    private void provisionReleaseReviewer(int port, HttpClient admin, HttpClient reviewer, JdbcTemplate database)
            throws Exception {
        String email = "release-reviewer@example.test";
        var invitation = post(admin, port, "/api/v1/admin/invitations", "application/json",
                "{\"email\":\"" + email + "\"}", csrf(admin, port));
        assertEquals(201, invitation.statusCode());
        assertEquals(201, post(reviewer, port, "/api/v1/auth/invitations/redeem", "application/json", """
                {"token":"%s","displayName":"Release Reviewer","password":"fixture-review-password"}
                """.formatted(field(invitation.body(), "token")), csrf(reviewer, port)).statusCode());
        UUID id = accountId(database, email);
        assertEquals(204, putJson(admin, port, "/api/v1/admin/users/" + id + "/global-roles/RELEASE_ADMIN", "{}").statusCode());
        login(reviewer, port, "release-reviewer", "fixture-review-password");
    }

    private HttpResponse<String> submitRelease(HttpClient client, int port, String module, String kind,
                                              int version, long revision) throws Exception {
        return post(client, port, module + "/releases", "application/json", """
                {"kind":"%s","version":%d,"revision":%d}
                """.formatted(kind, version, revision), csrf(client, port));
    }

    private HttpResponse<String> releaseAction(HttpClient client, int port, String module, String release,
                                               String action, String body) throws Exception {
        return post(client, port, module + "/releases/" + release + "/" + action, "application/json", body, csrf(client, port));
    }

    private void approveRelease(HttpClient reviewer, int port, String module, String release) throws Exception {
        assertEquals(200, releaseAction(reviewer, port, module, release, "review",
                "{\"decision\":\"APPROVED\"}").statusCode());
    }

    private void publishRelease(HttpClient author, HttpClient reviewer, int port, String module, String kind,
                                int version, long revision) throws Exception {
        String release = approvedRelease(author, reviewer, port, module, kind, version, revision);
        assertEquals(200, releaseAction(author, port, module, release, "apply", "{}").statusCode());
    }

    private String approvedRelease(HttpClient author, HttpClient reviewer, int port, String module, String kind,
                                   int version, long revision) throws Exception {
        var response = submitRelease(author, port, module, kind, version, revision);
        assertEquals(201, response.statusCode());
        String release = field(response.body(), "id");
        approveRelease(reviewer, port, module, release);
        return release;
    }

    private HttpResponse<String> applyReleaseBatch(HttpClient actor, int port, UUID batch,
                                                  String first, String second) throws Exception {
        return post(actor, port, "/api/v1/admin/module-release-batches", "application/json", """
                {"batchId":"%s","releaseIds":["%s","%s"]}
                """.formatted(batch, first, second), csrf(actor, port));
    }

    private long catalogRevision(JdbcTemplate database) {
        return database.queryForObject("SELECT row_version FROM lifeos.configuration_catalog WHERE id = 1", Long.class);
    }

    private UUID accountId(JdbcTemplate database, String email) {
        return database.queryForObject("SELECT id FROM lifeos.users WHERE email = ?", UUID.class, email);
    }

    private HttpResponse<String> reset(HttpClient client, int port, String code) throws Exception {
        return post(client, port, "/api/v1/auth/password/reset", "application/json", """
                {"token":"%s","password":"fixture-new-password"}
                """.formatted(code), csrf(client, port));
    }

    private HttpResponse<String> delete(HttpClient client, int port, String path) throws Exception {
        var request = HttpRequest.newBuilder(uri(port, path))
                .timeout(Duration.ofSeconds(10))
                .header("X-CSRF-TOKEN", csrf(client, port))
                .DELETE().build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> get(HttpClient client, int port, String path) throws Exception {
        var request = HttpRequest.newBuilder(uri(port, path)).timeout(Duration.ofSeconds(10)).GET().build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private void verifyWorkspaceConstraints(JdbcTemplate database) {
        UUID member = UUID.randomUUID();
        UUID outsider = UUID.randomUUID();
        UUID workspace = UUID.randomUUID();
        UUID role = UUID.randomUUID();

        String createUser =
                "INSERT INTO lifeos.users (id, email, display_name, status) VALUES (?, ?, ?, 'ACTIVE')";
        String createWorkspace =
                "INSERT INTO lifeos.workspaces (id, owner_id, name, kind) VALUES (?, ?, 'Personal', 'PERSONAL')";
        String grantRole = """
                INSERT INTO lifeos.user_role_assignments (id, user_id, role_id, workspace_id, granted_by)
                VALUES (?, ?, ?, ?, ?)
                """;

        database.update(createUser, member, "member@example.test", "Member");
        database.update(createUser, outsider, "outsider@example.test", "Outsider");
        database.update(createWorkspace, workspace, member);
        database.update("INSERT INTO lifeos.workspace_members (workspace_id, user_id) VALUES (?, ?)",
                workspace, member);
        database.update("INSERT INTO lifeos.roles (id, code) VALUES (?, 'USER')", role);
        database.update(grantRole, UUID.randomUUID(), member, role, workspace, member);

        assertThrows(DataIntegrityViolationException.class,
                () -> database.update(createWorkspace, UUID.randomUUID(), member));
        assertThrows(DataIntegrityViolationException.class,
                () -> database.update(grantRole, UUID.randomUUID(), outsider, role, workspace, member));

        database.update(grantRole, UUID.randomUUID(), member, role, null, member);
        assertThrows(DataIntegrityViolationException.class,
                () -> database.update(grantRole, UUID.randomUUID(), member, role, null, member));
    }

    private void verifyInvitationRedemption(JdbcTemplate database, InvitationRedemption redemption) throws Exception {
        var bytes = new byte[32];
        var token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        var digest = MessageDigest.getInstance("SHA-256").digest(bytes);
        var issuer = database.queryForObject(
                "SELECT id FROM lifeos.users WHERE email = 'member@example.test'", UUID.class);
        database.update("""
                INSERT INTO lifeos.user_invitations (id, email, digest, issuer_id, expires_at)
                VALUES (?, 'invitee@example.test', ?, ?, CURRENT_TIMESTAMP + interval '1 hour')
                """, UUID.randomUUID(), digest, issuer);

        UUID userId = redemption.redeem(token, "Invitee", "fixture-password", "test-request");
        assertEquals(1, database.queryForObject("""
                SELECT count(*) FROM lifeos.workspace_members m
                JOIN lifeos.workspaces w ON m.workspace_id = w.id
                WHERE m.user_id = ? AND w.owner_id = m.user_id AND w.kind = 'PERSONAL'
                """, Integer.class, userId));
        assertEquals(1, database.queryForObject("""
                SELECT count(*) FROM lifeos.audit_events
                WHERE actor_id = ? AND action = 'invitation.redeem' AND request_id = 'test-request'
                """, Integer.class, userId));
        assertThrows(IllegalArgumentException.class,
                () -> redemption.redeem(token, "Invitee", "fixture-password", "test-replay"));
    }

    private void verifyIdentityHttp(int port, JdbcTemplate database, AdminBootstrap bootstrap) throws Exception {
        bootstrap.initialize("admin@example.test", "fixture-admin-password");
        bootstrap.initialize("second@example.test", "fixture-admin-password");
        assertEquals(1, database.queryForObject(
                "SELECT count(*) FROM lifeos.audit_events WHERE action = 'identity.bootstrap'", Integer.class));
        assertEquals(0, database.queryForObject(
                "SELECT count(*) FROM lifeos.users WHERE email = 'second@example.test'", Integer.class));

        try (var admin = browser(); var invitee = browser()) {
            assertEquals(401, get(port, "/api/v1/me").statusCode());
            String issueBody = """
                    {"email":"reader@example.test"}
                    """;
            assertEquals(403, post(admin, port, "/api/v1/auth/login",
                    "application/x-www-form-urlencoded", "email=admin%40example.test&password=fixture-admin-password",
                    null).statusCode());
            login(admin, port, "admin", "fixture-admin-password");
            var invitation = post(admin, port, "/api/v1/admin/invitations",
                    "application/json", issueBody, csrf(admin, port));
            assertEquals(201, invitation.statusCode());
            String token = field(invitation.body(), "token");
            String redeemBody = """
                    {"token":"%s","displayName":"Reader","password":"fixture-reader-password"}
                    """.formatted(token);
            assertEquals(201, post(invitee, port, "/api/v1/auth/invitations/redeem",
                    "application/json", redeemBody, csrf(invitee, port)).statusCode());
            assertEquals(400, post(invitee, port, "/api/v1/auth/invitations/redeem",
                    "application/json", redeemBody, csrf(invitee, port)).statusCode());

            login(invitee, port, "reader", "fixture-reader-password");
            var profile = invitee.send(HttpRequest.newBuilder(uri(port, "/api/v1/me")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, profile.statusCode());
            assertEquals("Reader", field(profile.body(), "displayName"));
            assertTrue(profile.body().matches("(?s).*\"canInvite\"\\s*:\\s*false.*"));
            assertEquals(403, post(invitee, port, "/api/v1/admin/invitations",
                    "application/json", issueBody, csrf(invitee, port)).statusCode());
            assertEquals(204, post(invitee, port, "/api/v1/auth/logout",
                    "application/x-www-form-urlencoded", "", csrf(invitee, port)).statusCode());
            var afterLogout = invitee.send(HttpRequest.newBuilder(uri(port, "/api/v1/me")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(401, afterLogout.statusCode());
        }
    }

    private void login(HttpClient client, int port, String user, String password) throws Exception {
        assertEquals(204, post(client, port, "/api/v1/auth/login", "application/x-www-form-urlencoded",
                "email=" + user + "%40example.test&password=" + password, csrf(client, port)).statusCode());
    }

    private String csrf(HttpClient client, int port) throws Exception {
        var response = client.send(HttpRequest.newBuilder(uri(port, "/api/v1/auth/csrf")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode());
        return field(response.body(), "token");
    }

    private String field(String json, String name) {
        var match = Pattern.compile("\"" + name + "\"\\s*:\\s*\"([A-Za-z0-9_-]+)\"").matcher(json);
        assertTrue(match.find(), "Expected response field " + name);
        return match.group(1);
    }

    private HttpResponse<String> post(HttpClient client, int port, String path, String contentType,
                                      String body, String csrf) throws Exception {
        var request = HttpRequest.newBuilder(uri(port, path))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", contentType)
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (csrf != null) {
            request.header("X-CSRF-TOKEN", csrf);
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpClient browser() {
        return HttpClient.newBuilder().cookieHandler(new CookieManager())
                .connectTimeout(Duration.ofSeconds(5)).build();
    }

    private URI uri(int port, String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    private HttpResponse<String> get(int port, String path) throws Exception {
        try (var client = HttpClient.newHttpClient()) {
            var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                    .timeout(Duration.ofSeconds(10))
                    .GET()
                    .build();
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }
}
