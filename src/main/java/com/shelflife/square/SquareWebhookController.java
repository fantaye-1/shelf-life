package com.shelflife.square;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shelflife.store.MerchantRepository;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * Receives Square's webhooks. An event is only a nudge: nothing in it is copied into ShelfLife, it just
 * makes the catalog sync run now instead of at its next turn. The sync reads the current state from
 * Square, so an event that arrives twice or out of order can't do harm, and a missed one is caught
 * by the regular sync.
 *
 * <p>Answers right away and syncs in the background, because Square resends events that aren't answered
 * within seconds.
 */
@RestController
class SquareWebhookController {

    static final String PATH = "/webhooks/square";

    /** Far above a real event's size; the caller isn't known to be Square until the whole body is read. */
    static final int MAX_BODY_BYTES = 256 * 1024;

    private static final Logger log = LoggerFactory.getLogger(SquareWebhookController.class);

    private final SquareWebhookProperties properties;
    private final MerchantRepository merchants;
    private final ApplicationEventPublisher events;
    private final ObjectMapper json;

    SquareWebhookController(SquareWebhookProperties properties, MerchantRepository merchants,
            ApplicationEventPublisher events, ObjectMapper json) {
        this.properties = properties;
        this.merchants = merchants;
        this.events = events;
        this.json = json;
    }

    @PostMapping(PATH)
    ResponseEntity<Void> receive(HttpServletRequest request,
            @RequestHeader(name = SquareSignature.HEADER, required = false) String signature) throws IOException {
        if (!properties.isConfigured()) {
            return ResponseEntity.notFound().build();
        }
        byte[] body = request.getInputStream().readNBytes(MAX_BODY_BYTES + 1);
        if (body.length > MAX_BODY_BYTES) {
            return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).build();
        }
        if (!SquareSignature.isValid(signature, properties, body)) {
            log.warn("Square webhook refused: missing or wrong signature");
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }

        JsonNode event;
        try {
            event = json.readTree(body);
        } catch (IOException e) {
            log.warn("Square webhook refused: the body is not JSON");
            return ResponseEntity.badRequest().build();
        }
        // Types we don't use, and stores we don't know, still get a 200 so Square doesn't resend them.
        String merchantId = event.path("merchant_id").asText("");
        if (event.path("type").asText("").equals("catalog.version.updated")
                && merchants.findBySquareMerchantId(merchantId).isPresent()) {
            events.publishEvent(new SquareCatalogChanged(merchantId));
        }
        return ResponseEntity.ok().build();
    }
}
