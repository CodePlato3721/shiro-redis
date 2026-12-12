package org.crazycake.shiro;

import org.apache.shiro.session.Session;
import org.apache.shiro.session.UnknownSessionException;
import org.apache.shiro.session.mgt.eis.AbstractSessionDAO;
import org.crazycake.shiro.exception.SerializationException;
import org.crazycake.shiro.serializer.ObjectSerializer;
import org.crazycake.shiro.serializer.RedisSerializer;
import org.crazycake.shiro.serializer.StringSerializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.Serializable;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

/**
 * Used for setting/getting authentication information from Redis
 */
public class RedisSessionDAO extends AbstractSessionDAO {

	private static final Logger LOGGER = LoggerFactory.getLogger(RedisSessionDAO.class);

	private static final String DEFAULT_SESSION_KEY_PREFIX = "shiro:session:";
	private String keyPrefix = DEFAULT_SESSION_KEY_PREFIX;

	/**
	 * expire time in seconds.
	 * NOTE: Please make sure expire is longer than session.getTimeout(),
	 * otherwise you might need the issue that session in Redis got erased when the Session is still available
	 * <p>
	 * DEFAULT_EXPIRE: use the timeout of session instead of setting it by yourself
	 * NO_EXPIRE: never expire
	 */
	private static final int DEFAULT_EXPIRE = -2;
	private static final int NO_EXPIRE = -1;
	private int expire = DEFAULT_EXPIRE;

	private static final int MILLISECONDS_IN_A_SECOND = 1000;

	/**
	 * redisManager used for communicate with Redis
	 */
	private IRedisManager redisManager;

	/**
	 * Serializer of key
	 */
	private RedisSerializer keySerializer = new StringSerializer();

	/**
	 * Serializer of value
	 */
	private RedisSerializer valueSerializer = new ObjectSerializer();

	/**
	 * save/update session
	 * @param session
	 * @throws UnknownSessionException
	 */
	@Override
	public void update(Session session) throws UnknownSessionException {
		this.saveSession(session);
	}

	private void saveSession(Session session) throws UnknownSessionException {
		if (session == null || session.getId() == null) {
			LOGGER.error("session or session id is null");
			throw new UnknownSessionException("session or session id is null");
		}
		byte[] key;
		byte[] value;
		try {
			key = keySerializer.serialize(getRedisSessionKey(session.getId()));
			value = valueSerializer.serialize(session);
		} catch (SerializationException e) {
			LOGGER.error("serialize session error. session id=" + session.getId());
			throw new UnknownSessionException(e);
		}
		if (expire == DEFAULT_EXPIRE) {
			redisManager.set(key, value, (int) (session.getTimeout() / MILLISECONDS_IN_A_SECOND));
			return;
		}
		if (expire != NO_EXPIRE && expire * MILLISECONDS_IN_A_SECOND < session.getTimeout()) {
			LOGGER.warn("Redis session expire time: "
						+ (expire * MILLISECONDS_IN_A_SECOND)
						+ " is less than Session timeout: "
						+ session.getTimeout()
						+ " . It may cause some problems.");
		}
		redisManager.set(key, value, expire);
	}

	/**
	 * delete session
	 * @param session
	 */
	@Override
	public void delete(Session session) {
		if (session == null || session.getId() == null) {
			LOGGER.error("session or session id is null");
			return;
		}
		try {
			redisManager.del(keySerializer.serialize(getRedisSessionKey(session.getId())));
		} catch (SerializationException e) {
			LOGGER.error("delete session error. session id=" + session.getId());
		}
	}

	/**
	 * get all active sessions
	 * @return
	 */
	@Override
	public Collection<Session> getActiveSessions() {
		Set<Session> sessions = new HashSet<Session>();
		try {
			Set<byte[]> keys = redisManager.keys(keySerializer.serialize(this.keyPrefix + "*"));
			if (keys != null && keys.size() > 0) {
				for (byte[] key:keys) {
                    Object deserialize = valueSerializer.deserialize(redisManager.get(key));
                    if (deserialize == null) {
                        continue;
                    }
                    sessions.add((Session) deserialize);
				}
			}
		} catch (SerializationException e) {
			LOGGER.error("get active sessions error.");
		}
		return sessions;
	}

	@Override
	protected Serializable doCreate(Session session) {
		if (session == null) {
			LOGGER.error("session is null");
			throw new UnknownSessionException("session is null");
		}
		Serializable sessionId = this.generateSessionId(session);
        this.assignSessionId(session, sessionId);
        this.saveSession(session);
		return sessionId;
	}

	@Override
	protected Session doReadSession(Serializable sessionId) {
		if (sessionId == null) {
			LOGGER.warn("session id is null");
			return null;
		}
		Session session = null;
		try {
			String sessionRedisKey = getRedisSessionKey(sessionId);
			LOGGER.debug("read session: " + sessionRedisKey + " from Redis");
			session = (Session) valueSerializer.deserialize(redisManager.get(keySerializer.serialize(sessionRedisKey)));
		} catch (SerializationException e) {
			LOGGER.error("read session error. sessionId: " + sessionId);
		}
		return session;
	}

	private String getRedisSessionKey(Serializable sessionId) {
		return this.keyPrefix + sessionId;
	}

	public IRedisManager getRedisManager() {
		return redisManager;
	}

	public void setRedisManager(IRedisManager redisManager) {
		this.redisManager = redisManager;
	}

	public String getKeyPrefix() {
		return keyPrefix;
	}

	public void setKeyPrefix(String keyPrefix) {
		this.keyPrefix = keyPrefix;
	}

	public RedisSerializer getKeySerializer() {
		return keySerializer;
	}

	public void setKeySerializer(RedisSerializer keySerializer) {
		this.keySerializer = keySerializer;
	}

	public RedisSerializer getValueSerializer() {
		return valueSerializer;
	}

	public void setValueSerializer(RedisSerializer valueSerializer) {
		this.valueSerializer = valueSerializer;
	}

	/**
	 * @return 0, use RedisWebSessionManager to read sessions once per request
	 * @deprecated kept so that existing configurations still load
	 */
	@Deprecated
	public long getSessionInMemoryTimeout() {
		return 0;
	}

	/**
	 * Ignored, use RedisWebSessionManager to read sessions once per request.
	 * @param sessionInMemoryTimeout ignored
	 * @deprecated kept so that existing configurations still load
	 */
	@Deprecated
	public void setSessionInMemoryTimeout(long sessionInMemoryTimeout) {
		LOGGER.warn("sessionInMemoryTimeout is ignored: use RedisWebSessionManager to read sessions once per request");
	}

	public int getExpire() {
		return expire;
	}

	public void setExpire(int expire) {
		this.expire = expire;
	}

	/**
	 * @return false, use RedisWebSessionManager to read sessions once per request
	 * @deprecated kept so that existing configurations still load
	 */
	@Deprecated
	public boolean getSessionInMemoryEnabled() {
		return false;
	}

	/**
	 * Ignored, use RedisWebSessionManager to read sessions once per request.
	 * @param sessionInMemoryEnabled ignored
	 * @deprecated kept so that existing configurations still load
	 */
	@Deprecated
	public void setSessionInMemoryEnabled(boolean sessionInMemoryEnabled) {
		LOGGER.warn("sessionInMemoryEnabled is ignored: use RedisWebSessionManager to read sessions once per request");
	}
}
