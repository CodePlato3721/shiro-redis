package org.crazycake.shiro.integration.fixture;

import net.datafaker.Faker;
import org.apache.shiro.session.Session;
import org.apache.shiro.subject.PrincipalCollection;
import org.apache.shiro.subject.SimplePrincipalCollection;
import org.crazycake.shiro.RedisCache;
import org.crazycake.shiro.RedisManager;
import org.crazycake.shiro.RedisSessionDAO;
import org.crazycake.shiro.exception.SerializationException;
import org.crazycake.shiro.integration.fixture.model.FakeAuth;
import org.crazycake.shiro.integration.fixture.model.FakeSession;
import org.crazycake.shiro.integration.fixture.model.UserInfo;
import org.crazycake.shiro.serializer.RedisSerializer;
import io.lettuce.core.RedisClient;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.codec.ByteArrayCodec;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashSet;
import java.util.Properties;
import java.util.Set;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.CoreMatchers.notNullValue;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.core.StringContains.containsString;

public class TestFixture {

    private static Properties properties = loadProperties("shiro-standalone.ini");
    private static Faker faker = new Faker();

    //  /$$       /$$                       /$$
    // | $$      | $$                      | $$
    // | $$$$$$$ | $$  /$$$$$$   /$$$$$$$ /$$$$$$
    // | $$__  $$| $$ |____  $$ /$$_____/|_  $$_/
    // | $$  \ $$| $$  /$$$$$$$|  $$$$$$   | $$
    // | $$  | $$| $$ /$$__  $$ \____  $$  | $$ /$$
    // | $$$$$$$/| $$|  $$$$$$$ /$$$$$$$/  |  $$$$/
    // |_______/ |__/ \_______/|_______/    \___/


    public static void blastRedis() {
        RedisClient client = doGetRedisClient();
        try (StatefulRedisConnection<String, String> connection = client.connect()) {
            connection.sync().flushall();
        } finally {
            client.shutdown();
        }
    }

    //                                /$$$$$$   /$$$$$$          /$$       /$$
    //                               /$$__  $$ /$$__  $$        | $$      | $$
    //  /$$$$$$$  /$$$$$$$  /$$$$$$ | $$  \__/| $$  \__//$$$$$$ | $$  /$$$$$$$
    // /$$_____/ /$$_____/ |____  $$| $$$$    | $$$$   /$$__  $$| $$ /$$__  $$
    //|  $$$$$$ | $$        /$$$$$$$| $$_/    | $$_/  | $$  \ $$| $$| $$  | $$
    // \____  $$| $$       /$$__  $$| $$      | $$    | $$  | $$| $$| $$  | $$
    // /$$$$$$$/|  $$$$$$$|  $$$$$$$| $$      | $$    |  $$$$$$/| $$|  $$$$$$$
    //|_______/  \_______/ \_______/|__/      |__/     \______/ |__/ \_______/

    public static <K, V> RedisCache scaffoldRedisCache(RedisManager redisManager, RedisSerializer<K> keySerializer, RedisSerializer<V> valueSerializer, String prefix, int expire, String principalIdFieldName) {
        return new RedisCache<K, V>(redisManager, keySerializer, valueSerializer, prefix, expire, principalIdFieldName);
    }

    public static RedisSessionDAO scaffoldRedisSessionDAO(RedisManager redisManager, String prefix) {
        RedisSessionDAO redisSessionDAO = new RedisSessionDAO();
        redisSessionDAO.setRedisManager(redisManager);
        redisSessionDAO.setKeyPrefix(prefix);
        redisSessionDAO.setExpire(Integer.parseInt(properties.getProperty("redisSessionDAO.expire")));
        return redisSessionDAO;
    }

    public static String scaffoldPrefix() {
        return faker.university().name().replace(" ", "_") + ":";
    }

    public static RedisManager scaffoldStandaloneRedisManager() {
        RedisManager redisManager = new RedisManager();
        redisManager.setHost(properties.getProperty("redisManager.host"));
        return redisManager;
    }

    public static UserInfo scaffoldUser() {
        UserInfo user = new UserInfo();
        user.setId(faker.number().randomDigitNotZero());
        user.setUsername(faker.credentials().username());
        user.setAge(faker.number().numberBetween(18, 60));
        user.setRole(faker.number().randomDigitNotZero());
        return user;
    }

    public static FakeSession scaffoldSession() {
        return new FakeSession(faker.number().randomDigitNotZero(), faker.credentials().username());
    }

    public static FakeSession scaffoldEmptySession() {
        return new FakeSession();
    }

    public static String scaffoldUsername() {
        return faker.credentials().username();
    }

    public static PrincipalCollection scaffoldAuthKey(UserInfo user) {
        SimplePrincipalCollection key = new SimplePrincipalCollection();
        key.add(user, faker.beer().name());
        return key;
    }

    public static Set scaffoldKeys(Object... users) {
        Set keys = new HashSet();
        for (Object user : users) {
            keys.add(user);
        }
        return keys;
    }

    //                         /$$     /$$
    //                        | $$    |__/
    //    /$$$$$$   /$$$$$$$ /$$$$$$   /$$  /$$$$$$  /$$$$$$$   /$$$$$$$
    //   |____  $$ /$$_____/|_  $$_/  | $$ /$$__  $$| $$__  $$ /$$_____/
    //    /$$$$$$$| $$        | $$    | $$| $$  \ $$| $$  \ $$|  $$$$$$
    //   /$$__  $$| $$        | $$ /$$| $$| $$  | $$| $$  | $$ \____  $$
    //  |  $$$$$$$|  $$$$$$$  |  $$$$/| $$|  $$$$$$/| $$  | $$ /$$$$$$$/
    //   \_______/ \_______/   \___/  |__/ \______/ |__/  |__/|_______/

    public static void doPutAuth(RedisCache redisCache, PrincipalCollection user) {
        if (user == null) {
            redisCache.put(null, null);
            return;
        }
        redisCache.put(user, turnUserToFakeAuth((UserInfo)user.getPrimaryPrincipal()));
    }

    public static void doRemoveAuth(RedisCache redisCache, PrincipalCollection user) {
        redisCache.remove(user);
    }

    public static void doClearAuth(RedisCache redisCache) {
        redisCache.clear();
    }

    public static Set doKeysAuth(RedisCache redisCache) {
        return redisCache.keys();
    }

    public static void doSetSessionDAOExpire(RedisSessionDAO redisSessionDAO, int expire) {
        redisSessionDAO.setExpire(expire);
    }

    public static void doChangeSessionName(FakeSession session, String name) {
        session.setName(name);
    }

    private static RedisClient doGetRedisClient() {
        return RedisClient.create("redis://" + properties.getProperty("redisManager.host"));
    }

    //                                                      /$$
    //                                                     | $$
    //    /$$$$$$   /$$$$$$$ /$$$$$$$  /$$$$$$   /$$$$$$  /$$$$$$
    //   |____  $$ /$$_____//$$_____/ /$$__  $$ /$$__  $$|_  $$_/
    //    /$$$$$$$|  $$$$$$|  $$$$$$ | $$$$$$$$| $$  \__/  | $$
    //   /$$__  $$ \____  $$\____  $$| $$_____/| $$        | $$ /$$
    //  |  $$$$$$$ /$$$$$$$//$$$$$$$/|  $$$$$$$| $$        |  $$$$/
    //   \_______/|_______/|_______/  \_______/|__/         \___/

    public static void assertRedisEmpty() {
        RedisClient client = doGetRedisClient();
        try (StatefulRedisConnection<String, String> connection = client.connect()) {
            assertThat("Redis should be empty", connection.sync().dbsize(), is(0L));
        } finally {
            client.shutdown();
        }
    }

    public static void assertKeysEquals(Set actualKeys, Set expectKeys) {
        assertEquals(expectKeys, actualKeys);
    }

    public static void assertAuthEquals(FakeAuth actualAuth, FakeAuth expectAuth) {
        assertThat(actualAuth.getId(), is(expectAuth.getId()));
        assertThat(actualAuth.getRole(), is(expectAuth.getRole()));
    }

    public static void assertPrincipalInstanceException(Exception e) {
        assertThat(e, is(notNullValue()));
        assertThat(e.getMessage(), containsString("must has getter for field: " + properties.getProperty("cacheManager.principalIdFieldName")));
    }

    public static void assertEquals(Object actual, Object expect) {
        assertThat(actual,is(expect));
    }

    public static void assertSessionEquals(Session actualSession, Session expectSession) {
        assertThat(actualSession.getId(), is(expectSession.getId()));
        assertThat(((FakeSession)actualSession).getName(), is(((FakeSession)expectSession).getName()));
    }

    //     /$$                                             /$$$$$$
    //    | $$                                            /$$__  $$
    //   /$$$$$$    /$$$$$$  /$$$$$$  /$$$$$$$   /$$$$$$$| $$  \__//$$$$$$   /$$$$$$
    //  |_  $$_/   /$$__  $$|____  $$| $$__  $$ /$$_____/| $$$$   /$$__  $$ /$$__  $$
    //    | $$    | $$  \__/ /$$$$$$$| $$  \ $$|  $$$$$$ | $$_/  | $$$$$$$$| $$  \__/
    //    | $$ /$$| $$      /$$__  $$| $$  | $$ \____  $$| $$    | $$_____/| $$
    //    |  $$$$/| $$     |  $$$$$$$| $$  | $$ /$$$$$$$/| $$    |  $$$$$$$| $$
    //     \___/  |__/      \_______/|__/  |__/|_______/ |__/     \_______/|__/
    //

    public static Set turnPrincipalCollectionToString(Set<PrincipalCollection> users, String prefix) {
        Set<String> keys = new HashSet<String>();
        for (PrincipalCollection user : users) {
            keys.add(prefix + ((UserInfo)user.getPrimaryPrincipal()).getId());
        }
        return keys;
    }

    public static FakeAuth turnUserToFakeAuth(UserInfo user) {
        FakeAuth auth = new FakeAuth();
        auth.setId(user.getId());
        auth.setRole(user.getRole());
        return auth;
    }

    //     /$$                         /$$
    //    | $$                        | $$
    //   /$$$$$$    /$$$$$$   /$$$$$$ | $$  /$$$$$$$
    //  |_  $$_/   /$$__  $$ /$$__  $$| $$ /$$_____/
    //    | $$    | $$  \ $$| $$  \ $$| $$|  $$$$$$
    //    | $$ /$$| $$  | $$| $$  | $$| $$ \____  $$
    //    |  $$$$/|  $$$$$$/|  $$$$$$/| $$ /$$$$$$$/
    //     \___/   \______/  \______/ |__/|_______/

    public static Properties loadProperties(String propFileName) {

        Properties props = new Properties();
        InputStream inputStream = TestFixture.class.getClassLoader()
                .getResourceAsStream(propFileName);

        if (inputStream != null) {
            try {
                props.load(inputStream);
            } catch (IOException e) {
                e.printStackTrace();
            }
        }

        return props;
    }

    public static Long getRedisTTL(String key, RedisSerializer keySerializer) {
        RedisClient client = doGetRedisClient();
        Long ttl = 0L;
        try (StatefulRedisConnection<byte[], byte[]> connection = client.connect(ByteArrayCodec.INSTANCE)) {
            ttl = connection.sync().ttl(keySerializer.serialize(key));
        } catch (SerializationException e) {
            e.printStackTrace();
        } finally {
            client.shutdown();
        }
        return ttl;
    }

}
