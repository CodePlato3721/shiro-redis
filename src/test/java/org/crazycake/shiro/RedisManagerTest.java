package org.crazycake.shiro;

import io.lettuce.core.RedisURI;
import io.lettuce.core.api.sync.RedisCommands;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.CoreMatchers.nullValue;
import static org.hamcrest.MatcherAssert.assertThat;

/**
 * RedisManager against an in-memory redis server.
 */
public class RedisManagerTest extends RedisManagerContract {

    private final RedisCommands<String, String> redis = InMemoryRedis.commands();

    @Override
    protected IRedisManager newRedisManager(int count) {
        RedisManager manager = InMemoryRedis.newRedisManager();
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

    @Test
    public void database() {
        RedisManager manager = InMemoryRedis.newRedisManager();
        manager.setDatabase(1);
        try {
            manager.set("k".getBytes(), "v".getBytes(), -1);
            assertThat(redis.get("k"), is(nullValue()));
            assertThat(new String(manager.get("k".getBytes())), is("v"));
        } finally {
            manager.close();
        }
    }

    @Test
    public void unusableAfterClose() {
        RedisManager manager = InMemoryRedis.newRedisManager();
        manager.get("k".getBytes());
        manager.close();
        Assertions.assertThrows(IllegalStateException.class, () -> manager.get("k".getBytes()));
    }

    @Test
    public void options() {
        RedisManager manager = new RedisManager();
        manager.setHost("10.0.0.1:6380");
        manager.setTimeout(1500);
        manager.setPassword("secret");
        manager.setDatabase(2);
        RedisURI uri = manager.createRedisURI();
        assertThat(uri.getHost(), is("10.0.0.1"));
        assertThat(uri.getPort(), is(6380));
        assertThat(uri.getTimeout(), is(Duration.ofMillis(1500)));
        assertThat(new String(uri.getCredentialsProvider().resolveCredentials().block().getPassword()), is("secret"));
        assertThat(uri.getDatabase(), is(2));
        assertThat(manager.buildClientOptions().getSocketOptions().getConnectTimeout(), is(Duration.ofMillis(1500)));
    }

    @Test
    public void invalidHost() {
        RedisManager manager = new RedisManager();
        manager.setHost("127.0.0.1:6379,127.0.0.1:6380");
        Assertions.assertThrows(IllegalArgumentException.class, manager::createRedisURI);
        manager.setHost("127.0.0.1");
        Assertions.assertThrows(IllegalArgumentException.class, manager::createRedisURI);
    }
}
