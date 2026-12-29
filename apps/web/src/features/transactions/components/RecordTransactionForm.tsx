"use client";

import { Alert, Button, Checkbox, Form, Input, Radio, Select, Tag } from "antd";
import type { RadioChangeEvent } from "antd";
import Decimal from "decimal.js";
import { useRouter } from "next/navigation";
import { useEffect, useState } from "react";
import styles from "@/components/form.module.css";
import { useCurrentLedger } from "@/features/app-shell/components/current-ledger";
import {
  currencyNameOf,
  decimalsOf,
  useCurrencies,
  useExchangeRate,
} from "@/features/currency/api";
import { TRANSACTION_TYPE_NAMES } from "@/features/transactions/transaction-type-names";
import { amountRulesForDecimals } from "@/lib/amount-rules";
import { ApiError } from "@/lib/api-client";
import { applyApiErrorToForm } from "@/lib/api-form-error";
import { formatAmount, formatWithCurrency } from "@/lib/format-amount";
import { useFormSubmit } from "@/lib/use-form-submit";
import type {
  AccountResponse,
  CategoryDefaults,
  CategoryResponse,
  MemberProfileResponse,
  TransactionDefaultsResponse,
} from "@/lib/api/types.gen";
import { todayInLedgerZone } from "@/lib/ledger-date";
import { safeNextPath } from "@/lib/routing";
import { recordTransaction } from "../api";
import { newIdempotencyKey } from "../idempotency-key";
import {
  AccountSelect,
  amountRules,
  CategorySelect,
  MemberSelect,
  categoryOptions,
  memberProfileOptions,
  accountOptions,
  convertedAmountOf,
  exchangeRateRules,
  settledAmountRules,
  transactionDateRules,
  TRANSACTION_DATE_PATTERN,
  TRANSACTION_FIELDS,
  type TransactionFormBody,
  type TransactionFormValues,
} from "./TransactionFields";

/** 收入、支出的切换选项（转账在另一个表单里，这里没有）。 */
const TYPE_OPTIONS = (["EXPENSE", "INCOME"] as const).map((value) => ({
  value,
  label: TRANSACTION_TYPE_NAMES[value],
}));

/** 类型的值（大写）对应的默认值分组（接口的分组字段是小写的 expense、income）。 */
function defaultsFor(
  defaults: TransactionDefaultsResponse,
  type: "INCOME" | "EXPENSE",
): CategoryDefaults {
  return type === "INCOME" ? defaults.income : defaults.expense;
}

/** 取不到自动汇率时的提示（WEB-U56 的原文）。 */
const NO_RATE_MESSAGE = "取不到这一天的自动汇率，可以手动填写或稍后重试";

/**
 * 记一笔的表单（设计 4.2、FS-TXN-01）：支出或收入的切换、金额、分类、资金
 * 账户、交易日期、备注。类型默认支出，日期默认账本时区的今天且不晚于今天。
 * 账户和分类默认选上次使用的（决策 07，默认值由页面在服务端取好经属性进来，
 * 每一项可空）；查询参数带来的账户只有在选项里才预选。切换类型时分类的下拉
 * 换成新类型的分类、按新类型的默认值重新预选（null 不预选），账户不动
 * （需求第 26、32 条）。
 *
 * 家庭账本里页面多交一份状态正常的成员档案（`memberProfiles` 属性）：表单
 * 显示必选的“成员”下拉，预选 `defaults.memberProfileId`（不在选项里就不
 * 预选，WEB-U34），提交带 `memberProfileId`；个人账本不给这个属性——没有
 * “成员”这一项、正文里也没有这个键（WEB-U35）。
 *
 * 多币种（F-005 设计 4.3）：账本启用的币种多于一项时显示“币种”下拉，默认
 * 所选账户的币种，换了账户就重置成新账户的币种（用户改过的币种在换账户后
 * 不保留，需求第 21 条）；只启用一个币种时没有这一项、行为和现在完全一样
 * （需求第 51 条）。交易币种与账户币种不同（外币消费）时显示“汇率”（按交易
 * 日期自动带出、可手填，来源标“自动/手动”的 Tag）和“实际扣款金额”（默认
 * 等于折算金额，金额、汇率、币种、账户任何一个变了就跟着变），实扣大于折算
 * 出现“把差额记一笔手续费”的勾选框（需求第 25 条）；取不到自动汇率（NONE
 * 或请求失败）时提示手填。交易币种与账户相同、账户币种又不是本位币时（需求
 * 第 26 条）不显示汇率，表单下方按自动汇率折算出本位币金额，取不到不能保存
 * ——这个情形不提供手动汇率（补充说明第 13 条）。
 *
 * 提交带 `Idempotency-Key`（进入表单生成一次，提交失败留在表单时不变，
 * WEB-U07）；成功后回到 `next` 指的站内页面（缺省首页）并刷新，让服务端
 * 重新取数（WEB-U08）；接口的错误照 TransactionForm 的写法落回表单。
 */
export function RecordTransactionForm({
  accounts,
  categories,
  defaults,
  memberProfiles,
  type = "EXPENSE",
  next,
  accountId,
}: {
  accounts: AccountResponse[];
  categories: CategoryResponse[];
  defaults: TransactionDefaultsResponse;
  /** 家庭账本下页面取来的成员档案（`undefined` 是个人账本，不显示成员）。 */
  memberProfiles?: MemberProfileResponse[];
  type?: "INCOME" | "EXPENSE";
  next?: string;
  accountId?: string;
}) {
  const ledger = useCurrentLedger();
  const router = useRouter();
  const [form] = Form.useForm<TransactionFormValues>();
  const [formError, setFormError] = useState<string | null>(null);
  // 幂等键：useState 的惰性初始化，组件挂载时生成一次
  const [idempotencyKey] = useState(() => newIdempotencyKey());
  // 汇率的来源（F-005）：用户在输入框里改过之后是“手动”，自动带出的值不再
  // 覆盖它；日期、币种、账户变了才重新带出并回到“自动”
  const [rateEdited, setRateEdited] = useState(false);
  // 手续费的勾选（需求第 25 条）：默认不勾，差额消失时一并复位
  const [feeChecked, setFeeChecked] = useState(false);
  // 币种的名称和小数位来自清单的缓存（F-005 设计 4.10）：调 useCurrencies
  // 触发取数，decimalsOf/currencyNameOf 从写好的模块字典里同步读
  useCurrencies();

  const cashOptions = accountOptions(accounts);
  const currentType = Form.useWatch("type", { form, preserve: true }) ?? type;
  // 预选的账户：查询参数带来的 accountId 只有在选项里才用（WEB-U05 的入口），
  // 否则用这个类型的默认账户（决策 07；没有默认就是 null，不预选）
  const initialAccountId =
    accountId && cashOptions.some((option) => option.value === accountId)
      ? accountId
      : (defaultsFor(defaults, type).accountId ?? undefined);
  // 成员的选项（`undefined` 是个人账本，没有“成员”这一项，WEB-U35）
  const memberOptions = memberProfiles
    ? memberProfileOptions(memberProfiles)
    : undefined;
  // 预选的成员：默认值里的档案只有在选项里才用（WEB-U34：不在选项里就不预选）
  const initialMemberProfileId =
    memberOptions &&
    defaults.memberProfileId &&
    memberOptions.some((option) => option.value === defaults.memberProfileId)
      ? defaults.memberProfileId
      : undefined;

  // 多币种的账本（启用清单多于一项）才有“币种”这一项（需求第 51 条）
  const multiCurrency = ledger.enabledCurrencies.length > 1;
  const base = ledger.baseCurrency;
  // 账户的币种（需求第 21 条）：账户不在选项里时兜底本位币
  const currencyOf = (id?: string) =>
    accounts.find((account) => account.id === id)?.currency ?? base;
  const initialCurrency = currencyOf(initialAccountId);

  const initialValues: TransactionFormValues = {
    type,
    amount: "",
    categoryId: defaultsFor(defaults, type).categoryId ?? undefined,
    accountId: initialAccountId,
    memberProfileId: initialMemberProfileId,
    transactionDate: todayInLedgerZone(),
    // 币种默认所选账户的币种（需求第 21 条）
    currency: initialCurrency,
  };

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
    Form.useWatch("transactionDate", { form, preserve: true }) ??
    initialValues.transactionDate;

  const cur = multiCurrency ? (watchedCurrency ?? initialCurrency) : undefined;
  const ac = currencyOf(watchedAccountId ?? initialAccountId);
  // 外币消费：交易币种与账户币种不同（需求第 22 条）
  const isForeignSpend = multiCurrency && cur !== undefined && cur !== ac;
  // 同币种、账户币种不是本位币（需求第 26 条）
  const isSameNonBase =
    multiCurrency && cur !== undefined && cur === ac && ac !== base;
  // 交易日期的格式合法才按日期查汇率（transactionDateRules 的正则）
  const dateIsWellFormed = TRANSACTION_DATE_PATTERN.test(watchedDate);

  // 外币消费的汇率（设计 4.10）：键含日期和币种对，同一键 10 分钟内不重发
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

  // 自动带出的汇率到手时填进输入框（来源“自动”）；用户改过的不覆盖（来源“手动”）
  useEffect(() => {
    if (!isForeignSpend || rateEdited) {
      return;
    }
    const data = fxQueryResult.data;
    if (data && data.basis !== "NONE" && data.rate) {
      form.setFieldValue("exchangeRate", data.rate);
    }
  }, [form, fxQueryResult.data, isForeignSpend, rateEdited]);

  // 折算金额（外币消费）：原币 × 汇率按账户币种舍入（需求第 39 条）
  const converted = isForeignSpend
    ? convertedAmountOf(watchedAmount, watchedRate, ac)
    : null;

  // 实扣的默认值跟着折算走（WEB-U54）：金额、汇率、币种、账户任何一个变了就
  // 重设，用户改过的值在这时不保留
  useEffect(() => {
    if (isForeignSpend && converted !== null) {
      form.setFieldValue("settledAmount", converted);
    }
  }, [form, converted, isForeignSpend]);

  // 差额（WEB-U55）：实扣 − 折算，两个都按账户币种舍好再比；大于 0 才出现勾选框
  const feeDiff = (() => {
    if (!isForeignSpend || converted === null || !watchedSettled) {
      return null;
    }
    let settled: Decimal;
    try {
      settled = new Decimal(watchedSettled);
    } catch {
      return null;
    }
    if (!settled.isFinite()) {
      return null;
    }
    const diff = settled.minus(converted);
    return diff.gt(0)
      ? diff.toFixed(decimalsOf(ac), Decimal.ROUND_HALF_UP)
      : null;
  })();

  // 勾选框只在差额为正的时候出现：差额变了（勾选框隐藏再出现）就回到未勾选
  // 的默认态（不勾不带这个键）。差额变的时候复位是“随输入调整状态”的写法，
  // 在渲染期做（React 官方建议的模式，不走 effect）
  const [lastFeeDiff, setLastFeeDiff] = useState<string | null>(feeDiff);
  if (feeDiff !== lastFeeDiff) {
    setLastFeeDiff(feeDiff);
    setFeeChecked(false);
  }

  const feeDiffDisplay =
    feeDiff === null ? null : formatWithCurrency(feeDiff, ac);

  // 同币种非本位币的本位币折算（需求第 26 条）：取不到不能保存，不提供手动汇率
  const baseConverted = isSameNonBase
    ? convertedAmountOf(
        watchedAmount,
        baseQueryResult.data?.rate ?? undefined,
        base,
      )
    : null;
  // 需求第 26 条的禁用只留给“取不到汇率”：金额本身没填好时保存会被金额的
  // 校验拦下，不抢在它前面把按钮禁掉（禁用的原因让用户看得懂，评审轻微 3
  // 的收窄口径）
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

  /** 币种对变了（换账户、换币种、改日期）：汇率和实扣清空、来源回“自动”。 */
  const resetRateFields = () => {
    form.setFieldValue("exchangeRate", undefined);
    form.setFieldValue("settledAmount", undefined);
    setRateEdited(false);
    setFeeChecked(false);
  };

  const { pending, submit } = useFormSubmit<TransactionFormValues>({
    // 只管发请求和成功之后的事（跳转、刷新）
    onSubmit: async (values) => {
      setFormError(null);
      // 金额原样作为字符串（设计 4.3）；备注空着就不传（照 TransactionForm）
      const note =
        values.note && values.note.trim() ? { note: values.note } : {};
      const body: TransactionFormBody = {
        type: values.type,
        amount: values.amount,
        accountId: values.accountId,
        categoryId: values.categoryId,
        transactionDate: values.transactionDate,
        ...note,
      };
      // 家庭账本（给了成员档案）才带成员；个人账本的正文里没有这个键（WEB-U35）
      if (memberOptions) {
        body.memberProfileId = values.memberProfileId;
      }
      // 多币种（F-005）：币种下拉显示时正文带 currency（值是 cur）；外币消费
      // 才带汇率、实扣和手续费的开关——同币种的行带这三个键服务端拒
      // （设计 2.4 的字段集表）
      if (multiCurrency && values.currency) {
        body.currency = values.currency;
        if (values.currency !== currencyOf(values.accountId)) {
          // 汇率只在来源是“手动”时带（自动带出的不带——服务端自己取，来源
          // 才是 AUTO）；空串也不带
          if (rateEdited && values.exchangeRate) {
            body.exchangeRate = values.exchangeRate;
          }
          // 实扣填了才带（空串不带，缺了由接口报 REQUIRED，WEB-U56）
          if (values.settledAmount) {
            body.settledAmount = values.settledAmount;
          }
          // 手续费：勾了才带（差额由服务端核，先舍再比）
          if (feeChecked && feeDiff !== null) {
            body.recordFee = true;
          }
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
        return;
      }
      setFormError(applyApiErrorToForm(form, error, TRANSACTION_FIELDS));
    },
  });

  // 币种的选项：启用清单，文案是币种名加代码，字典里没有的只显示代码（WEB-U53）
  const currencyOptions = ledger.enabledCurrencies.map((code) => {
    const name = currencyNameOf(code);
    return { value: code, label: name ? `${name} ${code}` : code };
  });

  // 汇率来源的标记（“自动/手动”的 Tag）：来源还没定（自动值没带出、用户也
  // 没手填）时不显示。Tag 的元素要一直在 suffix 里——antd 的 Input 动态增删
  // prefix/suffix 会换掉输入框的 DOM 结构（打到一半丢焦点、丢输入）
  const rateSource = rateEdited ? "手动" : watchedRate ? "自动" : null;

  return (
    <>
      {formError && (
        <Alert
          type="error"
          showIcon
          title={formError}
          className={styles.hint}
        />
      )}
      <Form
        form={form}
        layout="vertical"
        onFinish={submit}
        initialValues={initialValues}
        onValuesChange={(changed) => {
          // 换了账户：币种重置成新账户的币种（需求第 21 条，用户改过的币种不
          // 保留），汇率和实扣清空、来源回“自动”
          if (multiCurrency && changed.accountId !== undefined) {
            form.setFieldValue("currency", currencyOf(changed.accountId));
            resetRateFields();
          }
          // 换币种：币种对变了，汇率清空重新带出；金额按新币种的小数位重新
          // 校验一次（不清空已输入的值）
          if (multiCurrency && changed.currency !== undefined) {
            resetRateFields();
            if (form.getFieldValue("amount")) {
              form.validateFields(["amount"]);
            }
          }
          // 改日期：按新日期重新带出（来源回“自动”）
          if (multiCurrency && changed.transactionDate !== undefined) {
            resetRateFields();
          }
          // 用户在汇率输入框里改过：来源标“手动”，自动带出的值不再覆盖
          if (changed.exchangeRate !== undefined) {
            setRateEdited(true);
          }
        }}
      >
        <Form.Item name="type" label="类型">
          <Radio.Group
            optionType="button"
            options={TYPE_OPTIONS}
            onChange={(event: RadioChangeEvent) => {
              // 换类型后分类按新类型的默认值重新预选（null 不预选，需求第 32
              // 条）；账户是用户已经选了的，不跟着换
              const nextType = event.target.value as "INCOME" | "EXPENSE";
              form.setFieldValue(
                "categoryId",
                defaultsFor(defaults, nextType).categoryId ?? undefined,
              );
            }}
          />
        </Form.Item>
        {/* validateFirst：金额的每条输入只报命中的第一条提示（WEB-U06） */}
        <Form.Item
          name="amount"
          label={isForeignSpend ? `金额（${cur}）` : "金额"}
          rules={
            multiCurrency && cur
              ? amountRulesForDecimals(decimalsOf(cur), currencyNameOf(cur))
              : amountRules()
          }
          validateFirst
        >
          <Input />
        </Form.Item>
        <Form.Item
          name="categoryId"
          label="分类"
          rules={[{ required: true, message: "请选择分类" }]}
        >
          <CategorySelect options={categoryOptions(categories, currentType)} />
        </Form.Item>
        <Form.Item
          name="accountId"
          label="资金账户"
          rules={[{ required: true, message: "请选择资金账户" }]}
        >
          <AccountSelect options={cashOptions} />
        </Form.Item>
        {/* 多币种的账本才有“币种”这一项（WEB-U53、需求第 51 条） */}
        {multiCurrency && (
          <Form.Item
            name="currency"
            label="币种"
            rules={[{ required: true, message: "请选择币种" }]}
          >
            <Select options={currencyOptions} virtual={false} />
          </Form.Item>
        )}
        {/* 外币消费（需求第 22 条）：汇率按交易日期带出、可手填；折算金额实时算 */}
        {isForeignSpend && (
          <>
            {(fxQueryResult.data?.basis === "NONE" ||
              fxQueryResult.isError) && (
              <Alert type="warning" showIcon title={NO_RATE_MESSAGE} />
            )}
            <Form.Item
              name="exchangeRate"
              label="汇率"
              rules={exchangeRateRules()}
              validateFirst
              extra={
                converted !== null &&
                `折算金额 ${formatAmount(converted, { decimals: decimalsOf(ac) })}`
              }
            >
              <Input
                placeholder="按交易日期自动带出，可手填"
                aria-describedby="exchange-rate-source"
                suffix={
                  <Tag
                    id="exchange-rate-source"
                    style={
                      rateSource === null ? { display: "none" } : undefined
                    }
                  >
                    {rateSource ?? ""}
                  </Tag>
                }
              />
            </Form.Item>
            <Form.Item
              name="settledAmount"
              label="实际扣款金额"
              rules={settledAmountRules(decimalsOf(ac), currencyNameOf(ac))}
              validateFirst
            >
              <Input />
            </Form.Item>
            {feeDiff !== null && feeDiffDisplay !== null && (
              <Checkbox
                checked={feeChecked}
                onChange={(event) => setFeeChecked(event.target.checked)}
              >
                {`把差额（${feeDiffDisplay}）记一笔手续费`}
              </Checkbox>
            )}
          </>
        )}
        {/* 家庭账本（给了成员档案）才有这一项，必选（WEB-U34）；个人账本没有 */}
        {memberOptions && (
          <Form.Item
            name="memberProfileId"
            label="成员"
            rules={[{ required: true, message: "请选择成员" }]}
          >
            <MemberSelect options={memberOptions} />
          </Form.Item>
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
        {/* 同币种、账户币种不是本位币（需求第 26 条）：按自动汇率折算出本位币
            金额，取不到时不能保存——这个情形不提供手动汇率 */}
        {isSameNonBase && baseConverted !== null && (
          <div className={styles.hint}>
            {`折算金额 ${formatAmount(baseConverted, { decimals: decimalsOf(base) })}`}
          </div>
        )}
        {isSameNonBase &&
          (baseQueryResult.data?.basis === "NONE" ||
            baseQueryResult.isError) && (
            <Alert
              type="warning"
              showIcon
              title={NO_RATE_MESSAGE}
              className={styles.hint}
            />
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
