shiro-redis: Redis-backed `CacheManager` and `SessionDAO` for Apache Shiro, published to Maven Central as `org.crazycake:shiro-redis`.

## Architecture
- Shiro integration: `RedisCacheManager` → `RedisCache`, and `RedisSessionDAO`; both talk to Redis only through `IRedisManager`.
- `IRedisManager` implementations, all on Lettuce: `RedisManager`, `RedisSentinelManager` (share `AbstractLettuceRedisManager`), `RedisClusterManager`.
- Manager class and property names are kept from the old Jedis era so existing shiro.ini files still load (`IniConfigTest`).
- Keys/values are serialized via `RedisSerializer` (`StringSerializer`, `ObjectSerializer`).
- `RedisSessionDAO` keeps a short-lived in-memory session cache via `CacheStrategy` (`MapCacheStrategy` default, `CaffeineCacheStrategy` optional).

## Tech Stack
- Java 17, Maven
- shiro-core 2.x (provided); Lettuce 7; Caffeine 3 (optional)
- JUnit 6, Mockito, Hamcrest, Datafaker; jedis-mock as in-memory redis server in unit tests

## Commands
- Build + unit tests: `mvn clean install`
- Sentinel integration test (needs a running sentinel, see `.github/workflows/ci.yml`): `mvn test -Dtest=RedisSentinelManagerIT -Dsentinel.host=127.0.0.1:26379`
- Release (Sonatype Central Portal, server id `central`): `mvn deploy -Drelease=true`

## Conventions
- Checkstyle (`checkstyle.xml`) runs at `validate` and fails the build on violations.

## Boundaries
- `src/integration-test/` — needs a live Redis; not wired into the Maven build.

## Domain Doc Map
| Mentions | Read |
|---|---|
| configuration, shiro.ini, Spring, Spring Boot | docs/README.md |
