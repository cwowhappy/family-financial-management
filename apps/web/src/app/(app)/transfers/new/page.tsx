import type { Metadata } from "next";
import { TransferForm } from "@/features/transactions/components/TransferForm";
import { currentLedgerId } from "@/features/ledger/server-api";
import { requireUser } from "@/lib/auth";
import type {
  AccountListResponse,
  TransactionDefaultsResponse,
} from "@/lib/api/types.gen";
import { firstParam } from "@/lib/query-params";
import { serverRequest } from "@/lib/server-request";

export const metadata: Metadata = {
  title: "转账",
};

/**
 * 转账页（设计 4.1、4.3）：服务端并行取账户和记账的默认值（转账的默认账户，
 * 决策 07）——转账没有分类，不取分类的接口——账户只留状态正常的现金账户
 * （需求第 35 条），作为属性交给客户端的表单；`?next=` 是成功后回去的站内
 * 路径，用公共的读法取第一个（决策 14）。
 *
 * 转账不取成员档案、表单没有“成员”这一项：转账的成员由接口定（记的是记账
 * 的人本人绑定的档案，设计 4.7、TXM-I05，家庭账本和个人账本都是），带了
 * `memberProfileId` 接口会拒（TXM-I06）。家庭账本和个人账本在这里的取数
 * 一样（F-004 WEB-U35、U38 的页面部分）。
 * 页面自己再要求一次登录；取数失败交给 Next 的错误边界。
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
      next={firstParam(next)}
    />
  );
}
