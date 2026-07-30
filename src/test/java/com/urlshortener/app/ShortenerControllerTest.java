package com.urlshortener.app;

import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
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

    @Test
    void shortenEndpointCreatesShortUrl() throws Exception {
        mockMvc.perform(post("/api/shorten")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"url\":\"https://example.com\"}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.shortKey").isNotEmpty())
            .andExpect(jsonPath("$.originalUrl", is("https://example.com")));
    }

    @Test
    void redirectEndpointReturns302ToOriginalUrl() throws Exception {
        String responseBody = mockMvc.perform(post("/api/shorten")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"url\":\"https://example.com/path\"}"))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();

        String shortKey = JsonPath.read(responseBody, "$.shortKey");

        mockMvc.perform(get("/api/{shortKey}", shortKey))
            .andExpect(status().isFound())
            .andExpect(header().string(HttpHeaders.LOCATION, "https://example.com/path"));
    }
}
