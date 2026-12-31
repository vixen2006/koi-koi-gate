import { describe, expect, it } from "vitest";
import {
  isExpectedGatewayStatus,
  MAX_SIMULATION_REQUESTS,
  parseSimulationOptions,
  resolveLocalTarget,
} from "./safeTarget.ts";

describe("local target validation", () => {
  it("accepts loopback and Docker host targets", () => {
    expect(resolveLocalTarget("http://127.0.0.1:8080")).toBe("http://127.0.0.1:8080");
    expect(resolveLocalTarget("http://host.docker.internal:8080")).toBe(
      "http://host.docker.internal:8080",
    );
  });

  it.each([
    "https://localhost:8080",
    "http://example.com",
    "http://127.0.0.1.evil.example",
    "http://user:password@localhost:8080",
    "http://localhost:8080/api/v1",
    "http://localhost:8080/?target=remote",
    "http://localhost:0",
    "http://localhost:65536",
  ])("rejects unsafe target %s", (target) => {
    expect(() => resolveLocalTarget(target)).toThrow();
  });
});

describe("traffic simulation bounds", () => {
  it("accepts only known profiles and a small positive request limit", () => {
    expect(parseSimulationOptions(["paced", "3"], "http://localhost:8080"))
      .toMatchObject({ profile: "paced", requestLimit: 3 });
    expect(MAX_SIMULATION_REQUESTS).toBe(12);
    expect(() => parseSimulationOptions(["burst", "13"], "http://localhost:8080"))
      .toThrow("between 1 and 12");
    expect(() => parseSimulationOptions(["unbounded"], "http://localhost:8080"))
      .toThrow("Profile must be");
  });

  it("treats only gateway escalation statuses as expected policy outcomes", () => {
    expect(isExpectedGatewayStatus(200)).toBe(true);
    expect(isExpectedGatewayStatus(429)).toBe(true);
    expect(isExpectedGatewayStatus(403)).toBe(true);
    expect(isExpectedGatewayStatus(500)).toBe(false);
  });
});
