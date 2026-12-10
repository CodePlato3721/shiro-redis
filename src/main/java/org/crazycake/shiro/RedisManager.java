package org.crazycake.shiro;

import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.codec.ByteArrayCodec;
import org.crazycake.shiro.common.AbstractLettuceRedisManager;
import org.crazycake.shiro.common.HostParser;

import java.time.Duration;
import java.util.List;

/**
 * Redis standalone manager.
 */
public class RedisManager extends AbstractLettuceRedisManager<StatefulRedisConnection<byte[], byte[]>> {

	private static final String DEFAULT_HOST = "127.0.0.1:6379";
	private String host = DEFAULT_HOST;

	@Override
	protected StatefulRedisConnection<byte[], byte[]> connect(RedisClient client) {
		return client.connect(ByteArrayCodec.INSTANCE, createRedisURI());
	}

	RedisURI createRedisURI() {
		List<RedisURI.Builder> builders = HostParser.parse(host);
		if (builders.size() != 1) {
			throw new IllegalArgumentException("RedisManager supports exactly one host, use RedisSentinelManager or RedisClusterManager instead: " + host);
		}
		RedisURI.Builder builder = builders.get(0)
				.withDatabase(getDatabase())
				.withTimeout(Duration.ofMillis(getCommandTimeout()));
		if (getPassword() != null && !getPassword().isEmpty()) {
			builder.withPassword(getPassword().toCharArray());
		}
		return builder.build();
	}

	/**
	 * Standalone mode uses timeout for both connecting and commands.
	 */
	@Override
	protected int getCommandTimeout() {
		return getTimeout();
	}

	public String getHost() {
		return host;
	}

	public void setHost(String host) {
		this.host = host;
	}
}
