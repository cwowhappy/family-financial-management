"use client";

import { Button, Card, Empty, Flex, Listy, Popconfirm, Typography } from "antd";
import { AppLinkButton } from "@/components/AppLinkButton";
import { useCurrentLedger } from "@/features/app-shell/components/current-ledger";
import type { AccountListResponse, AccountResponse } from "@/lib/api/types.gen";
import { useItemAction } from "@/lib/use-item-action";
import { archiveAccount } from "../api";
import { AccountListItem } from "./AccountListItem";
import { ArchivedAccounts } from "./ArchivedAccounts";

/**
 * 账户管理（设计 4.2）：正常的账户一行一个（共用的 `AccountListItem`），
 * 每项可以编辑和归档；已归档的一栏折起来，交给 `ArchivedAccounts`。
 * 归档是客户端动作：先确认，成功后刷新服务端的取数、失败时把接口的说明
 * 显示在这一项旁边（「动作失败」的骨架在共用的 `useItemAction` 里）。
 */
export function AccountManageList({
  accounts,
}: {
  accounts: AccountListResponse;
}) {
  const ledger = useCurrentLedger();
  const { pendingId, actionError, run } = useItemAction();

  const archive = (account: AccountResponse) =>
    run(account.id, () => archiveAccount(ledger.id, account.id));

  // 接口已经按 sortOrder、创建时间排好，前端只按状态分成两组，不再排
  const active = accounts.items.filter(
    (account) => account.status === "ACTIVE",
  );
  const archived = accounts.items.filter(
    (account) => account.status === "ARCHIVED",
  );

  return (
    <Card
      title="账户管理"
      extra={
        <AppLinkButton href="/accounts/new" type="primary">
          添加账户
        </AppLinkButton>
      }
    >
      <Flex vertical gap={16}>
        {active.length === 0 ? (
          // 账户都归档了和从来没有过账户不是一回事，文案分开（已归档的在下面一栏）
          <Empty
            description={
              archived.length > 0 ? "没有状态正常的资金账户" : "还没有资金账户"
            }
          />
        ) : (
          // 行的根带 listitem（见 AccountListItem），ARIA 要求 listitem 被
          // list 拥有：容器带 list 的语义（Listy 把多余的属性透传到根节点）
          <Listy
            role="list"
            items={active}
            rowKey="id"
            virtual={false}
            itemRender={(account) => (
              <AccountListItem
                account={account}
                baseCurrency={ledger.baseCurrency}
                actions={
                  <>
                    {actionError?.id === account.id && (
                      <Typography.Text type="danger">
                        {actionError.message}
                      </Typography.Text>
                    )}
                    <AppLinkButton href={`/accounts/${account.id}/edit`}>
                      编辑
                    </AppLinkButton>
                    <Popconfirm
                      title="确定归档这个账户吗？"
                      okText="确认归档"
                      cancelText="取消"
                      onConfirm={() => archive(account)}
                    >
                      <Button loading={pendingId === account.id}>归档</Button>
                    </Popconfirm>
                  </>
                }
              />
            )}
          />
        )}
        {archived.length > 0 && <ArchivedAccounts items={archived} />}
      </Flex>
    </Card>
  );
}
