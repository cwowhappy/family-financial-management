import { NextResponse, type NextRequest } from "next/server";

/**
 * 逐请求的内容安全策略（决策 08）。
 *
 * 每个请求生成一个 nonce：自己的脚本带 nonce，其它的脚本即使被注入也执行不了。
 * 策略同时写进请求头和响应头：浏览器只看响应头；请求头里那一份是给 Next.js
 * 的，它从中取出 nonce 加到自己的脚本上（x-nonce 预留给以后页面里的脚本用，
 * 现在没有消费者）。
 */
function newNonce(): string {
  return btoa(crypto.randomUUID());
}

function contentSecurityPolicy(nonce: string): string {
  const scriptSrc = ["'self'", `'nonce-${nonce}'`, "'strict-dynamic'"];
  // 开发模式下 Next.js 要用 eval 做热更新，生产环境不需要
  if (process.env.NODE_ENV !== "production") {
    scriptSrc.push("'unsafe-eval'");
  }
  return [
    "default-src 'self'",
    `script-src ${scriptSrc.join(" ")}`,
    "style-src 'self' 'unsafe-inline'",
    "img-src 'self' data:",
    "font-src 'self'",
    "connect-src 'self'",
    "object-src 'none'",
    "base-uri 'self'",
    "form-action 'self'",
    "frame-ancestors 'none'",
  ].join("; ");
}

export function proxy(request: NextRequest): NextResponse {
  const nonce = newNonce();
  const policy = contentSecurityPolicy(nonce);

  const requestHeaders = new Headers(request.headers);
  requestHeaders.set("content-security-policy", policy);
  requestHeaders.set("x-nonce", nonce);
  // 服务端组件从这里读当前路径和查询串（设计 4.1）：没登录的人打开
  // /join?code=… 转去登录之后，`next` 回跳不能把邀请码丢了
  requestHeaders.set(
    "x-pathname",
    `${request.nextUrl.pathname}${request.nextUrl.search}`,
  );

  const response = NextResponse.next({ request: { headers: requestHeaders } });
  response.headers.set("content-security-policy", policy);
  return response;
}

export const config = {
  // 接口请求和静态资源不需要 nonce
  matcher: ["/((?!api/|_next/static/).*)"],
};
