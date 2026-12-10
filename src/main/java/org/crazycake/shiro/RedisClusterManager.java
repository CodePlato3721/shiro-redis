package org.crazycake.shiro;

import io.lettuce.core.KeyScanCursor;
import io.lettuce.core.RedisURI;
import io.lettuce.core.ScanArgs;
import io.lettuce.core.SetArgs;
import io.lettuce.core.cluster.ClusterClientOptions;
import io.lettuce.core.cluster.RedisClusterClient;
import io.lettuce.core.cluster.api.StatefulRedisClusterConnection;
import io.lettuce.core.cluster.api.sync.RedisAdvancedClusterCommands;
import io.lettuce.core.cluster.api.sync.RedisClusterCommands;
import io.lettuce.core.cluster.models.partitions.RedisClusterNode;
import io.lettuce.core.codec.ByteArrayCodec;
import org.crazycake.shiro.common.HostParser;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Redis cluster manager.
 */
public class RedisClusterManager implements IRedisManager, AutoCloseable {

    private static final int DEFAULT_COUNT = 100;
    private static final int DEFAULT_MAX_ATTEMPTS = 3;
    private static final int DEFAULT_TIMEOUT = 2000;
    private static final String DEFAULT_HOST = "127.0.0.1:7000,127.0.0.1:7001,127.0.0.1:7002";
    private String host = DEFAULT_HOST;

    // timeout for connecting to redis server, not expire time! In milliseconds
    private int timeout = DEFAULT_TIMEOUT;

    // timeout for waiting a command's response from redis server. In milliseconds
    private int soTimeout = DEFAULT_TIMEOUT;

    private String password;

    private int count = DEFAULT_COUNT;

    // max number of MOVED/ASK redirects to follow
    private int maxAttempts = DEFAULT_MAX_ATTEMPTS;

    /**
     * Advanced Lettuce options. Its connect timeout and max redirects are overridden by timeout and maxAttempts.
     */
    private ClusterClientOptions clusterClientOptions = ClusterClientOptions.create();

    private volatile RedisClusterClient redisClusterClient;

    private volatile StatefulRedisClusterConnection<byte[], byte[]> connection;

    private volatile boolean closed = false;

    private final Object initLock = new Object();

    protected StatefulRedisClusterConnection<byte[], byte[]> getConnection() {
        if (closed) {
            throw new IllegalStateException("RedisClusterManager is already closed");
        }
        if (connection == null) {
            synchronized (initLock) {
                if (connection == null) {
                    if (count <= 0) {
                        throw new IllegalArgumentException("count must be greater than 0");
                    }
                    RedisClusterClient client = RedisClusterClient.create(createRedisURIs());
                    client.setOptions(buildClusterClientOptions());
                    try {
                        connection = client.connect(ByteArrayCodec.INSTANCE);
                    } catch (RuntimeException e) {
                        client.shutdown();
                        throw e;
                    }
                    redisClusterClient = client;
                }
            }
        }
        return connection;
    }

    protected RedisAdvancedClusterCommands<byte[], byte[]> syncCommands() {
        return getConnection().sync();
    }

    List<RedisURI> createRedisURIs() {
        List<RedisURI> uris = new ArrayList<>();
        for (RedisURI.Builder builder : HostParser.parse(host)) {
            builder.withTimeout(Duration.ofMillis(soTimeout));
            if (password != null && !password.isEmpty()) {
                builder.withPassword(password.toCharArray());
            }
            uris.add(builder.build());
        }
        return uris;
    }

    ClusterClientOptions buildClusterClientOptions() {
        return clusterClientOptions.mutate()
                .maxRedirects(maxAttempts)
                .socketOptions(clusterClientOptions.getSocketOptions().mutate().connectTimeout(Duration.ofMillis(timeout)).build())
                .build();
    }

    @Override
    public byte[] get(byte[] key) {
        if (key == null) {
            return null;
        }
        return syncCommands().get(key);
    }

    @Override
    public byte[] set(byte[] key, byte[] value, int expireTime) {
        if (key == null) {
            return null;
        }
        if (expireTime > 0) {
            syncCommands().set(key, value, SetArgs.Builder.ex(expireTime));
        } else {
            syncCommands().set(key, value);
        }
        return value;
    }

    @Override
    public void del(byte[] key) {
        if (key == null) {
            return;
        }
        syncCommands().del(key);
    }

    @Override
    public Long dbSize(byte[] pattern) {
        return (long) keys(pattern).size();
    }

    /**
     * SCAN every master node of the cluster.
     */
    @Override
    public Set<byte[]> keys(byte[] pattern) {
        if (pattern == null) {
            return Collections.emptySet();
        }
        Set<byte[]> keys = new HashSet<>();
        ScanArgs scanArgs = ScanArgs.Builder.matches(pattern).limit(count);
        for (RedisClusterNode node : getConnection().getPartitions()) {
            if (!node.is(RedisClusterNode.NodeFlag.UPSTREAM)) {
                continue;
            }
            RedisClusterCommands<byte[], byte[]> nodeCommands = syncCommands().getConnection(node.getNodeId());
            KeyScanCursor<byte[]> cursor = nodeCommands.scan(scanArgs);
            keys.addAll(cursor.getKeys());
            while (!cursor.isFinished()) {
                cursor = nodeCommands.scan(cursor, scanArgs);
                keys.addAll(cursor.getKeys());
            }
        }
        return keys;
    }

    @Override
    public void close() {
        synchronized (initLock) {
            closed = true;
            if (connection != null) {
                connection.close();
                connection = null;
            }
            if (redisClusterClient != null) {
                redisClusterClient.shutdown();
                redisClusterClient = null;
            }
        }
    }

    public int getMaxAttempts() {
        return maxAttempts;
    }

    public void setMaxAttempts(int maxAttempts) {
        this.maxAttempts = maxAttempts;
    }

    public String getHost() {
        return host;
    }

    public void setHost(String host) {
        this.host = host;
    }

    public int getTimeout() {
        return timeout;
    }

    public void setTimeout(int timeout) {
        this.timeout = timeout;
    }

    public int getSoTimeout() {
        return soTimeout;
    }

    public void setSoTimeout(int soTimeout) {
        this.soTimeout = soTimeout;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    /**
     * Redis cluster only has database 0, so this option is ignored.
     * @return 0
     * @deprecated kept so that existing configurations still load
     */
    @Deprecated
    public int getDatabase() {
        return 0;
    }

    /**
     * Ignored, Redis cluster only has database 0.
     * @param database ignored
     * @deprecated kept so that existing configurations still load
     */
    @Deprecated
    public void setDatabase(int database) {
    }

    public int getCount() {
        return count;
    }

    public void setCount(int count) {
        this.count = count;
    }

    public ClusterClientOptions getClusterClientOptions() {
        return clusterClientOptions;
    }

    public void setClusterClientOptions(ClusterClientOptions clusterClientOptions) {
        this.clusterClientOptions = clusterClientOptions;
    }

    public RedisClusterClient getRedisClusterClient() {
        return redisClusterClient;
    }
}
