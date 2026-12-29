package com.yqz.openblog.config;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** business 侧 IP 解析口径需与网关 ClientIpResolver 对齐：X-Real-IP 优先。 */
class ClientIpResolverTest {

    @Test
    void prefersXRealIpOverForwardedFor() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Real-IP", " 203.0.113.9 ");
        request.addHeader("X-Forwarded-For", "198.51.100.1, 10.0.0.2");

        assertEquals("203.0.113.9", ClientIpResolver.resolve(request));
    }

    @Test
    void fallsBackToFirstForwardedForHop() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Forwarded-For", " 198.51.100.1 , 10.0.0.2");

        assertEquals("198.51.100.1", ClientIpResolver.resolve(request));
    }

    @Test
    void fallsBackToRemoteAddr() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("192.0.2.5");
        request.addHeader("X-Real-IP", "   ");

        assertEquals("192.0.2.5", ClientIpResolver.resolve(request));
    }

    @Test
    void handlesNullRequestAndBlankForwardedFor() {
        assertEquals("unknown", ClientIpResolver.resolve(null));

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("192.0.2.5");
        request.addHeader("X-Forwarded-For", " ,10.0.0.2");

        assertEquals("192.0.2.5", ClientIpResolver.resolve(request));
    }
}
