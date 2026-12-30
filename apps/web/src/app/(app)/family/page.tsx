import type { Metadata } from "next";
import { Card, Flex } from "antd";
import { CreateFamilyForm } from "@/features/family/components/CreateFamilyForm";
import { DissolveFamilyForm } from "@/features/family/components/DissolveFamilyForm";
import { FamilyInfo } from "@/features/family/components/FamilyInfo";
import { InvitationPanel } from "@/features/family/components/InvitationPanel";
import { JoinByCodeCard } from "@/features/family/components/JoinByCodeCard";
import { LeaveFamilyButton } from "@/features/family/components/LeaveFamilyButton";
import { MemberList } from "@/features/family/components/MemberList";
import { MemberProfileList } from "@/features/family/components/MemberProfileList";
import { TransferAdminForm } from "@/features/family/components/TransferAdminForm";
import { getCurrentLedgers } from "@/features/ledger/server-api";
import {
  getActiveInvitation,
  getCurrentFamily,
  listMemberProfiles,
  listMemberships,
} from "@/features/family/server-api";
import { requireUser } from "@/lib/auth";

export const metadata: Metadata = {
  title: "家庭",
};

/**
 * 家庭页（设计 4.1、4.2、4.3）：服务端组件，先要求已登录（WEB-U43；重定向
 * 由 `requireUser` 做，`next` 是当前页 `/family`），再取当前家庭。没有家庭的
 * 渲染“创建家庭”和“凭邀请码加入”两张卡片（设计 4.2）；有家庭的从上到下
 * 五块（设计 4.3）：家庭信息、成员、邀请（只有管理员）、成员档案、退出与
 * 解散，各块的动作是客户端组件，做完一个动作由它自己 `router.refresh()`。
 * 取数失败交给 Next 的错误边界。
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
  // 各取各的（设计 4.3）：成员、档案和账本列表不联动，一次请求里并行取；
  // 账本列表和外壳的布局共用按请求的缓存，只发一个请求
  const [memberships, profiles, ledgers] = await Promise.all([
    listMemberships(),
    listMemberProfiles(true),
    getCurrentLedgers(),
  ]);
  // 只有管理员有“邀请”这一块；没有有效邀请接口是 404，当作没有（设计 4.3）
  const invitation =
    family.myRole === "ADMIN" ? await getActiveInvitation() : null;
  // 退出和解散成功后要把当前账本切回个人账本（设计 4.3）：个人账本的标识
  // 从账本列表里找（注册时会建好个人账本，取不到时组件里跳过切换、由
  // 服务端的回退兜底）
  const personalLedgerId =
    ledgers.items.find((ledger) => ledger.type === "PERSONAL")?.id ?? "";

  return (
    <Flex vertical gap={16} align="stretch">
      <Card title="家庭信息">
        <FamilyInfo family={family} />
      </Card>
      {/* “成员”和“成员档案”两张卡片带可访问名（F-004 遗留第 17 条：两份
          列表的行文本会撞，端到端和读屏按角色选卡片，不贴 antd 内部的标题
          类名；antd 的 Card 把多余的属性传到根节点上） */}
      <Card title="成员" role="group" aria-label="成员">
        <MemberList
          memberships={memberships}
          canRemove={family.myRole === "ADMIN"}
        />
      </Card>
      {family.myRole === "ADMIN" && (
        <Card title="邀请">
          <InvitationPanel family={family} invitation={invitation} />
        </Card>
      )}
      <Card title="成员档案" role="group" aria-label="成员档案">
        <MemberProfileList profiles={profiles} />
      </Card>
      <Card title="退出与解散">
        {family.myRole === "ADMIN" ? (
          <Flex vertical gap={16}>
            {/* 纯文本用原生的 p：服务端组件取不到 Typography.Text 这类
                挂在对象上的组件（照 TransactionTotals.tsx 的注释） */}
            <p>管理员要先转让管理员，才能退出家庭。</p>
            <TransferAdminForm
              memberships={memberships}
              myMembershipId={family.myMembershipId}
            />
            <DissolveFamilyForm
              family={family}
              personalLedgerId={personalLedgerId}
            />
          </Flex>
        ) : (
          <LeaveFamilyButton personalLedgerId={personalLedgerId} />
        )}
      </Card>
    </Flex>
  );
}
