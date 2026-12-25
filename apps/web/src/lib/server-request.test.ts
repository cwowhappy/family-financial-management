// @vitest-environment node
import type { Mock } from "vitest";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { serverRequest } from "./server-request";

// 服务端取数要读请求的 Cookie，这里把 next/headers 换成替身
const cookies = vi.hoisted(() => vi.fn());
vi.mock("next/headers", () => ({ cookies }));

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

describe("服务端取数", () => {
  beforeEach(() => {
    cookies.mockResolvedValue({ toString: () => "ffm_session=abc" });
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    vi.unstubAllEnvs();
    cookies.mockReset();
  });

  it("请求接口服务的内部地址，并带上用户的 Cookie", async () => {
    vi.stubEnv("API_INTERNAL_URL", "http://api:8080");
    const fetchMock = vi
      .fn<typeof fetch>()
      .mockResolvedValue(
        new Response(JSON.stringify({ status: "ok" }), { status: 200 }),
      );
    vi.stubGlobal("fetch", fetchMock);

    await expect(serverRequest("/health")).resolves.toEqual({ status: "ok" });

    const { url, init } = sentRequest(fetchMock);
    expect(url).toBe("http://api:8080/api/v1/health");
    expect(init.method).toBe("GET");
    expect(init.headers).toMatchObject({ Cookie: "ffm_session=abc" });
  });

  it("没配置内部地址时，用本机开发的地址", async () => {
    const fetchMock = vi
      .fn<typeof fetch>()
      .mockResolvedValue(new Response("{}", { status: 200 }));
    vi.stubGlobal("fetch", fetchMock);

    await serverRequest("/health", { method: "POST", body: { name: "示例" } });

    const { url, init } = sentRequest(fetchMock);
    expect(url).toBe("http://localhost:8080/api/v1/health");
    expect(init.method).toBe("POST");
    expect(init.body).toBe(JSON.stringify({ name: "示例" }));
  });

  it("接口返回错误：和浏览器里一样，转换成 ApiError", async () => {
    const fetchMock = vi.fn<typeof fetch>().mockResolvedValue(
      new Response(
        JSON.stringify({
          code: "UNAUTHORIZED",
          message: "请先登录",
          details: [],
        }),
        { status: 401, headers: { "Content-Type": "application/json" } },
      ),
    );
    vi.stubGlobal("fetch", fetchMock);

    const error = await serverRequest("/transactions").catch((e: unknown) => e);

    expect(error).toMatchObject({
      name: "ApiError",
      code: "UNAUTHORIZED",
      message: "请先登录",
    });
  });
});
