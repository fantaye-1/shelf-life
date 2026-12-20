package com.shelflife.square;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/**
 * Calls Square's REST API with the store's own access token. Everything is read-only except
 * {@link #ensureExpiryField()}, which adds the "Expiration date" field to the store's items once,
 * and {@link #recordWaste}, which takes expired stock out of stock as waste.
 */
@Component
public class SquareClient implements SquareApi {

    /** Safety stop for catalog paging (Square returns up to 100 objects per page). */
    static final int MAX_PAGES = 500;

    private final RestClient http;

    public SquareClient(RestClient.Builder builder, SquareProperties properties) {
        this.http = builder
                .baseUrl(properties.baseUrl())
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + properties.accessToken())
                .defaultHeader("Square-Version", properties.apiVersion())
                .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .build();
    }

    @Override
    public SquareMerchant merchant() {
        JsonNode merchant = get("/v2/merchants/me").path("merchant");
        String id = text(merchant, "id");
        if (id == null) {
            throw new SquareApiException("Square returned no merchant for this access token");
        }
        return new SquareMerchant(id, text(merchant, "business_name"));
    }

    @Override
    public List<SquareLocation> locations() {
        List<SquareLocation> result = new ArrayList<>();
        for (JsonNode location : get("/v2/locations").path("locations")) {
            String id = text(location, "id");
            if (id != null) {
                result.add(new SquareLocation(id, text(location, "name"), text(location, "timezone"),
                        "ACTIVE".equals(text(location, "status"))));
            }
        }
        return result;
    }

    @Override
    public List<SquareVariation> variations() {
        // Measurement units are catalog objects of their own and may come on any page, so every page
        // is read before variations are matched to their units.
        List<JsonNode> itemObjects = new ArrayList<>();
        Map<String, Measure> measures = new LinkedHashMap<>();
        String cursor = null;
        for (int page = 0; page < MAX_PAGES; page++) {
            String path = cursor == null ? CATALOG_LIST : CATALOG_LIST + "&cursor={cursor}";
            JsonNode body = cursor == null ? get(path) : get(path, cursor);
            for (JsonNode object : body.path("objects")) {
                String type = text(object, "type");
                if ("ITEM".equals(type)) {
                    itemObjects.add(object);
                } else if ("MEASUREMENT_UNIT".equals(type) && text(object, "id") != null
                        && !object.path("is_deleted").asBoolean(false)) {
                    Measure measure = measure(object.path("measurement_unit_data"));
                    if (measure != null) {
                        measures.put(text(object, "id"), measure);
                    }
                }
            }
            cursor = text(body, "cursor");
            if (cursor == null) {
                List<SquareVariation> result = new ArrayList<>();
                for (JsonNode object : itemObjects) {
                    addVariations(object, measures, result);
                }
                return result;
            }
        }
        throw new SquareApiException("Square catalog has more than " + MAX_PAGES + " pages; stopped paging");
    }

    static final String CATALOG_LIST = "/v2/catalog/list?types=ITEM,MEASUREMENT_UNIT";

    /** Short labels for Square's common weight and volume units; other units get a readable name. */
    private static final Map<String, String> UNIT_LABELS = Map.ofEntries(
            Map.entry("IMPERIAL_POUND", "lb"),
            Map.entry("IMPERIAL_WEIGHT_OUNCE", "oz"),
            Map.entry("IMPERIAL_STONE", "st"),
            Map.entry("METRIC_MILLIGRAM", "mg"),
            Map.entry("METRIC_GRAM", "g"),
            Map.entry("METRIC_KILOGRAM", "kg"),
            Map.entry("GENERIC_FLUID_OUNCE", "fl oz"),
            Map.entry("GENERIC_CUP", "cup"),
            Map.entry("GENERIC_PINT", "pt"),
            Map.entry("GENERIC_QUART", "qt"),
            Map.entry("GENERIC_GALLON", "gal"),
            Map.entry("METRIC_MILLILITER", "mL"),
            Map.entry("METRIC_LITER", "L"));

    /**
     * The unit a measurement-unit object stands for, or null when it means "per piece" (Square's
     * generic "unit") or can't be read.
     */
    static Measure measure(JsonNode unitData) {
        JsonNode unit = unitData.path("measurement_unit");
        String label = null;
        JsonNode custom = unit.path("custom_unit");
        if (!custom.isMissingNode() && !custom.isNull()) {
            label = text(custom, "abbreviation");
            if (label == null) {
                label = text(custom, "name");
            }
        } else {
            for (String field : List.of("weight_unit", "volume_unit", "length_unit", "area_unit", "time_unit")) {
                String code = text(unit, field);
                if (code != null) {
                    label = UNIT_LABELS.getOrDefault(code, readable(code));
                    break;
                }
            }
        }
        if (label == null) {
            return null;
        }
        if (label.length() > 16) {
            label = label.substring(0, 16).strip();
        }
        int precision = unitData.path("precision").canConvertToInt() ? unitData.path("precision").asInt() : 0;
        return new Measure(label, Math.max(0, Math.min(5, precision)));
    }

    /** "METRIC_CENTIMETER" → "centimeter". */
    private static String readable(String code) {
        String name = code.replaceFirst("^(IMPERIAL|METRIC|GENERIC)_", "");
        return name.toLowerCase().replace('_', ' ');
    }

    /** Key of the "Expiration date" field ShelfLife adds to the store's Square items. */
    static final String EXPIRY_KEY = "expires_on";
    static final String EXPIRY_NAME = "Expiration date";

    /** Field names an owner might have made themselves on the Square Dashboard; read like ShelfLife's own. */
    private static final Set<String> EXPIRY_NAMES = Set.of("expiration date", "expiry date", "expires on",
            "best by", "best before", "use by");

    @Override
    public void ensureExpiryField() {
        String cursor = null;
        for (int page = 0; page < MAX_PAGES; page++) {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("object_types", List.of("CUSTOM_ATTRIBUTE_DEFINITION"));
            if (cursor != null) {
                body.put("cursor", cursor);
            }
            JsonNode response = post("/v2/catalog/search", body);
            for (JsonNode object : response.path("objects")) {
                JsonNode data = object.path("custom_attribute_definition_data");
                boolean forItems = false;
                for (JsonNode type : data.path("allowed_object_types")) {
                    forItems |= "ITEM".equals(type.asText());
                }
                if (forItems && isExpiryField(text(data, "key"), text(data, "name"))) {
                    return;
                }
            }
            cursor = text(response, "cursor");
            if (cursor == null) {
                break;
            }
        }
        Map<String, Object> definition = new LinkedHashMap<>();
        definition.put("type", "STRING");
        definition.put("name", EXPIRY_NAME);
        definition.put("description",
                "Best-by or expiry date of the stock on the shelf, like 12/31/2026. ShelfLife reads it.");
        definition.put("key", EXPIRY_KEY);
        definition.put("allowed_object_types", List.of("ITEM"));
        definition.put("seller_visibility", "SELLER_VISIBILITY_READ_WRITE_VALUES");
        definition.put("app_visibility", "APP_VISIBILITY_READ_ONLY");
        definition.put("string_config", Map.of("enforce_uniqueness", false));
        post("/v2/catalog/object", Map.of(
                "idempotency_key", UUID.randomUUID().toString(),
                "object", Map.of(
                        "type", "CUSTOM_ATTRIBUTE_DEFINITION",
                        "id", "#shelflife-expires-on",
                        "custom_attribute_definition_data", definition)));
    }

    /** Square takes at most 1,000 catalog ids per inventory count request. */
    static final int IDS_PER_COUNT = 1000;

    @Override
    public Map<String, BigDecimal> inStock(Collection<String> variationIds, String squareLocationId) {
        List<String> ids = List.copyOf(variationIds);
        Map<String, BigDecimal> result = new LinkedHashMap<>();
        for (int from = 0; from < ids.size(); from += IDS_PER_COUNT) {
            List<String> chunk = ids.subList(from, Math.min(ids.size(), from + IDS_PER_COUNT));
            String cursor = null;
            for (int page = 0; page < MAX_PAGES; page++) {
                Map<String, Object> body = new LinkedHashMap<>();
                body.put("catalog_object_ids", chunk);
                body.put("location_ids", List.of(squareLocationId));
                body.put("states", List.of("IN_STOCK"));
                if (cursor != null) {
                    body.put("cursor", cursor);
                }
                JsonNode response = post("/v2/inventory/counts/batch-retrieve", body);
                for (JsonNode count : response.path("counts")) {
                    String id = text(count, "catalog_object_id");
                    if (id != null) {
                        result.merge(id, quantity(count), BigDecimal::add);
                    }
                }
                cursor = text(response, "cursor");
                if (cursor == null) {
                    break;
                }
            }
        }
        return result;
    }

    @Override
    public void recordWaste(String variationId, String squareLocationId, BigDecimal quantity, String idempotencyKey,
            Instant occurredAt) {
        Map<String, Object> adjustment = new LinkedHashMap<>();
        adjustment.put("catalog_object_id", variationId);
        adjustment.put("location_id", squareLocationId);
        adjustment.put("from_state", "IN_STOCK");
        adjustment.put("to_state", "WASTE");
        adjustment.put("quantity", quantity.stripTrailingZeros().toPlainString());
        adjustment.put("occurred_at", occurredAt.toString());
        post("/v2/inventory/changes/batch-create", Map.of(
                "idempotency_key", idempotencyKey,
                "changes", List.of(Map.of("type", "ADJUSTMENT", "adjustment", adjustment)),
                "ignore_unchanged_counts", false));
    }

    static boolean isExpiryField(String key, String name) {
        if (key != null && (key.equals(EXPIRY_KEY) || key.endsWith(":" + EXPIRY_KEY))) {
            return true;
        }
        return name != null && EXPIRY_NAMES.contains(name.trim().toLowerCase());
    }

    /** A variation's default unit cost in cents (US dollars only), or null when Square has none. */
    static Integer unitCostCents(JsonNode variationData) {
        JsonNode cost = variationData.path("default_unit_cost");
        if (!cost.path("amount").canConvertToInt() || !"USD".equals(text(cost, "currency"))) {
            return null;
        }
        int cents = cost.path("amount").asInt();
        return cents >= 0 ? cents : null;
    }

    /** The text in an object's "Expiration date" field, or null when it has none. */
    static String expiryText(JsonNode catalogObject) {
        var fields = catalogObject.path("custom_attribute_values").fields();
        while (fields.hasNext()) {
            var field = fields.next();
            JsonNode value = field.getValue();
            if (isExpiryField(field.getKey(), text(value, "name"))
                    || isExpiryField(text(value, "key"), null)) {
                String text = text(value, "string_value");
                if (text != null) {
                    return text;
                }
            }
        }
        return null;
    }

    /** Square accepts at most 10 location ids per order search. */
    static final int LOCATIONS_PER_SEARCH = 10;

    @Override
    public List<SquareOrder> completedOrders(Collection<String> squareLocationIds, Instant closedFrom) {
        List<String> ids = List.copyOf(squareLocationIds);
        List<SquareOrder> result = new ArrayList<>();
        for (int from = 0; from < ids.size(); from += LOCATIONS_PER_SEARCH) {
            List<String> chunk = ids.subList(from, Math.min(ids.size(), from + LOCATIONS_PER_SEARCH));
            searchOrders(chunk, closedFrom, result);
        }
        result.sort((a, b) -> a.closedAt().compareTo(b.closedAt()));
        return result;
    }

    private void searchOrders(List<String> locationIds, Instant closedFrom, List<SquareOrder> into) {
        String cursor = null;
        for (int page = 0; page < MAX_PAGES; page++) {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("location_ids", locationIds);
            body.put("limit", 500);
            body.put("query", Map.of(
                    "filter", Map.of(
                            "state_filter", Map.of("states", List.of("COMPLETED")),
                            "date_time_filter", Map.of("closed_at", Map.of("start_at", closedFrom.toString()))),
                    "sort", Map.of("sort_field", "CLOSED_AT", "sort_order", "ASC")));
            if (cursor != null) {
                body.put("cursor", cursor);
            }
            JsonNode response = post("/v2/orders/search", body);
            for (JsonNode order : response.path("orders")) {
                SquareOrder parsed = order(order);
                if (parsed != null) {
                    into.add(parsed);
                }
            }
            cursor = text(response, "cursor");
            if (cursor == null) {
                return;
            }
        }
        throw new SquareApiException("Square order search has more than " + MAX_PAGES + " pages; stopped paging");
    }

    private static SquareOrder order(JsonNode order) {
        String id = text(order, "id");
        String closedAt = text(order, "closed_at");
        if (id == null || closedAt == null) {
            return null;
        }
        Instant closed;
        try {
            closed = Instant.parse(closedAt);
        } catch (DateTimeParseException e) {
            return null;
        }
        List<SquareLineItem> lines = new ArrayList<>();
        for (JsonNode line : order.path("line_items")) {
            lines.add(new SquareLineItem(text(line, "uid"), text(line, "catalog_object_id"), quantity(line)));
        }
        List<SquareReturnLine> returns = new ArrayList<>();
        for (JsonNode orderReturn : order.path("returns")) {
            String sourceOrderId = text(orderReturn, "source_order_id");
            for (JsonNode line : orderReturn.path("return_line_items")) {
                returns.add(new SquareReturnLine(sourceOrderId, text(line, "source_line_item_uid"),
                        text(line, "catalog_object_id"), quantity(line)));
            }
        }
        return new SquareOrder(id, text(order, "location_id"), closed, List.copyOf(lines), List.copyOf(returns));
    }

    /** A line's quantity; zero when missing or unreadable, which the sync skips. */
    private static BigDecimal quantity(JsonNode line) {
        String quantity = text(line, "quantity");
        try {
            return quantity == null ? BigDecimal.ZERO : new BigDecimal(quantity);
        } catch (NumberFormatException e) {
            return BigDecimal.ZERO;
        }
    }

    private static void addVariations(JsonNode object, Map<String, Measure> measures, List<SquareVariation> into) {
        if (!"ITEM".equals(text(object, "type")) || object.path("is_deleted").asBoolean(false)) {
            return;
        }
        JsonNode item = object.path("item_data");
        String itemName = text(item, "name");
        boolean archived = item.path("is_archived").asBoolean(false);
        String itemExpiry = expiryText(object);
        for (JsonNode variation : item.path("variations")) {
            String id = text(variation, "id");
            if (id == null || variation.path("is_deleted").asBoolean(false)) {
                continue;
            }
            JsonNode data = variation.path("item_variation_data");
            String expiry = expiryText(variation);
            String unitId = text(data, "measurement_unit_id");
            into.add(new SquareVariation(id, itemName, text(data, "name"), text(data, "sku"), text(data, "upc"),
                    archived, expiry != null ? expiry : itemExpiry, unitCostCents(data),
                    unitId == null ? null : measures.get(unitId)));
        }
    }

    private JsonNode post(String path, Object body) {
        try {
            JsonNode response = http.post().uri(path).contentType(MediaType.APPLICATION_JSON).body(body)
                    .retrieve().body(JsonNode.class);
            if (response == null) {
                throw new SquareApiException("Square returned an empty response for " + path);
            }
            return response;
        } catch (RestClientResponseException e) {
            throw failed(path, e);
        } catch (ResourceAccessException e) {
            throw new SquareApiException("Could not reach Square for " + path, e);
        }
    }

    private static SquareApiException failed(String path, RestClientResponseException e) {
        int status = e.getStatusCode().value();
        String hint = status == 401 ? " (check SQUARE_ACCESS_TOKEN and SQUARE_ENVIRONMENT)"
                : status == 403 ? " (the token may lack the needed permission)" : "";
        return new SquareApiException("Square call " + path + " failed with HTTP " + status + hint, e);
    }

    private JsonNode get(String path, Object... uriVariables) {
        try {
            JsonNode body = http.get().uri(path, uriVariables).retrieve().body(JsonNode.class);
            if (body == null) {
                throw new SquareApiException("Square returned an empty response for " + path);
            }
            return body;
        } catch (RestClientResponseException e) {
            throw failed(path, e);
        } catch (ResourceAccessException e) {
            throw new SquareApiException("Could not reach Square for " + path, e);
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (value.isMissingNode() || value.isNull()) {
            return null;
        }
        String text = value.asText().trim();
        return text.isEmpty() ? null : text;
    }
}
