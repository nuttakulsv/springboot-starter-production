#!/usr/bin/env bash
# Runs the auth flow against a local server: ./mvnw spring-boot:test-run, then ./examples/walkthrough.sh
# Needs curl and jq.
set -euo pipefail

BASE=${BASE:-http://localhost:8080}
EMAIL=${EMAIL:-somchai+$RANDOM@example.com}
json=(-H 'content-type: application/json')

step() { printf '\n$ %s\n' "$1"; }

step "POST /v1/auth/register"
curl -s "${json[@]}" "$BASE/v1/auth/register" \
  -d "{\"email\":\"$EMAIL\",\"password\":\"correct-horse-battery\",\"name\":\"Somchai\"}" | jq -c '{tokenType, expiresIn}'

step "POST /v1/auth/login"
login=$(curl -s "${json[@]}" "$BASE/v1/auth/login" \
  -d "{\"email\":\"$EMAIL\",\"password\":\"correct-horse-battery\"}")
access=$(jq -r .accessToken <<<"$login")
refresh=$(jq -r .refreshToken <<<"$login")
jq -c '{tokenType, expiresIn, refreshToken: (.refreshToken[0:8] + "...")}' <<<"$login"

step "GET /v1/users/me"
curl -s "$BASE/v1/users/me" -H "authorization: Bearer $access" | jq -c .

step "POST /v1/auth/refresh (rotates the refresh token)"
rotated=$(curl -s "${json[@]}" "$BASE/v1/auth/refresh" -d "{\"refreshToken\":\"$refresh\"}")
jq -c '{refreshToken: (.refreshToken[0:8] + "...")}' <<<"$rotated"

step "POST /v1/auth/refresh with the OLD token (reuse)"
curl -s "${json[@]}" "$BASE/v1/auth/refresh" -d "{\"refreshToken\":\"$refresh\"}" | jq .

step "POST /v1/auth/refresh with the NEW token (family already revoked)"
curl -s "${json[@]}" "$BASE/v1/auth/refresh" \
  -d "{\"refreshToken\":\"$(jq -r .refreshToken <<<"$rotated")\"}" | jq -c '{status, errorCode}'
