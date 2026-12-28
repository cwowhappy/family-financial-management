import type { Metadata } from "next";
import { RegisterForm } from "@/features/auth/components/RegisterForm";
import { safeNextPath } from "@/lib/routing";

export const metadata: Metadata = {
  title: "注册",
};

/**
 * 注册页（设计 4.1、4.7）：读 `?next=`，只放行站内的相对路径（`safeNextPath`，
 * 外站的和来源不明的都回退到首页）之后交给表单，注册成功后由它回到那里。
 * 被邀请人没注册时从登录页的“注册”链接过来，`next` 带着加入页的地址和邀请码。
 */
export default async function RegisterPage({
  searchParams,
}: PageProps<"/register">) {
  const { next } = await searchParams;
  // 同名的查询参数出现多次时 Next 给数组，来源不明，按不安全处理：
  // 交给 safeNextPath 之前先归一成空串（照登录页的写法）
  return (
    <RegisterForm next={safeNextPath(typeof next === "string" ? next : "")} />
  );
}
