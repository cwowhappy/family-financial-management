import type { Metadata } from "next";
import { Card, Flex } from "antd";
import { CreateFamilyForm } from "@/features/family/components/CreateFamilyForm";
import { FamilyInfo } from "@/features/family/components/FamilyInfo";
import { JoinByCodeCard } from "@/features/family/components/JoinByCodeCard";
import { getCurrentFamily } from "@/features/family/server-api";
import { requireUser } from "@/lib/auth";

export const metadata: Metadata = {
  title: "家庭",
};

/**
 * 家庭页（设计 4.1、4.2、4.3）：服务端组件，先要求已登录（WEB-U43；重定向
 * 由 `requireUser` 做，`next` 是当前页 `/family`），再取当前家庭。没有家庭的
 * 渲染“创建家庭”和“凭邀请码加入”两张卡片（设计 4.2）；有家庭的渲染家庭页
 * 的各块（设计 4.3）——成员、邀请、成员档案、退出与解散到 Task 14 补齐，
 * 这一步先放家庭信息。取数失败交给 Next 的错误边界。
 */
export default async function FamilyPage() {
  // 页面和布局是并行渲染的：布局里的登录检查还没把人转走，这里的取数就
  // 发出去了（首页的同款问题），所以页面自己先要求已登录
  await requireUser();
  const family = await getCurrentFamily();
  if (family === null) {
    return (
      <Flex vertical gap={16} align="stretch">
        <Card title="创建家庭">
          <CreateFamilyForm />
        </Card>
        <Card title="凭邀请码加入">
          <JoinByCodeCard />
        </Card>
      </Flex>
    );
  }
  return <FamilyInfo family={family} />;
}
