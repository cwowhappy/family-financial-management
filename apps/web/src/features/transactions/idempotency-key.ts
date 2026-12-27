/**
 * 记一笔和转账的幂等键（决策 06、接口设计第 6 章）：每次进入表单生成一个
 * UUID，提交失败留在表单时不变，再提交带的还是同一个键；成功后页面跳走，
 * 不需要重置。
 */
export function newIdempotencyKey(): string {
  return crypto.randomUUID();
}
