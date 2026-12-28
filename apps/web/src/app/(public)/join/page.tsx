import type { Metadata } from "next";
import { JoinFamilyForm } from "@/features/family/components/JoinFamilyForm";
import { requireUser } from "@/lib/auth";

export const metadata: Metadata = {
  title: "加入家庭",
};

/**
 * 加入页（设计 4.1、4.4）：要登录——公开页的分组不做登录的跳转，保护放在
 * 页面里。没登录时 `requireUser` 转去登录页，`next` 来自 `x-pathname`
 * （路径加查询串，邀请码不丢；重定向的目标由 lib/auth 和 proxy 的用例锁着），
 * 登录之后回到本页。地址里的 `?code=` 原样交给表单，规范化（去空白、大写、
 * 去连字符）在表单里做；昵称给新建档案的姓名预填。
 */
export default async function JoinPage({ searchParams }: PageProps<"/join">) {
  const user = await requireUser();
  const { code } = await searchParams;
  return (
    <JoinFamilyForm
      code={typeof code === "string" ? code : ""}
      nickname={user.nickname}
    />
  );
}
