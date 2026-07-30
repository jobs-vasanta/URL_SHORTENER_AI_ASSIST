package com.urlshortener.app;

import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class ShortenerControllerTest {

    @Autowired
    private MockMvc mockMvc;

    /**
     * Redis is a real, shared instance across test runs (not reset between executions), so
     * each test uses a unique URL to avoid colliding with short keys left over from prior runs.
     */
    private String uniqueUrl(String path) {
        return "https://example.com/" + path + "-" + UUID.randomUUID();
    }

    @Test
    void shortenEndpointCreatesShortUrl() throws Exception {
        mockMvc.perform(post("/api/shorten")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"url\":\"" + uniqueUrl("create") + "\"}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.shortKey").isNotEmpty());
    }

    @Test
    void redirectEndpointReturns302ToOriginalUrl() throws Exception {
        String originalUrl = uniqueUrl("redirect");
        String responseBody = mockMvc.perform(post("/api/shorten")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"url\":\"" + originalUrl + "\"}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.originalUrl", is(originalUrl)))
            .andReturn()
            .getResponse()
            .getContentAsString();

        String shortKey = JsonPath.read(responseBody, "$.shortKey");

        mockMvc.perform(get("/api/{shortKey}", shortKey))
            .andExpect(status().isFound())
            .andExpect(header().string(HttpHeaders.LOCATION, originalUrl));
    }

    @Test
    void shortenEndpointReturns400ForInvalidUrl() throws Exception {
        mockMvc.perform(post("/api/shorten")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"url\":\"not-a-valid-url\"}"))
            .andExpect(status().isBadRequest());
    }

    @Test
    void shortenEndpointReturns400ForDisallowedScheme() throws Exception {
        mockMvc.perform(post("/api/shorten")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"url\":\"ftp://example.com/file\"}"))
            .andExpect(status().isBadRequest());
    }

    @Test
    void redirectEndpointReturns404ForUnknownShortKey() throws Exception {
        mockMvc.perform(get("/api/{shortKey}", "does-not-exist-" + UUID.randomUUID()))
            .andExpect(status().isNotFound());
    }
}
