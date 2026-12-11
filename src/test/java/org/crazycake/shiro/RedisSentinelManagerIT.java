package org.crazycake.shiro;

import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.api.sync.RedisCommands;
import io.lettuce.core.sentinel.api.StatefulRedisSentinelConnection;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.net.InetSocketAddress;
import java.util.function.Function;
import java.util.function.Supplier;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.CoreMatchers.not;
import static org.hamcrest.CoreMatchers.nullValue;
import static org.hamcrest.MatcherAssert.assertThat;

/**
 * RedisSentinelManager against a real sentinel deployment: one master, one replica, one sentinel.
 * Enabled only when -Dsentinel.host is given, see .github/workflows/ci.yml.
 */
@EnabledIfSystemProperty(named = "sentinel.host", matches = ".+")
public class RedisSentinelManagerIT extends RedisManagerContract {

    private static final String MASTER_NAME = "mymaster";
    private static final long FAILOVER_TIMEOUT_MILLIS = 60_000;

    private static RedisClient client;
    private static StatefulRedisSentinelConnection<String, String> sentinel;

    @BeforeAll
    public static void connectSentinel() {
        client = RedisClient.create();
        String[] hostAndPort = System.getProperty("sentinel.host").split(":");
        sentinel = client.connectSentinel(RedisURI.create(hostAndPort[0], Integer.parseInt(hostAndPort[1])));
    }

    @AfterAll
    public static void closeSentinel() {
        sentinel.close();
        client.shutdown();
    }

    @Override
    protected IRedisManager newRedisManager(int count) {
        RedisSentinelManager manager = new RedisSentinelManager();
        manager.setHost(System.getProperty("sentinel.host"));
        manager.setMasterName(MASTER_NAME);
        manager.setCount(count);
        return manager;
    }

    @Override
    protected void flushAll() {
        onMaster(RedisCommands::flushall);
    }

    @Override
    protected String getDirectly(String key) {
        return onMaster(master -> master.get(key));
    }

    @Override
    protected long ttl(String key) {
        return onMaster(master -> master.ttl(key));
    }

    @Test
    public void database() {
        RedisSentinelManager manager = (RedisSentinelManager) newRedisManager(100);
        manager.setDatabase(1);
        try {
            manager.set("k".getBytes(), "v".getBytes(), -1);
            assertThat(getDirectly("k"), is(nullValue()));
            assertThat(onMaster(master -> {
                master.select(1);
                return master.get("k");
            }), is("v"));
        } finally {
            manager.close();
        }
    }

    @Test
    public void survivesFailover() throws InterruptedException {
        redisManager.set("before".getBytes(), "v".getBytes(), -1);
        // make sure the replica has the key before it gets promoted
        onMaster(master -> master.waitForReplication(1, 5000));

        InetSocketAddress oldMaster = masterAddress();
        sentinel.sync().failover(MASTER_NAME);
        waitUntil(() -> !masterAddress().equals(oldMaster), "sentinel to promote the replica");

        // Failover is asynchronous: until Lettuce gets the switch-master event, writes may still go to the
        // old master and be lost when it's demoted. So keep writing until a write lands on the new master.
        waitUntil(() -> {
            try {
                redisManager.set("after".getBytes(), "v".getBytes(), -1);
                return "v".equals(getDirectly("after"));
            } catch (RuntimeException e) {
                return false;
            }
        }, "RedisSentinelManager to write to the new master");

        assertThat(masterAddress(), is(not(oldMaster)));
        assertThat(new String(redisManager.get("before".getBytes())), is("v"));
    }

    private static InetSocketAddress masterAddress() {
        return (InetSocketAddress) sentinel.sync().getMasterAddrByName(MASTER_NAME);
    }

    private static <R> R onMaster(Function<RedisCommands<String, String>, R> action) {
        InetSocketAddress address = masterAddress();
        try (StatefulRedisConnection<String, String> master =
                     client.connect(RedisURI.create(address.getHostString(), address.getPort()))) {
            return action.apply(master.sync());
        }
    }

    private static void waitUntil(Supplier<Boolean> condition, String description) throws InterruptedException {
        long deadline = System.currentTimeMillis() + FAILOVER_TIMEOUT_MILLIS;
        while (!condition.get()) {
            if (System.currentTimeMillis() > deadline) {
                throw new AssertionError("Timed out waiting for " + description);
            }
            Thread.sleep(500);
        }
    }
}
