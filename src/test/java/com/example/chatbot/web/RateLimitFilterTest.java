package com.example.chatbot.web;

import com.example.chatbot.TestSupport;
import com.example.chatbot.core.TokenBucketRateLimiter;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.*;

/** Rate limit at the HTTP level: the 3rd request in a minute gets 429 when the limit is 2. */
class RateLimitFilterTest {
    private MockHttpServletResponse call(RateLimitFilter filter, String method, String uri, String ip) throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest(method, uri);
        req.setRemoteAddr(ip);
        MockHttpServletResponse res = new MockHttpServletResponse();
        filter.doFilter(req, res, new MockFilterChain());
        return res;
    }

    @Test
    void returns429AfterTheLimitAndSetsRetryAfter() throws Exception {
        RateLimitFilter f = new RateLimitFilter(new TokenBucketRateLimiter(2, new TestSupport.MutableClock()), new ClientIdentity(false));
        assertEquals(200, call(f, "POST", "/api/chat", "10.0.0.1").getStatus());
        assertEquals(200, call(f, "POST", "/api/chat", "10.0.0.1").getStatus());
        MockHttpServletResponse third = call(f, "POST", "/api/chat", "10.0.0.1");
        assertEquals(429, third.getStatus());
        assertNotNull(third.getHeader("Retry-After"));
        assertTrue(third.getContentAsString().contains("RATE_LIMITED"));
    }

    @Test
    void otherClientsAndOtherEndpointsAreNotAffected() throws Exception {
        RateLimitFilter f = new RateLimitFilter(new TokenBucketRateLimiter(1, new TestSupport.MutableClock()), new ClientIdentity(false));
        assertEquals(200, call(f, "POST", "/api/chat", "10.0.0.1").getStatus());
        assertEquals(429, call(f, "POST", "/api/chat", "10.0.0.1").getStatus());
        assertEquals(200, call(f, "POST", "/api/chat", "10.0.0.2").getStatus());
        assertEquals(200, call(f, "GET", "/api/usage", "10.0.0.1").getStatus());
    }
}
