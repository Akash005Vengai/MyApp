package com.lifeos.workspace.api;

import java.util.List;
import java.util.UUID;

import com.lifeos.identity.application.SessionIdentity;
import com.lifeos.workspace.application.WorkspaceDirectory;
import com.lifeos.workspace.application.WorkspaceManagement;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/workspaces")
class WorkspaceController {
    private final WorkspaceDirectory workspaces;

    private final WorkspaceManagement management;

    WorkspaceController(WorkspaceDirectory workspaces, WorkspaceManagement management) {
        this.workspaces = workspaces;
        this.management = management;
    }

    @GetMapping
    ResponseEntity<List<WorkspaceDirectory.Workspace>> list(@AuthenticationPrincipal SessionIdentity identity) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(workspaces.list(identity.getUsername(), identity.authVersion()));
    }

    @GetMapping("/{id}")
    ResponseEntity<WorkspaceDirectory.Workspace> get(
            @AuthenticationPrincipal SessionIdentity identity, @PathVariable("id") UUID id) {
        return workspaces.find(identity.getUsername(), identity.authVersion(), id)
                .map(workspace -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(workspace))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND).cacheControl(CacheControl.noStore()).build());
    }

    @PostMapping
    ResponseEntity<WorkspaceDirectory.Workspace> create(@AuthenticationPrincipal SessionIdentity identity,
                                                        @Valid @RequestBody CreateRequest request) {
        var workspace = management.create(identity.getUsername(), identity.authVersion(), request.name());
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(workspace);
    }

    @GetMapping("/{id}/members")
    ResponseEntity<List<WorkspaceManagement.Member>> members(
            @AuthenticationPrincipal SessionIdentity identity, @PathVariable("id") UUID workspace) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(management.members(identity.getUsername(), identity.authVersion(), workspace));
    }

    @PutMapping("/{id}/members/{userId}")
    ResponseEntity<Void> setRole(@AuthenticationPrincipal SessionIdentity identity, @PathVariable("id") UUID workspace,
                                 @PathVariable("userId") UUID member, @Valid @RequestBody RoleRequest request) {
        management.setRole(identity.getUsername(), identity.authVersion(), workspace, member, request.role());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{id}/member-roles")
    ResponseEntity<List<WorkspaceManagement.RoleOption>> customRoles(@AuthenticationPrincipal SessionIdentity identity,
                                                                    @PathVariable("id") UUID workspace) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(management.customRoles(identity.getUsername(), identity.authVersion(), workspace));
    }

    @DeleteMapping("/{id}/members/{userId}")
    ResponseEntity<Void> remove(@AuthenticationPrincipal SessionIdentity identity, @PathVariable("id") UUID workspace,
                                @PathVariable("userId") UUID member) {
        management.removeMember(identity.getUsername(), identity.authVersion(), workspace, member);
        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler(WorkspaceManagement.WorkspaceUnavailable.class)
    ResponseEntity<Void> unavailable() {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).cacheControl(CacheControl.noStore()).build();
    }

    @ExceptionHandler(WorkspaceManagement.DelegationDenied.class)
    ResponseEntity<Void> delegationDenied() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).cacheControl(CacheControl.noStore()).build();
    }

    @ExceptionHandler({WorkspaceManagement.InvalidWorkspaceName.class, WorkspaceManagement.InvalidWorkspaceRole.class})
    ResponseEntity<Void> invalid() {
        return ResponseEntity.badRequest().cacheControl(CacheControl.noStore()).build();
    }

    record CreateRequest(@NotBlank @Size(max = 120) String name) {}

    record RoleRequest(@NotBlank @Pattern(regexp = "[A-Z][A-Z0-9_]{0,47}") String role) {}
}
