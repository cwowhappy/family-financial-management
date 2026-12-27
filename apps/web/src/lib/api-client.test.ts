import type { Mock } from "vitest";
import { afterEach, describe, expect, it, vi } from "vitest";
import { ApiError, apiClient } from "./api-client";

function jsonResponse(status: number, body: unknown): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

/** 替身收到的那一次请求。 */
function sentRequest(fetchMock: Mock<typeof fetch>): {
  url: string;
  init: RequestInit;
} {
  const [call] = fetchMock.mock.calls;
  if (call === undefined || call[1] === undefined) {
    throw new Error("fetch 没有被调用，或者没有带请求的参数");
  }
  const [url, init] = call;
  return { url: String(url), init };
}

/** 发起请求，返回它抛出的错误。 */
async function failure(promise: Promise<unknown>): Promise<ApiError> {
  const error = await promise.catch((e: unknown) => e);
  expect(error).toBeInstanceOf(ApiError);
  return error as ApiError;
}

describe("接口的客户端（浏览器里）", () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it("请求同源的 /api/v1，带上 Cookie，不缓存", async () => {
    const fetchMock = vi
      .fn<typeof fetch>()
      .mockResolvedValue(jsonResponse(200, { status: "ok" }));
    vi.stubGlobal("fetch", fetchMock);

    await expect(apiClient.get("/health")).resolves.toEqual({ status: "ok" });

    const { url, init } = sentRequest(fetchMock);
    expect(url).toBe("/api/v1/health");
    expect(init.method).toBe("GET");
    expect(init.credentials).toBe("same-origin");
    expect(init.cache).toBe("no-store");
    expect(init.headers).toMatchObject({ Accept: "application/json" });
    expect(init.body).toBeUndefined();
  });

  it("POST：请求体是 JSON，并声明内容类型", async () => {
    const fetchMock = vi
      .fn<typeof fetch>()
      .mockResolvedValue(jsonResponse(200, { id: "1" }));
    vi.stubGlobal("fetch", fetchMock);

    await apiClient.post("/items", { name: "示例", amount: "12.50" });

    const { url, init } = sentRequest(fetchMock);
    expect(url).toBe("/api/v1/items");
    expect(init.method).toBe("POST");
    expect(init.headers).toMatchObject({ "Content-Type": "application/json" });
    expect(init.body).toBe(JSON.stringify({ name: "示例", amount: "12.50" }));
  });

  it("POST 可以带自定义请求头：头确实发出去，Content-Type 和 Accept 照旧", async () => {
    const fetchMock = vi
      .fn<typeof fetch>()
      .mockResolvedValue(jsonResponse(201, { id: "1" }));
    vi.stubGlobal("fetch", fetchMock);

    await apiClient.post(
      "/items",
      { amount: "12.50" },
      {
        headers: { "Idempotency-Key": "7b4aece2-5860-46a9-9cba-b7f85d478717" },
      },
    );

    const { init } = sentRequest(fetchMock);
    expect(init.method).toBe("POST");
    expect(init.headers).toMatchObject({
      "Idempotency-Key": "7b4aece2-5860-46a9-9cba-b7f85d478717",
      "Content-Type": "application/json",
      Accept: "application/json",
    });
  });

  it("接口返回错误：转换成 ApiError，保留错误码、说明、明细和请求标识", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn<typeof fetch>().mockResolvedValue(
        jsonResponse(422, {
          code: "VALIDATION_FAILED",
          message: "提交的内容有不符合要求的地方",
          details: [
            { field: "name", code: "NOT_BLANK", message: "名称不能为空" },
          ],
          requestId: "0123456789abcdef",
        }),
      ),
    );

    const error = await failure(apiClient.post("/items", {}));

    expect(error.code).toBe("VALIDATION_FAILED");
    expect(error.message).toBe("提交的内容有不符合要求的地方");
    expect(error.details).toEqual([
      { field: "name", code: "NOT_BLANK", message: "名称不能为空" },
    ]);
    expect(error.requestId).toBe("0123456789abcdef");
  });

  it("响应不是约定的错误格式（例如反向代理返回的页面）：给出通用的说明，不透出内容", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn<typeof fetch>().mockResolvedValue(
        new Response("<html>502 Bad Gateway</html>", {
          status: 502,
          headers: { "Content-Type": "text/html" },
        }),
      ),
    );

    const error = await failure(apiClient.get("/health"));

    expect(error.code).toBe("UNEXPECTED_RESPONSE");
    expect(error.message).toBe("服务暂时不可用，请稍后再试");
    expect(error.message).not.toContain("Bad Gateway");
  });

  it("连不上服务：NETWORK_ERROR", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn<typeof fetch>().mockRejectedValue(new TypeError("fetch failed")),
    );

    const error = await failure(apiClient.get("/health"));

    expect(error.code).toBe("NETWORK_ERROR");
    expect(error.message).toBe("连接不上服务，请检查网络后重试");
  });

  it("请求超时：TIMEOUT", async () => {
    vi.stubGlobal(
      "fetch",
      vi
        .fn<typeof fetch>()
        .mockRejectedValue(
          new DOMException(
            "The operation was aborted due to timeout",
            "TimeoutError",
          ),
        ),
    );

    const error = await failure(apiClient.get("/health"));

    expect(error.code).toBe("TIMEOUT");
    expect(error.message).toBe("请求超时，请稍后再试");
  });

  it("没有响应体（204）：返回 undefined", async () => {
    vi.stubGlobal(
      "fetch",
      vi
        .fn<typeof fetch>()
        .mockResolvedValue(new Response(null, { status: 204 })),
    );

    await expect(apiClient.delete("/items/1")).resolves.toBeUndefined();
  });
});
