package kg.foodcity.order.report;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import kg.foodcity.order.common.security.OwnershipGuard;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Отчёты админа (ТЗ §6.13, §11 {@code GET /api/admin/reports/*}). Доступ — правило /api/admin/** → ADMIN. */
@RestController
@Tag(name = "Отчёты", description = "Аналитика админа: выручка, средний чек, топ блюд, время готовки, загрузка")
public class ReportController {

    private static final MediaType CSV = new MediaType("text", "csv", StandardCharsets.UTF_8);

    private final ReportService service;

    private final OwnershipGuard ownershipGuard;

    public ReportController(ReportService service, OwnershipGuard ownershipGuard) {
        this.service = service;
        this.ownershipGuard = ownershipGuard;
    }

    @Operation(operationId = "adminGetReport", summary = "Отчёт таблицей")
    @GetMapping(value = "/api/admin/reports/{report}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ReportTable json(@PathVariable String report,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String groupBy) {
        return service.build(report, from, to, groupBy);
    }

    @Operation(operationId = "adminGetReportCsv", summary = "Отчёт в CSV (Accept: text/csv)")
    @GetMapping(value = "/api/admin/reports/{report}", produces = "text/csv")
    public ResponseEntity<byte[]> csv(@PathVariable String report,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String groupBy) {
        byte[] body = service.build(report, from, to, groupBy).toCsv().getBytes(StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .contentType(CSV)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(report + "_" + from + "_" + to + ".csv").build().toString())
                .body(body);
    }

    @Operation(operationId = "manageGetReport", summary = "Отчёт своей точки таблицей (менеджер, AT-13b)")
    @GetMapping(value = "/api/manage/reports/{report}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ReportTable venueJson(@PathVariable String report,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String groupBy) {
        return service.build(report, from, to, groupBy, ownershipGuard.currentVenueId());
    }

    @Operation(operationId = "manageGetReportCsv", summary = "Отчёт своей точки в CSV (Accept: text/csv)")
    @GetMapping(value = "/api/manage/reports/{report}", produces = "text/csv")
    public ResponseEntity<byte[]> venueCsv(@PathVariable String report,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String groupBy) {
        byte[] body = service.build(report, from, to, groupBy, ownershipGuard.currentVenueId()).toCsv()
                .getBytes(StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .contentType(CSV)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(report + "_" + from + "_" + to + ".csv").build().toString())
                .body(body);
    }
}
