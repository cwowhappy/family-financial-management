"use client";

import { Alert, Button, Flex, Form, Input, Select, Tag } from "antd";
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
import { plainAmount } from "@/lib/amount-rules";
import { ApiError } from "@/lib/api-client";
import { applyApiErrorToForm } from "@/lib/api-form-error";
import { formatAmount } from "@/lib/format-amount";
import { safeNextPath } from "@/lib/routing";
import { useFormSubmit } from "@/lib/use-form-submit";
import type {
  AccountResponse,
  CategoryResponse,
  MemberProfileResponse,
  TransactionResponse,
} from "@/lib/api/types.gen";
import { updateTransaction } from "../api";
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
  withCurrentOption,
} from "./TransactionFields";

/** 取不到自动汇率时的提示（WEB-U56 的原文）。 */
const NO_RATE_MESSAGE = "取不到这一天的自动汇率，可以手动填写或稍后重试";

/**
 * 编辑已有的一笔流水（设计 4.2、FS-TXN-06）：类型是禁用的控件（接口也不允许
 * 改类型）；其余字段照这一笔的类型出——收入、支出是金额、分类、资金账户，
 * 转账是金额、转出账户、转入账户；日期不晚于账本时区的今天。账户和分类的
 * 可用选项由页面在服务端取好经属性进来（字段的组件在 TransactionFields）。
 *
 * 家庭账本里页面多交一份成员档案（`memberProfiles` 属性，带已归档的）：
 * 收入、支出的编辑多一个必选的“成员”下拉（选项是状态正常的档案按姓名的
 * 拼音排），这一笔自己的档案即使已归档也保留为选中的选项、注明“已归档”
 * （照账户的 `withCurrentOption` 的做法）；页面取来的别的已归档档案不出现在
 * 选项里。没改成员就保存时原样带回这一笔的档案（WEB-U36、U37）。这一笔是
 * 转账时没有“成员”这一项、正文里也没有 `memberProfileId`——转账的成员由
 * 接口定（记的是记账的人，TXM-I05、TXM-I06），改不了。个人账本不给这个
 * 属性：没有“成员”这一项、正文里也没有这个键（WEB-U35）。
 *
 * 多币种（F-005 设计 1.4.6、4.5 节）：外币消费的行显示“币种”下拉（预填这一
 * 笔的币种）和“汇率”“实际扣款金额”（预填接口的值，汇率旁标来源“自动/手动”
 * 的 Tag）。编辑的汇率语义全靠“带不带”表达：请求带 `exchangeRate` 按手动，
 * 带 `restoreAutoRate = true` 换回交易日期的自动汇率（手动来源的行显示“恢复
 * 自动汇率”按钮，点击后汇率框按交易日期重新带出、实扣回默认值、来源标
 * “自动”；点完又手改就取消恢复），什么都不带保持原来源——所以输入框没改过
 * 就不带这两个键（自动来源的行预填的汇率带上就变成手动的了；改日期后自动
 * 来源的实扣由服务端按新汇率回默认值，带了旧的实扣反而覆盖它）。改交易日期
 * 时按新日期重新查汇率：自动来源（或正在恢复）的行汇率输入框换成新带出的
 * 值、实扣回新的默认值，手动的保持不变、只重算折算（WEB-U62）。换了账户或
 * 币种（币种对变了）就把两个输入框清空让服务端按新币种对重新解析、来源标
 * “自动”。转账的编辑不碰这些字段（跨币种的转账表单随 Task 11 做）。
 *
 * 这一笔现在用的账户或分类即使后来不可用了（归档、隐藏），也保留为选中的
 * 选项、提交时原样带回（需求第 40 条：接口只检查改动过的引用）。提交成功后
 * 回到流水列表并刷新——`next` 是列表放进地址里的返回地址（需求第 43 条），
 * 不是站内路径或缺省时回 `/transactions`；接口的错误照 AccountForm 的写法落
 * 回表单。
 */
export function TransactionForm({
  transaction,
  accounts,
  categories,
  memberProfiles,
  next,
}: {
  transaction: TransactionResponse;
  accounts: AccountResponse[];
  categories: CategoryResponse[];
  /** 家庭账本下页面取来的成员档案（带已归档的；`undefined` 是个人账本）。 */
  memberProfiles?: MemberProfileResponse[];
  next?: string;
}) {
  const ledger = useCurrentLedger();
  const router = useRouter();
  const [form] = Form.useForm<TransactionFormValues>();
  const [formError, setFormError] = useState<string | null>(null);
  // 恢复自动汇率的状态（F-005）：点了之后汇率框按交易日期重新带出、实扣回
  // 默认值，提交正文带 restoreAutoRate；点完又手改汇率就取消恢复
  const [restoring, setRestoring] = useState(false);
  // 用户在汇率、实扣的输入框里改过（只在用户改过时正文才带这两个键）
  const [rateEdited, setRateEdited] = useState(false);
  const [settledEdited, setSettledEdited] = useState(false);
  // 交易日期被改过：挂载那次取数（原始日期）不覆盖预填，改过日期之后的每次
  // 重取都刷输入框——改回原值时也一样刷（评审轻微 1）
  const [dateEdited, setDateEdited] = useState(false);
  // 币种的名称和小数位来自清单的缓存（F-005 设计 4.10）
  useCurrencies();

  const isTransfer = transaction.type === "TRANSFER";
  const cashOptions = accountOptions(accounts);
  // 这一笔的账户在转出（转账）或资金账户（收入、支出）的位置上，都叫“from”
  const fromOptions = withCurrentOption(
    cashOptions,
    transaction.accountId,
    transaction.accountName,
    "已归档",
  );
  const toOptions = isTransfer
    ? withCurrentOption(
        cashOptions,
        transaction.toAccountId,
        transaction.toAccountName,
        "已归档",
      )
    : cashOptions;
  const categoryOptionsForType = isTransfer
    ? []
    : withCurrentOption(
        categoryOptions(categories, transaction.type),
        transaction.categoryId,
        transaction.categoryName,
        "已隐藏",
      );
  // 成员的选项（`undefined` 是个人账本或转账，没有“成员”这一项）：正常的
  // 按拼音排，这一笔自己的档案（可能已归档）不在里面时补在最后并注明
  const memberOptions =
    memberProfiles && !isTransfer
      ? withCurrentOption(
          memberProfileOptions(memberProfiles),
          transaction.memberProfileId,
          transaction.memberProfileName,
          "已归档",
        )
      : undefined;

  // 多币种的账本（启用清单多于一项）才有“币种”这一项（需求第 51 条）
  const multiCurrency = ledger.enabledCurrencies.length > 1;
  const base = ledger.baseCurrency;
  // 账户的币种：账户不在选项里（已归档）时兜底本位币
  const currencyOf = (id?: string) =>
    accounts.find((account) => account.id === id)?.currency ?? base;

  const initialValues: TransactionFormValues = {
    type: transaction.type,
    // 接口读出来的金额带着列的小数位，先规范成表单能接受的写法再预填
    // （否则会被自己的“小数最多两位”拦下，见 `plainAmount` 的注释）
    amount: plainAmount(transaction.amount),
    categoryId: transaction.categoryId ?? undefined,
    accountId: transaction.accountId,
    fromAccountId: transaction.accountId,
    toAccountId: transaction.toAccountId ?? undefined,
    // 选中的是这一笔自己的档案（已归档的也在选项里，WEB-U36）
    memberProfileId:
      !isTransfer && memberProfiles
        ? (transaction.memberProfileId ?? undefined)
        : undefined,
    transactionDate: transaction.transactionDate,
    note: transaction.note ?? undefined,
    // 多币种的预填（F-005）：币种缺省这一笔的币种（没有就按账户币种），汇率
    // 预填去尾零的写法，实扣原样预填（接口按账户币种的小数位输出，本来就能
    // 过校验；转账不碰这些字段，Task 11 再做）
    currency: !isTransfer
      ? (transaction.currency ?? currencyOf(transaction.accountId))
      : undefined,
    exchangeRate:
      !isTransfer && transaction.exchangeRate
        ? plainAmount(transaction.exchangeRate)
        : undefined,
    settledAmount: !isTransfer
      ? (transaction.settledAmount ?? undefined)
      : undefined,
  };

  // 下拉用到的字段的当前值（挂在 preserve 上，初值由 initialValues 兜底）
  const watchedAccountId = Form.useWatch("accountId", { form, preserve: true });
  const watchedCurrency = Form.useWatch("currency", { form, preserve: true });
  const watchedAmount = Form.useWatch("amount", { form, preserve: true });
  const watchedRate = Form.useWatch("exchangeRate", { form, preserve: true });
  const watchedDate =
    Form.useWatch("transactionDate", { form, preserve: true }) ??
    initialValues.transactionDate;

  // 多币种的推导（F-005 设计 1.4.6）：cur 是交易币种（缺省这一笔的币种），
  // ac 是账户币种；转账没有这些字段
  const cur =
    !isTransfer && multiCurrency
      ? (watchedCurrency ??
        transaction.currency ??
        currencyOf(transaction.accountId))
      : undefined;
  const ac = !isTransfer
    ? currencyOf(watchedAccountId ?? transaction.accountId)
    : undefined;
  const isForeignSpend = cur !== undefined && ac !== undefined && cur !== ac;
  // 同币种、账户币种不是本位币（需求第 26 条）：取不到折算的汇率不能保存
  const isSameNonBase =
    cur !== undefined && ac !== undefined && cur === ac && ac !== base;
  const sourceIsManual = transaction.exchangeRateSource === "MANUAL";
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

  // 折算金额（外币消费）：原币 × 输入框里的汇率按账户币种舍入（需求第 39 条）
  const converted =
    isForeignSpend && ac !== undefined
      ? convertedAmountOf(watchedAmount, watchedRate, ac)
      : null;

  // 按日期重取的自动汇率到手时刷新输入框：自动来源（或正在恢复）且用户没改
  // 过汇率的行才覆盖；挂载时原始日期的那次取数不覆盖（保持这一笔的预填），
  // 改了日期才刷——改回原值时也刷（WEB-U62、评审轻微 1）
  useEffect(() => {
    if (!isForeignSpend || ac === undefined) {
      return;
    }
    if (!(restoring || transaction.exchangeRateSource === "AUTO")) {
      return;
    }
    if (rateEdited) {
      return;
    }
    const data = fxQueryResult.data;
    if (!data || data.basis === "NONE" || !data.rate) {
      return;
    }
    if (
      !restoring &&
      !dateEdited &&
      data.requestedDate === transaction.transactionDate
    ) {
      return;
    }
    form.setFieldValue("exchangeRate", plainAmount(data.rate));
    const defaultSettled = convertedAmountOf(watchedAmount, data.rate, ac);
    if (defaultSettled !== null) {
      form.setFieldValue("settledAmount", defaultSettled);
    }
  }, [
    form,
    fxQueryResult.data,
    isForeignSpend,
    ac,
    rateEdited,
    restoring,
    dateEdited,
    watchedAmount,
    transaction.exchangeRateSource,
    transaction.transactionDate,
  ]);

  // 同币种非本位币的本位币折算（需求第 26 条）：取不到不能保存，不提供手动汇率
  const baseConverted =
    isSameNonBase && cur !== undefined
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

  /** 币种对变了（换账户、换币种）：旧币种对的汇率和实扣没有意义，清空让服务端重新解析。 */
  const resetRateFields = () => {
    form.setFieldValue("exchangeRate", undefined);
    form.setFieldValue("settledAmount", undefined);
    setRateEdited(false);
    setSettledEdited(false);
    setRestoring(false);
  };

  /** 恢复自动汇率（需求第 27 条）：汇率框按交易日期重新带出、实扣回默认值。
   *  先手改过汇率/实扣的行也回到“自动”的口径——不复位的话，改日期后的重取
   *  会被“用户改过”拦住（评审重要 1）。 */
  const restoreAutoRate = () => {
    setRestoring(true);
    setRateEdited(false);
    setSettledEdited(false);
    // useExchangeRate 已经在查当前日期的汇率，直接用它
    const data = fxQueryResult.data;
    if (data && data.basis !== "NONE" && data.rate && ac !== undefined) {
      form.setFieldValue("exchangeRate", plainAmount(data.rate));
      const defaultSettled = convertedAmountOf(watchedAmount, data.rate, ac);
      if (defaultSettled !== null) {
        form.setFieldValue("settledAmount", defaultSettled);
      }
    }
  };

  const { pending, submit } = useFormSubmit<TransactionFormValues>({
    // 只管发请求和成功之后的事（跳转、刷新）
    onSubmit: async (values) => {
      setFormError(null);
      // 类型带这一笔原来的值（WEB-U12：类型的控件是禁用的，接口也不接受别的值）；
      // 金额原样作为字符串（设计 4.3）；备注空着就不传（照 AccountForm 的比例字段）
      const shared = {
        type: transaction.type,
        amount: values.amount,
        transactionDate: values.transactionDate,
      };
      const note =
        values.note && values.note.trim() ? { note: values.note } : {};
      const body: TransactionFormBody = isTransfer
        ? {
            ...shared,
            fromAccountId: values.fromAccountId,
            toAccountId: values.toAccountId,
            ...note,
          }
        : {
            ...shared,
            accountId: values.accountId,
            categoryId: values.categoryId,
            ...note,
          };
      // 家庭账本（给了成员档案）且不是转账才带成员：没改就原样带回这一笔的
      // （WEB-U37）；转账的正文里没有这个键（WEB-U38）
      if (memberProfiles && !isTransfer) {
        body.memberProfileId = values.memberProfileId;
      }
      // 多币种（F-005 设计 1.4.6）：语义全靠“带不带”表达。币种下拉显示时带
      // currency（同记一笔）；外币消费且没在恢复时，只带用户改过的输入框——
      // 预填的自动汇率带上就变成手动的了，自动来源改日期后的实扣由服务端按
      // 新汇率回默认值；正在恢复时带 restoreAutoRate、汇率和实扣都不带
      if (!isTransfer && multiCurrency && values.currency) {
        body.currency = values.currency;
      }
      if (isForeignSpend) {
        if (restoring) {
          body.restoreAutoRate = true;
        } else {
          if (rateEdited && values.exchangeRate) {
            body.exchangeRate = values.exchangeRate;
          }
          if (settledEdited && values.settledAmount) {
            body.settledAmount = values.settledAmount;
          }
        }
      }
      await updateTransaction(ledger.id, transaction.id, body);
      // 成功后回到流水列表（带了 next 时是带条件的列表地址），刷新让服务端
      // 重新取数（设计 4.2）
      router.push(safeNextPath(next, "/transactions"));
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

  // 汇率来源的标记：正在恢复或本来就是自动的标“自动”，用户改过（或这一笔
  // 本来就是手动来源）的标“手动”
  const rateTagLabel = restoring
    ? "自动"
    : rateEdited || sourceIsManual
      ? "手动"
      : "自动";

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
          // 换了账户：币种重置成新账户的币种；币种对变了，汇率和实扣清空让
          // 服务端按新币种对重新解析、来源标“自动”（设计 1.4.6 末尾）
          if (!isTransfer && multiCurrency && changed.accountId !== undefined) {
            form.setFieldValue("currency", currencyOf(changed.accountId));
            resetRateFields();
          }
          if (!isTransfer && multiCurrency && changed.currency !== undefined) {
            resetRateFields();
            if (form.getFieldValue("amount")) {
              form.validateFields(["amount"]);
            }
          }
          // 改交易日期：自动来源（或正在恢复）的行按新日期重取——数据到手前
          // 先清掉旧的汇率和实扣；手动来源的行保持不变、只重算折算（WEB-U62）。
          // 日期改过之后挂载守卫不再适用（改回原值也要刷，评审轻微 1）
          if (!isTransfer && changed.transactionDate !== undefined) {
            setDateEdited(true);
            if (
              (restoring || transaction.exchangeRateSource === "AUTO") &&
              !rateEdited
            ) {
              form.setFieldValue("exchangeRate", undefined);
              form.setFieldValue("settledAmount", undefined);
            }
          }
          // 改了金额：实扣的默认值跟着折算变（外币消费的行）
          if (
            !isTransfer &&
            changed.amount !== undefined &&
            isForeignSpend &&
            ac !== undefined
          ) {
            const defaultSettled = convertedAmountOf(
              changed.amount,
              watchedRate,
              ac,
            );
            if (defaultSettled !== null) {
              form.setFieldValue("settledAmount", defaultSettled);
            }
          }
          // 用户在汇率输入框里改过：来源标“手动”；点完“恢复”又手改就取消恢复
          if (!isTransfer && changed.exchangeRate !== undefined) {
            setRateEdited(true);
            setRestoring(false);
            if (isForeignSpend && ac !== undefined) {
              const defaultSettled = convertedAmountOf(
                watchedAmount,
                changed.exchangeRate,
                ac,
              );
              if (defaultSettled !== null) {
                form.setFieldValue("settledAmount", defaultSettled);
              }
            }
          }
          // 用户在实扣的输入框里改过：正文才带这个键
          if (!isTransfer && changed.settledAmount !== undefined) {
            setSettledEdited(true);
          }
        }}
      >
        <Form.Item name="type" label="类型">
          <Select
            options={[
              {
                value: transaction.type,
                label: TRANSACTION_TYPE_NAMES[transaction.type],
              },
            ]}
            disabled
            virtual={false}
          />
        </Form.Item>
        <Form.Item
          name="amount"
          label="金额"
          rules={amountRules()}
          validateFirst
        >
          <Input />
        </Form.Item>
        {isTransfer ? (
          <>
            <Form.Item
              name="fromAccountId"
              label="转出账户"
              rules={[{ required: true, message: "请选择转出账户" }]}
            >
              <AccountSelect options={fromOptions} />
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
              <AccountSelect options={toOptions} />
            </Form.Item>
          </>
        ) : (
          <>
            <Form.Item
              name="categoryId"
              label="分类"
              rules={[{ required: true, message: "请选择分类" }]}
            >
              <CategorySelect options={categoryOptionsForType} />
            </Form.Item>
            <Form.Item
              name="accountId"
              label="资金账户"
              rules={[{ required: true, message: "请选择资金账户" }]}
            >
              <AccountSelect options={fromOptions} />
            </Form.Item>
            {/* 多币种的账本才有“币种”这一项，预填这一笔的币种（WEB-U53） */}
            {multiCurrency && (
              <Form.Item
                name="currency"
                label="币种"
                rules={[{ required: true, message: "请选择币种" }]}
              >
                <Select options={currencyOptions} virtual={false} />
              </Form.Item>
            )}
            {/* 家庭账本（给了成员档案）才有这一项，必选；转账没有（WEB-U38） */}
            {memberOptions && (
              <Form.Item
                name="memberProfileId"
                label="成员"
                rules={[{ required: true, message: "请选择成员" }]}
              >
                <MemberSelect options={memberOptions} />
              </Form.Item>
            )}
          </>
        )}
        {/* 外币消费（F-005 设计 4.5）：汇率旁标来源，手动来源有“恢复自动汇率”。
            取不到自动汇率（NONE 或请求失败）的提示只给需要自动值的行（恢复中
            或自动来源）——手动来源的行汇率已经手填，这句提示是噪音（评审
            轻微 2 的收窄口径） */}
        {isForeignSpend && ac !== undefined && (
          <>
            {(restoring || transaction.exchangeRateSource === "AUTO") &&
              (fxQueryResult.data?.basis === "NONE" ||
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
                  <Flex align="center" gap={4}>
                    {/* 来源 Tag 挂着无障碍描述的锚点（aria-describedby 指向
                        它，读屏器念得出“自动/手动”） */}
                    <Tag id="exchange-rate-source">{rateTagLabel}</Tag>
                    {/* 恢复按钮只在手动来源时挂载；正在恢复期间藏起来。
                        suffix 属性本身不切换，内部子元素的条件挂载不换输入框
                        的节点，是安全的——要避免的是把 suffix/prefix 属性在
                        “有元素”和“没有”之间切换，那才会换掉输入框的 DOM
                        结构（打到一半丢焦点、丢输入） */}
                    {sourceIsManual && (
                      <Button
                        size="small"
                        style={restoring ? { display: "none" } : undefined}
                        onClick={restoreAutoRate}
                      >
                        恢复自动汇率
                      </Button>
                    )}
                  </Flex>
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
