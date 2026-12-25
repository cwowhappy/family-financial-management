import { cookies } from "next/headers";
import { sendRequest, type Method, type RequestOptions } from "./api-client";

/**
 * 在服务端组件里调用接口：走容器网络里的内部地址，并带上用户的 Cookie（代码规范 4.5）。
 *
 * 它读了 Cookie，所以调用它的组件按每个请求分别渲染，不会把一个用户的数据缓存给另一个用户。
 * 用法：`serverRequest<Transaction[]>("/transactions", { method: "GET" })`。
 */
export async function serverRequest<T>(
  path: string,
  options: RequestOptions & { method?: Method } = {},
): Promise<T> {
  const cookieStore = await cookies();
  return sendRequest<T>(path, {
    ...options,
    method: options.method ?? "GET",
    headers: { Cookie: cookieStore.toString() },
  });
}
