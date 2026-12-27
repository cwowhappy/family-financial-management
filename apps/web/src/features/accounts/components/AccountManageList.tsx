"use client";

import { Button, Card, Empty, Flex, Listy, Popconfirm, Typography } from "antd";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { useCurrentLedger } from "@/features/app-shell/components/current-ledger";
import { ApiError } from "@/lib/api-client";
import type { AccountListResponse, AccountResponse } from "@/lib/api/types.gen";
import { archiveAccount } from "../api";
import { AccountListItem } from "./AccountListItem";
import { ArchivedAccounts } from "./ArchivedAccounts";

/** 一项动作的失败说明和它所属的账户，显示在这一项旁边（WEB-U17）。 */
interface ActionError {
  accountId: string;
  message: string;
}

/**
 * 账户管理（设计 4.2）：正常的账户一行一个（共用的 `AccountListItem`），
 * 每项可以编辑和归档；已归档的一栏折起来，交给 `ArchivedAccounts`。
 * 归档是客户端动作：先确认，接口成功后 `router.refresh()` 让服务端页面
 * 重新取数；失败时把接口的说明显示在这一项旁边，不自己写死文案。
 */
export function AccountManageList({
  accounts,
}: {
  accounts: AccountListResponse;
}) {
  const ledger = useCurrentLedger();
  const router = useRouter();
  const [pendingId, setPendingId] = useState<string | null>(null);
  const [actionError, setActionError] = useState<ActionError | null>(null);

  const archive = async (account: AccountResponse) => {
    setPendingId(account.id);
    setActionError(null);
    try {
      await archiveAccount(ledger.id, account.id);
      // 服务端重新取数后，这一项从正常的列表挪进已归档的一栏
      router.refresh();
    } catch (error) {
      setActionError({
        accountId: account.id,
        message: error instanceof ApiError ? error.message : "请求没有成功",
      });
    } finally {
      setPendingId(null);
    }
  };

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
        <Link href="/accounts/new">
          <Button type="primary">添加账户</Button>
        </Link>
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
          <Listy
            items={active}
            rowKey="id"
            virtual={false}
            itemRender={(account) => (
              <AccountListItem
                account={account}
                actions={
                  <>
                    {actionError?.accountId === account.id && (
                      <Typography.Text type="danger">
                        {actionError.message}
                      </Typography.Text>
                    )}
                    <Link href={`/accounts/${account.id}/edit`}>
                      <Button>编辑</Button>
                    </Link>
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
