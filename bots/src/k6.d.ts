declare module "k6" {
  export function check(
    value: unknown,
    assertions: Record<string, (value: unknown) => boolean>,
  ): boolean;
  export function sleep(seconds: number): void;
}

declare module "k6/http" {
  export interface Params {
    headers?: Record<string, string>;
    timeout?: string;
  }

  export interface Response {
    status: number;
  }

  const http: {
    get(url: string, params?: Params): Response;
    setResponseCallback(callback: (response: Response) => boolean): void;
    expectedStatuses(...statuses: number[]): (response: Response) => boolean;
  };

  export default http;
}

declare const __ENV: Record<string, string | undefined>;
declare const __VU: number;
declare const __ITER: number;
