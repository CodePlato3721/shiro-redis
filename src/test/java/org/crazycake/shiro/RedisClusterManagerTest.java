package org.crazycake.shiro;

import io.lettuce.core.RedisURI;
import io.lettuce.core.cluster.ClusterClientOptions;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;

/**
 * How the options of RedisClusterManager map to Lettuce. Behaviour against a real cluster is in RedisClusterManagerIT.
 */
public class RedisClusterManagerTest {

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
}
