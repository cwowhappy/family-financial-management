import type { ReactElement } from "react";
import {
  act,
  fireEvent,
  render,
  screen,
  waitFor,
} from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { ConfigProvider } from "antd";
import { ApiError } from "@/lib/api-client";
import type { MemberProfileRequest } from "@/lib/api/types.gen";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { createMemberProfile, updateMemberProfile } from "../api";
import { aMemberProfile } from "../test-fixtures";
import { MemberProfileForm, todayInBrowserZone } from "./MemberProfileForm";

// 成功后的回调和刷新换成替身：看它们有没有被调
const refresh = vi.hoisted(() => vi.fn());
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn(), refresh }),
}));

// 接口的调用一律用替身，不访问真实的接口服务（测试规范第 3 章第 7 条）
vi.mock("../api", () => ({
  createMemberProfile: vi.fn(),
  updateMemberProfile: vi.fn(),
}));

const onCancel = vi.fn();
const onSaved = vi.fn();

/** 测试用的渲染：关掉波纹动效（jsdom 没有伪元素的计算样式）和两字按钮自动加的空格。 */
function renderForm(ui: ReactElement) {
  return render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      {ui}
    </ConfigProvider>,
  );
}

/** 浏览器时区的明天（和 todayInBrowserZone 同一套算法，往后拨一天；中午起算避免月底跨月误差）。 */
function tomorrowInBrowserZone(): string {
  const today = todayInBrowserZone();
  const date = new Date(`${today}T12:00:00`);
  date.setDate(date.getDate() + 1);
  const part = (type: Intl.DateTimeFormatPartTypes): string =>
    new Intl.DateTimeFormat("en-CA", {
      year: "numeric",
      month: "2-digit",
      day: "2-digit",
    })
      .formatToParts(date)
      .find((p) => p.type === type)?.value ?? "";
  return `${part("year")}-${part("month")}-${part("day")}`;
}

describe("成员档案表单（新增和编辑共用）：WEB-U20、WEB-U23、WEB-U44 的第三个表单", () => {
  beforeEach(() => {
    vi.mocked(createMemberProfile).mockReset();
    vi.mocked(updateMemberProfile).mockReset();
    refresh.mockClear();
    onCancel.mockClear();
    onSaved.mockClear();
  });

  it("姓名留空提交：提示“请输入姓名”，没有调接口（WEB-U20）", async () => {
    const user = userEvent.setup();
    renderForm(<MemberProfileForm onCancel={onCancel} onSaved={onSaved} />);

    await user.click(screen.getByRole("button", { name: "保存" }));

    expect(await screen.findByText("请输入姓名")).toBeInTheDocument();
    expect(createMemberProfile).not.toHaveBeenCalled();
    expect(refresh).not.toHaveBeenCalled();
    expect(onSaved).not.toHaveBeenCalled();
  });

  it("姓名输 21 个字提交：提示“姓名最多 20 个字”，没有调接口（WEB-U20）", async () => {
    const user = userEvent.setup();
    renderForm(<MemberProfileForm onCancel={onCancel} onSaved={onSaved} />);

    await user.type(screen.getByLabelText("姓名"), "张".repeat(21));
    await user.click(screen.getByRole("button", { name: "保存" }));

    expect(await screen.findByText("姓名最多 20 个字")).toBeInTheDocument();
    expect(createMemberProfile).not.toHaveBeenCalled();
    expect(onSaved).not.toHaveBeenCalled();
  });

  it("姓名输“小张”、出生日期选明天提交：提示出生日期不能晚于今天，没有调接口（WEB-U20）", async () => {
    const user = userEvent.setup();
    renderForm(<MemberProfileForm onCancel={onCancel} onSaved={onSaved} />);

    await user.type(screen.getByLabelText("姓名"), "小张");
    await user.type(screen.getByLabelText("出生日期"), tomorrowInBrowserZone());
    await user.click(screen.getByRole("button", { name: "保存" }));

    expect(await screen.findByText("出生日期不能晚于今天")).toBeInTheDocument();
    expect(createMemberProfile).not.toHaveBeenCalled();
    expect(onSaved).not.toHaveBeenCalled();
  });

  it("只输“小张”提交：调新增的接口一次，正文只有姓名和默认的关系“其他”，没有 birthDate 键；成功后刷新并通知收起（WEB-U20）", async () => {
    const user = userEvent.setup();
    vi.mocked(createMemberProfile).mockResolvedValue(aMemberProfile());
    renderForm(<MemberProfileForm onCancel={onCancel} onSaved={onSaved} />);

    await user.type(screen.getByLabelText("姓名"), "小张");
    await user.click(screen.getByRole("button", { name: "保存" }));

    await waitFor(() => expect(createMemberProfile).toHaveBeenCalledTimes(1));
    // 整正文精确匹配：正文里只有姓名和关系（评审轻微 4）
    expect(vi.mocked(createMemberProfile)).toHaveBeenCalledWith({
      name: "小张",
      relationship: "OTHER",
    });
    // 缺键和 undefined 在 toEqual 里相等，"没有 birthDate 键"要用 in 强断言兜住
    const body = vi.mocked(createMemberProfile).mock
      .calls[0]?.[0] as MemberProfileRequest;
    expect("birthDate" in body).toBe(false);
    await waitFor(() => expect(refresh).toHaveBeenCalledTimes(1));
    await waitFor(() => expect(onSaved).toHaveBeenCalledTimes(1));
  });

  it("家庭已有 20 个档案时再提交一个合法的：接口的说明显示在表单旁边，不刷新、不收起（WEB-U20）", async () => {
    const user = userEvent.setup();
    vi.mocked(createMemberProfile).mockRejectedValue(
      new ApiError("ACC_PROFILE_LIMIT_EXCEEDED", "家庭成员最多 20 个档案"),
    );
    renderForm(<MemberProfileForm onCancel={onCancel} onSaved={onSaved} />);

    await user.type(screen.getByLabelText("姓名"), "小张");
    await user.click(screen.getByRole("button", { name: "保存" }));

    const message = await screen.findByText("家庭成员最多 20 个档案");
    expect(message.closest(".ant-alert")).toBeInTheDocument();
    expect(refresh).not.toHaveBeenCalled();
    expect(onSaved).not.toHaveBeenCalled();
  });

  it("关系默认“其他”，选“子女”后提交的正文里是 CHILD", async () => {
    const user = userEvent.setup();
    vi.mocked(createMemberProfile).mockResolvedValue(aMemberProfile());
    renderForm(<MemberProfileForm onCancel={onCancel} onSaved={onSaved} />);

    await user.type(screen.getByLabelText("姓名"), "小张");
    await user.click(screen.getByRole("combobox", { name: "与本人关系" }));
    await user.click(await screen.findByRole("option", { name: "子女" }));
    await user.click(screen.getByRole("button", { name: "保存" }));

    await waitFor(() => expect(createMemberProfile).toHaveBeenCalledTimes(1));
    const body = vi.mocked(createMemberProfile).mock
      .calls[0]?.[0] as MemberProfileRequest;
    expect(body.relationship).toBe("CHILD");
  });

  it("编辑：各字段预填这一笔档案的值，只改姓名保存——调修改的接口一次，没改的关系和出生日期也带上（整体替换，WEB-U23）", async () => {
    const user = userEvent.setup();
    vi.mocked(updateMemberProfile).mockResolvedValue(aMemberProfile());
    renderForm(
      <MemberProfileForm
        profile={aMemberProfile({
          id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c74",
          name: "小张",
          relationship: "CHILD",
          birthDate: "2018-05-06",
        })}
        onCancel={onCancel}
        onSaved={onSaved}
      />,
    );

    expect(screen.getByLabelText("姓名")).toHaveValue("小张");
    expect(screen.getByLabelText("出生日期")).toHaveValue("2018-05-06");
    await user.clear(screen.getByLabelText("姓名"));
    await user.type(screen.getByLabelText("姓名"), "新名字");
    await user.click(screen.getByRole("button", { name: "保存" }));

    await waitFor(() => expect(updateMemberProfile).toHaveBeenCalledTimes(1));
    expect(updateMemberProfile).toHaveBeenCalledWith(
      "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c74",
      { name: "新名字", relationship: "CHILD", birthDate: "2018-05-06" },
    );
    await waitFor(() => expect(refresh).toHaveBeenCalledTimes(1));
    await waitFor(() => expect(onSaved).toHaveBeenCalledTimes(1));
  });

  it("编辑没有出生日期的档案、不加出生日期：正文里没有 birthDate 键（整体替换=清掉）", async () => {
    const user = userEvent.setup();
    vi.mocked(updateMemberProfile).mockResolvedValue(aMemberProfile());
    renderForm(
      <MemberProfileForm
        profile={aMemberProfile({ name: "小张" })}
        onCancel={onCancel}
        onSaved={onSaved}
      />,
    );

    await user.click(screen.getByRole("button", { name: "保存" }));

    await waitFor(() => expect(updateMemberProfile).toHaveBeenCalledTimes(1));
    const body = vi.mocked(updateMemberProfile).mock.calls[0]?.[1] as
      MemberProfileRequest | undefined;
    expect(body?.name).toBe("小张");
    expect("birthDate" in (body ?? {})).toBe(false);
  });

  it("提交中再触发一次提交事件：接口只被调一次，成功后照旧刷新（WEB-U44 的第三个表单）", async () => {
    const user = userEvent.setup();
    let resolveSubmit!: (
      value: Awaited<ReturnType<typeof createMemberProfile>>,
    ) => void;
    vi.mocked(createMemberProfile).mockImplementation(
      () =>
        new Promise<Awaited<ReturnType<typeof createMemberProfile>>>(
          (resolve) => {
            resolveSubmit = resolve;
          },
        ),
    );
    const view = renderForm(
      <MemberProfileForm onCancel={onCancel} onSaved={onSaved} />,
    );

    await user.type(screen.getByLabelText("姓名"), "小张");
    // 在输入框里按回车提交（隐式提交会去点默认的提交按钮）
    await user.type(screen.getByLabelText("姓名"), "{enter}");
    await waitFor(() => expect(createMemberProfile).toHaveBeenCalledTimes(1));
    // 提交函数还没有返回时再触发一次提交（这一刻按钮已禁用，不经过按钮）
    const formElement = view.container.querySelector("form");
    expect(formElement).not.toBeNull();
    fireEvent.submit(formElement as HTMLFormElement);
    await act(async () => {
      await new Promise((resolve) => {
        setTimeout(resolve, 0);
      });
    });
    expect(createMemberProfile).toHaveBeenCalledTimes(1);

    resolveSubmit(aMemberProfile());
    await waitFor(() => expect(refresh).toHaveBeenCalledTimes(1));
  });

  it("点“取消”通知父组件收起，不调接口", async () => {
    const user = userEvent.setup();
    renderForm(
      <MemberProfileForm
        profile={aMemberProfile()}
        onCancel={onCancel}
        onSaved={onSaved}
      />,
    );

    await user.click(screen.getByRole("button", { name: "取消" }));

    expect(onCancel).toHaveBeenCalledTimes(1);
    expect(updateMemberProfile).not.toHaveBeenCalled();
    expect(createMemberProfile).not.toHaveBeenCalled();
  });
});
