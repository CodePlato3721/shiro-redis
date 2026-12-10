package org.crazycake.shiro;

import io.lettuce.core.RedisURI;
import io.lettuce.core.cluster.RedisClusterClient;
import io.lettuce.core.cluster.api.StatefulRedisClusterConnection;
import io.lettuce.core.cluster.api.sync.RedisAdvancedClusterCommands;
import io.lettuce.core.cluster.models.partitions.RedisClusterNode;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.Arrays;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.greaterThan;

/**
 * RedisClusterManager against a real redis cluster. Enabled only when -Dcluster.host is given,
 * see .github/workflows/ci.yml.
 */
@EnabledIfSystemProperty(named = "cluster.host", matches = ".+")
public class RedisClusterManagerIT extends RedisManagerContract {

    private static RedisClusterClient client;
    private static StatefulRedisClusterConnection<String, String> connection;
    private static RedisAdvancedClusterCommands<String, String> redis;

    @BeforeAll
    public static void connect() {
        client = RedisClusterClient.create(Arrays.stream(System.getProperty("cluster.host").split(","))
                .map(node -> RedisURI.create("redis://" + node.trim()))
                .collect(Collectors.toList()));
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
        RedisClusterManager manager = new RedisClusterManager();
        manager.setHost(System.getProperty("cluster.host"));
        manager.setCount(count);
        return manager;
    }

    @Override
    protected void flushAll() {
        // runs on every master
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

    /**
     * keys() has to SCAN every master, so make sure the cluster really has more than one.
     */
    @Test
    public void clusterHasSeveralMasters() {
        long masters = StreamSupport.stream(connection.getPartitions().spliterator(), false)
                .filter(node -> node.is(RedisClusterNode.NodeFlag.UPSTREAM))
                .count();
        assertThat(masters, greaterThan(1L));
    }
}
