package org.crazycake.shiro;

import io.lettuce.core.api.sync.RedisCommands;
import org.apache.shiro.authc.AuthenticationInfo;
import org.apache.shiro.authc.AuthenticationToken;
import org.apache.shiro.authc.SimpleAuthenticationInfo;
import org.apache.shiro.authc.UsernamePasswordToken;
import org.apache.shiro.realm.AuthenticatingRealm;
import org.apache.shiro.session.Session;
import org.apache.shiro.subject.Subject;
import org.apache.shiro.web.mgt.DefaultWebSecurityManager;
import org.apache.shiro.web.subject.WebSubject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import jakarta.servlet.http.Cookie;
import java.io.IOException;
import java.io.InputStream;
import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

import static org.hamcrest.CoreMatchers.containsString;
import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.CoreMatchers.not;
import static org.hamcrest.MatcherAssert.assertThat;

/**
 * Requests go through Shiro the way ShiroFilter sends them: build the Subject from the servlet request,
 * touch the session, then run the request with the Subject bound to the thread.
 */
public class RedisWebSessionManagerTest {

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

    /**
     * Shiro reads the session over a dozen times per request, building the Subject included.
     */
    @Test
    public void eachRequestReadsTheSessionFromRedisOnce() {
        Instance app = new Instance();
        Serializable sessionId = app.request(null, alice -> {
            alice.login(new UsernamePasswordToken("alice", "secret"));
            return alice.getSession().getId();
        });
        assertThat(app.sessionReads, is(0));

        for (int i = 0; i < 2; i++) {
            app.sessionReads = 0;
            app.check(sessionId, alice -> {
                assertThat(alice.isAuthenticated(), is(true));
                assertThat(alice.getPrincipal(), is("alice"));
                alice.getSession().setAttribute("cart", "3 items");
                assertThat(alice.getSession().getAttribute("cart"), is("3 items"));
            });
            assertThat(app.sessionReads, is(1));
        }
    }

    /**
     * Nothing is kept between requests, however soon the next one comes on the same thread.
     */
    @Test
    public void nextRequestSeesChangesMadeByAnotherInstance() {
        Instance a = new Instance();
        Instance b = new Instance();
        Serializable sessionId = a.request(null, alice -> {
            alice.login(new UsernamePasswordToken("alice", "secret"));
            return alice.getSession().getId();
        });
        a.check(sessionId, alice -> alice.getSession().getAttribute("cart"));

        b.check(sessionId, alice -> alice.getSession().setAttribute("cart", "3 items"));

        a.check(sessionId, alice -> assertThat(alice.getSession().getAttribute("cart"), is("3 items")));
    }

    @Test
    public void logoutOnAnotherInstanceTakesEffectOnTheNextRequest() {
        Instance a = new Instance();
        Instance b = new Instance();
        Serializable sessionId = a.request(null, alice -> {
            alice.login(new UsernamePasswordToken("alice", "secret"));
            return alice.getSession().getId();
        });
        a.check(sessionId, alice -> assertThat(alice.isAuthenticated(), is(true)));

        b.check(sessionId, Subject::logout);

        a.check(sessionId, alice -> assertThat(alice.isAuthenticated(), is(false)));
    }

    @Test
    public void writesReachRedisBeforeTheRequestEnds() {
        Instance a = new Instance();
        Instance b = new Instance();
        Serializable sessionId = a.request(null, alice -> {
            alice.login(new UsernamePasswordToken("alice", "secret"));
            return alice.getSession().getId();
        });

        a.check(sessionId, alice -> {
            alice.getSession().setAttribute("cart", "3 items");
            b.check(sessionId, aliceOnB -> assertThat(aliceOnB.getSession().getAttribute("cart"), is("3 items")));
        });
    }

    @Test
    public void sessionIsGoneForTheRestOfTheRequestAfterLogout() {
        Instance app = new Instance();
        Serializable sessionId = app.request(null, alice -> {
            alice.login(new UsernamePasswordToken("alice", "secret"));
            return alice.getSession().getId();
        });

        app.check(sessionId, alice -> {
            alice.logout();
            assertThat(alice.isAuthenticated(), is(false));
            Session newSession = alice.getSession();
            assertThat(newSession.getId(), is(not(sessionId)));
        });
        assertThat(redis.exists("shiro:session:" + sessionId), is(0L));
    }

    /**
     * javax and jakarta shiro-web share class names but not servlet types, so referencing any servlet type
     * would tie these classes to one of them.
     */
    @Test
    public void doesNotReferenceServletTypes() throws IOException {
        for (Class<?> type : new Class<?>[] {RedisWebSessionManager.class, org.crazycake.shiro.common.ServletRequests.class}) {
            String classFile = readClassFile(type);
            assertThat(type.getName(), classFile, not(containsString("javax/servlet")));
            assertThat(type.getName(), classFile, not(containsString("jakarta/servlet")));
        }
    }

    private static String readClassFile(Class<?> type) throws IOException {
        try (InputStream in = type.getResourceAsStream(type.getSimpleName() + ".class")) {
            return new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
        }
    }

    private class Instance {
        private final DefaultWebSecurityManager securityManager;
        private int sessionReads;

        Instance() {
            RedisManager redisManager = InMemoryRedis.newRedisManager();
            redisManagers.add(redisManager);
            RedisSessionDAO sessionDAO = new RedisSessionDAO();
            sessionDAO.setRedisManager(new SessionReadCounter(redisManager));
            RedisWebSessionManager sessionManager = new RedisWebSessionManager();
            sessionManager.setSessionDAO(sessionDAO);
            sessionManager.setSessionValidationSchedulerEnabled(false);

            AuthenticatingRealm realm = new AuthenticatingRealm() {
                @Override
                protected AuthenticationInfo doGetAuthenticationInfo(AuthenticationToken token) {
                    return new SimpleAuthenticationInfo(token.getPrincipal(), "secret", "realm");
                }
            };
            securityManager = new DefaultWebSecurityManager(realm);
            securityManager.setSessionManager(sessionManager);
        }

        <T> T request(Serializable sessionId, Function<Subject, T> handler) {
            MockHttpServletRequest request = new MockHttpServletRequest();
            if (sessionId != null) {
                request.setCookies(new Cookie("JSESSIONID", sessionId.toString()));
            }
            Subject subject = new WebSubject.Builder(securityManager, request, new MockHttpServletResponse()).buildWebSubject();
            return subject.execute(() -> {
                Session session = subject.getSession(false);
                if (session != null) {
                    session.touch();
                }
                return handler.apply(subject);
            });
        }

        void check(Serializable sessionId, Consumer<Subject> handler) {
            request(sessionId, subject -> {
                handler.accept(subject);
                return null;
            });
        }

        /**
         * Counts session reads that reach Redis.
         */
        private class SessionReadCounter implements IRedisManager {
            private final IRedisManager redisManager;

            SessionReadCounter(IRedisManager redisManager) {
                this.redisManager = redisManager;
            }

            @Override
            public byte[] get(byte[] key) {
                sessionReads++;
                return redisManager.get(key);
            }

            @Override
            public byte[] set(byte[] key, byte[] value, int expire) {
                return redisManager.set(key, value, expire);
            }

            @Override
            public void del(byte[] key) {
                redisManager.del(key);
            }

            @Override
            public Long dbSize(byte[] pattern) {
                return redisManager.dbSize(pattern);
            }

            @Override
            public Set<byte[]> keys(byte[] pattern) {
                return redisManager.keys(pattern);
            }
        }
    }
}
