#!/usr/bin/env sh
# Rough load benchmark: this starter's production jar against a plain Spring Boot app with the same
# stack (bench/baseline). Needs only a JDK; PostgreSQL is embedded. Takes about three minutes.
# Tune with -Dbench.threads=16 -Dbench.cpus=4 -Dbench.seconds=10 -Dbench.warmup=5, e.g. bench/run.sh -Dbench.cpus=4
set -e
cd "$(dirname "$0")/.."
./mvnw -q -B package -DskipTests -Dspotless.check.skip=true
./mvnw -q -B -f bench/baseline/pom.xml package
./mvnw -q -B spring-boot:test-run -Dspotless.check.skip=true \
  -Dspring-boot.run.main-class=com.example.app.Benchmark \
  -Dspring-boot.run.optimizedLaunch=false \
  -Dspring-boot.run.jvmArguments="$*"
