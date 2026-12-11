package com.foodbridge;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class ApiTest {

    @Autowired MockMvc mvc;

    @Test
    void healthAndSeedData() throws Exception {
        mvc.perform(get("/api/health")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ok"))
                .andExpect(jsonPath("$.listings", greaterThan(0)));
        mvc.perform(get("/api/listings").param("status", "AVAILABLE")).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].status", everyItem(is("AVAILABLE"))));
        mvc.perform(get("/api/stats")).andExpect(status().isOk())
                .andExpect(jsonPath("$.totals.mealsRescued", greaterThan(0)))
                .andExpect(jsonPath("$.leaderboard", hasSize(greaterThan(0))));
    }

    @Test
    void postClaimPickupFlow() throws Exception {
        String body = """
                {"donorName":"Test Canteen","donorType":"HOSTEL","area":"Testpur","title":"Lemon rice",
                 "category":"VEG","meals":12,"hoursValid":2}""";
        String created = mvc.perform(post("/api/listings").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("AVAILABLE"))
                .andReturn().getResponse().getContentAsString();
        long id = Long.parseLong(created.replaceAll(".*\"id\":(\\d+).*", "$1"));

        String claim = """
                {"ngoName":"Helping Hands","phone":"9876543210"}""";
        mvc.perform(post("/api/listings/" + id + "/claim").contentType(MediaType.APPLICATION_JSON).content(claim))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CLAIMED"))
                .andExpect(jsonPath("$.ngoName").value("Helping Hands"));

        // second NGO loses the race
        mvc.perform(post("/api/listings/" + id + "/claim").contentType(MediaType.APPLICATION_JSON).content(claim))
                .andExpect(status().isConflict());

        mvc.perform(post("/api/listings/" + id + "/pickup"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PICKED_UP"));
    }

    @Test
    void validationErrors() throws Exception {
        mvc.perform(post("/api/listings").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"donorName\":\"\",\"donorType\":\"HOSTEL\",\"area\":\"X\",\"title\":\"t\",\"category\":\"VEG\",\"meals\":0,\"hoursValid\":2}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", containsString("meals")));
        mvc.perform(post("/api/listings/999999/claim").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ngoName\":\"A\",\"phone\":\"9876543210\"}"))
                .andExpect(status().isNotFound());
    }
}
