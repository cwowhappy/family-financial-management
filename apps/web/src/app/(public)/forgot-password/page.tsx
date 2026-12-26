import type { Metadata } from "next";
import { ForgotPasswordForm } from "@/features/auth/components/ForgotPasswordForm";

export const metadata: Metadata = {
  title: "忘记密码",
};

/** 忘记密码页（设计 4.1）：输入用户名后提示联系产品负责人重置。 */
export default function ForgotPasswordPage() {
  return <ForgotPasswordForm />;
}
