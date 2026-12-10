package org.crazycake.shiro;

import io.lettuce.core.RedisClient;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.api.sync.RedisCommands;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/**
 * RedisManager against a real standalone redis. Enabled only when -Dredis.host is given, see .github/workflows/ci.yml.
 */
@EnabledIfSystemProperty(named = "redis.host", matches = ".+")
public class RedisManagerIT extends RedisManagerContract {

    private static RedisClient client;
    private static StatefulRedisConnection<String, String> connection;
    private static RedisCommands<String, String> redis;

    @BeforeAll
    public static void connect() {
        client = RedisClient.create("redis://" + System.getProperty("redis.host"));
        connection = client.connect();
        redis = connection.sync();
    }

    @AfterAll
    public static void disconnect() {
        connection.close();
        client.shutdown();
    }

    @Override
    protected IRedisManager newRedisManager(int count) {
        RedisManager manager = new RedisManager();
        manager.setHost(System.getProperty("redis.host"));
        manager.setCount(count);
        return manager;
    }

    @Override
    protected void flushAll() {
        redis.flushall();
    }

    @Override
    protected String getDirectly(String key) {
        return redis.get(key);
    }

    @Override
    protected long ttl(String key) {
        return redis.ttl(key);
    }
}
