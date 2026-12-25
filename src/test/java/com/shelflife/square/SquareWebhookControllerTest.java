package com.shelflife.square;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shelflife.store.Merchant;
import com.shelflife.store.MerchantRepository;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class SquareWebhookControllerTest {

    private static final SquareWebhookProperties PROPERTIES =
            new SquareWebhookProperties("test-key", "https://example.com/webhooks/square");

    private final List<Object> published = new ArrayList<>();
    private final MerchantRepository merchants = mock(MerchantRepository.class);

    @BeforeEach
    void setUp() {
        when(merchants.findBySquareMerchantId(anyString())).thenReturn(Optional.empty());
        when(merchants.findBySquareMerchantId("SQ-ZMARKET")).thenReturn(Optional.of(new Merchant("Zmarket23")));
    }

    private MockMvc mvc(SquareWebhookProperties properties) {
        return MockMvcBuilders.standaloneSetup(
                new SquareWebhookController(properties, merchants, published::add, new ObjectMapper())).build();
    }

    private ResultActions sendSigned(String body) throws Exception {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        return send(bytes, SquareSignature.sign(PROPERTIES, bytes));
    }

    private ResultActions send(byte[] body, String signature) throws Exception {
        return mvc(PROPERTIES).perform(post(SquareWebhookController.PATH)
                .contentType(MediaType.APPLICATION_JSON).header(SquareSignature.HEADER, signature).content(body));
    }

    private static String event(String type, String merchantId) {
        return """
                {"merchant_id": "%s", "type": "%s", "event_id": "e1", "data": {}}""".formatted(merchantId, type);
    }

    @Test
    void aSignedCatalogChangeAsksForASync() throws Exception {
        sendSigned(event("catalog.version.updated", "SQ-ZMARKET")).andExpect(status().isOk());
        assertThat(published).containsExactly(new SquareCatalogChanged("SQ-ZMARKET"));
    }

    private static String orderEvent(String type, String field, String state, String merchantId) {
        return """
                {"merchant_id": "%s", "type": "%s", "event_id": "e2",
                 "data": {"type": "order", "id": "O1",
                          "object": {"%s": {"order_id": "O1", "state": "%s", "version": 2}}}}"""
                .formatted(merchantId, type, field, state);
    }

    @Test
    void aCompletedOrderAsksForASalesSync() throws Exception {
        sendSigned(orderEvent("order.created", "order_created", "COMPLETED", "SQ-ZMARKET")).andExpect(status().isOk());
        sendSigned(orderEvent("order.updated", "order_updated", "COMPLETED", "SQ-ZMARKET")).andExpect(status().isOk());
        assertThat(published).containsExactly(
                new SquareOrdersChanged("SQ-ZMARKET"), new SquareOrdersChanged("SQ-ZMARKET"));
    }

    @Test
    void openCancelledAndUnknownStoreOrdersAreAcceptedButIgnored() throws Exception {
        sendSigned(orderEvent("order.created", "order_created", "OPEN", "SQ-ZMARKET")).andExpect(status().isOk());
        sendSigned(orderEvent("order.updated", "order_updated", "CANCELED", "SQ-ZMARKET")).andExpect(status().isOk());
        sendSigned(orderEvent("order.updated", "order_updated", "COMPLETED", "SQ-SOMEONE-ELSE"))
                .andExpect(status().isOk());
        // The state under the other event's field doesn't count.
        sendSigned(orderEvent("order.updated", "order_created", "COMPLETED", "SQ-ZMARKET")).andExpect(status().isOk());
        sendSigned(event("order.updated", "SQ-ZMARKET")).andExpect(status().isOk());
        assertThat(published).isEmpty();
    }

    @Test
    void aWrongOrMissingSignatureIsRefused() throws Exception {
        byte[] body = event("catalog.version.updated", "SQ-ZMARKET").getBytes(StandardCharsets.UTF_8);
        send(body, "bm90IHRoZSBzaWduYXR1cmU=").andExpect(status().isForbidden());
        mvc(PROPERTIES).perform(post(SquareWebhookController.PATH).content(body)).andExpect(status().isForbidden());
        assertThat(published).isEmpty();
    }

    @Test
    void otherEventsAndUnknownStoresAreAcceptedButIgnored() throws Exception {
        sendSigned(event("inventory.count.updated", "SQ-ZMARKET")).andExpect(status().isOk());
        sendSigned(event("order.fulfillment.updated", "SQ-ZMARKET")).andExpect(status().isOk());
        sendSigned(event("catalog.version.updated", "SQ-SOMEONE-ELSE")).andExpect(status().isOk());
        sendSigned("{}").andExpect(status().isOk());
        assertThat(published).isEmpty();
    }

    @Test
    void aSignedBodyThatIsNotJsonIsABadRequest() throws Exception {
        sendSigned("not json").andExpect(status().isBadRequest());
        assertThat(published).isEmpty();
    }

    @Test
    void anOversizedBodyIsRefused() throws Exception {
        sendSigned(" ".repeat(SquareWebhookController.MAX_BODY_BYTES + 1)).andExpect(status().isPayloadTooLarge());
        assertThat(published).isEmpty();
    }

    @Test
    void theAddressDoesNotExistUntilItIsSetUp() throws Exception {
        byte[] body = event("catalog.version.updated", "SQ-ZMARKET").getBytes(StandardCharsets.UTF_8);
        mvc(new SquareWebhookProperties("", "")).perform(post(SquareWebhookController.PATH)
                        .header(SquareSignature.HEADER, SquareSignature.sign(PROPERTIES, body)).content(body))
                .andExpect(status().isNotFound());
        assertThat(published).isEmpty();
    }
}
