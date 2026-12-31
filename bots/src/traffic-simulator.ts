import { randomUUID } from "node:crypto";
import { request } from "playwright";
import {
  isExpectedGatewayStatus,
  parseSimulationOptions,
} from "./safeTarget.ts";

const target = process.env.KOIKOI_BOT_TARGET_URL ?? "http://127.0.0.1:8080";

async function main(): Promise<void> {
  const options = parseSimulationOptions(process.argv.slice(2), target);
  const sessionId = `local-sim-${randomUUID()}`;
  const headers: Record<string, string> = {
    "X-KoiKoi-Session": sessionId,
  };

  if (options.profile === "paced") {
    headers["User-Agent"] = "Mozilla/5.0 (compatible; KoiKoiLocalProbe/1.0)";
    headers["Accept-Language"] = "en-US,en;q=0.9";
  }

  const api = await request.newContext({
    baseURL: options.targetOrigin,
    extraHTTPHeaders: headers,
    timeout: 5_000,
  });
  const statusCodes: number[] = [];
  let escalationAtRequest: number | null = null;

  try {
    for (let index = 0; index < options.requestLimit; index += 1) {
      const path = options.profile === "burst" || index % 2 === 0
        ? "/api/v1/ping"
        : "/api/v1/trains?from=Pune&to=Mumbai";
      const response = await api.get(path, {
        timeout: 5_000,
        maxRedirects: 0,
      });
      const status = response.status();
      statusCodes.push(status);

      if (!isExpectedGatewayStatus(status)) {
        throw new Error(`Gateway returned unexpected HTTP ${status} on probe ${index + 1}.`);
      }
      if (status === 403 || status === 429) {
        escalationAtRequest = index + 1;
        break;
      }
      if (options.profile === "paced" && index + 1 < options.requestLimit) {
        await new Promise((resolve) => setTimeout(resolve, 700));
      }
    }
  } finally {
    await api.dispose();
  }

  console.log(JSON.stringify({
    profile: options.profile,
    target: options.targetOrigin,
    requestLimit: options.requestLimit,
    requestsSent: statusCodes.length,
    statusCodes,
    escalationAtRequest,
  }, null, 2));
}

main().catch((error: unknown) => {
  console.error(error instanceof Error ? error.message : "Traffic simulation failed.");
  process.exitCode = 1;
});
