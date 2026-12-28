package com.coursenest.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class FrontendDevConfigTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void indexPageIsPubliclyAvailable() throws Exception {
        mockMvc.perform(get("/index.html"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("repo-grid")));
    }

    @Test
    void rootForwardsToIndexPage() throws Exception {
        mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(forwardedUrl("/index.html"));
    }

    @Test
    void cssAndJavaScriptAreServedWithExecutableContentTypes() throws Exception {
        mockMvc.perform(get("/assets/css/style.css"))
                .andExpect(status().isOk())
                .andExpect(content().contentType("text/css"))
                .andExpect(content().string(containsString("--brand")));

        mockMvc.perform(get("/assets/js/common.js"))
                .andExpect(status().isOk())
                .andExpect(content().contentType("text/javascript"))
                .andExpect(content().string(containsString("renderTopbar")));
    }
}
