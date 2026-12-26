import type { Metadata } from "next";
import { RegisterForm } from "@/features/auth/components/RegisterForm";

export const metadata: Metadata = {
  title: "注册",
};

/** 注册页（设计 4.1）：注册成功后自动登录，进入个人账本的首页。 */
export default function RegisterPage() {
  return <RegisterForm />;
}
