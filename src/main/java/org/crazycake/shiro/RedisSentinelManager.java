package org.crazycake.shiro;

import io.lettuce.core.ReadFrom;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import io.lettuce.core.codec.ByteArrayCodec;
import io.lettuce.core.masterreplica.MasterReplica;
import io.lettuce.core.masterreplica.StatefulRedisMasterReplicaConnection;
import org.crazycake.shiro.common.AbstractLettuceRedisManager;
import org.crazycake.shiro.common.HostParser;

import java.time.Duration;

/**
 * Redis sentinel manager. Reads and writes go to the master by default.
 */
public class RedisSentinelManager extends AbstractLettuceRedisManager<StatefulRedisMasterReplicaConnection<byte[], byte[]>> {

	private static final String DEFAULT_HOST = "127.0.0.1:26379,127.0.0.1:26380,127.0.0.1:26381";
	private String host = DEFAULT_HOST;

	private static final String DEFAULT_MASTER_NAME = "mymaster";
	private String masterName = DEFAULT_MASTER_NAME;

	// timeout for waiting a command's response from redis server. In milliseconds
	private int soTimeout = DEFAULT_TIMEOUT;

	private String sentinelPassword;

	/**
	 * Reading from replicas may return a stale session right after it's written, so read from master by default.
	 */
	private ReadFrom readFrom = ReadFrom.UPSTREAM;

	@Override
	protected StatefulRedisMasterReplicaConnection<byte[], byte[]> connect(RedisClient client) {
		StatefulRedisMasterReplicaConnection<byte[], byte[]> connection =
				MasterReplica.connect(client, ByteArrayCodec.INSTANCE, createRedisURI());
		connection.setReadFrom(readFrom);
		return connection;
	}

	RedisURI createRedisURI() {
		if (masterName == null || masterName.trim().isEmpty()) {
			throw new IllegalArgumentException("masterName must not be blank");
		}
		RedisURI.Builder builder = RedisURI.builder();
		for (RedisURI.Builder sentinel : HostParser.parse(host)) {
			if (sentinelPassword != null && !sentinelPassword.isEmpty()) {
				sentinel.withPassword(sentinelPassword.toCharArray());
			}
			builder.withSentinel(sentinel.build());
		}
		if (getPassword() != null && !getPassword().isEmpty()) {
			builder.withPassword(getPassword().toCharArray());
		}
		return builder.withSentinelMasterId(masterName)
				.withDatabase(getDatabase())
				.withTimeout(Duration.ofMillis(getCommandTimeout()))
				.build();
	}

	@Override
	protected int getCommandTimeout() {
		return soTimeout;
	}

	public String getHost() {
		return host;
	}

	public void setHost(String host) {
		this.host = host;
	}

	public String getMasterName() {
		return masterName;
	}

	public void setMasterName(String masterName) {
		this.masterName = masterName;
	}

	public int getSoTimeout() {
		return soTimeout;
	}

	public void setSoTimeout(int soTimeout) {
		this.soTimeout = soTimeout;
	}

	public String getSentinelPassword() {
		return sentinelPassword;
	}

	public void setSentinelPassword(String sentinelPassword) {
		this.sentinelPassword = sentinelPassword;
	}

	public ReadFrom getReadFrom() {
		return readFrom;
	}

	public void setReadFrom(ReadFrom readFrom) {
		this.readFrom = readFrom;
	}
}
