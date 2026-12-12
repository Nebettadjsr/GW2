package web;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The player feedback routes are guarded even though {@code gw2.account-access.enforce} is off. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
class FeedbackRouteGuardTest {
    @Autowired MockMvc http;

    @Test
    void everyPlayerFeedbackRouteNeedsASession() throws Exception {
        String id = "11111111-2222-3333-4444-555555555555";
        for (var request : new org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder[] {
                get("/api/account/feedback/tickets"), get("/api/account/feedback/tickets/" + id),
                get("/api/account/feedback/unread"), post("/api/account/feedback/tickets").header("Origin", "http://localhost"),
                post("/api/account/feedback/tickets/" + id + "/messages").header("Origin", "http://localhost"),
                delete("/api/account/feedback/tickets/" + id).header("Origin", "http://localhost")}) {
            http.perform(request).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.error").value("SESSION_REQUIRED"));
        }
    }

    @Test
    void operatorRoutesAreNotAnonymous() throws Exception {
        http.perform(get("/api/system/feedback/tickets")).andExpect(status().isUnauthorized());
    }
}
