package com.shelflife.inventory;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.shelflife.TestcontainersConfiguration;
import com.shelflife.catalog.Item;
import com.shelflife.catalog.ItemRepository;
import com.shelflife.store.Location;
import com.shelflife.store.LocationRepository;
import com.shelflife.store.Merchant;
import com.shelflife.store.MerchantRepository;
import com.shelflife.web.CurrentMerchantResolver;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** The audit log of a batch: every change made in the app, in order, and nothing from failed changes. */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, BatchHistoryApiTest.FixedClock.class})
class BatchHistoryApiTest {

    private static final String NOW = "2026-11-25T15:00:00Z";

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClock {
        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(Instant.parse(NOW), ZoneOffset.UTC);
        }
    }

    private static final String HEADER = CurrentMerchantResolver.HEADER;

    @Autowired
    private MockMvc mvc;

    @Autowired
    private MerchantRepository merchants;

    @Autowired
    private LocationRepository locations;

    @Autowired
    private ItemRepository items;

    @Autowired
    private BatchRepository batches;

    @Autowired
    private ExpiredStockPuller puller;

    @Autowired
    private Clock clock;

    private UUID zmarket;
    private UUID otherStore;
    private UUID dayton;
    private UUID milk;

    @BeforeEach
    void setUp() {
        zmarket = merchants.save(new Merchant("Zmarket23")).getId();
        otherStore = merchants.save(new Merchant("Other Store")).getId();
        dayton = locations.save(new Location(zmarket, "Dayton", "America/New_York")).getId();
        milk = items.save(new Item(zmarket, "Whole milk 1 gal")).getId();
    }

    private MockHttpServletRequestBuilder as(UUID merchant, MockHttpServletRequestBuilder request) {
        return request.header(HEADER, merchant.toString());
    }

    private MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return as(zmarket, request).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private String logBatch(int quantity) throws Exception {
        String response = mvc.perform(json(post("/api/batches"), """
                        {"itemId": "%s", "locationId": "%s", "expiresOn": "2026-11-28", "quantity": %d,
                         "unitCostCents": 250}""".formatted(milk, dayton, quantity)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.id");
    }

    private ResultActions history(UUID merchant, String batchId) throws Exception {
        return mvc.perform(as(merchant, get("/api/batches/" + batchId + "/history")));
    }

    @Test
    void keepsEveryChangeMadeInTheAppInOrder() throws Exception {
        String id = logBatch(12);
        mvc.perform(json(put("/api/batches/" + id + "/expires-on"), """
                        {"expiresOn": "2026-12-02"}""")).andExpect(status().isOk());
        mvc.perform(json(post("/api/batches/" + id + "/sales"), """
                        {"quantity": 3}""")).andExpect(status().isOk());
        mvc.perform(as(zmarket, post("/api/batches/" + id + "/mark-down"))).andExpect(status().isOk());
        mvc.perform(json(post("/api/batches/" + id + "/waste"), """
                        {"quantity": 2}""")).andExpect(status().isCreated());
        mvc.perform(as(zmarket, post("/api/batches/" + id + "/sold-out"))).andExpect(status().isOk());

        history(zmarket, id)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(6)))
                .andExpect(jsonPath("$[0].action").value("LOGGED"))
                .andExpect(jsonPath("$[0].quantity").value(12))
                .andExpect(jsonPath("$[0].recordedAt").value(NOW))
                .andExpect(jsonPath("$[0].source").value("APP"))
                .andExpect(jsonPath("$[1].action").value("EXPIRY_CORRECTED"))
                .andExpect(jsonPath("$[1].quantity").value(nullValue()))
                .andExpect(jsonPath("$[1].expiresOnBefore").value("2026-11-28"))
                .andExpect(jsonPath("$[1].expiresOnAfter").value("2026-12-02"))
                .andExpect(jsonPath("$[2].action").value("SOLD"))
                .andExpect(jsonPath("$[2].quantity").value(3))
                .andExpect(jsonPath("$[2].expiresOnBefore").value(nullValue()))
                .andExpect(jsonPath("$[3].action").value("MARKED_DOWN"))
                .andExpect(jsonPath("$[3].quantity").value(nullValue()))
                .andExpect(jsonPath("$[4].action").value("WASTED"))
                .andExpect(jsonPath("$[4].quantity").value(2))
                .andExpect(jsonPath("$[4].source").value("APP"))
                // Sold out records how many were still on the shelf: 12 - 3 sold - 2 wasted.
                .andExpect(jsonPath("$[5].action").value("SOLD_OUT"))
                .andExpect(jsonPath("$[5].quantity").value(7));
    }

    @Test
    void repeatsThatChangeNothingAddNothing() throws Exception {
        String id = logBatch(4);
        mvc.perform(as(zmarket, post("/api/batches/" + id + "/mark-down"))).andExpect(status().isOk());
        mvc.perform(as(zmarket, post("/api/batches/" + id + "/mark-down"))).andExpect(status().isOk());
        mvc.perform(json(put("/api/batches/" + id + "/expires-on"), """
                        {"expiresOn": "2026-11-28"}""")).andExpect(status().isOk());

        history(zmarket, id)
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].action").value("LOGGED"))
                .andExpect(jsonPath("$[1].action").value("MARKED_DOWN"));
    }

    @Test
    void failedChangesLeaveNoTrace() throws Exception {
        String id = logBatch(2);
        mvc.perform(json(post("/api/batches/" + id + "/sales"), """
                        {"quantity": 5}""")).andExpect(status().isBadRequest());
        mvc.perform(json(post("/api/batches/" + id + "/waste"), """
                        {"quantity": 5}""")).andExpect(status().isBadRequest());
        mvc.perform(json(post("/api/batches/" + id + "/sales"), """
                        {"quantity": 2}""")).andExpect(status().isOk());
        // The batch is closed now, so these are refused.
        mvc.perform(as(zmarket, post("/api/batches/" + id + "/mark-down"))).andExpect(status().isConflict());
        mvc.perform(as(zmarket, post("/api/batches/" + id + "/sold-out"))).andExpect(status().isConflict());

        history(zmarket, id)
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].action").value("LOGGED"))
                .andExpect(jsonPath("$[1].action").value("SOLD"))
                .andExpect(jsonPath("$[1].quantity").value(2));
    }

    @Test
    void expiredStockPulledInTheMorningIsMarkedAsDoneByShelfLife() throws Exception {
        // Expired five days before the fixed clock's day, so the morning pull takes it.
        Batch expired = batches.save(new Batch(zmarket, milk, dayton, LocalDate.parse("2026-11-20"), 5, 100));
        Location store = locations.findByMerchantIdAndId(zmarket, dayton).orElseThrow();

        int pulled = puller.pull(store, puller.expired(store, store.today(clock)));

        org.assertj.core.api.Assertions.assertThat(pulled).isEqualTo(1);
        history(zmarket, expired.getId().toString())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].action").value("WASTED"))
                .andExpect(jsonPath("$[0].quantity").value(5))
                .andExpect(jsonPath("$[0].source").value("AUTO"));
    }

    @Test
    void oneMerchantCannotReadAnothersHistory() throws Exception {
        String id = logBatch(3);

        history(otherStore, id).andExpect(status().isNotFound());
        history(zmarket, UUID.randomUUID().toString()).andExpect(status().isNotFound());
        mvc.perform(get("/api/batches/" + id + "/history")).andExpect(status().isUnauthorized());
    }
}
