"use client";

import Decimal from "decimal.js";
import { Alert, Button, Flex, Form, Input, InputNumber, Select } from "antd";
import { useRouter } from "next/navigation";
import { useState } from "react";
import styles from "@/components/form.module.css";
import { useCurrentLedger } from "@/features/app-shell/components/current-ledger";
import {
  ACCOUNT_ICONS,
  type AccountIconKey,
  type AccountTypeValue,
  defaultIconFor,
} from "@/features/accounts/account-icons";
import { ACCOUNT_TYPE_NAMES } from "@/features/accounts/account-type-names";
import { ApiError } from "@/lib/api-client";
import { applyApiErrorToForm } from "@/lib/api-form-error";
import {
  AMOUNT_PATTERN,
  amountRulesForDecimals,
  plainAmount,
  positiveAmount,
} from "@/lib/amount-rules";
import { todayInLedgerZone } from "@/lib/ledger-date";
import { useFormSubmit } from "@/lib/use-form-submit";
import type {
  AccountResponse,
  CreateAccountRequest,
  UpdateAccountRequest,
} from "@/lib/api/types.gen";
import { createAccount, updateAccount } from "../api";
import { currencyNameOf, decimalsOf, useCurrencies } from "../../currency/api";

/** 表单里有的字段：服务端错误里能对上输入框的才落到输入框下（照 F-001 的写法）。 */
const FIELDS = [
  "name",
  "type",
  "currency",
  "icon",
  "openingBalance",
  "openingDate",
  "sortOrder",
  "creditLimit",
  "statementDay",
  "dueDay",
  "minPaymentRatio",
] as const;

/** 期初日期和账单日、还款日的写法。 */
const DATE_PATTERN = /^\d{4}-\d{2}-\d{2}$/;
const DAY_PATTERN = /^\d{1,2}$/;

/** 已有交易的账户锁掉的控件旁边显示的说明（WEB-U14）。 */
const LOCKED_NOTE = "已有交易，不能修改";

/** 表单值：金额和日期都是接口要的字符串，原样进原样出（设计 4.3）。 */
interface AccountFormValues {
  name: string;
  type: AccountTypeValue;
  currency: string;
  icon: AccountIconKey;
  openingBalance: string;
  openingDate: string;
  sortOrder?: number;
  creditLimit?: string;
  statementDay?: string;
  dueDay?: string;
  minPaymentRatio?: string;
}

/** 表单上方列受影响交易的错误（WEB-U15）：说明和明细都来自接口，不自己写文案。 */
interface OpeningTransactionsError {
  title: string;
  items: string[];
}

/** 类型的选项：五种类型照枚举的顺序。 */
const TYPE_OPTIONS = (
  Object.entries(ACCOUNT_TYPE_NAMES) as [AccountTypeValue, string][]
).map(([value, label]) => ({ value, label }));

/** 图标的选项：当前类型的默认图标排在最前，其余的跟在后面（设计 4.3）。 */
function iconOptions(type: AccountTypeValue) {
  const first = defaultIconFor(type);
  const rest = (Object.keys(ACCOUNT_ICONS) as AccountIconKey[]).filter(
    (key) => key !== first,
  );
  return [first, ...rest].map((key) => ({
    value: key,
    label: ACCOUNT_ICONS[key],
  }));
}

/** 接口存的是比例（0.10），表单按百分比显示和输入（需求第 3 条）。 */
function percentOf(ratio: string | null): string {
  return ratio ? new Decimal(ratio).mul(100).toString() : "10";
}

function ratioOf(percent: string): string {
  return new Decimal(percent).div(100).toString();
}

/**
 * 添加和编辑账户的表单（设计 4.2、4.3）：账本的标识和启用的币种从当前账本的
 * 上下文读；金额类的字段用文本框，提交时原样作为字符串。接口的错误里，
 * `ACT_OPENING_DATE_AFTER_TRANSACTIONS` 的受影响交易和 `ACT_NAME_DUPLICATE`
 * 由表单自己安排位置（WEB-U15、WEB-U16），其余照 F-001 落回表单。
 */
/**
 * 编辑模式必须带上账户，新建模式不用：属性收成判别的联合，提交时不用再判空。
 */
export function AccountForm({
  mode,
  account,
}:
  | {
      mode: "create";
      account?: undefined;
    }
  | {
      mode: "edit";
      account: AccountResponse;
    }) {
  const ledger = useCurrentLedger();
  const router = useRouter();
  const [form] = Form.useForm<AccountFormValues>();
  const [formError, setFormError] = useState<string | null>(null);
  const [openingTransactions, setOpeningTransactions] =
    useState<OpeningTransactionsError | null>(null);

  // 币种的名称和小数位来自清单的缓存（F-005 设计 4.10）：调 useCurrencies 触发
  // 取数，数据到手（写进模块的字典）后组件重渲染，金额字段的规则和文案才按
  // 所选币种来；清单没到手时小数位回落 2（大多数币种都是两位，和现状一致）
  useCurrencies();

  const initialType = account?.type ?? "DEBIT_CARD";
  // 图标的选项顺序、期初余额的叫法、条款字段的出现都跟着类型走
  const type = Form.useWatch("type", { form, preserve: true }) ?? initialType;
  // 期初余额、信用额度的校验按所选账户的币种（F-005 设计 4.6、4.9）
  const currency =
    Form.useWatch("currency", { form, preserve: true }) ?? ledger.baseCurrency;
  const currencyName = currencyNameOf(currency);
  const decimals = decimalsOf(currency);
  const isCredit = type === "CREDIT_CARD";
  // 有交易的账户锁住类型和币种（FS-ACT-01）；已归档的账户期初两项只读（需求第 9 条）
  const typeLocked = mode === "edit" && (account?.hasTransactions ?? false);
  const openingLocked = mode === "edit" && account?.status === "ARCHIVED";
  const openingLabel = isCredit ? "期初欠款" : "期初余额";

  const initialValues: AccountFormValues =
    mode === "edit" && account
      ? {
          name: account.name,
          type: account.type,
          currency: account.currency,
          // 接口只存预置集的键；不在集合里时按类型回到默认的，不让选择框空着
          icon: ACCOUNT_ICONS[account.icon as AccountIconKey]
            ? (account.icon as AccountIconKey)
            : defaultIconFor(account.type),
          // 金额带着接口（数据库列）的小数位，先规范成表单能接受的写法再预填
          // （否则会被自己的“小数最多 N 位小数”拦下，见 `plainAmount` 的注释）
          openingBalance: plainAmount(account.openingBalance),
          openingDate: account.openingDate,
          sortOrder: account.sortOrder,
          creditLimit:
            account.creditLimit == null
              ? undefined
              : plainAmount(account.creditLimit),
          statementDay:
            account.statementDay == null
              ? undefined
              : String(account.statementDay),
          dueDay: account.dueDay == null ? undefined : String(account.dueDay),
          minPaymentRatio: percentOf(account.minPaymentRatio),
        }
      : {
          name: "",
          type: "DEBIT_CARD",
          currency: ledger.baseCurrency,
          icon: defaultIconFor("DEBIT_CARD"),
          openingBalance: "0",
          openingDate: todayInLedgerZone(),
          minPaymentRatio: "10",
        };

  const { pending, submit } = useFormSubmit<AccountFormValues>({
    // 只管发请求和成功之后的事（跳转、刷新）
    onSubmit: async (values) => {
      setFormError(null);
      setOpeningTransactions(null);
      const shared = {
        name: values.name,
        type: values.type,
        currency: values.currency,
        icon: values.icon,
        openingBalance: values.openingBalance,
        openingDate: values.openingDate,
      };
      // 条款字段只在信用卡的请求里出现：从信用卡改成别的类型时正文里不带
      // （缺省的比例（选填）由接口按 10% 补，空着就不传）
      const creditTerms = isCredit
        ? {
            creditLimit: values.creditLimit,
            statementDay: Number(values.statementDay),
            dueDay: Number(values.dueDay),
            ...(values.minPaymentRatio?.trim()
              ? { minPaymentRatio: ratioOf(values.minPaymentRatio) }
              : {}),
          }
        : {};
      if (mode === "create") {
        const body: CreateAccountRequest = { ...shared, ...creditTerms };
        await createAccount(ledger.id, body);
      } else {
        const body: UpdateAccountRequest = {
          ...shared,
          sortOrder: Number(values.sortOrder),
          ...creditTerms,
        };
        await updateAccount(ledger.id, account.id, body);
      }
      // 成功后回到账户管理，刷新让服务端重新取数（设计 4.2）
      router.push("/accounts");
      router.refresh();
    },
    // 失败时错误的落位（WEB-U15、WEB-U16 各有自己的位置）
    onError: (error) => {
      if (!(error instanceof ApiError)) {
        setFormError("请求没有成功");
        return;
      }
      if (error.code === "ACT_OPENING_DATE_AFTER_TRANSACTIONS") {
        // WEB-U15：受影响的交易列在表单上方，不落到期初日期的输入框下
        setOpeningTransactions({
          title: error.message,
          items: error.details.map((detail) => detail.message),
        });
        return;
      }
      if (error.code === "ACT_NAME_DUPLICATE") {
        // WEB-U16：重名的说明落在名称的输入框下面，不上浮到表单上方
        form.setFields([{ name: "name", errors: [error.message] }]);
        return;
      }
      setFormError(applyApiErrorToForm(form, error, FIELDS));
    },
  });

  return (
    <>
      {openingTransactions ? (
        <Alert
          type="error"
          showIcon
          title={openingTransactions.title}
          description={
            <ul className={styles.detailList}>
              {openingTransactions.items.map((item, index) => (
                <li key={index}>{item}</li>
              ))}
            </ul>
          }
          className={styles.hint}
        />
      ) : (
        formError && (
          <Alert
            type="error"
            showIcon
            title={formError}
            className={styles.hint}
          />
        )
      )}
      <Form
        form={form}
        layout="vertical"
        onFinish={submit}
        initialValues={initialValues}
      >
        <Form.Item
          name="name"
          label="名称"
          rules={[
            { required: true, whitespace: true, message: "请输入名称" },
            { max: 20, message: "名称最多 20 个字" },
          ]}
        >
          <Input maxLength={20} />
        </Form.Item>
        <Form.Item
          name="type"
          label="类型"
          extra={typeLocked ? LOCKED_NOTE : undefined}
          rules={[{ required: true, message: "请选择类型" }]}
        >
          <Select
            options={TYPE_OPTIONS}
            disabled={typeLocked}
            virtual={false}
            onChange={(next: AccountTypeValue) =>
              // 类型变了图标的预选跟着变（WEB-U13）
              form.setFieldValue("icon", defaultIconFor(next))
            }
          />
        </Form.Item>
        <Form.Item
          name="currency"
          label="币种"
          rules={[{ required: true, message: "请选择币种" }]}
        >
          <Select
            options={ledger.enabledCurrencies.map((code) => ({
              value: code,
              label: code,
            }))}
            disabled={typeLocked}
            virtual={false}
          />
        </Form.Item>
        <Form.Item name="icon" label="图标">
          <Select options={iconOptions(type)} virtual={false} />
        </Form.Item>
        <Form.Item
          name="openingBalance"
          label={openingLabel}
          rules={[
            {
              required: true,
              message: isCredit ? "请输入期初欠款" : "请输入期初余额",
            },
            // 期初可负（signed 不带“大于 0”那条）：取工厂的数字、整数位、
            // 小数位三条，required 沿用自己的文案（F-005 设计 4.9、WEB-U64）
            ...amountRulesForDecimals(decimals, currencyName, {
              signed: true,
            }).slice(1, 4),
          ]}
        >
          <Input disabled={openingLocked} />
        </Form.Item>
        <Form.Item
          name="openingDate"
          label="期初日期"
          rules={[
            { required: true, message: "请输入期初日期" },
            { pattern: DATE_PATTERN, message: "期初日期的格式是 YYYY-MM-DD" },
            {
              validator: (_rule, value?: string) =>
                !value ||
                !DATE_PATTERN.test(value) ||
                value <= todayInLedgerZone()
                  ? Promise.resolve()
                  : Promise.reject(new Error("期初日期不能晚于今天")),
            },
          ]}
        >
          <Input placeholder="YYYY-MM-DD" disabled={openingLocked} />
        </Form.Item>
        {mode === "edit" && (
          <Form.Item
            name="sortOrder"
            label="排序"
            rules={[{ required: true, message: "请输入排序" }]}
          >
            <InputNumber precision={0} />
          </Form.Item>
        )}
        {isCredit && (
          <>
            <Form.Item
              name="creditLimit"
              label="额度"
              // 带负号的输入同时不符合格式、也不大于 0，只报命中的第一条
              validateFirst
              rules={[
                { required: true, message: "请输入额度" },
                // 数字、整数位、小数位三条按所选币种（WEB-U64 的“美元最多 2 位小数”）
                ...amountRulesForDecimals(decimals, currencyName).slice(1, 4),
                positiveAmount("额度要大于 0"),
              ]}
            >
              <Input />
            </Form.Item>
            <Flex gap={16} align="start">
              <Form.Item
                name="statementDay"
                label="账单日"
                rules={[
                  { required: true, message: "请输入账单日" },
                  {
                    validator: (_rule, value?: string) =>
                      value &&
                      DAY_PATTERN.test(value) &&
                      Number(value) >= 1 &&
                      Number(value) <= 28
                        ? Promise.resolve()
                        : Promise.reject(
                            new Error("账单日要是 1 到 28 的整数"),
                          ),
                  },
                ]}
              >
                <Input />
              </Form.Item>
              <Form.Item
                name="dueDay"
                label="还款日"
                rules={[
                  { required: true, message: "请输入还款日" },
                  {
                    validator: (_rule, value?: string) =>
                      value &&
                      DAY_PATTERN.test(value) &&
                      Number(value) >= 1 &&
                      Number(value) <= 28
                        ? Promise.resolve()
                        : Promise.reject(
                            new Error("还款日要是 1 到 28 的整数"),
                          ),
                  },
                ]}
              >
                <Input />
              </Form.Item>
            </Flex>
            <Form.Item
              name="minPaymentRatio"
              label="最低还款额比例（%）"
              rules={[
                {
                  validator: (_rule, value?: string) => {
                    if (!value?.trim()) {
                      return Promise.resolve(); // 选填，缺省由接口按 10% 补
                    }
                    if (!AMOUNT_PATTERN.test(value)) {
                      return Promise.reject(
                        new Error("比例要是数字，整数最多 15 位、小数最多两位"),
                      );
                    }
                    return new Decimal(value).gt(0) &&
                      new Decimal(value).lte(100)
                      ? Promise.resolve()
                      : Promise.reject(new Error("比例要大于 0 且不大于 100"));
                  },
                },
              ]}
            >
              <Input />
            </Form.Item>
          </>
        )}
        <Button
          type="primary"
          htmlType="submit"
          loading={pending}
          disabled={pending}
        >
          保存
        </Button>
      </Form>
    </>
  );
}
