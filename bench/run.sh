#!/usr/bin/env sh
# Rough load benchmark: this starter's production jar against a plain Spring Boot app with the same
# stack (bench/baseline). Needs only a JDK; PostgreSQL is embedded. Takes about seven minutes.
# Options go to bench/Benchmark.java, e.g. bench/run.sh -Dbench.rounds=1 -Dbench.cpus=4 -Dbench.threads=16
set -e
cd "$(dirname "$0")/.."
./mvnw -q -B package -DskipTests -Dspotless.check.skip=true
./mvnw -q -B -f bench/baseline/pom.xml package
./mvnw -q -B dependency:build-classpath -Dmdep.includeScope=test -Dmdep.outputFile=target/bench.classpath
# Run as a single source file on the test classpath (embedded PostgreSQL, Nimbus), outside src/test,
# so spring-boot:test-run still finds exactly one main class.
exec java "$@" -cp "$(cat target/bench.classpath)" bench/Benchmark.java
