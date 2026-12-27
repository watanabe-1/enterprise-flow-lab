import { cookies } from "next/headers";
import { redirect } from "next/navigation";
import Control from "./control";
import "../accounting/books.css";

type Row = Record<string, string>;
const labels: Record<string, string> = {
  NEW: "未集計",
  RUNNING: "実行中・中断の可能性あり",
  FAILED: "失敗",
  INTERRUPTED: "中断",
  REVIEW: "照合待ち",
  CLOSED: "確定済み",
  DAY: "日別",
  ACCOUNT: "科目",
  SOURCE: "元仕訳",
  PRICE: "伝票金額",
  MISSING: "未計上",
  STOCK: "在庫",
  PAYMENT: "決済",
  ITEM: "未消込",
  TRIAL: "試算表",
  FX: "外貨決済金額",
  FX_LINK: "外貨決済と入荷の対応",
  FX_CONTRACT: "輸入契約と発注単価",
  BUILD: "製造数量・原価",
  SUPPLY: "外注支給と仕掛計上",
  INSPECT: "外注検収と製品振替",
  SUBCONTRACT_LINK: "外注伝票と実績の対応",
  WIP: "月末仕掛品残高",
  ASSET: "固定資産の取得",
  DEPRECIATION: "月次償却",
  FIXED: "固定資産の帳簿残高",
  BUILD_LINK: "製造指図と実績・仕訳の対応",
  SOURCE_LINK: "登録依頼との対応",
  BOM: "部品表・標準単価",
  PLAN: "製造指図の内容",
  STAGE: "着手・完成の履歴",
};
function table(name: string, rows: Row[], cols: Record<string, string>) {
  return (
    <section>
      <h2>{name}</h2>
      {!rows.length ? (
        <p>該当なし</p>
      ) : (
        <div className="book-scroll">
          <table aria-label={name}>
            <thead>
              <tr>
                {Object.values(cols).map((c) => (
                  <th key={c}>{c}</th>
                ))}
              </tr>
            </thead>
            <tbody>
              {rows.map((row, i) => (
                <tr key={i}>
                  {Object.keys(cols).map((k) => {
                    const v = row[k];
                    return (
                      <td key={k}>
                        {v == null || v === ""
                          ? "—"
                          : k === "reason" || k === "outcome"
                            ? (labels[v] ?? v)
                            : k.endsWith("_at")
                              ? new Date(v).toLocaleString("ja-JP", { timeZone: "Asia/Tokyo" })
                              : /^-?[0-9]+$/.test(v) &&
                                  !["serial", "reference", "sku", "actor", "partner"].includes(k)
                                ? BigInt(v).toLocaleString("ja-JP")
                                : v}
                      </td>
                    );
                  })}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </section>
  );
}

export default async function Page({
  searchParams,
}: {
  searchParams: Promise<{ month?: string }>;
}) {
  const token = (await cookies()).get("flow")?.value;
  if (!token) redirect("/");
  const { month } = await searchParams;
  const res = await fetch(
    (process.env.API_URL ?? "http://localhost:8080") +
      "/api/closing" +
      (month ? "?month=" + encodeURIComponent(month) : ""),
    {
      headers: { Authorization: "Bearer " + token },
      cache: "no-store",
      signal: AbortSignal.timeout(10000),
    },
  ).catch(() => null);
  if (!res?.ok)
    return (
      <main>
        <p role="alert">
          月締めを取得できません。対象月、経理・管理者権限と接続を確認してください。
        </p>
        <a href="/">商品マスタへ戻る</a>
      </main>
    );
  const d = await res.json();
  const months = [...new Set<string>([d.next, ...d.months].filter(Boolean))];
  const complete = ["REVIEW", "CLOSED"].includes(d.state);
  return (
    <>
      <header>
        <div>
          <strong>Enterprise Flow Lab</strong>
          <a href="/">商品マスタ</a>
          <span>{d.login}</span>
          <form method="post" action="/auth/logout">
            <button>ログアウト</button>
          </form>
        </div>
      </header>
      <main className="warehouse books">
        <small>ACCOUNTING　/　04</small>
        <h1>月締め</h1>
        <p>締済日　{d.closed || "未確定"}　日本時間・円</p>
        {!d.month ? (
          <p>集計できる終了月はありません。初回は最初の仕訳月が終わるまでお待ちください。</p>
        ) : (
          <>
            <form method="get">
              <label>
                対象月
                <select name="month" defaultValue={d.month} key={d.month}>
                  {months.map((m) => (
                    <option key={m}>{m}</option>
                  ))}
                </select>
              </label>
              <button>表示</button>
            </form>
            <div className="summary">
              <section>
                <h2>
                  {d.month}　{labels[d.state]}
                </h2>
                <p>
                  集計済み <b>{d.days.length}日分</b>
                </p>
                <p>
                  仕訳{" "}
                  <b>{d.days.reduce((n: number, r: { entries: number }) => n + r.entries, 0)}件</b>
                </p>
                <p>
                  借方・貸方 各{" "}
                  <b>
                    {d.days
                      .reduce((n: bigint, r: Row) => n + BigInt(r.turnover), BigInt(0))
                      .toLocaleString("ja-JP")}
                    円
                  </b>
                </p>
              </section>
              <section>
                <h2>決算整理</h2>
                <p>
                  {!complete
                    ? "集計完了後に照合してください。"
                    : d.problems.length
                      ? "差異あり。明細を確認してください。"
                      : "差異なし。未消込と返金債務は繰越対象です。"}
                </p>
                {!complete && d.canRun && (
                  <Control
                    login={d.login}
                    month={d.month}
                    action="RUN"
                    label={d.state === "NEW" ? "日次集計を開始" : "集計を再開"}
                  />
                )}
                {d.state === "REVIEW" &&
                  !d.problems.length &&
                  (d.canClose ? (
                    <Control login={d.login} month={d.month} action="CLOSE" label="月締めを確定" />
                  ) : (
                    <p>集計者以外の管理者が確定します。</p>
                  ))}
                {d.state === "CLOSED" && !d.problems.length && (
                  <a href={"/closing/export?month=" + d.month}>確定CSVを保存</a>
                )}
              </section>
            </div>
            {table("実行履歴", d.attempts, {
              actor: "担当",
              started_at: "開始",
              finished_at: "終了",
              outcome: "結果",
            })}
            {d.approval.length > 0 &&
              table("承認", d.approval, { approved_by: "管理者", approved_at: "確定時刻" })}
            {complete && (
              <>
                {table("要対応事項", d.problems, { reason: "差異", reference: "確認先" })}
                <p>残高は借方が正、貸方が負です。</p>
                {table("試算表", d.trial, {
                  name: "科目",
                  carry: "期首",
                  debit: "借方",
                  credit: "貸方",
                  balance: "月末",
                })}
                {table("繰越明細", d.openItems, {
                  document: "伝票",
                  partner: "取引先",
                  sku: "商品",
                  receivable: "売掛",
                  payable: "買掛",
                  refund: "返金債務",
                })}
                {table("在庫評価", d.stock, {
                  sku: "商品",
                  serial: "個体",
                  quantity: "所有数",
                  valuation: "評価額",
                })}
              </>
            )}
            {table("日別集計", d.days, {
              day: "業務日",
              entries: "件数",
              turnover: "借方・貸方 各",
            })}
          </>
        )}
      </main>
    </>
  );
}
