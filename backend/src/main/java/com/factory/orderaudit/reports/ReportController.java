package com.factory.orderaudit.reports;

import com.factory.orderaudit.common.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

import static com.factory.orderaudit.reports.ReportDtos.*;

@RestController
@RequestMapping("/api/reports")
@RequiredArgsConstructor
public class ReportController {

    private final ReportService reportService;
    private final ReportExportService exportService;

    @GetMapping("/dashboard")
    @PreAuthorize("hasAnyRole('ADMIN','OWNER','ACCOUNTANT_AUDITOR','PRODUCTION_SUPERVISOR')")
    public ApiResponse<DashboardSummaryDto> dashboard(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate
    ) {
        return ApiResponse.ok(reportService.getDashboardSummary(fromDate, toDate));
    }

    @GetMapping("/salesman-summary")
    @PreAuthorize("hasAnyRole('SALESMAN','ADMIN','OWNER')")
    public ApiResponse<SalesmanSummaryDto> salesmanSummary() {
        return ApiResponse.ok(reportService.getSalesmanSummary());
    }

    @GetMapping("/{reportKey}")
    @PreAuthorize("hasAnyRole('ADMIN','OWNER','ACCOUNTANT_AUDITOR','PRODUCTION_SUPERVISOR')")
    public ApiResponse<ReportTableDto> getReport(
            @PathVariable String reportKey,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate
    ) {
        return ApiResponse.ok(reportService.generateReport(reportKey, fromDate, toDate));
    }

    @GetMapping("/{reportKey}/export")
    @PreAuthorize("hasAnyRole('ADMIN','OWNER','ACCOUNTANT_AUDITOR','PRODUCTION_SUPERVISOR')")
    public ResponseEntity<byte[]> exportReport(
            @PathVariable String reportKey,
            @RequestParam(defaultValue = "csv") String format,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate
    ) {
        ReportTableDto report = reportService.generateReport(reportKey, fromDate, toDate);
        String fmt = format.trim().toLowerCase();
        return switch (fmt) {
            case "xlsx", "excel" -> ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + reportKey.toLowerCase() + ".xlsx")
                    .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                    .body(exportService.exportExcel(report));
            case "pdf" -> ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + reportKey.toLowerCase() + ".pdf")
                    .contentType(MediaType.APPLICATION_PDF)
                    .body(exportService.exportPdf(report));
            default -> ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + reportKey.toLowerCase() + ".csv")
                    .contentType(MediaType.parseMediaType("text/csv"))
                    .body(exportService.exportCsv(report));
        };
    }
}
