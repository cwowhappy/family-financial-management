import type { Metadata } from "next";
import { redirect } from "next/navigation";
import { TransactionFilters } from "@/features/transactions/components/TransactionFilters";
import { TransactionList } from "@/features/transactions/components/TransactionList";
import { TransactionTotals } from "@/features/transactions/components/TransactionTotals";
import {
  hasUserFilter,
  readSearch,
  toApiQuery,
  toHref,
} from "@/features/transactions/search-params";
import { currentLedger } from "@/features/ledger/server-api";
import { listMemberProfiles } from "@/features/family/server-api";
import { todayInLedgerZone } from "@/lib/ledger-date";
import { requireUser } from "@/lib/auth";
import type {
  AccountListResponse,
  CategoryListResponse,
  MemberProfileResponse,
  TransactionListResponse,
} from "@/lib/api/types.gen";
import { serverRequest } from "@/lib/server-request";

export const metadata: Metadata = {
  title: "流水",
};

/** 每页 50 条是页面定的（接口的默认是 20、上限 100）。 */
const PAGE_SIZE = 50;

/**
 * 流水列表页（设计 4.1、4.2；决策 06、14）：服务端取数——从地址栏读条件
 * （`readSearch`，没带日期时补上账本时区的本月），流水带条件、分类（带已
 * 隐藏的，筛选栏的选项用）和账户（带已归档的，同样是选项用）三个请求并行发。
 * 页码越界（还有数据）时重定向到最后一页（WEB-U28）；一条都没有时留在原地
 * 显示空态。筛选栏、合计和列表由客户端组件渲染；页面自己再要求一次登录
 * （页面要能独立于布局成立）；取数失败交给 Next 的错误边界。
 *
 * 当前账本是家庭账本时多取一个成员档案的列表（`listMemberProfiles(true)`，
 * 带已归档的：已归档档案的历史流水照常可查，设计 4.7），交给筛选栏的
 * “成员”多选；个人账本不取、筛选栏没有“成员”（WEB-U35）。流水行上的成员
 * 姓名在接口的响应里（`memberProfileName`），不用另外取。
 * `currentLedger()` 和 `currentLedgerId()` 读的是同一个按请求缓存的账本列表
 * （取 `ledger.id` 当标识，不多发请求）。
 */
export default async function TransactionsPage({
  searchParams,
}: PageProps<"/transactions">) {
  await requireUser();
  const params = await searchParams;
  const search = readSearch(params, todayInLedgerZone());
  const ledger = await currentLedger();
  const [list, categories, accounts, memberProfiles] = await Promise.all([
    serverRequest<TransactionListResponse>(
      `/ledgers/${ledger.id}/transactions?${toApiQuery(search, PAGE_SIZE).toString()}`,
    ),
    serverRequest<CategoryListResponse>(
      `/ledgers/${ledger.id}/categories?includeHidden=true`,
    ),
    serverRequest<AccountListResponse>(
      `/ledgers/${ledger.id}/accounts?includeArchived=true`,
    ),
    ledger.type === "FAMILY"
      ? listMemberProfiles(true)
      : Promise.resolve<MemberProfileResponse[] | undefined>(undefined),
  ]);
  const lastPage = Math.max(Math.ceil(list.total / list.pageSize), 1);
  if (list.total > 0 && search.page > lastPage) {
    redirect(toHref({ ...search, page: lastPage }));
  }
  return (
    <>
      <TransactionFilters
        key={toHref(search)}
        search={search}
        categories={categories.items}
        accounts={accounts.items}
        memberProfiles={memberProfiles}
      />
      {list.total > 0 && (
        <TransactionTotals
          incomeTotal={list.incomeTotal}
          expenseTotal={list.expenseTotal}
          // 合计是本位币的口径；账本启用了多个币种时标题带本位币（F-005 更正 2）
          currencyLabel={
            ledger.enabledCurrencies.length > 1
              ? `（${ledger.baseCurrency}）`
              : undefined
          }
        />
      )}
      <TransactionList
        list={list}
        accountIds={search.accountIds}
        hasUserFilter={hasUserFilter(search)}
        search={search}
        baseCurrency={ledger.baseCurrency}
      />
    </>
  );
}
