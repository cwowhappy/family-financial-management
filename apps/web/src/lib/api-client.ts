/**
 * 接口的客户端。页面和服务端组件都从这里调用接口，不直接写 fetch（代码规范 4.5）。
 *
 * - 浏览器里请求同源的 `/api/v1`，Cookie 自动带上。
 * - 服务端渲染时请求容器网络里的内部地址，由 server-request.ts 带上用户的 Cookie。
 * - 超时和错误的转换都在这里。接口返回的错误格式见 standards/接口设计.md 第 5 章。
 */

/** 接口的公共前缀（接口设计 2.1 节）。 */
const API_BASE_PATH = "/api/v1";

/** 一次请求最多等多久 */
const REQUEST_TIMEOUT_MS = 10_000;

/** 服务端取数用的内部地址（部署架构 4.1 节）。浏览器里用不到它。 */
const DEFAULT_INTERNAL_API_URL = "http://localhost:8080";

/** 字段级的错误明细（接口设计 5.1 节）。 */
export interface ErrorDetail {
  field: string;
  code: string;
  message: string;
}

/** 接口返回的错误（接口设计 5.1 节）。 */
interface ErrorEnvelope {
  code?: unknown;
  message?: unknown;
  details?: unknown;
  requestId?: unknown;
}

/** 调用接口失败。`message` 是给人看的说明，可以直接展示给用户。 */
export class ApiError extends Error {
  readonly code: string;
  readonly details: ErrorDetail[];
  readonly requestId: string | null;

  constructor(
    code: string,
    message: string,
    options: { details?: ErrorDetail[]; requestId?: string | null } = {},
  ) {
    super(message);
    this.name = "ApiError";
    this.code = code;
    this.details = options.details ?? [];
    this.requestId = options.requestId ?? null;
  }
}

export type Method = "GET" | "POST" | "PUT" | "PATCH" | "DELETE";

export interface RequestOptions {
  body?: unknown;
}

/** 发请求。服务端调用时用 `headers` 带上 Cookie。 */
export async function sendRequest<T>(
  path: string,
  options: RequestOptions & {
    method: Method;
    headers?: Record<string, string>;
  },
): Promise<T> {
  const hasBody = options.body !== undefined;
  let response: Response;
  try {
    response = await fetch(buildUrl(path), {
      method: options.method,
      headers: {
        Accept: "application/json",
        ...(hasBody ? { "Content-Type": "application/json" } : {}),
        ...options.headers,
      },
      body: hasBody ? JSON.stringify(options.body) : undefined,
      credentials: "same-origin",
      // 用户的数据不落缓存（安全设计 8 章）
      cache: "no-store",
      signal: AbortSignal.timeout(REQUEST_TIMEOUT_MS),
    });
  } catch (error) {
    throw toTransportError(error);
  }
  if (!response.ok) {
    throw await toApiError(response);
  }
  if (response.status === 204) {
    return undefined as T;
  }
  return (await response.json()) as T;
}

/** 浏览器里请求同源的地址，服务端请求内部地址。 */
function buildUrl(path: string): string {
  const pathWithPrefix = `${API_BASE_PATH}${path}`;
  if (typeof window !== "undefined") {
    return pathWithPrefix;
  }
  const internalUrl = process.env.API_INTERNAL_URL ?? DEFAULT_INTERNAL_API_URL;
  return `${internalUrl}${pathWithPrefix}`;
}

/** 连不上或超时：不是接口服务给的错误，由前端自己给一个说明。 */
function toTransportError(error: unknown): ApiError {
  // 超时抛出的是 DOMException。浏览器、Node 和测试环境里它不是同一个类，所以只看名字，不用 instanceof
  if (
    typeof error === "object" &&
    error !== null &&
    "name" in error &&
    error.name === "TimeoutError"
  ) {
    return new ApiError("TIMEOUT", "请求超时，请稍后再试");
  }
  return new ApiError("NETWORK_ERROR", "连接不上服务，请检查网络后重试");
}

/** 把接口返回的错误转换成 ApiError。响应不是约定的格式时（例如反向代理返回的页面），不把内容透给用户。 */
async function toApiError(response: Response): Promise<ApiError> {
  let envelope: ErrorEnvelope | null = null;
  try {
    envelope = (await response.json()) as ErrorEnvelope;
  } catch {
    envelope = null;
  }
  if (
    typeof envelope?.code === "string" &&
    typeof envelope.message === "string"
  ) {
    return new ApiError(envelope.code, envelope.message, {
      details: Array.isArray(envelope.details)
        ? envelope.details.filter(isErrorDetail)
        : [],
      requestId:
        typeof envelope.requestId === "string" ? envelope.requestId : null,
    });
  }
  return new ApiError(
    "UNEXPECTED_RESPONSE",
    response.status >= 500 ? "服务暂时不可用，请稍后再试" : "请求没有成功",
  );
}

function isErrorDetail(value: unknown): value is ErrorDetail {
  if (typeof value !== "object" || value === null) {
    return false;
  }
  const detail = value as Record<string, unknown>;
  return (
    typeof detail.field === "string" &&
    typeof detail.code === "string" &&
    typeof detail.message === "string"
  );
}

/** 调用接口的入口。`path` 不带 `/api/v1` 的前缀，例如 `/health`。 */
export const apiClient = {
  get<T>(path: string): Promise<T> {
    return sendRequest<T>(path, { method: "GET" });
  },
  post<T>(
    path: string,
    body: unknown,
    options?: { headers?: Record<string, string> },
  ): Promise<T> {
    return sendRequest<T>(path, {
      method: "POST",
      body,
      headers: options?.headers,
    });
  },
  put<T>(path: string, body: unknown): Promise<T> {
    return sendRequest<T>(path, { method: "PUT", body });
  },
  patch<T>(path: string, body: unknown): Promise<T> {
    return sendRequest<T>(path, { method: "PATCH", body });
  },
  delete<T>(path: string): Promise<T> {
    return sendRequest<T>(path, { method: "DELETE" });
  },
};
