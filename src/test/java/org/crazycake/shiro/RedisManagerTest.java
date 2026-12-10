package org.crazycake.shiro;

import com.github.fppt.jedismock.RedisServer;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.api.sync.RedisCommands;
import org.apache.shiro.cache.Cache;
import org.apache.shiro.session.Session;
import org.apache.shiro.session.mgt.SimpleSession;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.Serializable;
import java.time.Duration;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.CoreMatchers.nullValue;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.both;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.lessThanOrEqualTo;

/**
 * Runs RedisManager against an in-memory redis server.
 */
public class RedisManagerTest {

    private static RedisServer server;
    private static String host;
    private static RedisClient verifyClient;
    private static StatefulRedisConnection<String, String> verifyConnection;
    private static RedisCommands<String, String> verify;

    private RedisManager redisManager;

    @BeforeAll
    public static void startServer() throws IOException {
        server = RedisServer.newRedisServer().start();
        host = server.getHost() + ":" + server.getBindPort();
        verifyClient = RedisClient.create(RedisURI.create(server.getHost(), server.getBindPort()));
        verifyConnection = verifyClient.connect();
        verify = verifyConnection.sync();
    }

    @AfterAll
    public static void stopServer() throws IOException {
        verifyConnection.close();
        verifyClient.shutdown();
        server.stop();
    }

    @BeforeEach
    public void setUp() {
        verify.flushall();
        redisManager = new RedisManager();
        redisManager.setHost(host);
    }

    @AfterEach
    public void tearDown() {
        redisManager.close();
    }

    @Test
    public void setGetDel() {
        assertThat(redisManager.get(null), is(nullValue()));
        assertThat(redisManager.set(null, "v".getBytes(), -1), is(nullValue()));

        redisManager.set("k".getBytes(), "v".getBytes(), -1);
        assertThat(new String(redisManager.get("k".getBytes())), is("v"));
        assertThat(verify.ttl("k"), is(-1L));

        redisManager.del("k".getBytes());
        assertThat(redisManager.get("k".getBytes()), is(nullValue()));
    }

    @Test
    public void setWithExpire() {
        redisManager.set("k".getBytes(), "v".getBytes(), 100);
        assertThat(verify.ttl("k"), is(both(greaterThan(0L)).and(lessThanOrEqualTo(100L))));
        redisManager.set("k0".getBytes(), "v".getBytes(), 0);
        assertThat(verify.ttl("k0"), is(-1L));
    }

    @Test
    public void keysAndDbSizeScanAllPages() {
        redisManager.setCount(2);
        for (int i = 0; i < 7; i++) {
            verify.set("shiro:" + i, "v");
        }
        verify.set("other", "v");
        assertThat(redisManager.keys("shiro:*".getBytes()).size(), is(7));
        assertThat(redisManager.dbSize("shiro:*".getBytes()), is(7L));
        assertThat(redisManager.keys(null).size(), is(0));
    }

    @Test
    public void database() {
        redisManager.setDatabase(1);
        redisManager.set("k".getBytes(), "v".getBytes(), -1);
        assertThat(verify.get("k"), is(nullValue()));
        assertThat(verify.dbsize(), is(0L));
    }

    @Test
    public void closed() {
        redisManager.get("k".getBytes());
        redisManager.close();
        Assertions.assertThrows(IllegalStateException.class, () -> redisManager.get("k".getBytes()));
    }

    @Test
    public void options() {
        redisManager.setHost("10.0.0.1:6380");
        redisManager.setTimeout(1500);
        redisManager.setPassword("secret");
        redisManager.setDatabase(2);
        RedisURI uri = redisManager.createRedisURI();
        assertThat(uri.getHost(), is("10.0.0.1"));
        assertThat(uri.getPort(), is(6380));
        assertThat(uri.getTimeout(), is(Duration.ofMillis(1500)));
        assertThat(new String(uri.getCredentialsProvider().resolveCredentials().block().getPassword()), is("secret"));
        assertThat(uri.getDatabase(), is(2));
        assertThat(redisManager.buildClientOptions().getSocketOptions().getConnectTimeout(), is(Duration.ofMillis(1500)));
    }

    @Test
    public void invalidHost() {
        redisManager.setHost("127.0.0.1:6379,127.0.0.1:6380");
        Assertions.assertThrows(IllegalArgumentException.class, () -> redisManager.createRedisURI());
        redisManager.setHost("127.0.0.1");
        Assertions.assertThrows(IllegalArgumentException.class, () -> redisManager.createRedisURI());
    }

    @Test
    public void sessionDAOAndCacheEndToEnd() {
        RedisSessionDAO sessionDAO = new RedisSessionDAO();
        sessionDAO.setRedisManager(redisManager);
        SimpleSession session = new SimpleSession();
        session.setTimeout(60_000);
        session.setAttribute("user", "alice");
        Serializable sessionId = sessionDAO.create(session);

        Session read = sessionDAO.readSession(sessionId);
        assertThat(read.getAttribute("user"), is("alice"));
        assertThat(verify.ttl("shiro:session:" + sessionId), is(both(greaterThan(0L)).and(lessThanOrEqualTo(60L))));
        assertThat(sessionDAO.getActiveSessions().size(), is(1));
        sessionDAO.delete(session);
        assertThat(sessionDAO.getActiveSessions().size(), is(0));

        RedisCacheManager cacheManager = new RedisCacheManager();
        cacheManager.setRedisManager(redisManager);
        Cache<String, String> cache = cacheManager.getCache("auth");
        cache.put("alice", "roles");
        assertThat(cache.get("alice"), is("roles"));
        assertThat(cache.size(), is(1));
        cache.clear();
        assertThat(cache.size(), is(0));
    }
}
