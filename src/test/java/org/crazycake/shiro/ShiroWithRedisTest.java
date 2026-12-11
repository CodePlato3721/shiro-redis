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
import java.util.function.Consumer;
import java.util.function.Function;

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

        Serializable sessionId = a.request(null, alice -> {
            alice.login(new UsernamePasswordToken("alice", "secret"));
            alice.getSession().setAttribute("cart", "3 items");
            return alice.getSession().getId();
        });

        b.request(sessionId, alice -> {
            assertThat(alice.isAuthenticated(), is(true));
            assertThat(((User) alice.getPrincipal()).getUsername(), is("alice"));
            assertThat(alice.getSession().getAttribute("cart"), is("3 items"));
            return null;
        });
    }

    @Test
    public void authorizationInfoIsLoadedOnceForAllInstances() {
        Instance a = new Instance();
        Instance b = new Instance();
        Serializable sessionId = a.request(null, alice -> {
            alice.login(new UsernamePasswordToken("alice", "secret"));
            assertThat(alice.hasRole("admin"), is(true));
            assertThat(alice.isPermitted("user:read"), is(true));
            return alice.getSession().getId();
        });
        assertThat(a.realm.authorizationLookups, is(1));
        assertThat(redis.exists("shiro:cache:authorizationCache:42"), is(1L));

        b.check(sessionId, alice -> assertThat(alice.hasRole("admin"), is(true)));
        assertThat(b.realm.authorizationLookups, is(0));
    }

    @Test
    public void logoutEndsSessionAndEvictsAuthorizationOnAllInstances() {
        Instance a = new Instance();
        Instance b = new Instance();
        Serializable sessionId = a.request(null, alice -> {
            alice.login(new UsernamePasswordToken("alice", "secret"));
            alice.hasRole("admin");
            return alice.getSession().getId();
        });

        a.request(sessionId, alice -> {
            alice.logout();
            return null;
        });

        b.check(sessionId, alice -> assertThat(alice.isAuthenticated(), is(false)));
        assertThat(redis.exists("shiro:session:" + sessionId, "shiro:cache:authorizationCache:42"), is(0L));
    }

    /**
     * Another instance logs alice out between two of her requests to this instance, which must see it right away.
     */
    @Test
    public void logoutOnAnotherInstanceTakesEffectOnTheNextRequest() {
        Instance a = new Instance();
        Instance b = new Instance();
        Serializable sessionId = a.request(null, alice -> {
            alice.login(new UsernamePasswordToken("alice", "secret"));
            return alice.getSession().getId();
        });
        a.check(sessionId, alice -> assertThat(alice.isAuthenticated(), is(true)));

        b.request(sessionId, alice -> {
            alice.logout();
            return null;
        });

        a.check(sessionId, alice -> assertThat(alice.isAuthenticated(), is(false)));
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

        /**
         * Handles a request like ShiroFilter does: binds the request's Subject to the thread while it runs.
         */
        <T> T request(Serializable sessionId, Function<Subject, T> handler) {
            Subject subject = new Subject.Builder(securityManager).sessionId(sessionId).buildSubject();
            return subject.execute(() -> handler.apply(subject));
        }

        void check(Serializable sessionId, Consumer<Subject> handler) {
            request(sessionId, subject -> {
                handler.accept(subject);
                return null;
            });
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
