package org.crazycake.shiro;

import io.lettuce.core.api.sync.RedisCommands;
import org.apache.shiro.authc.AuthenticationInfo;
import org.apache.shiro.authc.AuthenticationToken;
import org.apache.shiro.authc.SimpleAuthenticationInfo;
import org.apache.shiro.authc.UsernamePasswordToken;
import org.apache.shiro.authz.AuthorizationInfo;
import org.apache.shiro.authz.SimpleAuthorizationInfo;
import org.apache.shiro.mgt.DefaultSecurityManager;
import org.apache.shiro.realm.AuthorizingRealm;
import org.apache.shiro.session.mgt.DefaultSessionManager;
import org.apache.shiro.subject.PrincipalCollection;
import org.apache.shiro.subject.Subject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;

/**
 * Two Shiro SecurityManagers sharing one redis, like two instances of an application behind a load balancer.
 */
public class ShiroWithRedisTest {

    private final RedisCommands<String, String> redis = InMemoryRedis.commands();
    private final List<RedisManager> redisManagers = new ArrayList<>();

    @BeforeEach
    public void setUp() {
        redis.flushall();
    }

    @AfterEach
    public void tearDown() {
        redisManagers.forEach(RedisManager::close);
    }

    @Test
    public void loginOnOneInstanceIsSharedWithAnother() {
        Instance a = new Instance();
        Instance b = new Instance();

        Subject aliceOnA = a.newSubject(null);
        aliceOnA.login(new UsernamePasswordToken("alice", "secret"));
        aliceOnA.getSession().setAttribute("cart", "3 items");
        Serializable sessionId = aliceOnA.getSession().getId();

        Subject aliceOnB = b.newSubject(sessionId);
        assertThat(aliceOnB.isAuthenticated(), is(true));
        assertThat(((User) aliceOnB.getPrincipal()).getUsername(), is("alice"));
        assertThat(aliceOnB.getSession().getAttribute("cart"), is("3 items"));
    }

    @Test
    public void authorizationInfoIsLoadedOnceForAllInstances() {
        Instance a = new Instance();
        Instance b = new Instance();
        Subject aliceOnA = a.newSubject(null);
        aliceOnA.login(new UsernamePasswordToken("alice", "secret"));

        assertThat(aliceOnA.hasRole("admin"), is(true));
        assertThat(aliceOnA.isPermitted("user:read"), is(true));
        assertThat(a.realm.authorizationLookups, is(1));
        assertThat(redis.exists("shiro:cache:authorizationCache:42"), is(1L));

        Subject aliceOnB = b.newSubject(aliceOnA.getSession().getId());
        assertThat(aliceOnB.hasRole("admin"), is(true));
        assertThat(b.realm.authorizationLookups, is(0));
    }

    @Test
    public void logoutEndsSessionAndEvictsAuthorizationOnAllInstances() {
        Instance a = new Instance();
        Instance b = new Instance();
        Subject aliceOnA = a.newSubject(null);
        aliceOnA.login(new UsernamePasswordToken("alice", "secret"));
        aliceOnA.hasRole("admin");
        Serializable sessionId = aliceOnA.getSession().getId();

        aliceOnA.logout();

        assertThat(b.newSubject(sessionId).isAuthenticated(), is(false));
        assertThat(redis.exists("shiro:session:" + sessionId, "shiro:cache:authorizationCache:42"), is(0L));
    }

    private class Instance {
        private final CountingRealm realm = new CountingRealm();
        private final DefaultSecurityManager securityManager = new DefaultSecurityManager(realm);

        Instance() {
            RedisManager redisManager = InMemoryRedis.newRedisManager();
            redisManagers.add(redisManager);

            RedisCacheManager cacheManager = new RedisCacheManager();
            cacheManager.setRedisManager(redisManager);
            securityManager.setCacheManager(cacheManager);

            RedisSessionDAO sessionDAO = new RedisSessionDAO();
            sessionDAO.setRedisManager(redisManager);
            DefaultSessionManager sessionManager = new DefaultSessionManager();
            sessionManager.setSessionDAO(sessionDAO);
            sessionManager.setSessionValidationSchedulerEnabled(false);
            securityManager.setSessionManager(sessionManager);
        }

        Subject newSubject(Serializable sessionId) {
            return new Subject.Builder(securityManager).sessionId(sessionId).buildSubject();
        }
    }

    private static class CountingRealm extends AuthorizingRealm {
        private int authorizationLookups;

        CountingRealm() {
            setName("realm");
            setAuthorizationCacheName("authorizationCache");
        }

        @Override
        protected AuthenticationInfo doGetAuthenticationInfo(AuthenticationToken token) {
            if (!"alice".equals(token.getPrincipal())) {
                return null;
            }
            return new SimpleAuthenticationInfo(new User(42L, "alice"), "secret", getName());
        }

        @Override
        protected AuthorizationInfo doGetAuthorizationInfo(PrincipalCollection principals) {
            authorizationLookups++;
            SimpleAuthorizationInfo info = new SimpleAuthorizationInfo(Set.of("admin"));
            info.addStringPermission("user:read");
            return info;
        }
    }

    public static class User implements Serializable {
        private final Long id;
        private final String username;

        User(Long id, String username) {
            this.id = id;
            this.username = username;
        }

        public Long getId() {
            return id;
        }

        public String getUsername() {
            return username;
        }
    }
}
