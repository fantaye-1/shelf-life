package com.shelflife.square;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/** Calls Square's REST API with the store's own access token (read-only calls). */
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
        List<SquareVariation> result = new ArrayList<>();
        String cursor = null;
        for (int page = 0; page < MAX_PAGES; page++) {
            String path = cursor == null ? "/v2/catalog/list?types=ITEM" : "/v2/catalog/list?types=ITEM&cursor={cursor}";
            JsonNode body = cursor == null ? get(path) : get(path, cursor);
            for (JsonNode object : body.path("objects")) {
                addVariations(object, result);
            }
            cursor = text(body, "cursor");
            if (cursor == null) {
                return result;
            }
        }
        throw new SquareApiException("Square catalog has more than " + MAX_PAGES + " pages; stopped paging");
    }

    private static void addVariations(JsonNode object, List<SquareVariation> into) {
        if (!"ITEM".equals(text(object, "type")) || object.path("is_deleted").asBoolean(false)) {
            return;
        }
        JsonNode item = object.path("item_data");
        String itemName = text(item, "name");
        boolean archived = item.path("is_archived").asBoolean(false);
        for (JsonNode variation : item.path("variations")) {
            String id = text(variation, "id");
            if (id == null || variation.path("is_deleted").asBoolean(false)) {
                continue;
            }
            JsonNode data = variation.path("item_variation_data");
            into.add(new SquareVariation(id, itemName, text(data, "name"), text(data, "sku"), text(data, "upc"),
                    archived));
        }
    }

    private JsonNode get(String path, Object... uriVariables) {
        try {
            JsonNode body = http.get().uri(path, uriVariables).retrieve().body(JsonNode.class);
            if (body == null) {
                throw new SquareApiException("Square returned an empty response for " + path);
            }
            return body;
        } catch (RestClientResponseException e) {
            int status = e.getStatusCode().value();
            String hint = status == 401 ? " (check SQUARE_ACCESS_TOKEN and SQUARE_ENVIRONMENT)" : "";
            throw new SquareApiException("Square call " + path + " failed with HTTP " + status + hint, e);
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
