package org.crazycake.shiro;

import org.apache.shiro.config.Ini;
import org.apache.shiro.config.ogdl.ReflectionBuilder;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;

/**
 * Configurations written for the Jedis based managers should still load.
 */
public class IniConfigTest {

    private static Map<String, ?> build(String config) {
        Ini ini = new Ini();
        ini.load(config);
        return new ReflectionBuilder().buildObjects(ini.getSection("main"));
    }

    @Test
    public void standalone() {
        Map<String, ?> objects = build("[main]\n"
                + "redisManager = org.crazycake.shiro.RedisManager\n"
                + "redisManager.host = 10.0.0.1:6380\n"
                + "redisManager.timeout = 1500\n"
                + "redisManager.password = secret\n"
                + "redisManager.database = 2\n"
                + "redisManager.count = 50\n"
                + "redisSessionDAO = org.crazycake.shiro.RedisSessionDAO\n"
                + "redisSessionDAO.redisManager = $redisManager\n"
                + "redisSessionDAO.sessionInMemoryEnabled = true\n"
                + "redisSessionDAO.sessionInMemoryTimeout = 1000\n"
                + "sessionManager = org.crazycake.shiro.RedisWebSessionManager\n"
                + "sessionManager.sessionDAO = $redisSessionDAO\n"
                + "cacheManager = org.crazycake.shiro.RedisCacheManager\n"
                + "cacheManager.redisManager = $redisManager\n");
        RedisManager redisManager = (RedisManager) objects.get("redisManager");
        assertThat(redisManager.getHost(), is("10.0.0.1:6380"));
        assertThat(redisManager.getTimeout(), is(1500));
        assertThat(redisManager.getPassword(), is("secret"));
        assertThat(redisManager.getDatabase(), is(2));
        assertThat(redisManager.getCount(), is(50));
        assertThat(((RedisSessionDAO) objects.get("redisSessionDAO")).getRedisManager(), is(redisManager));
        assertThat(((RedisWebSessionManager) objects.get("sessionManager")).getSessionDAO(), is(objects.get("redisSessionDAO")));
    }

    @Test
    public void sentinel() {
        Map<String, ?> objects = build("[main]\n"
                + "redisManager = org.crazycake.shiro.RedisSentinelManager\n"
                + "redisManager.host = 10.0.0.1:26379,10.0.0.2:26380\n"
                + "redisManager.masterName = master1\n"
                + "redisManager.timeout = 1000\n"
                + "redisManager.soTimeout = 3000\n");
        RedisSentinelManager redisManager = (RedisSentinelManager) objects.get("redisManager");
        assertThat(redisManager.getHost(), is("10.0.0.1:26379,10.0.0.2:26380"));
        assertThat(redisManager.getMasterName(), is("master1"));
        assertThat(redisManager.getSoTimeout(), is(3000));
    }

    @Test
    public void cluster() {
        Map<String, ?> objects = build("[main]\n"
                + "redisManager = org.crazycake.shiro.RedisClusterManager\n"
                + "redisManager.host = 10.0.0.1:7000,10.0.0.2:7001\n"
                + "redisManager.maxAttempts = 5\n"
                + "redisManager.soTimeout = 3000\n"
                + "redisManager.database = 0\n");
        RedisClusterManager redisManager = (RedisClusterManager) objects.get("redisManager");
        assertThat(redisManager.getHost(), is("10.0.0.1:7000,10.0.0.2:7001"));
        assertThat(redisManager.buildClusterClientOptions().getMaxRedirects(), is(5));
    }
}
