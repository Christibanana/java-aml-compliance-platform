package com.example.aml.dashboard;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

@Validated
@RestController
@RequestMapping("/api/reports/center")
@PreAuthorize("hasAuthority('REPORT_READ')")
public class ReportCenterController {
    private final ReportCenterService service;

    public ReportCenterController(ReportCenterService service) { this.service = service; }

    @GetMapping("/rule-types")
    public List<String> ruleTypes() { return service.ruleTypes(); }

    @GetMapping("/{type}")
    public ReportCenterService.ReportData report(@PathVariable ReportCenterService.Type type,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String riskLevel,
            @RequestParam(required = false) String ruleType,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") @Min(0) @Max(100000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return service.report(type, service.filter(type, from, to, riskLevel, ruleType, status), page, size);
    }

    @GetMapping(value = "/{type}/csv", produces = "text/csv")
    public ResponseEntity<byte[]> csv(@PathVariable ReportCenterService.Type type,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String riskLevel,
            @RequestParam(required = false) String ruleType,
            @RequestParam(required = false) String status) {
        var report = service.export(type, service.filter(type, from, to, riskLevel, ruleType, status));
        ContentDisposition disposition = ContentDisposition.attachment()
                .filename(report.filename(), StandardCharsets.UTF_8).build();
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .header("X-Report-Rows", Integer.toString(report.rows())).body(report.content());
    }
}
