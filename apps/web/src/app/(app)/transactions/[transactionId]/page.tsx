import type { Metadata } from "next";
import { TransactionDetail } from "@/features/transactions/components/TransactionDetail";
import { currentLedger } from "@/features/ledger/server-api";
import { listMemberProfiles } from "@/features/family/server-api";
import { requireUser } from "@/lib/auth";
import { firstParam } from "@/lib/query-params";
import type {
  AccountListResponse,
  CategoryListResponse,
  MemberProfileResponse,
  TransactionResponse,
} from "@/lib/api/types.gen";
import { serverRequest } from "@/lib/server-request";

export const metadata: Metadata = {
  title: "流水详情",
};

/**
 * 流水详情页（设计 4.1、4.3）：一笔流水的详情、编辑和删除。标识从路径里取
 * （`PageProps` 生成的 `params` 是 Promise）；选项和分类一起并行取，交给
 * 客户端的 `TransactionDetail`。取不到这一笔（404、403）不吞错误，交给
 * Next 的错误边界；页面自己再要求一次登录（页面要能独立于布局成立）。
 * 列表把带回的地址放在 `?next=` 里（需求第 43 条），读第一个交给详情页，
 * 保存、删除成功后回到那里。
 *
 * 当前账本是家庭账本时多取一个成员档案的列表（`listMemberProfiles(true)`，
 * 带已归档的：这一笔的档案已归档时编辑表单里也要留着，设计 4.7），交给
 * `TransactionDetail`（详情的“成员”行、编辑表单的“成员”下拉）；个人账本
 * 不取、没有“成员”（WEB-U35）。`currentLedger()` 和 `currentLedgerId()`
 * 读的是同一个按请求缓存的账本列表（取 `ledger.id` 当标识，不多发请求）。
 */
export default async function TransactionDetailPage({
  params,
  searchParams,
}: PageProps<"/transactions/[transactionId]">) {
  const { transactionId } = await params;
  const { next } = await searchParams;
  await requireUser();
  const ledger = await currentLedger();
  const [transaction, accounts, categories, memberProfiles] = await Promise.all(
    [
      serverRequest<TransactionResponse>(
        `/ledgers/${ledger.id}/transactions/${transactionId}`,
      ),
      // 只取正常的账户（默认不带 includeArchived），已归档的由表单按这一笔的
      // 当前值补成“已归档”的选项（需求第 40 条）
      serverRequest<AccountListResponse>(`/ledgers/${ledger.id}/accounts`),
      serverRequest<CategoryListResponse>(`/ledgers/${ledger.id}/categories`),
      ledger.type === "FAMILY"
        ? listMemberProfiles(true)
        : Promise.resolve(undefined as MemberProfileResponse[] | undefined),
    ],
  );
  return (
    <TransactionDetail
      transaction={transaction}
      accounts={accounts.items}
      categories={categories.items}
      memberProfiles={memberProfiles}
      next={firstParam(next)}
    />
  );
}
