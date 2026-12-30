"use client";

import { Button, Collapse, Listy, Typography } from "antd";
import { AppLinkButton } from "@/components/AppLinkButton";
import { useCurrentLedger } from "@/features/app-shell/components/current-ledger";
import type { AccountResponse } from "@/lib/api/types.gen";
import { useItemAction } from "@/lib/use-item-action";
import { unarchiveAccount } from "../api";
import { AccountListItem } from "./AccountListItem";

/**
 * 已归档的账户（设计 4.2）：默认折叠的一栏，每一项可以取消归档和看流水，
 * 不提供编辑——要改名称先取消归档。取消归档成功后刷新服务端的取数、
 * 失败时把接口的说明显示在这一项旁边（「动作失败」的骨架在共用的
 * `useItemAction` 里）。
 */
export function ArchivedAccounts({ items }: { items: AccountResponse[] }) {
  const ledger = useCurrentLedger();
  const { pendingId, actionError, run } = useItemAction();

  const unarchive = (account: AccountResponse) =>
    run(account.id, () => unarchiveAccount(ledger.id, account.id));

  return (
    <Collapse
      items={[
        {
          key: "archived",
          label: `已归档（${items.length}）`,
          children: (
            // 行的根带 listitem（见 AccountListItem），容器带 list 的语义
            // （同 AccountManageList）
            <Listy
              role="list"
              items={items}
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
                      <Button
                        loading={pendingId === account.id}
                        onClick={() => unarchive(account)}
                      >
                        取消归档
                      </Button>
                      <AppLinkButton
                        href={`/transactions?accountId=${account.id}`}
                      >
                        看流水
                      </AppLinkButton>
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
