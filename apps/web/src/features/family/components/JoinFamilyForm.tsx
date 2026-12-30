"use client";

import { Alert, App, Button, Flex, Form, Input, Radio, Select } from "antd";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect, useState } from "react";
import styles from "@/components/form.module.css";
import { ApiError } from "@/lib/api-client";
import { applyApiErrorToForm } from "@/lib/api-form-error";
import { useFormSubmit } from "@/lib/use-form-submit";
import type {
  InvitationAcceptRequest,
  InvitationCheckResponse,
} from "@/lib/api/types.gen";
import { normalizeInvitationCode } from "../invitation-code";
import {
  RELATIONSHIP_OPTIONS,
  relationshipLabel,
  type Relationship,
} from "../relationship-names";
import { acceptInvitation, checkInvitation } from "../api";
import { FormattedDateTime } from "@/features/account-settings/format-time";
import { formatInvitationExpiry } from "./InvitationPanel";

/** 表单里有的字段：服务端错误里能对上输入框的才落到输入框下（照 F-001 的写法）。 */
const FIELDS = ["profileId", "name"] as const;

/** 表单值：二选一，绑定的档案或新建档案的姓名和关系。 */
interface JoinFamilyFormValues {
  profileId?: string;
  name?: string;
  relationship?: Relationship;
}

/** 二选一：绑定已有的档案，还是新建一个。 */
type ProfileChoice = "existing" | "new";

/**
 * 核对邀请不通过时的原因（设计 4.4、WEB-U26）：固定的错误码换成给用户的
 * 话，其余的码（和不是接口错误的情况）显示接口给的说明。
 */
function checkFailureReason(error: unknown): string {
  if (!(error instanceof ApiError)) {
    return "请求没有成功";
  }
  switch (error.code) {
    case "ACC_INVITATION_INVALID":
      return "邀请已过期或已失效，请联系管理员重新生成";
    case "ACC_ALREADY_IN_FAMILY":
      return "请先退出当前家庭";
    case "ACC_MEMBER_LIMIT_EXCEEDED":
      return "家庭已满";
    case "VALIDATION_FAILED":
      return "邀请码格式不对";
    default:
      return error.message;
  }
}

/**
 * 加入页的表单（设计 4.4，WEB-U24 到 WEB-U28、WEB-U44 的第四个表单）：三步
 * 走——进页面就用规范化后的码调 `check`（码在正文里传，不进日志里的路径）；
 * 不通过时显示原因和“去家庭页”的链接；通过时显示家庭名称和有效期至，二选一
 * （绑定已有的档案 / 新建档案，默认绑定、没有未绑定的档案时默认新建），点
 * “加入”调 `accept`。成功后提示一次“已加入 家庭名”（message 挂在根布局的
 * `App` 上、跨导航保留，首页不再提示）并转到首页；失败时说明留在表单上方。
 * 地址里的 `code` 由页面原样交进来，规范化在这里做（接口同一口径）。
 */
export function JoinFamilyForm({
  code,
  nickname,
}: {
  /** 地址里的 `?code=`（还没有规范化）。 */
  code: string;
  /** 当前用户的昵称：新建档案的姓名预填它（FS-ACC-04 输入字段的默认值）。 */
  nickname: string;
}) {
  const router = useRouter();
  const { message } = App.useApp();
  const [form] = Form.useForm<JoinFamilyFormValues>();
  const [formError, setFormError] = useState<string | null>(null);
  const normalizedCode = normalizeInvitationCode(code);
  // 核对的结果和原因：两个都空、码又不为空时就是还在核对（不单独设 checking
  // 的状态，避免在 effect 里同步 setState）
  const [checkResult, setCheckResult] =
    useState<InvitationCheckResponse | null>(null);
  const [checkError, setCheckError] = useState<string | null>(null);
  const [choice, setChoice] = useState<ProfileChoice>("existing");

  // 进页面核对一次邀请；code 来自页面属性，导航之间不会变
  useEffect(() => {
    if (normalizedCode === "") {
      return;
    }
    let cancelled = false;
    checkInvitation({ code: normalizedCode })
      .then((result) => {
        if (cancelled) {
          return;
        }
        setCheckResult(result);
        // 家庭里没有未绑定的档案时“绑定已有的档案”选不了，默认选“新建档案”
        if (result.unboundProfiles.length === 0) {
          setChoice("new");
        }
      })
      .catch((error: unknown) => {
        if (!cancelled) {
          setCheckError(checkFailureReason(error));
        }
      });
    return () => {
      cancelled = true;
    };
  }, [normalizedCode]);

  const { pending, submit } = useFormSubmit<JoinFamilyFormValues>({
    onSubmit: async (values) => {
      setFormError(null);
      if (!checkResult) {
        // 还没核对通过时按钮根本不渲染，这里是程序错误的兜底
        return;
      }
      // profileId 和 newProfile 二选一：只带在用的那个键（接口约定都没有是
      // REQUIRED、都带了是 UNEXPECTED）
      const profileId = values.profileId;
      if (choice === "existing" && profileId === undefined) {
        // 绑定已有的档案却没有选中项：表单的必选规则挡着，这里只是程序错误的兜底
        return;
      }
      const body: InvitationAcceptRequest =
        choice === "existing" && profileId !== undefined
          ? { code: normalizedCode, profileId }
          : {
              code: normalizedCode,
              newProfile: {
                name: (values.name ?? "").trim(),
                relationship: values.relationship ?? "OTHER",
              },
            };
      await acceptInvitation(body);
      // message.success 的返回值（消息关闭的 Promise）不往上交；提示挂在
      // 根布局的 App 上，跳到首页之后还在
      message.success(`已加入 ${checkResult.familyName}`);
      router.replace("/");
      router.refresh();
    },
    onError: (error) => {
      if (!(error instanceof ApiError)) {
        setFormError("请求没有成功");
        return;
      }
      setFormError(applyApiErrorToForm(form, error, FIELDS));
    },
  });

  const goFamilyLink = <Link href="/family">去家庭页</Link>;

  // 没有码：不核对，提示之后去家庭页（WEB-U27）
  if (normalizedCode === "") {
    return (
      <Flex vertical gap={12}>
        <Alert
          type="warning"
          showIcon
          title="邀请码不能为空"
          className={styles.hint}
        />
        {goFamilyLink}
      </Flex>
    );
  }
  // 核对不通过：显示原因和“去家庭页”的链接，不显示家庭名称（WEB-U26）
  if (checkError !== null) {
    return (
      <Flex vertical gap={12}>
        <Alert
          type="warning"
          showIcon
          title={checkError}
          className={styles.hint}
        />
        {goFamilyLink}
      </Flex>
    );
  }
  // 核对中
  if (checkResult === null) {
    return <p>正在核对邀请…</p>;
  }

  const hasUnboundProfiles = checkResult.unboundProfiles.length > 0;

  return (
    <Flex vertical gap={16}>
      {formError && (
        <Alert
          type="error"
          showIcon
          title={formError}
          className={styles.hint}
        />
      )}
      <Flex vertical>
        {/* 家庭名称用大字显示，有效期至的格式照邀请面板（YYYY-MM-DD HH:mm） */}
        <p style={{ fontSize: 20, fontWeight: 600, margin: 0 }}>
          {checkResult.familyName}
        </p>
        <p style={{ margin: 0 }}>
          {`有效期至：`}
          <FormattedDateTime
            iso={checkResult.expiresAt}
            format={formatInvitationExpiry}
          />
        </p>
      </Flex>
      <Form
        form={form}
        layout="vertical"
        onFinish={submit}
        initialValues={{ name: nickname, relationship: "OTHER" }}
      >
        <Form.Item label="加入方式">
          <Radio.Group
            value={choice}
            onChange={(event) => setChoice(event.target.value as ProfileChoice)}
            options={[
              {
                value: "existing",
                label: "绑定已有的档案",
                disabled: !hasUnboundProfiles,
              },
              { value: "new", label: "新建档案" },
            ]}
          />
        </Form.Item>
        {choice === "existing" ? (
          <Form.Item
            name="profileId"
            label="档案"
            rules={[{ required: true, message: "请选择要绑定的档案" }]}
          >
            <Select
              placeholder="选择要绑定的档案"
              options={checkResult.unboundProfiles.map((profile) => ({
                value: profile.id,
                label: `${profile.name}（${relationshipLabel(profile.relationship)}）`,
              }))}
              virtual={false}
            />
          </Form.Item>
        ) : (
          <>
            <Form.Item
              name="name"
              label="姓名"
              rules={[
                { required: true, whitespace: true, message: "请输入姓名" },
              ]}
            >
              <Input />
            </Form.Item>
            <Form.Item name="relationship" label="与本人关系">
              <Select options={RELATIONSHIP_OPTIONS} virtual={false} />
            </Form.Item>
          </>
        )}
        <Button
          type="primary"
          htmlType="submit"
          loading={pending}
          disabled={pending}
          block
        >
          加入
        </Button>
      </Form>
    </Flex>
  );
}
