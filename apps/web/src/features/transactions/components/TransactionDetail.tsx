"use client";

import { Button, Card, Descriptions, Flex, Popconfirm, Typography } from "antd";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { useCurrentLedger } from "@/features/app-shell/components/current-ledger";
import { TRANSACTION_TYPE_NAMES } from "@/features/transactions/transaction-type-names";
import { ApiError } from "@/lib/api-client";
import { formatAmount } from "@/lib/format-amount";
import { safeNextPath } from "@/lib/routing";
import type {
  AccountResponse,
  CategoryResponse,
  MemberProfileResponse,
  TransactionResponse,
} from "@/lib/api/types.gen";
import { deleteTransaction } from "../api";
import { TransactionAmount } from "./TransactionAmount";
import { TransactionForm } from "./TransactionForm";

/**
 * 流水的详情、编辑和删除（设计 4.2、FS-TXN-06）：上面是这一笔的字段
 * （日期、类型、分类或两个账户、账户、成员、金额、备注、本金），下面是编辑
 * 表单（类型不能改）和删除——删除是逻辑删除，先确认再调接口（WEB-U12），
 * 失败时把接口的说明显示在按钮旁边。家庭账本里详情多一行“成员”（档案的
 * 姓名，WEB-U39），个人账本里没有这一行。`memberProfiles` 是页面取来的成员
 * 档案（带已归档的），原样交给编辑表单（个人账本不给，WEB-U35）。`next` 是
 * 列表放进地址里的返回地址（需求第 43 条）：保存、删除成功后回到那里，不是
 * 站内路径或缺省时回 `/transactions`。
 *
 * 汇兑损益的行（F-005 设计 1.4.5、WEB-U62）进不了编辑：接口对它的改删一律
 * 拦（`TXN_FX_NOT_EDITABLE`），这里不给编辑表单和删除按钮，详情只读——列表
 * 里那一行仍是到详情的链接；详情里关联的转账等逐行展示随 Task 12 做。
 */
export function TransactionDetail({
  transaction,
  accounts,
  categories,
  memberProfiles,
  next,
}: {
  transaction: TransactionResponse;
  accounts: AccountResponse[];
  categories: CategoryResponse[];
  /** 家庭账本下页面取来的成员档案（`undefined` 是个人账本，不显示成员）。 */
  memberProfiles?: MemberProfileResponse[];
  next?: string;
}) {
  const ledger = useCurrentLedger();
  const router = useRouter();
  const [deleting, setDeleting] = useState(false);
  const [deleteError, setDeleteError] = useState<string | null>(null);

  const remove = async () => {
    setDeleting(true);
    setDeleteError(null);
    try {
      await deleteTransaction(ledger.id, transaction.id);
      // 成功后回到流水列表（带了 next 时是带条件的列表地址），刷新让服务端
      // 重新取数，这一笔从列表里消失
      router.push(safeNextPath(next, "/transactions"));
      router.refresh();
    } catch (error) {
      setDeleteError(
        error instanceof ApiError ? error.message : "请求没有成功",
      );
    } finally {
      setDeleting(false);
    }
  };

  // 详情的字段：转账显示两个账户（分类的位置），带本金金额的显示本金的数额
  const descriptions =
    transaction.type === "TRANSFER"
      ? [
          {
            key: "route",
            label: "转账",
            children: `${transaction.accountName} → ${transaction.toAccountName}`,
          },
        ]
      : [
          {
            key: "category",
            label: "分类",
            children: transaction.categoryName ?? "—",
          },
        ];
  const items = [
    { key: "date", label: "日期", children: transaction.transactionDate },
    {
      key: "type",
      label: "类型",
      children: TRANSACTION_TYPE_NAMES[transaction.type],
    },
    ...descriptions,
    { key: "account", label: "账户", children: transaction.accountName },
    // 家庭账本的流水带成员档案：在账户之后多一行“成员”（WEB-U39）；个人
    // 账本（姓名为空）没有这一行
    ...(transaction.memberProfileName
      ? [
          {
            key: "member",
            label: "成员",
            children: transaction.memberProfileName,
          },
        ]
      : []),
    {
      key: "amount",
      label: "金额",
      children: <TransactionAmount transaction={transaction} />,
    },
    { key: "note", label: "备注", children: transaction.note ?? "—" },
    ...(transaction.isPrincipalFlow
      ? [
          {
            key: "principal",
            label: "本金",
            children: formatAmount(transaction.principalAmount ?? "—"),
          },
        ]
      : []),
  ];

  // 汇兑损益的行进不了编辑（需求第 34 条）：不给编辑表单和删除按钮
  const isFxGainLoss = transaction.source === "FX_GAIN_LOSS";

  return (
    <Flex vertical gap={16}>
      <Card title="流水详情">
        <Descriptions column={1} items={items} />
      </Card>
      {!isFxGainLoss && (
        <Card title="编辑流水">
          <Flex vertical gap={16}>
            <TransactionForm
              transaction={transaction}
              accounts={accounts}
              categories={categories}
              memberProfiles={memberProfiles}
              next={next}
            />
            <Flex align="center" gap={16}>
              <Popconfirm
                title="确定删除这一笔流水吗？"
                okText="确认删除"
                cancelText="取消"
                onConfirm={remove}
              >
                <Button danger loading={deleting}>
                  删除
                </Button>
              </Popconfirm>
              {deleteError && (
                <Typography.Text type="danger">{deleteError}</Typography.Text>
              )}
            </Flex>
          </Flex>
        </Card>
      )}
    </Flex>
  );
}
