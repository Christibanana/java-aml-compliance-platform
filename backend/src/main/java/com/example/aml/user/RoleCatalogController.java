package com.example.aml.user;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/roles")
public class RoleCatalogController {
    private final UserAdministrationService service;

    public RoleCatalogController(UserAdministrationService service) { this.service = service; }

    @GetMapping
    @PreAuthorize("hasRole('SYSTEM_ADMIN') and hasAuthority('USER_MANAGE')")
    public List<UserAdministrationService.RoleView> list() { return service.roles(); }
}
