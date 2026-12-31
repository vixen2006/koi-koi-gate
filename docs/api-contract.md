# Koi-Koi Gate API Contract

## Challenge response

When a protected browser request is suspicious, the gateway returns `429 Too Many Requests`.

```http
HTTP/1.1 429 Too Many Requests
X-KoiKoi-Challenge: 42a6b5d2-2d8e-4e77-9bf5-4f36f6e8c122
Content-Type: application/json

{
  "challengeId": "42a6b5d2-2d8e-4e77-9bf5-4f36f6e8c122",
  "botScore": 0.74,
  "reasons": ["Short request gaps", "Low path diversity", "Repeated timing pattern"],
  "game": "/_koi/"
}
```

The challenge ID is opaque and should not be accepted outside the gateway. The response must not include the target, answer, random seed, card positions, or solution coordinates.
When the caller has no session, the gateway also sets an `HttpOnly` `KOI_SESSION` cookie so the challenge can be completed by the same session.

## Get challenge state

`GET /_koi/challenges/{id}`

```json
{
  "id": "42a6b5d2-2d8e-4e77-9bf5-4f36f6e8c122",
  "status": "ACTIVE",
  "round": 1,
  "roundCount": 3,
  "expiresAt": "2026-12-30T15:04:15Z",
  "seed": 814329,
  "roundStartedAt": "2026-12-30T15:04:00Z",
  "attemptsUsed": 0
}
```

The state returned to the browser may contain presentation inputs, but never the answer, client-binding hash, or replay result. State reads and solve requests are bound to the original client IP and session; a mismatch returns `404 Not Found`.

### Errors

- `404 Not Found`: unknown challenge ID
- `410 Gone`: expired or already used
- `429 Too Many Requests`: attempt limit exceeded

## Solve challenge

`POST /_koi/challenges/{id}/solve`

Raw pointer events are submitted as an array:

```json
{
  "round": 1,
  "pointerType": "mouse",
  "events": [
    {"t": 0, "x": 120, "y": 248, "type": "pointerdown", "pointerType": "mouse"},
    {"t": 180, "x": 176, "y": 250, "type": "pointermove", "pointerType": "mouse"},
    {"t": 360, "x": 232, "y": 251, "type": "pointerup", "pointerType": "mouse"}
  ]
}
```

Time `t` is relative to the start of the round in milliseconds. The server must replay the events against server-owned game state and must not trust a client success claim.

Successful response:

```json
{
  "solved": true,
  "complete": false,
  "round": 1,
  "roundsRemaining": 2,
  "attemptsRemaining": 3,
  "roundStartedAt": "2026-12-30T15:04:02Z"
}
```

An incorrect but valid replay returns `200` with `solved: false` and the reduced `attemptsRemaining`. Each round allows three attempts; exhausting them returns `429` and marks the challenge used.

Final successful response:

```json
{
  "solved": true,
  "complete": true,
  "round": 3,
  "roundsRemaining": 0,
  "attemptsRemaining": 0,
  "roundStartedAt": "2026-12-30T15:04:02Z",
  "botScore": 0.74,
  "reasons": ["Short request gaps", "Low path diversity"],
  "token": "<signed-JWT>",
  "expiresIn": 600
}
```

The final response issues an HS256 JWT after the gateway verifies every round. The token is bound to the challenge's client IP and session, expires after the configured TTL (600 seconds by default), and can be consumed for one protected API request only. A server-issued `KOI_SESSION` cookie is `HttpOnly` and is required to load and solve a challenge when the client did not supply `X-KoiKoi-Session`.
The browser game stores the returned token in tab-scoped `sessionStorage` as `koikoiPassToken` for the host application to attach to its next protected request.

Send the token to a protected API request as:

```http
X-KoiKoi-Token: <JWT>
```

Tokens with an invalid signature, expired tokens, tokens bound to a different IP or session, and reused tokens are rejected with `401 Unauthorized`. The decision still runs through traffic recording; a valid single-use token lets that request pass without another challenge. ML scoring is added by a later stage.

## High-risk traffic enforcement

For protected `/api/v1` requests without a valid pass token, a `BLOCK` verdict returns `403 Forbidden` with `{"error":"traffic_blocked"}`. A `THROTTLE` verdict returns `429 Too Many Requests`, `Retry-After: 1`, and `{"error":"traffic_throttled"}`. Both responses are marked `Cache-Control: no-store`. A valid pass token is consumed before verdict enforcement and allows that one request through.

## API keys

Send an API key in the `X-API-Key` header. Configure allowed keys by setting `KOIKOI_API_KEY_SHA256` to one or more comma-separated, 64-character SHA-256 hex digests; the raw keys are not configured or stored by the gateway. Only valid keys bypass a game challenge. Each valid key has its own Redis-backed fixed-window limit, defaulting to 60 protected requests per 60 seconds. Configure the limit with `KOIKOI_API_KEY_MAX_REQUESTS` and `KOIKOI_API_KEY_WINDOW_SECONDS`. Requests over the limit return `429 Too Many Requests`, `Retry-After` (seconds until the fixed window resets), and `{"error":"api_key_rate_limit_exceeded"}`. The IP-based `BLOCK` and `THROTTLE` verdicts still apply. Missing or invalid keys follow the normal escalation policy.

## Bot score

`botScore` is a number from `0.0` to `1.0`. Higher values indicate more bot-like behavior. It is used consistently by the gateway, verifier, rule model, replay detector, logs, and dashboard.

## Decision log

```json
{
  "decisionId": "7e29a67d-2a88-43e1-92ef-4fce0e5d01c1",
  "timestamp": "2026-12-30T15:03:42Z",
  "clientIp": "203.0.113.18",
  "sessionId": "anonymous-session-4ac91",
  "apiKeyId": null,
  "botScore": 0.74,
  "verdict": "CHALLENGE",
  "topReasons": ["Short request gaps", "Low path diversity", "Repeated timing pattern"],
  "decider": "RULES",
  "modelVersion": null
}
```

Raw coordinates, secrets, full headers, and authorization credentials must not be written to decision logs.
For protected `/api/v1` requests, the gateway synchronously sends this record to the demo API, which persists it in PostgreSQL. `sessionId` is the IP/session binding fingerprint, not the raw cookie or `X-KoiKoi-Session` value; `apiKeyId` is a SHA-256 fingerprint, not the API key. `KOIKOI_INTERNAL_API_TOKEN` authenticates this internal write. The demo API rejects missing or invalid tokens with `401 Unauthorized`. If PostgreSQL logging is unavailable, the gateway returns an error rather than silently forwarding an unlogged protected request.

Decision identity fields (`client_ip`, `session_id`, and `api_key_id`) are anonymized after 30 days by a scheduled, bounded cleanup job. Set `KOIKOI_DECISION_IDENTITY_RETENTION` to an ISO-8601 duration to change the period. The decision timestamp, score, verdict, reasons, and other non-identity evidence remain available for analytics; dashboard aggregates cover the full decision history.

## Decision dashboard

The read-only dashboard is served by the gateway at `GET /dashboard/`. Its same-origin data endpoint is `GET /dashboard-api/decision-logs?limit=100&range=ALL_TIME`, proxied to the demo API. It requires `Authorization: Bearer <KOIKOI_DASHBOARD_API_TOKEN>`; this secret is distinct from `KOIKOI_INTERNAL_API_TOKEN` and must contain at least 32 bytes. The limit must be between 1 and 100. The optional `range` is `ALL_TIME` (the default), `LAST_24_HOURS`, `LAST_7_DAYS`, or `LAST_30_DAYS`; it filters totals, averages, verdict counts, and recent decision summaries using the decision timestamp. Unsupported ranges return `400 Bad Request`. The response deliberately excludes client IPs, session fingerprints, and API-key fingerprints. The browser dashboard keeps the supplied token in memory only.

The dashboard may download the same bounded, privacy-safe view as a CSV:
`GET /dashboard-api/decision-logs/export.csv?limit=1000&range=ALL_TIME`. It requires the dashboard bearer token, accepts the same range values, and returns `text/csv` with `Cache-Control: no-store`. The export limit must be between 1 and 1000. CSV columns are `decision_id`, `timestamp`, `bot_score`, `verdict`, `top_reasons`, `decider`, and `model_version`; identity fingerprints and credentials are never included.

The dashboard summary also includes `trendPoints`, grouped by hour for `LAST_24_HOURS` and by day for `LAST_7_DAYS`, `LAST_30_DAYS`, and `ALL_TIME`. Each point contains a `bucketStart` and verdict counts. The series is derived only from non-identity decision evidence and is bounded to the selected time range.

## Reject cases

- `400 Bad Request`: malformed events or missing fields
- `413 Payload Too Large`: payload exceeds the configured event limit
- `409 Conflict`: challenge has advanced or already submitted the round
- `401 Unauthorized`: pass token is invalid, expired, unbound, or already consumed
- `410 Gone`: challenge expired or was used
- `422 Unprocessable Entity`: timestamps, teleports, events after timeout, or impossible server-clock timing
- `429 Too Many Requests`: attempt limit reached
