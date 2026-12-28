import { render, screen } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import RegisterPage from "./page";

// 注册表单换成有内容的替身：页面交给它什么，看替身收到的属性
// （表单本身的行为由 RegisterForm.test.tsx 锁着，这里只测接线）
const registerFormProps = vi.hoisted(() => vi.fn());
vi.mock("@/features/auth/components/RegisterForm", () => ({
  RegisterForm: (props: { next: string }) => {
    registerFormProps(props);
    return <p>注册表单（next={props.next}）</p>;
  },
}));

/** 渲染注册页：searchParams 按用例给。 */
async function renderPage(searchParams: Record<string, string | string[]>) {
  const ui = await RegisterPage({
    // PageProps 的 params 这个页面用不到，按生成的类型补一个空的
    params: Promise.resolve({}),
    searchParams: Promise.resolve(searchParams),
  });
  render(ui);
}

describe("注册页（WEB-U29、设计 4.7）", () => {
  beforeEach(() => {
    registerFormProps.mockClear();
  });

  it("读 ?next= 交给表单：站内的路径带查询串原样（注册成功后回到加入页）", async () => {
    await renderPage({ next: "/join?code=ABCDEFGH" });

    expect(registerFormProps).toHaveBeenCalledWith({
      next: "/join?code=ABCDEFGH",
    });
    expect(
      screen.getByText("注册表单（next=/join?code=ABCDEFGH）"),
    ).toBeInTheDocument();
  });

  it("没带 next 时交给表单的是首页（缺省回首页）", async () => {
    await renderPage({});

    expect(registerFormProps).toHaveBeenCalledWith({ next: "/" });
  });

  it("站外的 next 经 safeNextPath 回退成首页（WEB-U29）", async () => {
    await renderPage({ next: "https://evil.example/join" });

    expect(registerFormProps).toHaveBeenCalledWith({ next: "/" });
  });

  it("next 出现多次时按不安全处理，回退成首页（照登录页的口径）", async () => {
    await renderPage({
      next: ["/join?code=ABCDEFGH", "/family"],
    });

    expect(registerFormProps).toHaveBeenCalledWith({ next: "/" });
  });
});
