package org.crazycake.shiro;

import com.github.fppt.jedismock.RedisServer;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import io.lettuce.core.api.sync.RedisCommands;

import java.io.IOException;
import java.io.UncheckedIOException;

/**
 * One in-memory redis server shared by all tests in the JVM, plus a plain client to look at what's stored in it.
 */
final class InMemoryRedis {

    private static RedisServer server;
    private static RedisCommands<String, String> commands;

    private InMemoryRedis() {
    }

    static synchronized String host() {
        if (server == null) {
            try {
                server = RedisServer.newRedisServer().start();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            commands = RedisClient.create(RedisURI.create(server.getHost(), server.getBindPort())).connect().sync();
        }
        return server.getHost() + ":" + server.getBindPort();
    }

    /**
     * Commands on database 0 of the server, for setting up and checking state directly.
     */
    static RedisCommands<String, String> commands() {
        host();
        return commands;
    }

    static RedisManager newRedisManager() {
        RedisManager redisManager = new RedisManager();
        redisManager.setHost(host());
        return redisManager;
    }
}
