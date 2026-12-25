package kg.foodcity.core.booking;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import kg.foodcity.core.common.report.ReportTable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Отчёт админа «Заполняемость брони» (ТЗ §6.13). Доступ — правило /api/admin/** → ADMIN. JSON или CSV по Accept. */
@RestController
@Tag(name = "Отчёты", description = "Аналитика админа: заполняемость брони по этажам")
public class BookingReportController {

    private static final String PATH = "/api/admin/reports/booking-occupancy";

    private final BookingReportService service;

    public BookingReportController(BookingReportService service) {
        this.service = service;
    }

    @Operation(operationId = "adminBookingOccupancy", summary = "Заполняемость брони по этажам")
    @GetMapping(value = PATH, produces = MediaType.APPLICATION_JSON_VALUE)
    public ReportTable json(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return service.occupancy(from, to);
    }

    @Operation(operationId = "adminBookingOccupancyCsv", summary = "Заполняемость брони в CSV (Accept: text/csv)")
    @GetMapping(value = PATH, produces = "text/csv")
    public ResponseEntity<byte[]> csv(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("booking-occupancy_" + from + "_" + to + ".csv").build().toString())
                .body(service.occupancy(from, to).toCsv().getBytes(StandardCharsets.UTF_8));
    }
}
