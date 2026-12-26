package com.shelflife.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.shelflife.TestcontainersConfiguration;
import com.shelflife.store.Location;
import com.shelflife.store.LocationRepository;
import com.shelflife.store.Merchant;
import com.shelflife.store.MerchantRepository;
import com.shelflife.web.CurrentMerchantResolver;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class SubscriptionApiTest {

    private static final String HEADER = CurrentMerchantResolver.HEADER;

    @Autowired
    private MockMvc mvc;

    @Autowired
    private MerchantRepository merchants;

    @Autowired
    private LocationRepository locations;

    @Test
    void aNewStoreIsOnAThirtyDayTrialOfEverything() throws Exception {
        Merchant store = merchants.save(new Merchant("New Store"));
        locations.save(new Location(store.getId(), "Dayton", "America/New_York"));
        locations.save(new Location(store.getId(), "Kettering", "America/New_York"));

        assertThat(store.getTrialEndsAt()).isAfter(Instant.now().plus(Duration.ofDays(29)));
        mvc.perform(get("/api/subscription").header(HEADER, store.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.plan").value("STORE"))
                .andExpect(jsonPath("$.status").value("TRIALING"))
                .andExpect(jsonPath("$.trialEndsAt").exists())
                .andExpect(jsonPath("$.trialDaysLeft").value(30))
                .andExpect(jsonPath("$.open").value(true))
                .andExpect(jsonPath("$.squareSalesSync").value(true))
                .andExpect(jsonPath("$.locations").value(2))
                .andExpect(jsonPath("$.monthlyPriceCents").value(3800));
    }

    @Test
    void anEndedTrialIsReportedAsClosed() throws Exception {
        Merchant store = new Merchant("Late Store");
        store.startTrial(Instant.now().minus(Duration.ofDays(31)));
        store = merchants.save(store);

        mvc.perform(get("/api/subscription").header(HEADER, store.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("TRIALING"))
                .andExpect(jsonPath("$.trialDaysLeft").value(0))
                .andExpect(jsonPath("$.open").value(false))
                .andExpect(jsonPath("$.squareSalesSync").value(false))
                .andExpect(jsonPath("$.monthlyPriceCents").value(1900));
    }

    @Test
    void aPayingStoreOnStoreHasNoTrialAndNoSalesSync() throws Exception {
        Merchant store = new Merchant("Paying Store");
        store.updateSubscription(Plan.STORE, SubscriptionStatus.ACTIVE);
        store = merchants.save(store);

        mvc.perform(get("/api/subscription").header(HEADER, store.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.trialEndsAt").value(nullValue()))
                .andExpect(jsonPath("$.trialDaysLeft").value(nullValue()))
                .andExpect(jsonPath("$.open").value(true))
                .andExpect(jsonPath("$.squareSalesSync").value(false));
    }

    @Test
    void eachStoreSeesOnlyItsOwnSubscription() throws Exception {
        Merchant paying = new Merchant("Plus Store");
        paying.updateSubscription(Plan.STORE_PLUS, SubscriptionStatus.ACTIVE);
        paying = merchants.save(paying);
        Merchant trial = merchants.save(new Merchant("Trial Store"));
        locations.save(new Location(paying.getId(), "Dayton", "America/New_York"));

        mvc.perform(get("/api/subscription").header(HEADER, trial.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.plan").value("STORE"))
                .andExpect(jsonPath("$.status").value("TRIALING"))
                .andExpect(jsonPath("$.locations").value(0));
    }

    @Test
    void aStoreWhoseTrialEndedGets402EverywhereButItsSubscription() throws Exception {
        Merchant store = new Merchant("Late Store");
        store.startTrial(Instant.now().minus(Duration.ofDays(31)));
        store = merchants.save(store);
        String id = store.getId().toString();

        for (String path : new String[] {"/api/locations", "/api/items", "/api/waste?from=2026-01-01T00:00:00Z"
                + "&to=2026-02-01T00:00:00Z"}) {
            mvc.perform(get(path).header(HEADER, id))
                    .andExpect(status().isPaymentRequired())
                    .andExpect(jsonPath("$.title").value("Store closed"))
                    .andExpect(jsonPath("$.detail").value(containsString("free trial")));
        }
        mvc.perform(post("/api/locations").header(HEADER, id).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Dayton\",\"timezone\":\"America/New_York\"}"))
                .andExpect(status().isPaymentRequired());
        assertThat(locations.findAllByMerchantIdOrderByNameAsc(store.getId())).isEmpty();

        mvc.perform(get("/api/subscription").header(HEADER, id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.open").value(false));
    }

    @Test
    void aCancelledStoreIsToldToRenew() throws Exception {
        Merchant store = new Merchant("Gone Store");
        store.updateSubscription(Plan.STORE_PLUS, SubscriptionStatus.CANCELED);
        store = merchants.save(store);

        mvc.perform(get("/api/locations").header(HEADER, store.getId().toString()))
                .andExpect(status().isPaymentRequired())
                .andExpect(jsonPath("$.detail").value(containsString("Renew")));
    }

    @Test
    void openStoresKeepWorking() throws Exception {
        Merchant trial = merchants.save(new Merchant("Trial Store"));
        Merchant pastDue = new Merchant("Late Payer");
        pastDue.updateSubscription(Plan.STORE, SubscriptionStatus.PAST_DUE);
        pastDue = merchants.save(pastDue);
        Merchant complimentary = new Merchant("Own Store");
        complimentary.updateSubscription(Plan.STORE, SubscriptionStatus.COMPLIMENTARY);
        complimentary = merchants.save(complimentary);

        for (Merchant store : new Merchant[] {trial, pastDue, complimentary}) {
            mvc.perform(get("/api/locations").header(HEADER, store.getId().toString()))
                    .andExpect(status().isOk());
        }
    }

    @Test
    void needsTheCallersStore() throws Exception {
        mvc.perform(get("/api/subscription")).andExpect(status().is4xxClientError());
    }

    @Test
    void aStoreCannotBeSwitchedBackToATrialWithoutAnEndDate() {
        Merchant store = new Merchant("Store");
        store.updateSubscription(Plan.STORE, SubscriptionStatus.CANCELED);

        assertThatThrownBy(() -> store.updateSubscription(Plan.STORE, SubscriptionStatus.TRIALING))
                .isInstanceOf(IllegalArgumentException.class);
        store.startTrial(Instant.now());
        assertThat(store.getSubscriptionStatus()).isEqualTo(SubscriptionStatus.TRIALING);
    }
}
