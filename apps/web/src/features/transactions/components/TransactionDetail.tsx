"use client";

import type { ReactNode } from "react";
import {
  Button,
  Card,
  Descriptions,
  Flex,
  Popconfirm,
  Tag,
  Typography,
} from "antd";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { useCurrentLedger } from "@/features/app-shell/components/current-ledger";
import { decimalsOf, useCurrencies } from "@/features/currency/api";
import { TRANSACTION_TYPE_NAMES } from "@/features/transactions/transaction-type-names";
import { ApiError } from "@/lib/api-client";
import { formatAmount, formatWithCurrency } from "@/lib/format-amount";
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
 * 流水的详情、编辑和删除（设计 4.2、4.5，FS-TXN-06）：上面是这一笔的字段
 * （日期、类型、分类或两个账户、账户、成员、金额、备注、本金），下面是编辑
 * 表单（类型不能改）和删除——删除是逻辑删除，先确认再调接口（WEB-U12），
 * 失败时把接口的说明显示在按钮旁边。家庭账本里详情多一行“成员”（档案的
 * 姓名，WEB-U39），个人账本里没有这一行。`memberProfiles` 是页面取来的成员
 * 档案（带已归档的），原样交给编辑表单（个人账本不给，WEB-U35）。`next` 是
 * 列表放进地址里的返回地址（需求第 43 条）：保存、删除成功后回到那里，不是
 * 站内路径或缺省时回 `/transactions`。
 *
 * 金额的逐行展示（F-005 设计 4.5、WEB-U61）：外币或带实扣的收入支出行把
 * “金额”一行换成原币金额（带币种）、汇率（旁边标“自动/手动”）、实际扣款
 * 金额（有才显示）和本位币金额；跨币种的转账行多显示转入金额、汇率和两腿的
 * 本位币金额；同币种、无实扣的行和现在一样只有“金额”一行（WEB-U67）。
 * 实扣金额的小数位按账户的币种（页面取来的 `accounts` 里按 `accountId` 找，
 * 找不到兜底交易币种），本位币金额按 `baseCurrency`。
 *
 * 汇兑损益的行（F-005 设计 1.4.5、WEB-U61、WEB-U62）进不了编辑：接口对它的
 * 改删一律拦（`TXN_FX_NOT_EDITABLE`），这里不给编辑表单和删除按钮，详情
 * 只读、多一行“关联转账”链接到引发它的转账——列表里那一行仍是到详情的
 * 链接。小数位读币种清单（更正 4）：`useCurrencies` 在数据到手时写进模块级
 * 的字典，服务端渲染的那一遍读到回落值 2（对本位币和两位币种是对的）。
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
  useCurrencies();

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

  const baseCurrency = ledger.baseCurrency;
  // 实扣金额按账户的币种（接口契约：实扣是账户币种的金额）；账户不在选项里
  // （被删等）时兜底交易币种
  const accountCurrency =
    accounts.find((account) => account.id === transaction.accountId)
      ?.currency ?? transaction.currency;
  const isGainLoss = transaction.source === "FX_GAIN_LOSS";
  // 外币或带实扣的收入支出行：金额那一行换成逐行展示（WEB-U61）
  const showConvertedRows =
    transaction.type !== "TRANSFER" &&
    !isGainLoss &&
    (transaction.currency !== baseCurrency ||
      transaction.settledAmount !== null);
  // 跨币种的转账行：金额之外多显示转入金额、汇率和两腿的本位币金额
  const isCrossCurrencyTransfer =
    transaction.type === "TRANSFER" &&
    transaction.toCurrency !== null &&
    transaction.toCurrency !== transaction.currency;
  /** 汇率一行的内容：数值原样（接口已去掉列补的尾零）加来源的标记。 */
  function rateRowChildren(rate: string | null): ReactNode {
    return (
      <Flex align="center" gap={8}>
        <span>{rate ?? "—"}</span>
        <Tag>
          {transaction.exchangeRateSource === "MANUAL" ? "手动" : "自动"}
        </Tag>
      </Flex>
    );
  }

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
    ...(showConvertedRows
      ? [
          {
            key: "originalAmount",
            label: "原币金额",
            children: formatWithCurrency(
              transaction.amount,
              transaction.currency,
            ),
          },
          {
            key: "rate",
            label: "汇率",
            children: rateRowChildren(transaction.exchangeRate),
          },
          ...(transaction.settledAmount !== null
            ? [
                {
                  key: "settledAmount",
                  label: "实际扣款金额",
                  children: formatAmount(transaction.settledAmount, {
                    decimals: decimalsOf(accountCurrency),
                  }),
                },
              ]
            : []),
          {
            key: "baseAmount",
            label: "本位币金额",
            children: formatAmount(transaction.baseAmount, {
              decimals: decimalsOf(baseCurrency),
            }),
          },
        ]
      : [
          {
            key: "amount",
            label: "金额",
            children: (
              // 损益行的金额走中性（和列表同一条流水一致，WEB-U60）；小数位按交易
              // 的币种（和列表的口径一致）：同币种的行币种就是账户的币种，两个日元账户
              // 之间的转账也要按日元不显示小数（需求第 42 条）
              <TransactionAmount
                transaction={transaction}
                sign={isGainLoss ? "neutral" : undefined}
                decimals={decimalsOf(transaction.currency)}
              />
            ),
          },
        ]),
    ...(isCrossCurrencyTransfer
      ? [
          {
            key: "toAmount",
            label: "转入金额",
            children: formatWithCurrency(
              transaction.toAmount ?? "—",
              transaction.toCurrency as string,
            ),
          },
          {
            key: "conversionRate",
            label: "汇率",
            children: rateRowChildren(transaction.conversionRate),
          },
          {
            key: "transferBaseAmounts",
            label: "本位币金额",
            children: `${formatAmount(transaction.baseAmount, { decimals: decimalsOf(baseCurrency) })} / ${formatAmount(transaction.toBaseAmount ?? "—", { decimals: decimalsOf(baseCurrency) })}`,
          },
        ]
      : []),
    // 损益行多一行“关联转账”，链接到引发它的转账的详情（WEB-U61）
    ...(isGainLoss && transaction.relatedTransactionId !== null
      ? [
          {
            key: "relatedTransfer",
            label: "关联转账",
            children: (
              <Link href={`/transactions/${transaction.relatedTransactionId}`}>
                查看转账
              </Link>
            ),
          },
        ]
      : []),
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
  return (
    <Flex vertical gap={16}>
      <Card title="流水详情">
        <Descriptions column={1} items={items} />
      </Card>
      {!isGainLoss && (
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
