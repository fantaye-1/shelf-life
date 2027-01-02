package com.shelflife.inventory;

import com.shelflife.web.CurrentMerchant;
import java.time.Instant;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Waste across all batches in a time window, e.g. one month, with the dollar total, and the
 * per-store waste report. Recording waste
 * happens on a batch: {@code POST /api/batches/{id}/waste}.
 */
@RestController
@RequestMapping("/api/waste")
public class WasteController {

    private final WasteService service;

    public WasteController(WasteService service) {
        this.service = service;
    }

    /** {@code from} and {@code to} are ISO-8601 instants, e.g. 2026-11-01T04:00:00Z; {@code to} is exclusive. */
    @GetMapping
    public WasteListResponse list(@CurrentMerchant UUID merchantId, @RequestParam Instant from,
            @RequestParam Instant to) {
        return service.listBetween(merchantId, from, to);
    }

    /** Dollars lost per month at one store and its most wasted items; {@code months} counts this month. */
    @GetMapping("/report")
    public WasteReport report(@CurrentMerchant UUID merchantId, @RequestParam UUID locationId,
            @RequestParam(defaultValue = "" + WasteService.DEFAULT_REPORT_MONTHS) int months) {
        return service.report(merchantId, locationId, months);
    }

    /**
     * The same store and months as the report, one row per waste record, as a CSV file a
     * spreadsheet opens (for bookkeeping and shrink records).
     */
    @GetMapping("/export")
    public ResponseEntity<String> export(@CurrentMerchant UUID merchantId, @RequestParam UUID locationId,
            @RequestParam(defaultValue = "" + WasteService.DEFAULT_REPORT_MONTHS) int months) {
        WasteExport export = service.export(merchantId, locationId, months);
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(export.fileName()).build().toString())
                .body(export.csv());
    }
}
