/**
 * 站内跳转地址的校验。登录、改密码的页面从 `?next=` 读跳转目标（设计 4.3），
 * 开放重定向会让登录后的用户被送到别的站点，所以只放行站内的相对路径。
 */

/**
 * 路径里出现就算不安全的字符：反斜杠（浏览器按斜杠解析，`/foo\bar` 可能被当成
 * 指向别的主机的协议相对地址）和控制字符（C0、DEL、C1，可用于响应头注入或绕过校验）。
 */
const UNSAFE_PATH_PATTERN = /[\\\u0000-\u001f\u007f-\u009f]/;

/**
 * 把 `?next=` 的值收敛成站内的路径。只接受以单个 `/` 开头的站内路径；
 * 绝对地址、`//` 或 `/\` 开头的、路径的任何位置出现反斜杠或控制字符的，
 * 以及其它的值，都回退到 `fallback`。
 */
export function safeNextPath(
  next: string | null | undefined,
  fallback = "/",
): string {
  if (!next?.startsWith("/")) {
    return fallback;
  }
  // `//host` 是协议相对地址，浏览器会解析成别的站点
  if (next.startsWith("//")) {
    return fallback;
  }
  if (UNSAFE_PATH_PATTERN.test(next)) {
    return fallback;
  }
  return next;
}
