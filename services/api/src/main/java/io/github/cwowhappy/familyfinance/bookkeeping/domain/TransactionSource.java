package io.github.cwowhappy.familyfinance.bookkeeping.domain;

/**
 * 交易的来源（GR-22）：用户手工填写并保存的交易来源为手动，系统生成的交易带各自的来源标记。 规格里只有中文名（规格 02 §2.1 的“来源”一行），枚举名照含义取，对照见类注释的每一项。
 *
 * <p>这次只有 {@link #MANUAL} 会被用户写出来，{@link #FX_GAIN_LOSS} 由系统生成（跨币种转账的差额，
 * F-005）；其余取值随各自的功能（M2、M5）进来，迁移的 CHECK 约束（设计 3.2 节）按全集列。 {@code source} 还承担余额合计的排除条件：汇兑损益行不计入余额（设计
 * 1.4.4 节）。
 */
public enum TransactionSource {

  /** 手动：用户手工填写并保存的交易（不论从哪个入口进入）。 */
  MANUAL,

  /** 周期账单：周期账单按周期自动生成的交易（FS-TXN-11）。 */
  RECURRING_BILL,

  /** 收益入账：收益期次到期由系统入账的交易（FS-INC-02）。 */
  INVESTMENT_INCOME,

  /** 保费入账：缴费期次到期由系统入账的交易（FS-INS-06）。 */
  INSURANCE_PREMIUM,

  /** 贷款登记：登记贷款时由系统生成的交易。 */
  LOAN_REGISTRATION,

  /** 借款登记：登记借款时由系统生成的交易。 */
  BORROWING_REGISTRATION,

  /** 导入：导入流水时生成的交易。 */
  IMPORT,

  /** 跨账本往来：个人账本与家庭账本之间转钱时系统在两个账本各记的一笔（FS-ACC-11、GR-12）。 */
  CROSS_LEDGER,

  /** 对冲还贷：用公积金等对冲还贷时虚拟出的一对收支（BR-19）。 */
  LOAN_REPAYMENT_OFFSET,

  /** 汇兑损益：跨币种转账的折算差额由系统生成的收入或支出（F-005 的决策 06）， 关联到引发它的转账（related_transaction_id），不计入余额的合计。 */
  FX_GAIN_LOSS
}
