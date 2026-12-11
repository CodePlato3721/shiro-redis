package org.crazycake.shiro;

import org.apache.shiro.session.Session;
import org.apache.shiro.session.mgt.SessionContext;
import org.apache.shiro.session.mgt.SessionKey;
import org.apache.shiro.web.session.mgt.DefaultWebSessionManager;
import org.crazycake.shiro.common.ServletRequests;

import java.io.Serializable;
import java.util.HashMap;
import java.util.Map;

/**
 * Web session manager that reads each session from Redis at most once per request.
 * <p>
 * Shiro reads the session from the SessionDAO on every call to a Session method: building the Subject alone
 * reads it several times, and a request typically does it over a dozen times. This keeps the sessions read or
 * created during a request in an attribute of that request, so they're gone when the request ends.
 * Writes still go to Redis right away.
 * <p>
 * Works with both the javax and the jakarta flavor of shiro-web.
 */
public class RedisWebSessionManager extends DefaultWebSessionManager {

    private static final String SESSIONS_IN_REQUEST = RedisWebSessionManager.class.getName() + ".SESSIONS_IN_REQUEST";

    @Override
    protected Session retrieveSession(SessionKey sessionKey) {
        Object request = ServletRequests.getServletRequest(sessionKey);
        Serializable sessionId = getSessionId(sessionKey);
        if (request == null || sessionId == null) {
            return super.retrieveSession(sessionKey);
        }
        Map<Serializable, Session> sessions = sessionsInRequest(request);
        Session session = sessions.get(sessionId);
        if (session == null) {
            session = super.retrieveSession(sessionKey);
            sessions.put(sessionId, session);
        }
        return session;
    }

    @Override
    protected void onStart(Session session, SessionContext context) {
        super.onStart(session, context);
        Object request = ServletRequests.getServletRequest(context);
        if (request != null) {
            sessionsInRequest(request).put(session.getId(), session);
        }
    }

    @Override
    protected void onStop(Session session, SessionKey key) {
        super.onStop(session, key);
        Object request = ServletRequests.getServletRequest(key);
        if (request != null) {
            sessionsInRequest(request).remove(session.getId());
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<Serializable, Session> sessionsInRequest(Object request) {
        Map<Serializable, Session> sessions = (Map<Serializable, Session>) ServletRequests.getAttribute(request, SESSIONS_IN_REQUEST);
        if (sessions == null) {
            sessions = new HashMap<>();
            ServletRequests.setAttribute(request, SESSIONS_IN_REQUEST, sessions);
        }
        return sessions;
    }
}
