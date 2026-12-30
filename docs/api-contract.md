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

The state returned to the browser may contain presentation inputs, but never the answer or replay result.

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
  "roundStartedAt": "2026-12-30T15:04:02Z"
}
```

The verifier currently validates and advances rounds but does not issue pass tokens or ML scores. Those are added by later stages. The planned pass token will be returned in JSON and sent to protected browser requests as:

```http
X-KoiKoi-Token: <JWT>
```

The token is valid for 10 minutes and bound to the client IP and session. Reuse and stolen/expired tokens are rejected.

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

## Reject cases

- `400 Bad Request`: malformed events or missing fields
- `413 Payload Too Large`: payload exceeds the configured event limit
- `409 Conflict`: challenge has advanced or already submitted the round
- `410 Gone`: challenge expired or was used
- `422 Unprocessable Entity`: timestamps, teleports, events after timeout, or impossible server-clock timing
- `429 Too Many Requests`: attempt limit reached
