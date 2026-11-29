package com.example.aml.customer;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/kyc")
public class KycQueueController {
    private final KycService service;

    public KycQueueController(KycService service) { this.service = service; }

    @GetMapping("/pending")
    @PreAuthorize("hasAuthority('KYC_REVIEW')")
    public List<KycService.PendingKyc> pending() { return service.pending(); }
}
