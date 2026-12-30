import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { TransactionDetail } from "@/features/transactions/components/TransactionDetail";
import { currentLedger } from "@/features/ledger/server-api";
import { listMemberProfiles } from "@/features/family/server-api";
import { requireUser } from "@/lib/auth";
import { ApiError } from "@/lib/api-client";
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
 * 客户端的 `TransactionDetail`。“取这一笔”拿到“不在当前账本”或“不存在”
 * 的响应时调 `notFound()` 显示 Next 缺省的 404 页（设计 4.6 节，F-004 遗留
 * 第 4 条；接口对这两种情形——含已删除的——返回的是同一个 404、code
 * `NOT_FOUND`，判定按 code，不必区分），其余错误（网络、超时、别的状态码）
 * 和并行的账户、分类、成员档案请求的失败照旧交给 Next 的错误边界；页面
 * 自己再要求一次登录（页面要能独立于布局成立）。列表把带回的地址放在
 * `?next=` 里（需求第 43 条），读第一个交给详情页，保存、删除成功后回到那里。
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
      ).catch((error: unknown) => {
        // “不在当前账本”“不存在”（含已删除）都是同一个 NOT_FOUND（设计 4.6 节）
        if (error instanceof ApiError && error.code === "NOT_FOUND") {
          notFound();
        }
        throw error;
      }),
      // 只取正常的账户（默认不带 includeArchived），已归档的由表单按这一笔的
      // 当前值补成“已归档”的选项（需求第 40 条）
      serverRequest<AccountListResponse>(`/ledgers/${ledger.id}/accounts`),
      serverRequest<CategoryListResponse>(`/ledgers/${ledger.id}/categories`),
      ledger.type === "FAMILY"
        ? listMemberProfiles(true)
        : Promise.resolve<MemberProfileResponse[] | undefined>(undefined),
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
