package com.grupix.report;

import com.grupix.report.ReportService.Filter;
import com.grupix.report.ReportService.PublicationReport;
import com.grupix.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/reports")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Relatórios")
public class ReportController {

    private final ReportService reports;
    private final CapacityService capacity;

    public ReportController(ReportService reports, CapacityService capacity) {
        this.reports = reports;
        this.capacity = capacity;
    }

    @GetMapping("/capacity")
    @Operation(summary = "Uso e folga dos números, grupos sem reserva e quantos números são necessários")
    public CapacityService.Capacity capacity() {
        return capacity.capacity(CurrentUser.requireTenantId());
    }

    @GetMapping("/publications")
    @Operation(summary = "Publicações por dia, horário, campanha, grupo, número e oferta (dias inclusivos, horário de Brasília)")
    public PublicationReport publications(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) UUID campaignId,
            @RequestParam(required = false) UUID instanceId,
            @RequestParam(required = false) UUID groupId) {
        return reports.publications(CurrentUser.requireTenantId(), new Filter(from, to, campaignId, instanceId, groupId));
    }
}
