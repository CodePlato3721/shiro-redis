package org.crazycake.shiro;

import org.apache.shiro.authz.AuthorizationInfo;
import org.apache.shiro.session.Session;
import org.apache.shiro.subject.PrincipalCollection;
import org.apache.shiro.subject.support.DefaultSubjectContext;
import org.crazycake.shiro.serializer.ObjectSerializer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.util.Set;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;

/**
 * Sessions and authorization info written to Redis by shiro-redis 3.x (shiro 1.x) must still be readable after
 * upgrading, otherwise every logged-in user is logged out during a rolling upgrade.
 * The fixtures were serialized with shiro-core 1.13.0, see src/test/resources/legacy/GenerateLegacyData.java.txt.
 */
public class LegacyDataCompatibilityTest {

    private final ObjectSerializer serializer = new ObjectSerializer();

    @Test
    public void readsSessionWrittenByShiro1() throws Exception {
        Session session = (Session) serializer.deserialize(fixture("shiro-1.13-session.bin"));

        assertThat(session.getId(), is("legacy-session-1"));
        assertThat(session.getTimeout(), is(1_800_000L));
        assertThat(session.getHost(), is("127.0.0.1"));
        assertThat(session.getAttribute("cart"), is("3 items"));
        assertThat(session.getAttribute(DefaultSubjectContext.AUTHENTICATED_SESSION_KEY), is(Boolean.TRUE));
        PrincipalCollection principals = (PrincipalCollection) session.getAttribute(DefaultSubjectContext.PRINCIPALS_SESSION_KEY);
        assertThat(principals.getPrimaryPrincipal(), is("alice"));
        assertThat(principals.getRealmNames(), is(Set.of("legacyRealm")));
    }

    @Test
    public void readsAuthorizationInfoWrittenByShiro1() throws Exception {
        AuthorizationInfo info = (AuthorizationInfo) serializer.deserialize(fixture("shiro-1.13-authorization-info.bin"));

        assertThat(info.getRoles(), is(Set.of("admin")));
        assertThat(info.getStringPermissions(), is(Set.of("user:read")));
    }

    private static byte[] fixture(String name) throws IOException {
        try (InputStream in = LegacyDataCompatibilityTest.class.getResourceAsStream("/legacy/" + name)) {
            return in.readAllBytes();
        }
    }
}
