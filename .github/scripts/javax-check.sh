#!/usr/bin/env bash
# Runs RedisWebSessionManagerTest against the javax flavor of shiro-web, using the shiro-redis jar installed by
# `mvn install`. The main build uses jakarta. javax needs Spring 5 mocks, and Spring 5 is end of life, so they're
# kept out of pom.xml and only used in this throwaway project.
set -euo pipefail

version=$(mvn -q help:evaluate -Dexpression=project.version -DforceStdout)
work=$(mktemp -d)
tests="$work/src/test/java/org/crazycake/shiro"
mkdir -p "$tests"
cp src/test/java/org/crazycake/shiro/InMemoryRedis.java "$tests/"
sed 's/jakarta\.servlet/javax.servlet/g' src/test/java/org/crazycake/shiro/RedisWebSessionManagerTest.java \
    > "$tests/RedisWebSessionManagerTest.java"

cat > "$work/pom.xml" <<EOF
<project xmlns="http://maven.apache.org/POM/4.0.0">
  <modelVersion>4.0.0</modelVersion>
  <groupId>org.crazycake</groupId>
  <artifactId>shiro-redis-javax-check</artifactId>
  <version>1</version>
  <properties>
    <maven.compiler.release>17</maven.compiler.release>
    <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
  </properties>
  <dependencies>
    <dependency><groupId>org.crazycake</groupId><artifactId>shiro-redis</artifactId><version>${version}</version></dependency>
    <dependency><groupId>org.apache.shiro</groupId><artifactId>shiro-core</artifactId><version>2.2.1</version></dependency>
    <dependency><groupId>org.apache.shiro</groupId><artifactId>shiro-web</artifactId><version>2.2.1</version></dependency>
    <dependency><groupId>javax.servlet</groupId><artifactId>javax.servlet-api</artifactId><version>4.0.1</version></dependency>
    <dependency><groupId>org.springframework</groupId><artifactId>spring-test</artifactId><version>5.3.39</version><scope>test</scope></dependency>
    <dependency><groupId>org.springframework</groupId><artifactId>spring-web</artifactId><version>5.3.39</version><scope>test</scope></dependency>
    <dependency><groupId>org.junit.jupiter</groupId><artifactId>junit-jupiter</artifactId><version>6.1.3</version><scope>test</scope></dependency>
    <dependency><groupId>org.hamcrest</groupId><artifactId>hamcrest</artifactId><version>3.0</version><scope>test</scope></dependency>
    <dependency><groupId>com.github.fppt</groupId><artifactId>jedis-mock</artifactId><version>1.1.22</version><scope>test</scope></dependency>
    <dependency><groupId>org.slf4j</groupId><artifactId>slf4j-simple</artifactId><version>2.0.20</version><scope>test</scope></dependency>
  </dependencies>
  <build>
    <plugins>
      <plugin><artifactId>maven-surefire-plugin</artifactId><version>3.6.1</version></plugin>
    </plugins>
  </build>
</project>
EOF

mvn -B -f "$work/pom.xml" test
