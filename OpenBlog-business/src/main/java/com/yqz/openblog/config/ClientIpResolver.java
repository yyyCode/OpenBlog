package com.yqz.openblog.config;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 从请求中解析客户端 IP（优先 X-Real-IP、其次 X-Forwarded-For 首跳、最后 remoteAddr）。
 * <p>
 * 与网关 ClientIpResolver 保持同一口径：边缘 Nginx 用 {@code $remote_addr} 覆写 X-Real-IP，
 * 不可伪造，故优先；X-Forwarded-For 首跳由客户端自报、可伪造，仅作回退。
 */
public final class ClientIpResolver {

    private ClientIpResolver() {
    }

    public static String resolve(HttpServletRequest request) {
        if (request == null) {
            return "unknown";
        }
        String real = request.getHeader("X-Real-IP");
        if (real != null && !real.isBlank()) {
            return real.trim();
        }
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            int comma = xff.indexOf(',');
            String first = comma >= 0 ? xff.substring(0, comma).trim() : xff.trim();
            if (!first.isEmpty()) {
                return first;
            }
        }
        return request.getRemoteAddr() != null ? request.getRemoteAddr() : "unknown";
    }

    /**
     * Redis key 片段安全化（IPv6 含冒号等）。
     */
    public static String toRedisKeySegment(String ip) {
        if (ip == null || ip.isBlank()) {
            return "unknown";
        }
        return ip.replace(':', '_').replace('%', '_');
    }
}
