"use client";

import { Form, type FormInstance } from "antd";
import type { UseQueryResult } from "@tanstack/react-query";
import Decimal from "decimal.js";
import {
  currencyNameOf,
  decimalsOf,
  useCurrencies,
  useExchangeRate,
} from "@/features/currency/api";
import type {
  AccountResponse,
  ExchangeRateResponse,
  LedgerResponse,
} from "@/lib/api/types.gen";
import {
  TRANSACTION_DATE_PATTERN,
  convertedAmountOf,
  type TransactionFormValues,
} from "./TransactionFields";

/**
 * 记一笔和编辑共用的多币种推导与取数（评审重要 2 的抽取；转账表单的跨币种
 * 是另一套语义，Task 11 另行处理）：只管“账本、账户、表单字段 → 币种对、
 * 查询、折算、选项”这些两个表单逐字相同的部分；自动填充的差异（新建“只要
 * 没手改就填”，编辑“仅自动来源或恢复中才填”）由调用方用自己的小 effect 表达，
 * 手续费的勾选、恢复的语义、“带不带”的正文组装留在各自组件里。
 */

/** 账户的币种：账户不在选项里（已归档）时兜底本位币（需求第 21 条）。 */
export function accountCurrencyOf(
  accounts: AccountResponse[],
  base: string,
  id?: string,
): string {
  return accounts.find((account) => account.id === id)?.currency ?? base;
}

export interface FxFieldsInput {
  ledger: LedgerResponse;
  accounts: AccountResponse[];
  form: FormInstance<TransactionFormValues>;
  /** 转账的编辑传 false：没有“交易币种 × 账户币种”的对，不挂查询。 */
  active: boolean;
  /** 交易币种的初值（新建是所选账户的币种，编辑是这一笔的币种）。 */
  initialCurrency: string;
  /** 账户币种解析的初值（新建是默认账户，编辑是这一笔的账户）。 */
  initialAccountId?: string;
  /** 挂载时的交易日期（useWatch 未就绪时兜底，也是首次取数的日期）。 */
  initialDate: string;
}

export interface FxFields {
  /** 多币种的账本（启用清单多于一项）才有“币种”这一项（需求第 51 条）。 */
  multiCurrency: boolean;
  /** 账本的本位币（M1 固定人民币，决策 07）。 */
  base: string;
  /** 账户的币种（账户不在选项里时兜底本位币）。 */
  currencyOf(id?: string): string;
  /** 交易币种（下拉的当前值，缺省初值）；转账的编辑是 undefined。 */
  cur: string | undefined;
  /** 账户币种；转账的编辑是 undefined。 */
  ac: string | undefined;
  /** 外币消费：交易币种与账户币种不同（需求第 22 条）。 */
  isForeignSpend: boolean;
  /** 同币种、账户币种不是本位币（需求第 26 条）。 */
  isSameNonBase: boolean;
  /** 交易日期的格式合法（transactionDateRules 的正则），合法才按日期查汇率。 */
  dateIsWellFormed: boolean;
  /** 表单字段的当前值（手续费勾选、来源标记、正文组装用）。 */
  watchedAmount: string | undefined;
  watchedRate: string | undefined;
  watchedSettled: string | undefined;
  /** 外币消费的汇率（设计 4.10）：键含日期和币种对，同一键 10 分钟内不重发。 */
  fxQueryResult: UseQueryResult<ExchangeRateResponse, Error>;
  /** 同币种非本位币的折算汇率：账户币种 → 本位币（需求第 26 条）。 */
  baseQueryResult: UseQueryResult<ExchangeRateResponse, Error>;
  /** 折算金额（外币消费）：原币 × 输入框里的汇率按账户币种舍入（需求第 39 条）。 */
  converted: string | null;
  /** 同币种非本位币折算出的本位币金额（取不到时是 null）。 */
  baseConverted: string | null;
  /** 需求第 26 条的保存禁用：金额合法且折算的汇率取不到——金额本身没填好
   *  时保存会被金额的校验拦下，不抢在它前面把按钮禁掉（评审轻微 3）。 */
  cannotSaveWithoutRate: boolean;
  /** 币种的选项：启用清单，文案是币种名加代码，字典里没有的只显示代码（WEB-U53）。 */
  currencyOptions: { value: string; label: string }[];
  /** 旧币种对的汇率和实扣没有意义：清空两个输入框，让调用方各自复位自己的
   *  标记（来源、手续费勾选、恢复状态）。 */
  resetRateFields(): void;
}

export function useFxFields(input: FxFieldsInput): FxFields {
  const {
    ledger,
    accounts,
    form,
    active,
    initialCurrency,
    initialAccountId,
    initialDate,
  } = input;
  // 币种的名称和小数位来自清单的缓存（F-005 设计 4.10）：调 useCurrencies
  // 触发取数，decimalsOf/currencyNameOf 从写好的模块字典里同步读
  useCurrencies();

  const base = ledger.baseCurrency;
  const multiCurrency = ledger.enabledCurrencies.length > 1;
  const currencyOf = (id?: string) => accountCurrencyOf(accounts, base, id);

  // 下拉用到的字段的当前值（挂在 preserve 上，初值由 initialValues 兜底）
  const watchedAccountId = Form.useWatch("accountId", { form, preserve: true });
  const watchedCurrency = Form.useWatch("currency", { form, preserve: true });
  const watchedAmount = Form.useWatch("amount", { form, preserve: true });
  const watchedRate = Form.useWatch("exchangeRate", { form, preserve: true });
  const watchedSettled = Form.useWatch("settledAmount", {
    form,
    preserve: true,
  });
  const watchedDate =
    Form.useWatch("transactionDate", { form, preserve: true }) ?? initialDate;

  // 多币种的推导（F-005 设计 1.4.6）：cur 是交易币种、ac 是账户币种；转账的
  // 编辑（active=false）没有这一对
  const cur =
    active && multiCurrency ? (watchedCurrency ?? initialCurrency) : undefined;
  const ac = active
    ? currencyOf(watchedAccountId ?? initialAccountId)
    : undefined;
  const isForeignSpend = cur !== undefined && ac !== undefined && cur !== ac;
  const isSameNonBase =
    cur !== undefined && ac !== undefined && cur === ac && ac !== base;
  // 交易日期的格式合法才按日期查汇率（transactionDateRules 的正则）
  const dateIsWellFormed = TRANSACTION_DATE_PATTERN.test(watchedDate);

  // 外币消费的汇率（设计 4.10）：键含日期和币种对，改日期自动重查
  const fxQuery =
    isForeignSpend && dateIsWellFormed
      ? { ledgerId: ledger.id, date: watchedDate, source: cur, target: ac }
      : null;
  const fxQueryResult = useExchangeRate(fxQuery);

  // 同币种非本位币的折算汇率：账户币种 → 本位币（需求第 26 条）
  const baseQuery =
    isSameNonBase && dateIsWellFormed
      ? { ledgerId: ledger.id, date: watchedDate, source: ac, target: base }
      : null;
  const baseQueryResult = useExchangeRate(baseQuery);

  // 折算金额（外币消费）：原币 × 汇率按账户币种舍入（需求第 39 条）
  const converted =
    isForeignSpend && ac !== undefined
      ? convertedAmountOf(watchedAmount, watchedRate, ac)
      : null;

  // 同币种非本位币的本位币折算（需求第 26 条）：取不到不能保存，不提供手动汇率
  const baseConverted = isSameNonBase
    ? convertedAmountOf(
        watchedAmount,
        baseQueryResult.data?.rate ?? undefined,
        base,
      )
    : null;
  // 禁用的收窄口径（评审轻微 3）：金额没填好时保存本来就会被校验拦下
  const amountIsParsable = (() => {
    if (!watchedAmount) {
      return false;
    }
    let parsed: Decimal;
    try {
      parsed = new Decimal(watchedAmount);
    } catch {
      return false;
    }
    return parsed.isFinite() && parsed.gt(0);
  })();
  const cannotSaveWithoutRate =
    isSameNonBase && amountIsParsable && baseConverted === null;

  // 币种的选项：启用清单，文案是币种名加代码，字典里没有的只显示代码（WEB-U53）
  const currencyOptions = ledger.enabledCurrencies.map((code) => {
    const name = currencyNameOf(code);
    return { value: code, label: name ? `${name} ${code}` : code };
  });

  const resetRateFields = () => {
    form.setFieldValue("exchangeRate", undefined);
    form.setFieldValue("settledAmount", undefined);
  };

  return {
    multiCurrency,
    base,
    currencyOf,
    cur,
    ac,
    isForeignSpend,
    isSameNonBase,
    dateIsWellFormed,
    watchedAmount,
    watchedRate,
    watchedSettled,
    fxQueryResult,
    baseQueryResult,
    converted,
    baseConverted,
    cannotSaveWithoutRate,
    currencyOptions,
    resetRateFields,
  };
}
