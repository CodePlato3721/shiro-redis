package org.crazycake.shiro;

import io.lettuce.core.KeyScanCursor;
import io.lettuce.core.RedisURI;
import io.lettuce.core.ScanArgs;
import io.lettuce.core.SetArgs;
import io.lettuce.core.cluster.ClusterClientOptions;
import io.lettuce.core.cluster.api.StatefulRedisClusterConnection;
import io.lettuce.core.cluster.api.sync.RedisAdvancedClusterCommands;
import io.lettuce.core.cluster.api.sync.RedisClusterCommands;
import io.lettuce.core.cluster.models.partitions.Partitions;
import io.lettuce.core.cluster.models.partitions.RedisClusterNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.CoreMatchers.nullValue;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class RedisClusterManagerTest {

    private RedisClusterManager redisClusterManager;
    private StatefulRedisClusterConnection<byte[], byte[]> connection;
    private RedisAdvancedClusterCommands<byte[], byte[]> commands;

    @BeforeEach
    @SuppressWarnings("unchecked")
    public void setUp() {
        connection = mock(StatefulRedisClusterConnection.class);
        commands = mock(RedisAdvancedClusterCommands.class);
        when(connection.sync()).thenReturn(commands);
        redisClusterManager = new RedisClusterManager() {
            @Override
            protected StatefulRedisClusterConnection<byte[], byte[]> getConnection() {
                return connection;
            }
        };
    }

    @Test
    public void get() {
        assertThat(redisClusterManager.get(null), is(nullValue()));
        byte[] testKey = "123".getBytes();
        byte[] expectValue = "abc".getBytes();
        when(commands.get(testKey)).thenReturn(expectValue);
        assertThat(redisClusterManager.get(testKey), is(expectValue));
    }

    @Test
    public void set() {
        redisClusterManager.set(null, null, -1);
        verify(commands, never()).set(any(), any());
        byte[] key = "k".getBytes();
        byte[] value = "v".getBytes();
        redisClusterManager.set(key, value, -1);
        verify(commands).set(key, value);
        redisClusterManager.set(key, value, 10);
        verify(commands).set(any(byte[].class), any(byte[].class), any(SetArgs.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void keysScanOnlyMasterNodes() {
        Partitions partitions = new Partitions();
        partitions.reload(Arrays.asList(
                node("m1", RedisClusterNode.NodeFlag.UPSTREAM),
                node("m2", RedisClusterNode.NodeFlag.UPSTREAM),
                node("r1", RedisClusterNode.NodeFlag.REPLICA)));
        when(connection.getPartitions()).thenReturn(partitions);

        RedisClusterCommands<byte[], byte[]> m1 = mock(RedisClusterCommands.class);
        RedisClusterCommands<byte[], byte[]> m2 = mock(RedisClusterCommands.class);
        when(commands.getConnection("m1")).thenReturn(m1);
        when(commands.getConnection("m2")).thenReturn(m2);
        KeyScanCursor<byte[]> m1Page1 = cursor(false, "a", "b");
        when(m1.scan(any(ScanArgs.class))).thenReturn(m1Page1);
        when(m1.scan(any(KeyScanCursor.class), any(ScanArgs.class))).thenReturn(cursor(true, "c"));
        when(m2.scan(any(ScanArgs.class))).thenReturn(cursor(true, "d"));

        Set<byte[]> keys = redisClusterManager.keys("*".getBytes());
        List<String> names = keys.stream().map(String::new).collect(Collectors.toList());
        assertThat(names, containsInAnyOrder("a", "b", "c", "d"));
        assertThat(redisClusterManager.dbSize("*".getBytes()), is(4L));
        verify(commands, never()).getConnection("r1");
    }

    @Test
    public void options() {
        RedisClusterManager manager = new RedisClusterManager();
        manager.setHost("10.0.0.1:7000,10.0.0.2:7001");
        manager.setTimeout(1000);
        manager.setSoTimeout(3000);
        manager.setMaxAttempts(7);
        manager.setPassword("secret");

        List<RedisURI> uris = manager.createRedisURIs();
        assertThat(uris.size(), is(2));
        assertThat(uris.get(1).getHost(), is("10.0.0.2"));
        assertThat(uris.get(1).getPort(), is(7001));
        assertThat(uris.get(0).getTimeout(), is(Duration.ofMillis(3000)));
        assertThat(new String(uris.get(0).getCredentialsProvider().resolveCredentials().block().getPassword()), is("secret"));

        ClusterClientOptions options = manager.buildClusterClientOptions();
        assertThat(options.getMaxRedirects(), is(7));
        assertThat(options.getSocketOptions().getConnectTimeout(), is(Duration.ofMillis(1000)));
    }

    private static RedisClusterNode node(String id, RedisClusterNode.NodeFlag flag) {
        RedisClusterNode node = new RedisClusterNode();
        node.setNodeId(id);
        node.setFlags(Collections.singleton(flag));
        return node;
    }

    private static KeyScanCursor<byte[]> cursor(boolean finished, String... keys) {
        KeyScanCursor<byte[]> cursor = new KeyScanCursor<>();
        cursor.setFinished(finished);
        Arrays.stream(keys).map(String::getBytes).forEach(cursor.getKeys()::add);
        return cursor;
    }
}
