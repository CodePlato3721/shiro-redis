shiro-redis: Redis-backed `CacheManager` and `SessionDAO` for Apache Shiro, published to Maven Central as `org.crazycake:shiro-redis`.

## Architecture
- Shiro integration: `RedisCacheManager` → `RedisCache`, and `RedisSessionDAO`; both talk to Redis only through `IRedisManager`.
- `IRedisManager` implementations, all on Lettuce: `RedisManager`, `RedisSentinelManager` (share `AbstractLettuceRedisManager`), `RedisClusterManager`.
- Manager class and property names are kept from the old Jedis era so existing shiro.ini files still load (`IniConfigTest`).
- Keys/values are serialized via `RedisSerializer` (`StringSerializer`, `ObjectSerializer`).
- `RedisWebSessionManager` caches sessions in a request attribute so each request reads a session from Redis once; `RedisSessionDAO` itself doesn't cache. On master it uses jakarta servlet types via shiro's `WebUtils`; on 5.x it must not reference servlet types (reflection via `ServletRequests`) so one jar serves javax and jakarta shiro-web.

## Branches
- `master`: 6.x, shiro 3 (jakarta only). `5.x`: 5.x, shiro 2, bug and security fixes only, and it still supports javax (checked by `.github/scripts/javax-check.sh` there).
- Fixes for both lines land on master first, then `git cherry-pick -x` onto a branch off `5.x` with a PR against `5.x`. The two branches are never merged into each other.

## Tech Stack
- Java 17, Maven
- shiro-core and shiro-web 3.x (provided); Lettuce 7
- JUnit 6, Hamcrest; jedis-mock as in-memory redis server in unit tests; JaCoCo report in `target/site/jacoco`

## Commands
- Build + unit tests: `mvn clean install`
- Integration tests against real deployments (started in `.github/workflows/ci.yml`); each `*IT` is skipped unless its host is given:
  `mvn verify -DskipUTs -Dredis.host=127.0.0.1:6381 -Dsentinel.host=127.0.0.1:26379 -Dcluster.host=127.0.0.1:7000,127.0.0.1:7001,127.0.0.1:7002`
- Release (Sonatype Central Portal, server id `central`): `mvn deploy -Drelease=true`

## Conventions
- Checkstyle (`checkstyle.xml`) runs at `validate` and fails the build on violations.
- Tests are Chicago style: real collaborators and a real (in-memory) redis, assertions on stored state. Don't mock our own classes.
- `RedisManagerContract` holds the `IRedisManager` scenarios; each deployment (`RedisManagerTest`, `*IT`) extends it.

## Boundaries
- `src/test/resources/legacy/` — sessions serialized by shiro 1.13; regenerate only with `GenerateLegacyData.java.txt` against shiro 1.x.

## Domain Doc Map
| Mentions | Read |
|---|---|
| configuration, shiro.ini, Spring, Spring Boot | docs/README.md |
