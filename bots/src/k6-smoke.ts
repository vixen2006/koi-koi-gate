import { check, sleep } from "k6";
import http from "k6/http";
import { resolveLocalTarget } from "./safeTarget.ts";

const target = resolveLocalTarget(
  __ENV.KOIKOI_BOT_TARGET_URL ?? "http://host.docker.internal:8080",
);
let escalationObserved = false;

http.setResponseCallback(http.expectedStatuses(200, 403, 429));

export const options = {
  scenarios: {
    local_smoke: {
      executor: "shared-iterations",
      vus: 1,
      iterations: 10,
      maxDuration: "15s",
    },
  },
  thresholds: {
    checks: ["rate==1"],
    http_req_duration: ["p(95)<2000"],
  },
};

export default function runLocalSmoke(): void {
  if (escalationObserved) {
    return;
  }

  const response = http.get(`${target}/api/v1/ping`, {
    headers: {
      "X-KoiKoi-Session": `k6-local-${__VU}-${__ITER}`,
    },
    timeout: "5s",
  });
  const expected = check(response, {
    "gateway returned a pass, block, or challenge/throttle response": (result) =>
      result instanceof Object
      && "status" in result
      && (result.status === 200 || result.status === 403 || result.status === 429),
  });

  if (!expected) {
    throw new Error(`Gateway returned unexpected HTTP ${response.status}.`);
  }
  escalationObserved = response.status === 403 || response.status === 429;
  sleep(1);
}
