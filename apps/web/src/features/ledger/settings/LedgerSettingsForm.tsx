"use client";

import {
  Alert,
  Button,
  Card,
  Descriptions,
  Flex,
  Form,
  Select,
  Typography,
} from "antd";
import { useRouter } from "next/navigation";
import { useState } from "react";
import styles from "@/components/form.module.css";
import { updateLedgerSettings } from "@/features/ledger/api";
import { ApiError } from "@/lib/api-client";
import { useFormSubmit } from "@/lib/use-form-submit";
import type {
  CurrencyResponse,
  FamilyResponse,
  LedgerResponse,
} from "@/lib/api/types.gen";

/** 账本类型的中文（文案同 LedgerOverview 的清单，各自一份，不改它的行为）。 */
const LEDGER_TYPE_NAMES: Record<string, string> = {
  PERSONAL: "个人账本",
  FAMILY: "家庭账本",
};

/** 表单值：启用的币种是清单里的代码。 */
interface LedgerSettingsValues {
  enabledCurrencies: string[];
}

/**
 * 账本设置（设计 4.2）：账本的类型和名称是只读文本（家庭账本的名称随家庭，
 * 没有改它们的入口）；本位币只读显示、没有更换本位币的控件（需求第 46 条，
 * M1 固定人民币）；启用的币种是整体替换的多选，选项是币种清单的全量、已启用
 * 的预选。家庭账本按页面传来的角色判：管理员可编辑，成员和只读看得到设置但
 * 改不了（需求第 4 条），个人账本恒可编辑。
 *
 * 币种的名称从页面取好传来的 `currencies` 里找（服务端渲染那一遍模块字典是
 * 空的，不能用 `currencyNameOf`）。保存成功后刷新服务端的取数；失败时
 * `SET_CURRENCY_IN_USE` 的明细是在用的每个币种一条（`field` 相同，不能走
 * `fieldErrorsOf`，会互相覆盖），把每条的说明用“；”连成一句显示在表单上方。
 */
export function LedgerSettingsForm({
  ledger,
  currencies,
  role,
}: {
  ledger: LedgerResponse;
  /** 币种清单（服务端页面从 `GET /currencies` 取来）：名称从这里找。 */
  currencies: CurrencyResponse[];
  /** 家庭账本里当前用户的角色；个人账本不传（恒可编辑）。 */
  role?: FamilyResponse["myRole"];
}) {
  const router = useRouter();
  const [saved, setSaved] = useState(false);
  const [formError, setFormError] = useState<string | null>(null);
  const editable = role === undefined || role === "ADMIN";
  const currencyNames = new Map(currencies.map((c) => [c.code, c.name]));
  /** 本位币的显示：清单里有中文名的显示成“人民币（CNY）”，没有的只显示代码。 */
  const baseCurrencyName = currencyNames.get(ledger.baseCurrency);
  const baseCurrencyLabel = baseCurrencyName
    ? `${baseCurrencyName}（${ledger.baseCurrency}）`
    : ledger.baseCurrency;

  const { pending, submit } = useFormSubmit<LedgerSettingsValues>({
    // 只管发请求和成功之后的事（刷新）；错误状态由它在这里清掉
    onSubmit: async (values) => {
      setSaved(false);
      setFormError(null);
      await updateLedgerSettings(ledger.id, {
        enabledCurrencies: values.enabledCurrencies,
      });
      setSaved(true);
      router.refresh();
    },
    // 失败不刷新：表单的勾选保持，明细落在表单上方
    onError: (error) => {
      if (!(error instanceof ApiError)) {
        setFormError("请求没有成功");
        return;
      }
      setFormError(
        error.details.length === 0
          ? error.message
          : error.details.map((detail) => detail.message).join("；"),
      );
    },
  });

  return (
    <Card title="账本设置">
      <Flex vertical gap={16}>
        {saved && (
          <Alert
            type="success"
            showIcon
            title="已保存"
            className={styles.hint}
          />
        )}
        {formError && (
          <Alert
            type="error"
            showIcon
            title={formError}
            className={styles.hint}
          />
        )}
        <Descriptions
          column={1}
          items={[
            {
              key: "type",
              label: "类型",
              children: LEDGER_TYPE_NAMES[ledger.type] ?? ledger.type,
            },
            {
              key: "name",
              label: "名称",
              children: (
                <Flex align="center" gap={8}>
                  <span>{ledger.name}</span>
                  {ledger.type === "FAMILY" && (
                    <Typography.Text type="secondary">
                      随家庭名称
                    </Typography.Text>
                  )}
                </Flex>
              ),
            },
            {
              key: "baseCurrency",
              label: "本位币",
              children: baseCurrencyLabel,
            },
          ]}
        />
        {/* key 挂账本标识和启用清单：antd 的 Form 只在挂载时读 initialValues，
            保存成功刷新带回新的清单、或在别处改过设置后进来，表单的预选都要
            跟着当前的账本走 */}
        <Form<LedgerSettingsValues>
          key={`${ledger.id}:${ledger.enabledCurrencies.join(",")}`}
          layout="vertical"
          onFinish={submit}
          initialValues={{ enabledCurrencies: ledger.enabledCurrencies }}
        >
          <Form.Item
            name="enabledCurrencies"
            label="启用的币种"
            rules={[
              { required: true, message: "启用的币种至少要有一个" },
              {
                // 和接口侧 SET_BASE_CURRENCY_NOT_ENABLED 同一个意思，前端先拦一次；
                // 全部清空时只报上面“至少要有一个”那一条，不叠这一句
                validator: (_rule, value?: string[]) =>
                  !value ||
                  value.length === 0 ||
                  value.includes(ledger.baseCurrency)
                    ? Promise.resolve()
                    : Promise.reject(new Error("本位币不能停用")),
              },
            ]}
          >
            <Select
              mode="multiple"
              options={currencies.map((currency) => ({
                value: currency.code,
                label: `${currency.name} ${currency.code}`,
              }))}
              disabled={!editable}
              virtual={false}
            />
          </Form.Item>
          {editable && (
            <Button
              type="primary"
              htmlType="submit"
              loading={pending}
              disabled={pending}
            >
              保存
            </Button>
          )}
        </Form>
      </Flex>
    </Card>
  );
}
