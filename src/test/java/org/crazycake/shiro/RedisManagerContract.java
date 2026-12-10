package org.crazycake.shiro;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.CoreMatchers.nullValue;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.both;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.lessThanOrEqualTo;

/**
 * What RedisSessionDAO and RedisCache rely on from an IRedisManager, run against every kind of deployment.
 */
abstract class RedisManagerContract {

    protected IRedisManager redisManager;

    /**
     * @param count SCAN count
     * @return a manager connected to the deployment under test
     */
    protected abstract IRedisManager newRedisManager(int count);

    protected abstract void flushAll();

    protected abstract String getDirectly(String key);

    protected abstract long ttl(String key);

    @BeforeEach
    public void setUpContract() {
        flushAll();
        redisManager = newRedisManager(100);
    }

    @AfterEach
    public void tearDownContract() throws Exception {
        ((AutoCloseable) redisManager).close();
    }

    @Test
    public void setGetDel() {
        redisManager.set("k".getBytes(), "v".getBytes(), -1);
        assertThat(new String(redisManager.get("k".getBytes())), is("v"));
        assertThat(getDirectly("k"), is("v"));

        redisManager.del("k".getBytes());
        assertThat(redisManager.get("k".getBytes()), is(nullValue()));
    }

    @Test
    public void positiveExpireSetsTtlOtherwiseNoExpire() {
        redisManager.set("expiring".getBytes(), "v".getBytes(), 100);
        redisManager.set("zero".getBytes(), "v".getBytes(), 0);
        redisManager.set("negative".getBytes(), "v".getBytes(), -1);

        assertThat(ttl("expiring"), is(both(greaterThan(0L)).and(lessThanOrEqualTo(100L))));
        assertThat(ttl("zero"), is(-1L));
        assertThat(ttl("negative"), is(-1L));
    }

    @Test
    public void keysAndDbSizeFindEveryMatchingKeyAcrossScanPages() throws Exception {
        ((AutoCloseable) redisManager).close();
        redisManager = newRedisManager(3);
        Set<String> expected = IntStream.range(0, 30).mapToObj(i -> "shiro:session:" + i).collect(Collectors.toSet());
        for (String key : expected) {
            redisManager.set(key.getBytes(), "v".getBytes(), -1);
        }
        redisManager.set("shiro:cache:other".getBytes(), "v".getBytes(), -1);

        Set<String> keys = redisManager.keys("shiro:session:*".getBytes()).stream().map(String::new).collect(Collectors.toSet());
        assertThat(keys, is(expected));
        assertThat(redisManager.dbSize("shiro:session:*".getBytes()), is(30L));
    }
}
