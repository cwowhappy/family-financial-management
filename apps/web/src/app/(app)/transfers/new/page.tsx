import type { Metadata } from "next";
import { TransferForm } from "@/features/transactions/components/TransferForm";
import { currentLedgerId } from "@/features/ledger/server-api";
import { requireUser } from "@/lib/auth";
import type {
  AccountListResponse,
  TransactionDefaultsResponse,
} from "@/lib/api/types.gen";
import { serverRequest } from "@/lib/server-request";

export const metadata: Metadata = {
  title: "转账",
};

/** 查询参数重复出现时（`string[]`）按没传处理——注意流水列表页的 `pageOf`
 * 对数组取第一个，两处口径不统一是已知的，F-003 做查找筛选时统一。 */
function firstOf(value: string | string[] | undefined): string | undefined {
  return Array.isArray(value) ? undefined : value;
}

/**
 * 转账页（设计 4.1、4.3）：服务端并行取账户和记账的默认值（转账的默认账户，
 * 决策 07）——转账没有分类，不取分类的接口——账户只留状态正常的现金账户
 * （需求第 35 条），作为属性交给客户端的表单；`?next=` 是成功后回去的站内
 * 路径。页面自己再要求一次登录；取数失败交给 Next 的错误边界。
 */
export default async function NewTransferPage({
  searchParams,
}: PageProps<"/transfers/new">) {
  await requireUser();
  const { next } = await searchParams;
  const ledgerId = await currentLedgerId();
  const [accounts, defaults] = await Promise.all([
    serverRequest<AccountListResponse>(`/ledgers/${ledgerId}/accounts`),
    serverRequest<TransactionDefaultsResponse>(
      `/ledgers/${ledgerId}/transaction-defaults`,
    ),
  ]);
  return (
    <TransferForm
      accounts={accounts.items.filter(
        (account) => account.status === "ACTIVE" && account.category === "CASH",
      )}
      defaults={defaults}
      next={firstOf(next)}
    />
  );
}
