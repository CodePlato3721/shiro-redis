package org.crazycake.shiro;

import io.lettuce.core.api.sync.RedisCommands;
import org.apache.shiro.authz.AuthorizationInfo;
import org.apache.shiro.authz.SimpleAuthorizationInfo;
import org.apache.shiro.cache.Cache;
import org.apache.shiro.subject.PrincipalCollection;
import org.apache.shiro.subject.SimplePrincipalCollection;
import org.crazycake.shiro.exception.CacheManagerPrincipalIdNotAssignedException;
import org.crazycake.shiro.exception.PrincipalIdNullException;
import org.crazycake.shiro.exception.PrincipalInstanceException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.CoreMatchers.nullValue;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.both;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.lessThanOrEqualTo;

/**
 * RedisCacheManager is what realms use to cache authorization info, keyed by the user's principals.
 */
public class RedisCacheTest {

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
    public void authorizationInfoCachedOnOneInstanceIsReadableOnAnother() {
        Cache<PrincipalCollection, AuthorizationInfo> instanceA = newCacheManager().getCache("authorizationCache");
        Cache<PrincipalCollection, AuthorizationInfo> instanceB = newCacheManager().getCache("authorizationCache");
        PrincipalCollection alice = principals(new User(42L, "alice"));

        instanceA.put(alice, authorizationInfo("admin"));

        assertThat(instanceB.get(alice).getRoles(), is(Set.of("admin")));
    }

    @Test
    public void redisKeyIsCacheNamePlusPrincipalId() {
        RedisCacheManager cacheManager = newCacheManager();
        Cache<Object, AuthorizationInfo> cache = cacheManager.getCache("authorizationCache");

        cache.put(principals(new User(42L, "alice")), authorizationInfo("admin"));
        cache.put(principals("bob"), authorizationInfo("admin"));
        cache.put("plainKey", authorizationInfo("admin"));

        assertThat(redis.dbsize(), is(3L));
        assertThat(redis.exists("shiro:cache:authorizationCache:42", "shiro:cache:authorizationCache:bob",
                "shiro:cache:authorizationCache:plainKey"), is(3L));
    }

    @Test
    public void principalIdFieldNameSelectsTheIdGetter() {
        RedisCacheManager cacheManager = newCacheManager();
        cacheManager.setPrincipalIdFieldName("username");
        Cache<PrincipalCollection, AuthorizationInfo> cache = cacheManager.getCache("authorizationCache");

        cache.put(principals(new User(42L, "alice")), authorizationInfo("admin"));

        assertThat(redis.exists("shiro:cache:authorizationCache:alice"), is(1L));
    }

    @Test
    public void misconfiguredPrincipalIdIsReportedClearly() {
        RedisCacheManager cacheManager = newCacheManager();
        Cache<PrincipalCollection, AuthorizationInfo> cache = cacheManager.getCache("authorizationCache");
        AuthorizationInfo info = authorizationInfo("admin");

        Assertions.assertThrows(PrincipalInstanceException.class, () -> cache.put(principals(new Object()), info));
        Assertions.assertThrows(PrincipalIdNullException.class, () -> cache.put(principals(new User(null, "alice")), info));

        cacheManager.setPrincipalIdFieldName("");
        Cache<PrincipalCollection, AuthorizationInfo> noIdField = cacheManager.getCache("noIdField");
        Assertions.assertThrows(CacheManagerPrincipalIdNotAssignedException.class,
                () -> noIdField.put(principals(new User(42L, "alice")), info));
    }

    @Test
    public void entriesExpireAfterConfiguredTime() {
        RedisCacheManager cacheManager = newCacheManager();
        cacheManager.setExpire(300);
        Cache<String, AuthorizationInfo> cache = cacheManager.getCache("authorizationCache");

        cache.put("alice", authorizationInfo("admin"));

        assertThat(redis.ttl("shiro:cache:authorizationCache:alice"), is(both(greaterThan(200L)).and(lessThanOrEqualTo(300L))));
    }

    @Test
    public void removeReturnsPreviousValue() {
        Cache<String, AuthorizationInfo> cache = newCacheManager().getCache("authorizationCache");
        cache.put("alice", authorizationInfo("admin"));

        assertThat(cache.remove("alice").getRoles(), is(Set.of("admin")));
        assertThat(cache.get("alice"), is(nullValue()));
        assertThat(cache.remove("alice"), is(nullValue()));
    }

    @Test
    public void clearAndSizeOnlyAffectTheirOwnCache() {
        RedisCacheManager cacheManager = newCacheManager();
        Cache<String, AuthorizationInfo> authorization = cacheManager.getCache("authorizationCache");
        Cache<String, AuthorizationInfo> authentication = cacheManager.getCache("authenticationCache");
        authorization.put("alice", authorizationInfo("admin"));
        authorization.put("bob", authorizationInfo("user"));
        authentication.put("alice", authorizationInfo("admin"));
        redis.set("shiro:session:abc", "a session");

        assertThat(authorization.size(), is(2));
        authorization.clear();

        assertThat(authorization.size(), is(0));
        assertThat(authentication.size(), is(1));
        assertThat(redis.exists("shiro:session:abc"), is(1L));
    }

    private RedisCacheManager newCacheManager() {
        RedisManager redisManager = InMemoryRedis.newRedisManager();
        redisManagers.add(redisManager);
        RedisCacheManager cacheManager = new RedisCacheManager();
        cacheManager.setRedisManager(redisManager);
        return cacheManager;
    }

    private static PrincipalCollection principals(Object principal) {
        return new SimplePrincipalCollection(principal, "realm");
    }

    private static AuthorizationInfo authorizationInfo(String role) {
        return new SimpleAuthorizationInfo(Set.of(role));
    }

    public static class User {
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
