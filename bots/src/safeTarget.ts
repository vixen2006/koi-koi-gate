export const MAX_SIMULATION_REQUESTS = 12;
export const DEFAULT_SIMULATION_REQUESTS = 8;

export type SimulationProfile = "burst" | "paced";

export interface SimulationOptions {
  profile: SimulationProfile;
  requestLimit: number;
  targetOrigin: string;
}

const expectedStatuses = new Set([200, 403, 429]);

export function resolveLocalTarget(target: string): string {
  const match = /^http:\/\/(localhost|127\.0\.0\.1|host\.docker\.internal|\[::1\])(?::([0-9]{1,5}))?\/?$/i
    .exec(target.trim());
  if (!match) {
    throw new Error("Target must use HTTP and resolve to an allowed loopback host, without a path or credentials.");
  }

  const matchedHostname = match[1];
  if (matchedHostname === undefined) {
    throw new Error("Target host could not be validated.");
  }
  const hostname = matchedHostname.toLowerCase();
  const port = match[2] === undefined ? "" : `:${Number(match[2])}`;
  if (match[2] !== undefined && (Number(match[2]) < 1 || Number(match[2]) > 65_535)) {
    throw new Error("Target port must be between 1 and 65535.");
  }
  return `http://${hostname}${port}`;
}

export function parseSimulationOptions(
  args: readonly string[],
  target: string,
): SimulationOptions {
  if (args.length > 2) {
    throw new Error("Usage: npm run burst|paced -- [request-count]");
  }

  const profile = args[0] ?? "burst";
  if (profile !== "burst" && profile !== "paced") {
    throw new Error("Profile must be either 'burst' or 'paced'.");
  }

  const requestLimit = Number(args[1] ?? DEFAULT_SIMULATION_REQUESTS);
  if (!Number.isInteger(requestLimit)
    || requestLimit < 1
    || requestLimit > MAX_SIMULATION_REQUESTS) {
    throw new Error(`Request count must be an integer between 1 and ${MAX_SIMULATION_REQUESTS}.`);
  }

  return {
    profile,
    requestLimit,
    targetOrigin: resolveLocalTarget(target),
  };
}

export function isExpectedGatewayStatus(status: number): boolean {
  return expectedStatuses.has(status);
}
