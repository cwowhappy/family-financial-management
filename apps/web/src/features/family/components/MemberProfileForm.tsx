"use client";

import { Alert, Button, Form, Input, Select } from "antd";
import { useRouter } from "next/navigation";
import { useState } from "react";
import styles from "@/components/form.module.css";
import { ApiError } from "@/lib/api-client";
import { applyApiErrorToForm } from "@/lib/api-form-error";
import { useFormSubmit } from "@/lib/use-form-submit";
import type {
  MemberProfileRequest,
  MemberProfileResponse,
} from "@/lib/api/types.gen";
import { RELATIONSHIP_OPTIONS, type Relationship } from "../relationship-names";
import { createMemberProfile, updateMemberProfile } from "../api";

/** 表单里有的字段：服务端错误里能对上输入框的才落到输入框下（照 F-001 的写法）。 */
const FIELDS = ["name", "birthDate"] as const;

/** 表单值：出生日期选填，不填时提交的正文里没有它。 */
interface MemberProfileFormValues {
  name: string;
  relationship: Relationship;
  birthDate?: string;
}

const BROWSER_DATE_FORMAT = new Intl.DateTimeFormat("en-CA", {
  year: "numeric",
  month: "2-digit",
  day: "2-digit",
});

/**
 * 浏览器时区的“今天”（档案的出生日期不晚于今天，按用户的浏览器算，设计 4.3），
 * 返回 `YYYY-MM-DD`；算法和 `lib/ledger-date` 的“今天”一样（Intl 取部件），
 * 只是不钉时区。
 */
export function todayInBrowserZone(now: Date = new Date()): string {
  const part = (type: Intl.DateTimeFormatPartTypes): string => {
    const value = BROWSER_DATE_FORMAT.formatToParts(now).find(
      (p) => p.type === type,
    )?.value;
    // 选项钉死了年月日，取不到说明环境坏了：按约定抛程序错误，不静默吞掉
    if (value === undefined) {
      throw new Error(`Intl 没有给出浏览器时区日期的某个部件：${type}`);
    }
    return value;
  };
  return `${part("year")}-${part("month")}-${part("day")}`;
}

const BIRTH_DATE_PATTERN = /^\d{4}-\d{2}-\d{2}$/;

/** 出生日期的校验（WEB-U20）：选填；填了要像日期，且不晚于浏览器时区的今天。 */
function birthDateRules() {
  return [
    { pattern: BIRTH_DATE_PATTERN, message: "出生日期的格式是 YYYY-MM-DD" },
    {
      validator: (_rule: unknown, value?: string) =>
        !value ||
        !BIRTH_DATE_PATTERN.test(value) ||
        value <= todayInBrowserZone()
          ? Promise.resolve()
          : Promise.reject(new Error("出生日期不能晚于今天")),
    },
  ];
}

/**
 * 成员档案的表单（设计 4.3 的第四块，新增和编辑共用，WEB-U20、WEB-U23、
 * WEB-U44 的第三个表单）：姓名（1 到 20 个字）、与本人关系（默认“其他”）、
 * 出生日期（选填，格式 `YYYY-MM-DD`、不晚于今天）。编辑是整体替换：没改的
 * 字段也带上；没有出生日期时正文里不带 `birthDate` 键（等于清掉）。提交中
 * 再提交只发一次（`useFormSubmit` 的护栏）；成功后重新取数（`router.refresh()`）
 * 并通知父组件收起表单（`onSaved`，理由同 `EditFamilyForm`）；接口的说明
 * （`ACC_PROFILE_LIMIT_EXCEEDED` 等）显示在表单旁边。
 */
export function MemberProfileForm({
  profile,
  onCancel,
  onSaved,
}: {
  /** 编辑时传这一份档案；不传是新增。 */
  profile?: MemberProfileResponse;
  onCancel: () => void;
  /** 提交成功（重新取数已发起）之后由父组件收起表单。 */
  onSaved: () => void;
}) {
  const router = useRouter();
  const [form] = Form.useForm<MemberProfileFormValues>();
  const [formError, setFormError] = useState<string | null>(null);

  const { pending, submit } = useFormSubmit<MemberProfileFormValues>({
    onSubmit: async (values) => {
      setFormError(null);
      const body: MemberProfileRequest = {
        name: values.name.trim(),
        relationship: values.relationship ?? "OTHER",
        // 选填项不带：正文里没有 birthDate 等于清掉出生日期（整体替换）
        ...(values.birthDate ? { birthDate: values.birthDate } : {}),
      };
      if (profile) {
        await updateMemberProfile(profile.id, body);
      } else {
        await createMemberProfile(body);
      }
      // 成功后重新取数：列表（新增的、改过的）和家庭信息的计数都由服务端重新渲染
      router.refresh();
      onSaved();
    },
    onError: (error) => {
      if (!(error instanceof ApiError)) {
        setFormError("请求没有成功");
        return;
      }
      setFormError(applyApiErrorToForm(form, error, FIELDS));
    },
  });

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
        initialValues={{
          name: profile?.name,
          relationship: profile?.relationship ?? "OTHER",
          birthDate: profile?.birthDate ?? undefined,
        }}
      >
        <Form.Item
          name="name"
          label="姓名"
          rules={[
            { required: true, whitespace: true, message: "请输入姓名" },
            {
              // 和家庭名称的表单同形：超长在客户端就拦下，不等接口的 SIZE 说明
              validator: (_rule: unknown, value?: string) =>
                (value ?? "").trim().length > 20
                  ? Promise.reject(new Error("姓名最多 20 个字"))
                  : Promise.resolve(),
            },
          ]}
        >
          <Input />
        </Form.Item>
        <Form.Item name="relationship" label="与本人关系">
          <Select options={RELATIONSHIP_OPTIONS} virtual={false} />
        </Form.Item>
        <Form.Item
          name="birthDate"
          label="出生日期"
          extra="选填，格式 YYYY-MM-DD，不晚于今天"
          rules={birthDateRules()}
        >
          <Input placeholder="YYYY-MM-DD" />
        </Form.Item>
        <Button
          type="primary"
          htmlType="submit"
          loading={pending}
          disabled={pending}
        >
          保存
        </Button>
        <Button onClick={onCancel} disabled={pending}>
          取消
        </Button>
      </Form>
    </>
  );
}
