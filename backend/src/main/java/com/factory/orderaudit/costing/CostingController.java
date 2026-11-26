package com.factory.orderaudit.costing;

import com.factory.orderaudit.common.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/costing")
@RequiredArgsConstructor
public class CostingController {

    private final CostingService costingService;

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR','ACCOUNTANT_AUDITOR','OWNER')")
    public ApiResponse<List<CostingService.CostingDto>> list(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate
    ) {
        return ApiResponse.ok(costingService.list(fromDate, toDate));
    }

    @GetMapping("/run/{runId}")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR','ACCOUNTANT_AUDITOR','OWNER')")
    public ApiResponse<CostingService.CostingDto> byRun(@PathVariable Long runId) {
        return ApiResponse.ok(costingService.getByRunId(runId));
    }
}
