"use client";

import { Alert, Button, Flex, Form, Input, Tag } from "antd";
import Decimal from "decimal.js";
import { useRouter } from "next/navigation";
import { useEffect, useState } from "react";
import type { UseQueryResult } from "@tanstack/react-query";
import styles from "@/components/form.module.css";
import { useCurrentLedger } from "@/features/app-shell/components/current-ledger";
import {
  currencyNameOf,
  decimalsOf,
  useCurrencies,
  useExchangeRate,
} from "@/features/currency/api";
import { ApiError } from "@/lib/api-client";
import { applyApiErrorToForm } from "@/lib/api-form-error";
import { formatAmount } from "@/lib/format-amount";
import { amountRulesForDecimals } from "@/lib/amount-rules";
import { useFormSubmit } from "@/lib/use-form-submit";
import type {
  AccountResponse,
  ExchangeRateResponse,
  TransactionDefaultsResponse,
} from "@/lib/api/types.gen";
import { todayInLedgerZone } from "@/lib/ledger-date";
import { safeNextPath } from "@/lib/routing";
import { recordTransaction } from "../api";
import {
  IDEMPOTENCY_REUSE_NOTE,
  useIdempotencyKey,
} from "../idempotency-key";
import { NO_RATE_MESSAGE } from "./FxRateFields";
import { accountCurrencyOf } from "./useFxFields";
import {
  AccountSelect,
  accountOptions,
  amountRules,
  convertedAmountOf,
  exchangeRateRules,
  settledAmountRules,
  TRANSACTION_DATE_PATTERN,
  TRANSACTION_FIELDS,
  type TransactionFormBody,
  type TransactionFormValues,
  transactionDateRules,
} from "./TransactionFields";

/**
 * 转账的表单（设计 4.2、FS-TXN-03）：转出账户、转入账户（都是正常的现金
 * 账户）、金额、交易日期、备注。转出账户默认上次转账的转出账户（决策 07，
 * 可空），转入账户不预选；转出和转入相同在客户端就拦下，不调接口（WEB-U09）。
 *
 * 跨币种（F-005 设计 4.4、WEB-U63）：两个账户的币种不同时显示“汇率”（转出
 * →转入，按交易日期自动带出、可手填，来源标“自动/手动”的 Tag）和“转入金额”
 * （转入账户的币种，默认转出金额 × 汇率，按转入币种舍入）；改哪个另一个跟着
 * 反算，以最后改的为准（补充说明更正 3：最后改的是汇率正文只带 `conversionRate`、
 * 最后改的是转入金额只带 `toAmount`、都没手改两个都不带，服务端按自动汇率算，
 * 来源才是 AUTO）；表单下方预览两条腿折算本位币的金额和预计的汇兑损益；取不到
 * 自动汇率（NONE 或请求失败）且两个都空时不能保存。同币种的表单和以前完全一样
 * （需求第 30 条）。汇率来源的 Tag、提示和取数照记一笔的写法（FxRateFields、
 * useExchangeRate），但转账的语义不同（两个账户、`conversionRate`/`toAmount`
 * 互算、没有实扣和手续费），不复用 useFxFields（评审重要 2 写明）。
 *
 * 提交、幂等键、成功和失败的写法同记一笔（正文是转账的形状）。
 */

/** 解析成正数；空、解析不了、不是有限的数、不是正数都返回 null。 */
function parsePositive(value: string | undefined): Decimal | null {
  if (!value) {
    return null;
  }
  let parsed: Decimal;
  try {
    parsed = new Decimal(value);
  } catch {
    return null;
  }
  return parsed.isFinite() && parsed.gt(0) ? parsed : null;
}

/**
 * 汇率按转入金额反算（补充说明第二节第 3 条）：转入 ÷ 转出，6 位小数
 * `ROUND_HALF_UP` 后去掉尾零显示（`0.140000` → `0.14`）。转出金额为空、不是
 * 数字或转入金额不是正数时返回 null——不互算，两个都留给用户。
 */
function backComputedRate(
  toAmount: string | undefined,
  amount: string | undefined,
): string | null {
  const parsedAmount = parsePositive(amount);
  const parsedToAmount = parsePositive(toAmount);
  if (parsedAmount === null || parsedToAmount === null) {
    return null;
  }
  return new Decimal(
    parsedToAmount.div(parsedAmount).toFixed(6, Decimal.ROUND_HALF_UP),
  ).toString();
}

/** 腿的折算汇率：查询结果里有的话返回它，取不到或还在取时是 null。 */
function legRateOf(
  query: UseQueryResult<ExchangeRateResponse, Error>,
): string | null {
  const data = query.data;
  return data && data.basis !== "NONE" && data.rate ? data.rate : null;
}

/** 腿的汇率确定取不到（NONE 或请求失败；还在取的不算）。 */
function legUnavailable(
  query: UseQueryResult<ExchangeRateResponse, Error>,
): boolean {
  return query.isError || query.data?.basis === "NONE";
}

export function TransferForm({
  accounts,
  defaults,
  next,
}: {
  accounts: AccountResponse[];
  defaults: TransactionDefaultsResponse;
  next?: string;
}) {
  const ledger = useCurrentLedger();
  const router = useRouter();
  const [form] = Form.useForm<TransactionFormValues>();
  const [formError, setFormError] = useState<string | null>(null);
  // 提交撞上幂等键重用（409）时提示条多出的固定说明（F-002 遗留第 13 条）
  const [reuseNote, setReuseNote] = useState(false);
  // 幂等键：useIdempotencyKey 在组件挂载时生成一次，收到 409 时换新的
  const [idempotencyKey, renewIdempotencyKey] = useIdempotencyKey();
  // 以最后改的为准（补充说明更正 3）：“rate”最后改的是汇率、“toAmount”最后
  // 改的是转入金额；null 是都没手改（两个都是自动带出和算出的）
  const [lastEdited, setLastEdited] = useState<"rate" | "toAmount" | null>(
    null,
  );

  // 币种的名称和小数位来自清单的缓存（跨币种的规则和预览要用，F-005 设计 4.10）
  useCurrencies();

  const base = ledger.baseCurrency;
  const cashOptions = accountOptions(accounts);
  const initialFromId = defaults.transfer.accountId ?? undefined;
  const initialDate = todayInLedgerZone();

  // 下拉和输入框用到的字段的当前值（挂在 preserve 上，初值由 initialValues 兜底）
  const fromId =
    Form.useWatch("fromAccountId", { form, preserve: true }) ?? initialFromId;
  const toId = Form.useWatch("toAccountId", { form, preserve: true });
  const amount = Form.useWatch("amount", { form, preserve: true });
  const rateInput = Form.useWatch("conversionRate", { form, preserve: true });
  const toAmountInput = Form.useWatch("toAmount", { form, preserve: true });
  const date =
    Form.useWatch("transactionDate", { form, preserve: true }) ?? initialDate;

  // 两个账户的币种（账户不在选项里时兜底本位币）；不同就是跨币种
  const from = accountCurrencyOf(accounts, base, fromId);
  const to = accountCurrencyOf(accounts, base, toId);
  const crossCurrency = from !== to;
  // 交易日期的格式合法才按日期查汇率（transactionDateRules 的正则）
  const dateIsWellFormed = TRANSACTION_DATE_PATTERN.test(date);

  // 汇率（转出→转入）按交易日期带出；转入、转出两条腿折算本位币的汇率各自
  // 一条查询（和带出的查询共用封装、各有各的键；等于本位币的腿不查，汇率是 1）
  const rateQuery = useExchangeRate(
    crossCurrency && dateIsWellFormed
      ? { ledgerId: ledger.id, date, source: from, target: to }
      : null,
  );
  const fromLegQuery = useExchangeRate(
    crossCurrency && dateIsWellFormed && from !== base
      ? { ledgerId: ledger.id, date, source: from, target: base }
      : null,
  );
  const toLegQuery = useExchangeRate(
    crossCurrency && dateIsWellFormed && to !== base
      ? { ledgerId: ledger.id, date, source: to, target: base }
      : null,
  );
  const rateUnavailable = rateQuery.isError || rateQuery.data?.basis === "NONE";

  // 自动带出的汇率到手时填进输入框（来源“自动”）；用户手改过之后不覆盖——
  // 最后改的是汇率时输入框是用户的值，最后改的是转入金额时输入框是反算值；
  // 日期、账户变了才重新带出（onValuesChange 里清空并回到 null）
  useEffect(() => {
    if (!crossCurrency || lastEdited !== null) {
      return;
    }
    const data = rateQuery.data;
    if (data && data.basis !== "NONE" && data.rate) {
      form.setFieldValue("conversionRate", data.rate);
    }
  }, [form, crossCurrency, lastEdited, rateQuery.data]);

  // 转入金额跟着“转出 × 汇率”走（按转入币种舍入，需求第 39 条）；用户最后
  // 改的是转入金额时不覆盖（以最后改的为准）
  useEffect(() => {
    if (!crossCurrency || lastEdited === "toAmount") {
      return;
    }
    const computed = convertedAmountOf(amount, rateInput, to);
    if (computed !== null) {
      form.setFieldValue("toAmount", computed);
    }
  }, [form, crossCurrency, lastEdited, amount, rateInput, to]);

  // 用户最后改的是转入金额：汇率按“转入 ÷ 转出”反算；其余情形不动汇率
  useEffect(() => {
    if (!crossCurrency || lastEdited !== "toAmount") {
      return;
    }
    const computed = backComputedRate(toAmountInput, amount);
    if (computed !== null) {
      form.setFieldValue("conversionRate", computed);
    }
  }, [form, crossCurrency, lastEdited, toAmountInput, amount]);

  // 金额的规则跟着转出币种走（补充说明第二节第 2 条）：换了转出账户就按新
  // 币种的规则重新校验一遍（已填才校验；放在渲染后的 effect 里做，此时规则
  // 已经是新币种的——onValuesChange 里同步校验用的还是旧规则）
  useEffect(() => {
    if (form.getFieldValue("amount")) {
      form.validateFields(["amount"]);
    }
  }, [form, from]);

  // 需求第 37 条：自动汇率取不到且汇率、转入金额都空时不能保存；金额本身没
  // 填好时保存会被金额的校验拦下，不抢在它前面禁用（评审轻微 3 的同款口径）
  const cannotSaveWithoutRate =
    crossCurrency &&
    rateUnavailable &&
    parsePositive(amount) !== null &&
    !rateInput &&
    !toAmountInput;

  // 预览（补充说明第二节第 4 条）：两条腿折算本位币的金额和预计的汇兑损益。
  // 任一腿的汇率取不到（NONE 或请求失败）时显示取不到的说明；还在取的先不显示
  const preview = (() => {
    if (!crossCurrency) {
      return null;
    }
    const parsedAmount = parsePositive(amount);
    const parsedToAmount = parsePositive(toAmountInput);
    if (parsedAmount === null || parsedToAmount === null) {
      return null;
    }
    const fromLegRate = from === base ? "1" : legRateOf(fromLegQuery);
    const toLegRate = to === base ? "1" : legRateOf(toLegQuery);
    const anyLegUnavailable =
      (from !== base && legUnavailable(fromLegQuery)) ||
      (to !== base && legUnavailable(toLegQuery));
    if (fromLegRate === null || toLegRate === null) {
      return anyLegUnavailable ? { kind: "unavailable" as const } : null;
    }
    const baseDecimals = decimalsOf(base);
    const fromLeg = parsedAmount
      .times(fromLegRate)
      .toFixed(baseDecimals, Decimal.ROUND_HALF_UP);
    const toLeg = parsedToAmount
      .times(toLegRate)
      .toFixed(baseDecimals, Decimal.ROUND_HALF_UP);
    return {
      kind: "ok" as const,
      fromLeg,
      toLeg,
      diff: new Decimal(toLeg).minus(fromLeg),
    };
  })();

  // 汇率来源的标记（“自动/手动”的 Tag）：最后改的是哪个都算“手动”（转入
  // 金额反算出来的汇率也是从用户的输入来的）；来源还没定（自动值没带出、用户
  // 也没改）时不显示
  const rateSource = lastEdited === null ? (rateInput ? "自动" : null) : "手动";

  const initialValues: TransactionFormValues = {
    type: "TRANSFER",
    amount: "",
    fromAccountId: initialFromId,
    transactionDate: initialDate,
  };

  const { pending, submit } = useFormSubmit<TransactionFormValues>({
    // 只管发请求和成功之后的事（跳转、刷新）
    onSubmit: async (values) => {
      setFormError(null);
      setReuseNote(false);
      const note =
        values.note && values.note.trim() ? { note: values.note } : {};
      const body: TransactionFormBody = {
        type: "TRANSFER",
        amount: values.amount,
        fromAccountId: values.fromAccountId,
        toAccountId: values.toAccountId,
        transactionDate: values.transactionDate,
        ...note,
      };
      // 跨币种（补充说明更正 3）：以最后改的为准——最后改的是汇率只带
      // `conversionRate`、最后改的是转入金额只带 `toAmount`、都没手改两个都
      // 不带（服务端按自动汇率算，来源才是 AUTO）。转账带 `currency`、
      // `exchangeRate`、`settledAmount`、`recordFee`、`restoreAutoRate` 都是
      // UNEXPECTED，一个都不带
      const fromAtSubmit = accountCurrencyOf(
        accounts,
        base,
        values.fromAccountId,
      );
      const toAtSubmit = accountCurrencyOf(accounts, base, values.toAccountId);
      if (fromAtSubmit !== toAtSubmit) {
        if (lastEdited === "rate" && values.conversionRate) {
          body.conversionRate = values.conversionRate;
        }
        if (lastEdited === "toAmount" && values.toAmount) {
          body.toAmount = values.toAmount;
        }
      }
      await recordTransaction(ledger.id, body, idempotencyKey);
      // 成功后回到 next 指的站内页面（缺省首页），刷新让服务端重新取数（设计 4.2）
      router.push(safeNextPath(next));
      router.refresh();
    },
    // 失败时错误的落位
    onError: (error) => {
      if (!(error instanceof ApiError)) {
        setFormError("请求没有成功");
        setReuseNote(false);
        return;
      }
      // 409（键重用而内容不同）说明同一个键其实已经记下了一笔：换一个
      // 新键，用户不用离开表单就能直接重交（F-002 遗留第 13 条）
      if (error.code === "IDEMPOTENCY_KEY_REUSED") {
        renewIdempotencyKey();
        setFormError(error.message);
        setReuseNote(true);
        return;
      }
      setFormError(applyApiErrorToForm(form, error, TRANSACTION_FIELDS));
      setReuseNote(false);
    },
  });

  return (
    <>
      {formError && (
        <Alert
          type="error"
          showIcon
          title={formError}
          description={reuseNote ? IDEMPOTENCY_REUSE_NOTE : undefined}
          className={styles.hint}
        />
      )}
      <Form
        form={form}
        layout="vertical"
        onFinish={submit}
        initialValues={initialValues}
        onValuesChange={(changed) => {
          // 币种对（转出或转入账户换了）或交易日期变了：汇率和转入金额清空、
          // 来源回“自动”，按新的一对（新日期）重新带出；币种对和日期都没变
          // 的换账户不动它们
          if (
            changed.fromAccountId !== undefined ||
            changed.toAccountId !== undefined ||
            changed.transactionDate !== undefined
          ) {
            const nextFrom = accountCurrencyOf(
              accounts,
              base,
              form.getFieldValue("fromAccountId"),
            );
            const nextTo = accountCurrencyOf(
              accounts,
              base,
              form.getFieldValue("toAccountId"),
            );
            if (
              nextFrom !== from ||
              nextTo !== to ||
              form.getFieldValue("transactionDate") !== date
            ) {
              form.setFieldValue("conversionRate", undefined);
              form.setFieldValue("toAmount", undefined);
              setLastEdited(null);
            }
          }
          // 用户改了哪个，最后改的就是哪个（以最后改的为准）
          if (changed.conversionRate !== undefined) {
            setLastEdited("rate");
          }
          if (changed.toAmount !== undefined) {
            setLastEdited("toAmount");
          }
        }}
      >
        <Form.Item
          name="fromAccountId"
          label="转出账户"
          rules={[{ required: true, message: "请选择转出账户" }]}
        >
          <AccountSelect options={cashOptions} />
        </Form.Item>
        <Form.Item
          name="toAccountId"
          label="转入账户"
          dependencies={["fromAccountId"]}
          rules={[
            { required: true, message: "请选择转入账户" },
            {
              validator: (_rule, value?: string) =>
                !value || value !== form.getFieldValue("fromAccountId")
                  ? Promise.resolve()
                  : Promise.reject(new Error("转出和转入不能是同一个账户")),
            },
          ]}
        >
          <AccountSelect options={cashOptions} />
        </Form.Item>
        {/* validateFirst：金额的每条输入只报命中的第一条提示（WEB-U06 同款）；
            跨币种时金额按转出币种的小数位和文案核（F-005 设计 4.9） */}
        <Form.Item
          name="amount"
          label="金额"
          rules={
            crossCurrency
              ? amountRulesForDecimals(decimalsOf(from), currencyNameOf(from))
              : amountRules()
          }
          validateFirst
        >
          <Input />
        </Form.Item>
        {/* 跨币种（需求第 31 条）：汇率按交易日期带出、可手填；转入金额默认
            转出 × 汇率，改哪个另一个跟着反算，取不到时提示手填 */}
        {crossCurrency && (
          <>
            {rateUnavailable && (
              <Alert
                type="warning"
                showIcon
                title={NO_RATE_MESSAGE}
                className={styles.hint}
              />
            )}
            <Form.Item
              name="conversionRate"
              label="汇率"
              rules={exchangeRateRules()}
              validateFirst
            >
              <Input
                placeholder="按交易日期自动带出，可手填"
                aria-describedby="conversion-rate-source"
                suffix={
                  <Flex align="center" gap={4}>
                    <Tag
                      id="conversion-rate-source"
                      style={
                        rateSource === null ? { display: "none" } : undefined
                      }
                    >
                      {rateSource ?? ""}
                    </Tag>
                  </Flex>
                }
              />
            </Form.Item>
            <Form.Item
              name="toAmount"
              label="转入金额"
              rules={settledAmountRules(decimalsOf(to), currencyNameOf(to))}
              validateFirst
            >
              <Input />
            </Form.Item>
          </>
        )}
        <Form.Item
          name="transactionDate"
          label="交易日期"
          rules={transactionDateRules()}
        >
          <Input placeholder="YYYY-MM-DD" />
        </Form.Item>
        <Form.Item
          name="note"
          label="备注"
          rules={[{ max: 200, message: "备注最多 200 个字" }]}
        >
          <Input maxLength={200} />
        </Form.Item>
        {/* 预览（补充说明第二节第 4 条）：两条腿折算本位币的金额和预计的汇兑
            损益，让用户保存前看到差额 */}
        {preview?.kind === "ok" && (
          <>
            <div className={styles.hint}>
              {`两条腿折算本位币 ${formatAmount(preview.fromLeg, {
                decimals: decimalsOf(base),
              })} / ${formatAmount(preview.toLeg, {
                decimals: decimalsOf(base),
              })}`}
            </div>
            <div className={styles.hint}>
              {preview.diff.gt(0)
                ? `预计的汇兑损益：收益 ${formatAmount(
                    preview.diff.toFixed(decimalsOf(base)),
                    { decimals: decimalsOf(base) },
                  )}`
                : preview.diff.lt(0)
                  ? `预计的汇兑损益：损失 ${formatAmount(
                      preview.diff.abs().toFixed(decimalsOf(base)),
                      { decimals: decimalsOf(base) },
                    )}`
                  : "不产生汇兑损益"}
            </div>
          </>
        )}
        {preview?.kind === "unavailable" && (
          <div className={styles.hint}>取不到汇率，暂时算不出折算金额</div>
        )}
        <Button
          type="primary"
          htmlType="submit"
          loading={pending}
          disabled={pending || cannotSaveWithoutRate}
        >
          保存
        </Button>
      </Form>
    </>
  );
}
