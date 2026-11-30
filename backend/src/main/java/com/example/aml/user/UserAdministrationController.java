package com.example.aml.user;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Set;
import java.util.UUID;

@Validated
@RestController
@RequestMapping("/api/users")
public class UserAdministrationController {
    private final UserAdministrationService service;

    public UserAdministrationController(UserAdministrationService service) { this.service = service; }

    public record CreateRequest(@NotBlank @Pattern(regexp = "[A-Za-z0-9_.-]{3,80}") String username,
                                @NotBlank @Size(max = 120) String displayName,
                                @NotBlank @Size(min = 12, max = 128) String password,
                                @NotEmpty Set<String> roles) {
        @Override public String toString() { return "CreateRequest[credentials=[REDACTED]]"; }
    }
    public record UpdateRequest(@NotBlank @Size(max = 120) String displayName) {}
    public record EnabledRequest(@NotNull Boolean enabled) {}
    public record RolesRequest(@NotEmpty Set<String> roles) {}
    public record PasswordRequest(@NotBlank @Size(min = 12, max = 128) String newPassword) {
        @Override public String toString() { return "PasswordRequest[credentials=[REDACTED]]"; }
    }
    public record ChangePasswordRequest(@NotBlank String currentPassword,
                                        @NotBlank @Size(min = 12, max = 128) String newPassword) {
        @Override public String toString() { return "ChangePasswordRequest[credentials=[REDACTED]]"; }
    }

    @GetMapping("/me")
    public UserAdministrationService.UserView me() { return service.me(); }

    @PostMapping("/me/password")
    public void changePassword(@Valid @RequestBody ChangePasswordRequest request) {
        service.changeOwnPassword(request.currentPassword(), request.newPassword());
    }

    @GetMapping
    @PreAuthorize("hasRole('SYSTEM_ADMIN') and hasAuthority('USER_MANAGE')")
    public UserAdministrationService.UserPage list(@RequestParam(required = false) @Size(max = 80) String keyword,
                                                    @RequestParam(defaultValue = "0") @Min(0) int page,
                                                    @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return service.list(keyword, page, size);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasRole('SYSTEM_ADMIN') and hasAuthority('USER_MANAGE')")
    public UserAdministrationService.UserView get(@PathVariable UUID id) { return service.get(id); }

    @PostMapping
    @PreAuthorize("hasRole('SYSTEM_ADMIN') and hasAuthority('USER_MANAGE')")
    public UserAdministrationService.UserView create(@Valid @RequestBody CreateRequest request) {
        return service.create(request.username(), request.displayName(), request.password(), request.roles());
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('SYSTEM_ADMIN') and hasAuthority('USER_MANAGE')")
    public UserAdministrationService.UserView update(@PathVariable UUID id, @Valid @RequestBody UpdateRequest request) {
        return service.update(id, request.displayName());
    }

    @PutMapping("/{id}/enabled")
    @PreAuthorize("hasRole('SYSTEM_ADMIN') and hasAuthority('USER_MANAGE')")
    public UserAdministrationService.UserView enabled(@PathVariable UUID id, @Valid @RequestBody EnabledRequest request) {
        return service.setEnabled(id, request.enabled());
    }

    @PutMapping("/{id}/roles")
    @PreAuthorize("hasRole('SYSTEM_ADMIN') and hasAuthority('USER_MANAGE')")
    public UserAdministrationService.UserView roles(@PathVariable UUID id, @Valid @RequestBody RolesRequest request) {
        return service.assignRoles(id, request.roles());
    }

    @PostMapping("/{id}/password-reset")
    @PreAuthorize("hasRole('SYSTEM_ADMIN') and hasAuthority('USER_MANAGE')")
    public void resetPassword(@PathVariable UUID id, @Valid @RequestBody PasswordRequest request) {
        service.resetPassword(id, request.newPassword());
    }

    @PostMapping("/{id}/unlock")
    @PreAuthorize("hasRole('SYSTEM_ADMIN') and hasAuthority('USER_MANAGE')")
    public UserAdministrationService.UserView unlock(@PathVariable UUID id) { return service.unlock(id); }

    @GetMapping("/{id}/audit")
    @PreAuthorize("hasRole('SYSTEM_ADMIN') and hasAuthority('USER_MANAGE')")
    public List<UserAdministrationService.AuditEntry> audit(@PathVariable UUID id) { return service.audit(id); }
}
