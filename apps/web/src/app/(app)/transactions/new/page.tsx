import type { Metadata } from "next";
import { RecordTransactionForm } from "@/features/transactions/components/RecordTransactionForm";
import { currentLedger } from "@/features/ledger/server-api";
import { listMemberProfiles } from "@/features/family/server-api";
import { requireUser } from "@/lib/auth";
import type {
  AccountListResponse,
  CategoryListResponse,
  MemberProfileResponse,
  TransactionDefaultsResponse,
} from "@/lib/api/types.gen";
import { firstParam } from "@/lib/query-params";
import { serverRequest } from "@/lib/server-request";

export const metadata: Metadata = {
  title: "记一笔",
};

/**
 * 记一笔页（设计 4.1、4.3）：服务端并行取三个接口——账户、分类、记账的默认
 * 值（决策 07），账户只留状态正常的现金账户（需求第 25 条），作为属性交给
 * 客户端的表单；函数过不了 `"use client"` 的边界，这里只交可序列化的数据。
 * `?type=` 是 `income` 时进收入（缺省和别的值都按支出）、`?next=` 是成功后
 * 回去的站内路径、`?accountId=` 预选账户（表单里再核实在不在选项里）；三个
 * 参数都用公共的读法取第一个（决策 14）。
 *
 * 当前账本是家庭账本时多取一个成员档案的列表（`listMemberProfiles(false)`，
 * 只要状态正常的，设计 4.7），交给表单显示“成员”；个人账本不取、表单没有
 * “成员”这一项（WEB-U35）。`currentLedger()` 和 `currentLedgerId()` 读的是
 * 同一个按请求缓存的账本列表（取 `ledger.id` 当标识，不多发请求）。
 * 页面自己再要求一次登录（页面要能独立于布局成立）；取数失败交给 Next 的
 * 错误边界。
 */
export default async function NewTransactionPage({
  searchParams,
}: PageProps<"/transactions/new">) {
  await requireUser();
  const { type, next, accountId } = await searchParams;
  const ledger = await currentLedger();
  const [accounts, categories, defaults, memberProfiles] = await Promise.all([
    serverRequest<AccountListResponse>(`/ledgers/${ledger.id}/accounts`),
    serverRequest<CategoryListResponse>(`/ledgers/${ledger.id}/categories`),
    serverRequest<TransactionDefaultsResponse>(
      `/ledgers/${ledger.id}/transaction-defaults`,
    ),
    ledger.type === "FAMILY"
      ? listMemberProfiles(false)
      : Promise.resolve(undefined as MemberProfileResponse[] | undefined),
  ]);
  return (
    <RecordTransactionForm
      accounts={accounts.items.filter(
        (account) => account.status === "ACTIVE" && account.category === "CASH",
      )}
      categories={categories.items}
      defaults={defaults}
      memberProfiles={memberProfiles}
      type={firstParam(type) === "income" ? "INCOME" : "EXPENSE"}
      next={firstParam(next)}
      accountId={firstParam(accountId)}
    />
  );
}
