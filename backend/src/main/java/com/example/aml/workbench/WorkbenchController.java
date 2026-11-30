package com.example.aml.workbench;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/workbench")
@PreAuthorize("hasAnyAuthority('ALERT_REVIEW','CASE_INVESTIGATE')")
public class WorkbenchController {
    private final WorkbenchService service;

    public WorkbenchController(WorkbenchService service) { this.service = service; }

    @GetMapping
    public WorkbenchService.Counts counts() { return service.counts(); }

    @GetMapping("/tasks")
    public WorkbenchService.TaskPage tasks(
            @RequestParam(defaultValue = "MY_ALERTS") WorkbenchService.Queue queue,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String riskLevel,
            @RequestParam(defaultValue = "ALL") WorkbenchService.Owner owner,
            @RequestParam(defaultValue = "NEWEST") WorkbenchService.Sort sort,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return service.tasks(queue, status, riskLevel, owner, sort, page, size);
    }
}
