package org.crazycake.shiro.common;

import io.lettuce.core.ClientOptions;
import io.lettuce.core.KeyScanCursor;
import io.lettuce.core.RedisClient;
import io.lettuce.core.ScanArgs;
import io.lettuce.core.ScanCursor;
import io.lettuce.core.SetArgs;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.api.sync.RedisCommands;
import org.crazycake.shiro.IRedisManager;

import java.time.Duration;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * Base class of the standalone and sentinel redis managers.
 * Holds one shared, thread-safe Lettuce connection that is created lazily on first use.
 */
public abstract class AbstractLettuceRedisManager<T extends StatefulRedisConnection<byte[], byte[]>>
        implements IRedisManager, AutoCloseable {

    /**
     * Default timeout in milliseconds.
     */
    protected static final int DEFAULT_TIMEOUT = 2000;

    /**
     * Default value of count.
     */
    protected static final int DEFAULT_COUNT = 100;

    /**
     * Timeout for connecting to redis server, not expire time! In milliseconds.
     */
    private int timeout = DEFAULT_TIMEOUT;

    private String password;

    private int database = 0;

    /**
     * The number of elements returned at every SCAN iteration.
     */
    private int count = DEFAULT_COUNT;

    /**
     * Advanced Lettuce options. The connect timeout in it is overridden by timeout.
     */
    private ClientOptions clientOptions = ClientOptions.create();

    private volatile RedisClient redisClient;

    private volatile T connection;

    private volatile boolean closed = false;

    private final Object initLock = new Object();

    /**
     * Open the connection with the given client.
     * @param client a client already configured with {@link #buildClientOptions()}
     * @return connection
     */
    protected abstract T connect(RedisClient client);

    /**
     * Timeout for a command to complete, in milliseconds.
     * @return command timeout
     */
    protected abstract int getCommandTimeout();

    protected T getConnection() {
        if (closed) {
            throw new IllegalStateException(getClass().getSimpleName() + " is already closed");
        }
        if (connection == null) {
            synchronized (initLock) {
                if (connection == null) {
                    if (count <= 0) {
                        throw new IllegalArgumentException("count must be greater than 0");
                    }
                    RedisClient client = RedisClient.create();
                    client.setOptions(buildClientOptions());
                    try {
                        connection = connect(client);
                    } catch (RuntimeException e) {
                        client.shutdown();
                        throw e;
                    }
                    redisClient = client;
                }
            }
        }
        return connection;
    }

    protected RedisCommands<byte[], byte[]> syncCommands() {
        return getConnection().sync();
    }

    /**
     * @return clientOptions with timeout applied as the connect timeout
     */
    public ClientOptions buildClientOptions() {
        return clientOptions.mutate()
                .socketOptions(clientOptions.getSocketOptions().mutate().connectTimeout(Duration.ofMillis(timeout)).build())
                .build();
    }

    @Override
    public byte[] get(byte[] key) {
        if (key == null) {
            return null;
        }
        return syncCommands().get(key);
    }

    /**
     * set
     * @param key key
     * @param value value
     * @param expireTime expire time in second. Values less than or equal to 0 mean never expire
     * @return value
     */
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

    @Override
    public Set<byte[]> keys(byte[] pattern) {
        if (pattern == null) {
            return Collections.emptySet();
        }
        RedisCommands<byte[], byte[]> sync = syncCommands();
        Set<byte[]> keys = new HashSet<>();
        ScanArgs scanArgs = ScanArgs.Builder.matches(pattern).limit(count);
        KeyScanCursor<byte[]> cursor = sync.scan(scanArgs);
        keys.addAll(cursor.getKeys());
        while (!cursor.isFinished()) {
            cursor = sync.scan(cursor, scanArgs);
            keys.addAll(cursor.getKeys());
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
            if (redisClient != null) {
                redisClient.shutdown();
                redisClient = null;
            }
        }
    }

    public int getTimeout() {
        return timeout;
    }

    public void setTimeout(int timeout) {
        this.timeout = timeout;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public int getDatabase() {
        return database;
    }

    public void setDatabase(int database) {
        this.database = database;
    }

    public int getCount() {
        return count;
    }

    public void setCount(int count) {
        this.count = count;
    }

    public ClientOptions getClientOptions() {
        return clientOptions;
    }

    public void setClientOptions(ClientOptions clientOptions) {
        this.clientOptions = clientOptions;
    }

    public RedisClient getRedisClient() {
        return redisClient;
    }
}
