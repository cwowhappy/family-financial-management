import { NextRequest, type NextResponse } from "next/server";
import { afterEach, describe, expect, it, vi } from "vitest";
import { proxy } from "./proxy";

/**
 * proxy.ts 用 NextResponse.next 把改过的请求头转交给后续的页面处理。
 * 这个机制在返回的响应头上表现为 x-middleware-override-headers（覆盖的名字列表）
 * 和 x-middleware-request-<名字>（每个头的值），从这里还原出转交的请求头。
 */
function forwardedRequestHeaders(response: NextResponse): Headers {
  const headers = new Headers();
  const overridden =
    response.headers.get("x-middleware-override-headers") ?? "";
  for (const name of overridden.split(",")) {
    const value = response.headers.get(`x-middleware-request-${name}`);
    if (value !== null) {
      headers.set(name, value);
    }
  }
  return headers;
}

function makeRequest(pathWithQuery: string): NextRequest {
  return new NextRequest(`http://localhost:3000${pathWithQuery}`);
}

describe("逐请求的 CSP（WEB-U16）", () => {
  afterEach(() => {
    vi.unstubAllEnvs();
  });

  it("两次请求的 x-nonce 不同", () => {
    vi.stubEnv("NODE_ENV", "production");
    const first = forwardedRequestHeaders(proxy(makeRequest("/login"))).get(
      "x-nonce",
    );
    const second = forwardedRequestHeaders(proxy(makeRequest("/login"))).get(
      "x-nonce",
    );
    expect(first).toBeTruthy();
    expect(second).toBeTruthy();
    expect(first).not.toBe(second);
  });

  it("策略里脚本用 nonce 加 strict-dynamic，样式保留内联，没有 frame", () => {
    vi.stubEnv("NODE_ENV", "production");
    const response = proxy(makeRequest("/login"));
    const forwarded = forwardedRequestHeaders(response);
    const nonce = forwarded.get("x-nonce");
    const csp = response.headers.get("content-security-policy");
    expect(nonce).toBeTruthy();
    expect(csp).toContain(
      `script-src 'self' 'nonce-${nonce}' 'strict-dynamic'`,
    );
    expect(csp).toContain("style-src 'self' 'unsafe-inline'");
    expect(csp).toContain("img-src 'self' data:");
    expect(csp).toContain("connect-src 'self'");
    expect(csp).toContain("frame-ancestors 'none'");
    expect(csp).not.toContain("unsafe-eval");
    // 请求头里那份策略（Next.js 给自己的脚本取 nonce 用）和响应头是同一份
    expect(forwarded.get("content-security-policy")).toBe(csp);
  });

  it("开发模式下多一个 unsafe-eval", () => {
    vi.stubEnv("NODE_ENV", "development");
    const response = proxy(makeRequest("/login"));
    const csp = response.headers.get("content-security-policy");
    expect(csp).toContain("'nonce-");
    expect(csp).toContain("'strict-dynamic'");
    expect(csp).toContain("'unsafe-eval'");
  });

  it("请求头里有当前的路径", () => {
    vi.stubEnv("NODE_ENV", "production");
    const response = proxy(makeRequest("/settings/account"));
    expect(forwardedRequestHeaders(response).get("x-pathname")).toBe(
      "/settings/account",
    );
  });
});

describe("x-pathname 带上查询串（WEB-U45）", () => {
  afterEach(() => {
    vi.unstubAllEnvs();
  });

  it("带查询串的请求写进请求头的是路径加查询串", () => {
    vi.stubEnv("NODE_ENV", "production");
    const response = proxy(makeRequest("/join?code=ABCDEFGH"));
    expect(forwardedRequestHeaders(response).get("x-pathname")).toBe(
      "/join?code=ABCDEFGH",
    );
  });

  it("没有查询串的照旧只有路径", () => {
    vi.stubEnv("NODE_ENV", "production");
    const response = proxy(makeRequest("/family"));
    expect(forwardedRequestHeaders(response).get("x-pathname")).toBe("/family");
  });
});
