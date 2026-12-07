package edu.lab.sentiment;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class SentimentApiTests {
    @Autowired MockMvc api;

    @Test
    void classifiesPositiveText() throws Exception {
        api.perform(get("/api/sentiment").param("text", "hello"))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-Served-By"))
                .andExpect(jsonPath("$.sentiment").value("positive"));
    }

    @Test
    void classifiesNegativeText() throws Exception {
        api.perform(get("/api/sentiment").param("text", "This was a horrible and disappointing experience"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sentiment").value("negative"));
    }

    @Test
    void abstainsOnUnknownText() throws Exception {
        api.perform(get("/api/sentiment").param("text", "xqzfoobar"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sentiment").value("neutral"));
    }

    @Test
    void rejectsMissingBlankAndOversizedText() throws Exception {
        api.perform(get("/api/sentiment")).andExpect(status().isBadRequest());
        api.perform(get("/api/sentiment").param("text", " ")).andExpect(status().isBadRequest());
        api.perform(get("/api/sentiment").param("text", "a".repeat(2001))).andExpect(status().isBadRequest());
    }
}
