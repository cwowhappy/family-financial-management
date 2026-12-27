"use client";

import { Button, Collapse, Listy, Typography } from "antd";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { useCurrentLedger } from "@/features/app-shell/components/current-ledger";
import { ApiError } from "@/lib/api-client";
import type { AccountResponse } from "@/lib/api/types.gen";
import { unarchiveAccount } from "../api";
import { AccountListItem } from "./AccountListItem";

/** 一项动作的失败说明和它所属的账户，显示在这一项旁边（WEB-U17）。 */
interface ActionError {
  accountId: string;
  message: string;
}

/**
 * 已归档的账户（设计 4.2）：默认折叠的一栏，每一项可以取消归档和看流水，
 * 不提供编辑——要改名称先取消归档。取消归档成功后 `router.refresh()` 让
 * 服务端页面重新取数；失败时把接口的说明显示在这一项旁边。
 */
export function ArchivedAccounts({ items }: { items: AccountResponse[] }) {
  const ledger = useCurrentLedger();
  const router = useRouter();
  const [pendingId, setPendingId] = useState<string | null>(null);
  const [actionError, setActionError] = useState<ActionError | null>(null);

  const unarchive = async (account: AccountResponse) => {
    setPendingId(account.id);
    setActionError(null);
    try {
      await unarchiveAccount(ledger.id, account.id);
      // 服务端重新取数后，这一项回到正常的列表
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

  return (
    <Collapse
      items={[
        {
          key: "archived",
          label: `已归档（${items.length}）`,
          children: (
            <Listy
              items={items}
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
                      <Button
                        loading={pendingId === account.id}
                        onClick={() => unarchive(account)}
                      >
                        取消归档
                      </Button>
                      <Link href={`/transactions?accountId=${account.id}`}>
                        <Button>看流水</Button>
                      </Link>
                    </>
                  }
                />
              )}
            />
          ),
        },
      ]}
    />
  );
}
