package org.crazycake.shiro;

import io.lettuce.core.api.sync.RedisCommands;
import org.apache.shiro.session.Session;
import org.apache.shiro.session.UnknownSessionException;
import org.apache.shiro.session.mgt.SimpleSession;
import org.crazycake.shiro.cache.CacheStrategy;
import org.crazycake.shiro.cache.CaffeineCacheStrategy;
import org.crazycake.shiro.cache.MapCacheStrategy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.both;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.lessThanOrEqualTo;

/**
 * Two RedisSessionDAOs pointing to the same redis play two application instances sharing sessions.
 */
public class RedisSessionDAOTest {

    private static final long IN_MEMORY_TIMEOUT_MILLIS = 200;

    private final RedisCommands<String, String> redis = InMemoryRedis.commands();
    private final List<RedisManager> redisManagers = new ArrayList<>();

    @BeforeEach
    public void setUp() {
        redis.flushall();
    }

    @AfterEach
    public void tearDown() {
        redisManagers.forEach(RedisManager::close);
    }

    @Test
    public void sessionCreatedOnOneInstanceIsReadableOnAnother() {
        RedisSessionDAO instanceA = newSessionDAO();
        RedisSessionDAO instanceB = newSessionDAO();
        SimpleSession session = newSession(60_000);
        session.setAttribute("user", "alice");

        Serializable sessionId = instanceA.create(session);

        Session read = instanceB.readSession(sessionId);
        assertThat(read.getAttribute("user"), is("alice"));
        assertThat(read.getTimeout(), is(60_000L));
    }

    @Test
    public void updateIsVisibleToOtherInstances() {
        RedisSessionDAO instanceA = newSessionDAO();
        RedisSessionDAO instanceB = newSessionDAO();
        instanceB.setSessionInMemoryEnabled(false);
        SimpleSession session = newSession(60_000);
        Serializable sessionId = instanceA.create(session);
        instanceB.readSession(sessionId);

        session.setAttribute("cart", "3 items");
        instanceA.update(session);

        assertThat(instanceB.readSession(sessionId).getAttribute("cart"), is("3 items"));
    }

    @Test
    public void deletedSessionIsUnknownToOtherInstances() {
        RedisSessionDAO instanceA = newSessionDAO();
        RedisSessionDAO instanceB = newSessionDAO();
        SimpleSession session = newSession(60_000);
        Serializable sessionId = instanceA.create(session);

        instanceA.delete(session);

        Assertions.assertThrows(UnknownSessionException.class, () -> instanceB.readSession(sessionId));
        Assertions.assertThrows(UnknownSessionException.class, () -> instanceA.readSession(sessionId));
    }

    @Test
    public void redisExpireFollowsSessionTimeoutByDefault() {
        RedisSessionDAO sessionDAO = newSessionDAO();
        Serializable sessionId = sessionDAO.create(newSession(120_000));

        assertThat(redis.ttl("shiro:session:" + sessionId), is(both(greaterThan(100L)).and(lessThanOrEqualTo(120L))));
    }

    @Test
    public void sessionThatNeverTimesOutNeverExpiresInRedis() {
        RedisSessionDAO sessionDAO = newSessionDAO();
        Serializable sessionId = sessionDAO.create(newSession(-1));

        assertThat(redis.ttl("shiro:session:" + sessionId), is(-1L));
    }

    @Test
    public void configuredExpireOverridesSessionTimeout() {
        RedisSessionDAO sessionDAO = newSessionDAO();
        sessionDAO.setExpire(600);
        Serializable sessionId = sessionDAO.create(newSession(120_000));
        assertThat(redis.ttl("shiro:session:" + sessionId), is(both(greaterThan(500L)).and(lessThanOrEqualTo(600L))));

        sessionDAO.setExpire(-1);
        Serializable neverExpires = sessionDAO.create(newSession(120_000));
        assertThat(redis.ttl("shiro:session:" + neverExpires), is(-1L));
    }

    /**
     * A common mistake: putting an object that isn't Serializable into the session.
     */
    @Test
    public void sessionWithUnserializableAttributeIsRejected() {
        RedisSessionDAO sessionDAO = newSessionDAO();
        SimpleSession session = newSession(60_000);
        session.setAttribute("user", new Object());

        Assertions.assertThrows(UnknownSessionException.class, () -> sessionDAO.create(session));
        assertThat(redis.dbsize(), is(0L));
    }

    @Test
    public void activeSessionsOnlyIncludeThisKeyPrefix() {
        RedisSessionDAO appA = newSessionDAO();
        RedisSessionDAO appB = newSessionDAO();
        appB.setKeyPrefix("appB:session:");
        Serializable a1 = appA.create(newSession(60_000));
        Serializable a2 = appA.create(newSession(60_000));
        appB.create(newSession(60_000));
        redis.set("shiro:cache:authorizationCache:alice", "not a session");

        Collection<Session> activeSessions = appA.getActiveSessions();

        assertThat(activeSessions.stream().map(Session::getId).collect(Collectors.toList()), containsInAnyOrder(a1, a2));
    }

    static Stream<Supplier<CacheStrategy>> cacheStrategies() {
        return Stream.of(MapCacheStrategy::new, CaffeineCacheStrategy::new);
    }

    /**
     * Shiro reads the session many times while handling one request, so it's kept in memory for a short while.
     */
    @ParameterizedTest
    @MethodSource("cacheStrategies")
    public void repeatedReadsAreServedFromMemoryUntilTimeout(Supplier<CacheStrategy> cacheStrategy) throws InterruptedException {
        RedisSessionDAO sessionDAO = newSessionDAO();
        sessionDAO.setCacheStrategy(cacheStrategy.get());
        sessionDAO.setSessionInMemoryTimeout(IN_MEMORY_TIMEOUT_MILLIS);
        Serializable sessionId = sessionDAO.create(newSession(60_000));
        sessionDAO.readSession(sessionId);

        redis.del("shiro:session:" + sessionId);
        assertThat(sessionDAO.readSession(sessionId).getId(), is(sessionId));

        Thread.sleep(IN_MEMORY_TIMEOUT_MILLIS * 2);
        Assertions.assertThrows(UnknownSessionException.class, () -> sessionDAO.readSession(sessionId));
    }

    @ParameterizedTest
    @MethodSource("cacheStrategies")
    public void sessionInMemoryIsNotSharedBetweenThreads(Supplier<CacheStrategy> cacheStrategy) throws Exception {
        RedisSessionDAO sessionDAO = newSessionDAO();
        sessionDAO.setCacheStrategy(cacheStrategy.get());
        sessionDAO.setSessionInMemoryTimeout(60_000);
        Serializable sessionId = sessionDAO.create(newSession(60_000));
        sessionDAO.readSession(sessionId);

        redis.del("shiro:session:" + sessionId);

        Thread otherThread = new Thread(() ->
                Assertions.assertThrows(UnknownSessionException.class, () -> sessionDAO.readSession(sessionId)));
        List<Throwable> errors = new ArrayList<>();
        otherThread.setUncaughtExceptionHandler((t, e) -> errors.add(e));
        otherThread.start();
        otherThread.join();
        assertThat(errors.isEmpty(), is(true));
    }

    @Test
    public void readsGoToRedisWhenSessionInMemoryIsDisabled() {
        RedisSessionDAO sessionDAO = newSessionDAO();
        sessionDAO.setSessionInMemoryEnabled(false);
        Serializable sessionId = sessionDAO.create(newSession(60_000));
        sessionDAO.readSession(sessionId);

        redis.del("shiro:session:" + sessionId);

        Assertions.assertThrows(UnknownSessionException.class, () -> sessionDAO.readSession(sessionId));
    }

    private RedisSessionDAO newSessionDAO() {
        RedisManager redisManager = InMemoryRedis.newRedisManager();
        redisManagers.add(redisManager);
        RedisSessionDAO sessionDAO = new RedisSessionDAO();
        sessionDAO.setRedisManager(redisManager);
        return sessionDAO;
    }

    private static SimpleSession newSession(long timeout) {
        SimpleSession session = new SimpleSession();
        session.setTimeout(timeout);
        return session;
    }
}
