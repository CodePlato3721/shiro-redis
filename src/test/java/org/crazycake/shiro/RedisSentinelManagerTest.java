package org.crazycake.shiro;

import io.lettuce.core.ReadFrom;
import io.lettuce.core.RedisURI;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;

public class RedisSentinelManagerTest {

    @Test
    public void defaults() {
        RedisSentinelManager manager = new RedisSentinelManager();
        RedisURI uri = manager.createRedisURI();
        assertThat(uri.getSentinels().size(), is(3));
        assertThat(uri.getSentinelMasterId(), is("mymaster"));
        assertThat(uri.getTimeout(), is(Duration.ofMillis(2000)));
        assertThat(manager.getReadFrom(), is(ReadFrom.UPSTREAM));
    }

    @Test
    public void options() {
        RedisSentinelManager manager = new RedisSentinelManager();
        manager.setHost("10.0.0.1:26379, 10.0.0.2:26380");
        manager.setMasterName("master1");
        manager.setTimeout(1000);
        manager.setSoTimeout(3000);
        manager.setPassword("secret");
        manager.setSentinelPassword("sentinelSecret");
        manager.setDatabase(3);

        RedisURI uri = manager.createRedisURI();
        assertThat(uri.getSentinels().size(), is(2));
        assertThat(uri.getSentinels().get(1).getHost(), is("10.0.0.2"));
        assertThat(uri.getSentinels().get(1).getPort(), is(26380));
        assertThat(new String(uri.getSentinels().get(0).getCredentialsProvider().resolveCredentials().block().getPassword()), is("sentinelSecret"));
        assertThat(uri.getSentinelMasterId(), is("master1"));
        assertThat(new String(uri.getCredentialsProvider().resolveCredentials().block().getPassword()), is("secret"));
        assertThat(uri.getDatabase(), is(3));
        assertThat(uri.getTimeout(), is(Duration.ofMillis(3000)));
        assertThat(manager.buildClientOptions().getSocketOptions().getConnectTimeout(), is(Duration.ofMillis(1000)));
    }

    @Test
    public void blankMasterName() {
        RedisSentinelManager manager = new RedisSentinelManager();
        manager.setMasterName(" ");
        Assertions.assertThrows(IllegalArgumentException.class, manager::createRedisURI);
    }
}
