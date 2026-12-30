import type { Metadata } from "next";
import { ForgotPasswordForm } from "@/features/auth/components/ForgotPasswordForm";

export const metadata: Metadata = {
  title: "忘记密码",
};

/** 忘记密码页（设计 4.1、4.3）：三步找回——输用户名发码、输验证码和新密码、完成提示。 */
export default function ForgotPasswordPage() {
  return <ForgotPasswordForm />;
}
