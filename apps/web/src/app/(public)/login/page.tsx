import type { Metadata } from "next";
import { LoginForm } from "@/features/auth/components/LoginForm";

export const metadata: Metadata = {
  title: "登录",
};

/** 登录页（设计 4.1）：读 `?next=` 交给表单，登录成功后由它跳转。 */
export default async function LoginPage({ searchParams }: PageProps<"/login">) {
  const { next } = await searchParams;
  // 同名的查询参数出现多次时 Next 给数组，来源不明，按不安全处理：
  // 交给 safeNextPath 之前先归一成空串，表单里会回退到首页
  return <LoginForm next={typeof next === "string" ? next : ""} />;
}
