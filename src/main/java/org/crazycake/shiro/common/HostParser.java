package org.crazycake.shiro.common;

import io.lettuce.core.RedisURI;

import java.util.ArrayList;
import java.util.List;

/**
 * Parses the host option, e.g. {@code 127.0.0.1:6379} or {@code 127.0.0.1:26379,127.0.0.1:26380}.
 */
public final class HostParser {

    private HostParser() {
    }

    /**
     * @param host comma separated host:port list
     * @return one builder per host, with host and port set
     */
    public static List<RedisURI.Builder> parse(String host) {
        if (host == null || host.trim().isEmpty()) {
            throw new IllegalArgumentException("host must not be blank");
        }
        List<RedisURI.Builder> builders = new ArrayList<>();
        for (String node : host.trim().split("\\s*,\\s*")) {
            int colon = node.lastIndexOf(':');
            if (colon <= 0 || colon == node.length() - 1) {
                throw new IllegalArgumentException("Invalid host: " + node + ", expected host:port");
            }
            int port;
            try {
                port = Integer.parseInt(node.substring(colon + 1));
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Invalid port in host: " + node, e);
            }
            builders.add(RedisURI.Builder.redis(node.substring(0, colon), port));
        }
        return builders;
    }
}
