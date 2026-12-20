package com.shelflife.square;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.shelflife.square.SquareApi.SquareLineItem;
import com.shelflife.square.SquareApi.SquareLocation;
import com.shelflife.square.SquareApi.SquareOrder;
import com.shelflife.square.SquareApi.SquareReturnLine;
import com.shelflife.square.SquareApi.SquareVariation;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class SquareClientTest {

    private static final String SANDBOX = "https://connect.squareupsandbox.com";

    private MockRestServiceServer server;
    private SquareClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new SquareClient(builder, new SquareProperties("test-token", "sandbox", "2025-01-23"));
    }

    @Test
    void readsTheMerchantWithTokenAndVersionHeaders() {
        server.expect(requestTo(SANDBOX + "/v2/merchants/me"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer test-token"))
                .andExpect(header("Square-Version", "2025-01-23"))
                .andRespond(json("""
                        {"merchant": {"id": "ML123", "business_name": "Zmarket23"}}"""));

        assertThat(client.merchant()).isEqualTo(new SquareApi.SquareMerchant("ML123", "Zmarket23"));
        server.verify();
    }

    @Test
    void readsLocationsAndWhetherEachIsActive() {
        server.expect(requestTo(SANDBOX + "/v2/locations"))
                .andRespond(json("""
                        {"locations": [
                          {"id": "L1", "name": "Catalpa", "timezone": "America/New_York", "status": "ACTIVE"},
                          {"id": "L2", "name": "Old kiosk", "timezone": "America/New_York", "status": "INACTIVE"}
                        ]}"""));

        assertThat(client.locations()).containsExactly(
                new SquareLocation("L1", "Catalpa", "America/New_York", true),
                new SquareLocation("L2", "Old kiosk", "America/New_York", false));
    }

    @Test
    void followsCatalogPagesAndSkipsDeletedObjects() {
        server.expect(requestTo(SANDBOX + "/v2/catalog/list?types=ITEM,MEASUREMENT_UNIT"))
                .andRespond(json("""
                        {"objects": [
                          {"type": "ITEM", "id": "I1", "item_data": {"name": "Kolo", "variations": [
                            {"id": "V1", "item_variation_data": {"name": "Almi 1/2 KG", "sku": "K-05", "upc": "036000291452"}},
                            {"id": "V2", "is_deleted": true, "item_variation_data": {"name": "Gone"}}
                          ]}},
                          {"type": "ITEM", "id": "I2", "is_deleted": true, "item_data": {"name": "Deleted item",
                            "variations": [{"id": "V9", "item_variation_data": {"name": "Regular"}}]}}
                        ], "cursor": "page2"}"""));
        server.expect(requestTo(SANDBOX + "/v2/catalog/list?types=ITEM,MEASUREMENT_UNIT&cursor=page2"))
                .andRespond(json("""
                        {"objects": [
                          {"type": "ITEM", "id": "I3", "item_data": {"name": "Old tea", "is_archived": true, "variations": [
                            {"id": "V3", "item_variation_data": {"name": "Regular"}}
                          ]}}
                        ]}"""));

        assertThat(client.variations()).containsExactly(
                new SquareVariation("V1", "Kolo", "Almi 1/2 KG", "K-05", "036000291452", false),
                new SquareVariation("V3", "Old tea", "Regular", null, null, true));
        server.verify();
    }

    @Test
    void readsTheUnitAVariationIsSoldByEvenWhenItComesOnALaterPage() {
        server.expect(requestTo(SANDBOX + "/v2/catalog/list?types=ITEM,MEASUREMENT_UNIT"))
                .andRespond(json("""
                        {"objects": [
                          {"type": "ITEM", "id": "I1", "item_data": {"name": "Beef", "variations": [
                            {"id": "V1", "item_variation_data": {"name": "Regular", "measurement_unit_id": "MU-lb"}}
                          ]}},
                          {"type": "ITEM", "id": "I2", "item_data": {"name": "Herbs", "variations": [
                            {"id": "V2", "item_variation_data": {"name": "Regular", "measurement_unit_id": "MU-bunch"}},
                            {"id": "V3", "item_variation_data": {"name": "Each", "measurement_unit_id": "MU-each"}},
                            {"id": "V4", "item_variation_data": {"name": "Missing", "measurement_unit_id": "MU-gone"}}
                          ]}}
                        ], "cursor": "page2"}"""));
        server.expect(requestTo(SANDBOX + "/v2/catalog/list?types=ITEM,MEASUREMENT_UNIT&cursor=page2"))
                .andRespond(json("""
                        {"objects": [
                          {"type": "MEASUREMENT_UNIT", "id": "MU-lb", "measurement_unit_data": {
                            "measurement_unit": {"weight_unit": "IMPERIAL_POUND", "type": "TYPE_WEIGHT"}, "precision": 2}},
                          {"type": "MEASUREMENT_UNIT", "id": "MU-bunch", "measurement_unit_data": {
                            "measurement_unit": {"custom_unit": {"name": "Bunch", "abbreviation": "bn"}, "type": "TYPE_CUSTOM"}}},
                          {"type": "MEASUREMENT_UNIT", "id": "MU-each", "measurement_unit_data": {
                            "measurement_unit": {"generic_unit": "UNIT", "type": "TYPE_GENERIC"}}}
                        ]}"""));

        assertThat(client.variations())
                .extracting(SquareVariation::id, SquareVariation::measure)
                .containsExactly(
                        org.assertj.core.api.Assertions.tuple("V1", new SquareApi.Measure("lb", 2)),
                        org.assertj.core.api.Assertions.tuple("V2", new SquareApi.Measure("bn", 0)),
                        org.assertj.core.api.Assertions.tuple("V3", null),
                        org.assertj.core.api.Assertions.tuple("V4", null));
        server.verify();
    }

    @Test
    void namesSquaresUnitsShortly() {
        assertThat(SquareClient.measure(node("""
                {"measurement_unit": {"weight_unit": "METRIC_KILOGRAM"}, "precision": 3}""")))
                .isEqualTo(new SquareApi.Measure("kg", 3));
        assertThat(SquareClient.measure(node("""
                {"measurement_unit": {"length_unit": "METRIC_CENTIMETER"}, "precision": 9}""")))
                .isEqualTo(new SquareApi.Measure("centimeter", 5));
        assertThat(SquareClient.measure(node("""
                {"measurement_unit": {"custom_unit": {"name": "Very long custom unit name"}}}""")))
                .isEqualTo(new SquareApi.Measure("Very long custom", 0));
        assertThat(SquareClient.measure(node("{}"))).isNull();
    }

    private static com.fasterxml.jackson.databind.JsonNode node(String json) {
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().readTree(json);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalArgumentException(e);
        }
    }

    @Test
    void searchesCompletedOrdersSinceATimeAcrossPages() {
        server.expect(requestTo(SANDBOX + "/v2/orders/search"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.location_ids[0]").value("L1"))
                .andExpect(jsonPath("$.query.filter.state_filter.states[0]").value("COMPLETED"))
                .andExpect(jsonPath("$.query.filter.date_time_filter.closed_at.start_at").value("2026-11-28T15:00:00Z"))
                .andExpect(jsonPath("$.cursor").doesNotExist())
                .andRespond(json("""
                        {"orders": [
                          {"id": "O1", "location_id": "L1", "closed_at": "2026-11-28T15:05:00Z", "line_items": [
                            {"catalog_object_id": "V1", "quantity": "2"},
                            {"name": "Custom amount", "quantity": "1"}
                          ]}
                        ], "cursor": "next"}"""));
        server.expect(requestTo(SANDBOX + "/v2/orders/search"))
                .andExpect(jsonPath("$.cursor").value("next"))
                .andRespond(json("""
                        {"orders": [
                          {"id": "O2", "location_id": "L1", "closed_at": "2026-11-28T15:10:00Z", "line_items": [
                            {"catalog_object_id": "V2", "quantity": "0.75"}
                          ]}
                        ]}"""));

        List<SquareOrder> orders = client.completedOrders(List.of("L1"), Instant.parse("2026-11-28T15:00:00Z"));

        assertThat(orders).containsExactly(
                new SquareOrder("O1", "L1", Instant.parse("2026-11-28T15:05:00Z"), List.of(
                        new SquareLineItem("V1", new BigDecimal("2")),
                        new SquareLineItem(null, new BigDecimal("1")))),
                new SquareOrder("O2", "L1", Instant.parse("2026-11-28T15:10:00Z"), List.of(
                        new SquareLineItem("V2", new BigDecimal("0.75")))));
        server.verify();
    }

    @Test
    void readsLineUidsAndReturnedLinesWithTheSaleTheyCameFrom() {
        server.expect(requestTo(SANDBOX + "/v2/orders/search"))
                .andRespond(json("""
                        {"orders": [
                          {"id": "O1", "location_id": "L1", "closed_at": "2026-11-28T15:05:00Z", "line_items": [
                            {"uid": "u1", "catalog_object_id": "V1", "quantity": "3"}
                          ]},
                          {"id": "R1", "location_id": "L1", "closed_at": "2026-11-28T16:00:00Z", "returns": [
                            {"source_order_id": "O1", "return_line_items": [
                              {"uid": "r1", "source_line_item_uid": "u1", "catalog_object_id": "V1", "quantity": "2"},
                              {"uid": "r2", "name": "Custom amount", "quantity": "1"}
                            ]}
                          ]}
                        ]}"""));

        List<SquareOrder> orders = client.completedOrders(List.of("L1"), Instant.parse("2026-11-28T15:00:00Z"));

        assertThat(orders).containsExactly(
                new SquareOrder("O1", "L1", Instant.parse("2026-11-28T15:05:00Z"), List.of(
                        new SquareLineItem("u1", "V1", new BigDecimal("3")))),
                new SquareOrder("R1", "L1", Instant.parse("2026-11-28T16:00:00Z"), List.of(), List.of(
                        new SquareReturnLine("O1", "u1", "V1", new BigDecimal("2")),
                        new SquareReturnLine("O1", null, null, new BigDecimal("1")))));
        server.verify();
    }

    @Test
    void readsTheExpirationDateFromTheItemOrItsVariation() {
        server.expect(requestTo(SANDBOX + "/v2/catalog/list?types=ITEM,MEASUREMENT_UNIT"))
                .andRespond(json("""
                        {"objects": [
                          {"type": "ITEM", "id": "I1",
                           "custom_attribute_values": {"expires_on": {"name": "Expiration date", "key": "expires_on",
                             "type": "STRING", "string_value": "12/31/2026"}},
                           "item_data": {"name": "Milk", "variations": [
                             {"id": "V1", "item_variation_data": {"name": "Gallon",
                               "default_unit_cost": {"amount": 199, "currency": "USD"}}},
                             {"id": "V2", "custom_attribute_values": {"Square:abc": {"name": "Best by",
                               "type": "STRING", "string_value": "1/5/2027"}},
                              "item_variation_data": {"name": "Half gallon"}}
                           ]}},
                          {"type": "ITEM", "id": "I2",
                           "custom_attribute_values": {"Square:xyz": {"name": "Brand", "string_value": "Almi"}},
                           "item_data": {"name": "Kolo", "variations": [{"id": "V3", "item_variation_data": {}}]}}
                        ]}"""));

        assertThat(client.variations())
                .extracting(SquareVariation::id, SquareVariation::expiresOn, SquareVariation::unitCostCents)
                .containsExactly(
                        org.assertj.core.api.Assertions.tuple("V1", "12/31/2026", 199),
                        org.assertj.core.api.Assertions.tuple("V2", "1/5/2027", null),
                        org.assertj.core.api.Assertions.tuple("V3", null, null));
        server.verify();
    }

    @Test
    void addsTheExpirationDateFieldOnlyWhenItIsMissing() {
        server.expect(requestTo(SANDBOX + "/v2/catalog/search"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.object_types[0]").value("CUSTOM_ATTRIBUTE_DEFINITION"))
                .andRespond(json("""
                        {"objects": [{"type": "CUSTOM_ATTRIBUTE_DEFINITION", "custom_attribute_definition_data":
                          {"name": "Brand", "key": "brand", "allowed_object_types": ["ITEM"]}}]}"""));
        server.expect(requestTo(SANDBOX + "/v2/catalog/object"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.object.type").value("CUSTOM_ATTRIBUTE_DEFINITION"))
                .andExpect(jsonPath("$.object.custom_attribute_definition_data.key").value("expires_on"))
                .andExpect(jsonPath("$.object.custom_attribute_definition_data.name").value("Expiration date"))
                .andExpect(jsonPath("$.object.custom_attribute_definition_data.allowed_object_types[0]").value("ITEM"))
                .andRespond(json("{\"catalog_object\": {}}"));
        client.ensureExpiryField();
        server.verify();

        server.reset();
        server.expect(requestTo(SANDBOX + "/v2/catalog/search"))
                .andRespond(json("""
                        {"objects": [{"type": "CUSTOM_ATTRIBUTE_DEFINITION", "custom_attribute_definition_data":
                          {"name": "Expiration date", "key": "expires_on", "allowed_object_types": ["ITEM"]}}]}"""));
        client.ensureExpiryField();
        server.verify();
    }

    @Test
    void readsUnitsInStockAtALocation() {
        server.expect(requestTo(SANDBOX + "/v2/inventory/counts/batch-retrieve"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.location_ids[0]").value("L1"))
                .andExpect(jsonPath("$.states[0]").value("IN_STOCK"))
                .andRespond(json("""
                        {"counts": [{"catalog_object_id": "V1", "location_id": "L1", "state": "IN_STOCK", "quantity": "12"}],
                         "cursor": "next"}"""));
        server.expect(requestTo(SANDBOX + "/v2/inventory/counts/batch-retrieve"))
                .andExpect(jsonPath("$.cursor").value("next"))
                .andRespond(json("""
                        {"counts": [{"catalog_object_id": "V2", "location_id": "L1", "state": "IN_STOCK", "quantity": "2.5"}]}"""));

        assertThat(client.inStock(List.of("V1", "V2", "V3"), "L1"))
                .isEqualTo(Map.of("V1", new BigDecimal("12"), "V2", new BigDecimal("2.5")));
        server.verify();
    }

    @Test
    void movesExpiredUnitsFromInStockToWaste() {
        server.expect(requestTo(SANDBOX + "/v2/inventory/changes/batch-create"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.idempotency_key").value("shelflife-expired-b1"))
                .andExpect(jsonPath("$.changes[0].type").value("ADJUSTMENT"))
                .andExpect(jsonPath("$.changes[0].adjustment.catalog_object_id").value("V1"))
                .andExpect(jsonPath("$.changes[0].adjustment.location_id").value("L1"))
                .andExpect(jsonPath("$.changes[0].adjustment.from_state").value("IN_STOCK"))
                .andExpect(jsonPath("$.changes[0].adjustment.to_state").value("WASTE"))
                .andExpect(jsonPath("$.changes[0].adjustment.quantity").value("3"))
                .andRespond(json("{\"counts\": []}"));

        client.recordWaste("V1", "L1", new BigDecimal("3"), "shelflife-expired-b1", Instant.parse("2026-12-05T12:05:00Z"));
        server.verify();
    }

    @Test
    void movesExpiredWeightFromInStockToWasteAsADecimal() {
        server.expect(requestTo(SANDBOX + "/v2/inventory/changes/batch-create"))
                .andExpect(jsonPath("$.changes[0].adjustment.quantity").value("1.25"))
                .andRespond(json("{\"counts\": []}"));
        server.expect(requestTo(SANDBOX + "/v2/inventory/changes/batch-create"))
                .andExpect(jsonPath("$.changes[0].adjustment.quantity").value("10"))
                .andRespond(json("{\"counts\": []}"));

        Instant at = Instant.parse("2026-12-05T12:05:00Z");
        client.recordWaste("V1", "L1", new BigDecimal("1.25"), "shelflife-expired-b2", at);
        client.recordWaste("V1", "L1", new BigDecimal("10.00"), "shelflife-expired-b3", at);
        server.verify();
    }

    @Test
    void aRejectedTokenBecomesAClearErrorWithoutTheToken() {
        server.expect(requestTo(SANDBOX + "/v2/merchants/me"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED));

        assertThatThrownBy(() -> client.merchant())
                .isInstanceOf(SquareApiException.class)
                .hasMessageContaining("HTTP 401")
                .hasMessageContaining("SQUARE_ACCESS_TOKEN")
                .hasMessageNotContaining("test-token");
    }

    private static org.springframework.test.web.client.ResponseCreator json(String body) {
        return withSuccess(body, MediaType.APPLICATION_JSON);
    }
}
