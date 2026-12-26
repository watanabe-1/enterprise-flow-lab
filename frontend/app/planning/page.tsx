import { cookies } from "next/headers";
import { redirect } from "next/navigation";
import Trend, { type Day } from "./trend";
import "./planning.css";

type Policy = { lead: number; safety: number; review: number };
type Forecast = {
  daily: string;
  buffer: number;
  point: number;
  target: number;
  proposal: number;
  predicted: number;
};
type Plan = {
  days: Day[];
  status: string;
  shipped: number;
  returned: number;
  holds: number;
  shortages: number;
  supply: {
    sellable: number;
    blocked: number;
    reserved: number;
    isolated: number;
    waiting: number;
    inbound: number;
  };
  position: number;
  averageStock: string | null;
  turns: string | null;
  forecast: Forecast | null;
};
type Row = {
  warehouse: string;
  sku: string;
  since: string;
  gross?: string | null;
  plan?: Plan;
  evaluation?: { actual: number; difference: number };
};
type Board = {
  login: string;
  asOf: string;
  start: string;
  end: string;
  latest: string;
  planner: boolean;
  finance: boolean;
  policy: Policy;
  rows: Row[];
};
const labels: Record<string, string> = {
  ORDER: "補充候補",
  KEEP: "見送り",
  SHORT_HISTORY: "履歴不足",
  NO_SHIPMENTS: "出荷なし・要確認",
  RETIRED: "廃止済み",
};
const n = (v: number) => v.toLocaleString("ja-JP");
function Detail({ row, board }: { row: Row; board: Board }) {
  const p = row.plan;
  if (!p) return null;
  const s = p.supply;
  const f = p.forecast;
  return (
    <article>
      <h2>
        {row.warehouse}　{row.sku}　<span>{labels[p.status]}</span>
      </h2>
      {f ? (
        <>
          <dl className="plan-metrics">
            {[
              ["補充提案", n(f.proposal) + " 個"],
              ["日平均出荷", f.daily + " 個"],
              ["安全在庫", n(f.buffer) + " 個"],
              ["発注点", n(f.point) + " 個"],
              ["目標数", n(f.target) + " 個"],
            ].map(([k, v]) => (
              <div key={k}>
                <dt>{k}</dt>
                <dd>{v}</dd>
              </div>
            ))}
          </dl>
          <p>
            利用可能 {n(s.sellable)}個 ＋ 未入荷 {n(s.inbound)}個 ＝ 判断数量 {n(p.position)}個
          </p>
          <p>
            {p.status === "NO_SHIPMENTS"
              ? "期間中の出荷がありません。保留と欠品報告を確認してください。"
              : p.position <= f.point
                ? "発注点以下のため、目標数までの差を提案します。"
                : "発注点を上回るため、今回は見送ります。"}
          </p>
        </>
      ) : (
        <p>
          {p.status === "RETIRED"
            ? "基準日時点で廃止済みのため提案対象外です。"
            : "初回実績は" + row.since + "です。28日分の履歴が揃うまで提案を保留します。"}
        </p>
      )}
      {s.inbound > 0 && (
        <p className="plan-notice">
          納期未確認の発注残が{n(s.inbound)}個あります。入荷予定を確認してから判断してください。
        </p>
      )}
      {s.blocked > 0 && (
        <p className="plan-notice">棚卸中の{n(s.blocked)}個は利用可能数から除外しました。</p>
      )}
      <p>
        引当済 {n(s.reserved)}個　入荷・格納待ち {n(s.waiting)}個　隔離 {n(s.isolated)}個
      </p>
      <p>
        期間出荷 {n(p.shipped)}個　返品 {n(p.returned)}個　引当保留 {p.holds}件　欠品報告{" "}
        {p.shortages}件
      </p>
      <p>
        平均日末在庫 {p.averageStock == null ? "算出不可" : p.averageStock + "個"}　期間回転率{" "}
        {p.turns == null ? "算出不可" : p.turns + "回"}
      </p>
      {row.since > board.start && <p>初回実績より前の期間はグラフと明細から除外しています。</p>}
      <Trend days={p.days.filter((d) => d.day >= row.since)} />
      {f && (
        <section>
          <h2>予測と実績の比較</h2>
          <p>
            基準日の翌日から{board.end}までの{board.policy.review}日間
          </p>
          <p>
            予測 {n(f.predicted)}個　
            {row.evaluation
              ? "実績 " +
                n(row.evaluation.actual) +
                "個　差（実績 − 予測） " +
                n(row.evaluation.difference) +
                "個"
              : "評価期間が終了していません。"}
          </p>
        </section>
      )}
    </article>
  );
}

export default async function Page({
  searchParams,
}: {
  searchParams: Promise<Record<string, string | string[] | undefined>>;
}) {
  const token = (await cookies()).get("flow")?.value;
  if (!token) redirect("/");
  const params = await searchParams;
  const query = new URLSearchParams();
  for (const key of ["asOf", "lead", "safety", "review"]) {
    const value = params[key];
    if (typeof value === "string" && value) query.set(key, value);
  }
  const res = await fetch(
    (process.env.API_URL ?? "http://localhost:8080") + "/api/planning?" + query,
    {
      headers: { Authorization: "Bearer " + token },
      cache: "no-store",
      redirect: "error",
      signal: AbortSignal.timeout(10000),
    },
  ).catch(() => null);
  if (!res?.ok)
    return (
      <main className="planning">
        <p role="alert">
          {res?.status === 400
            ? "終了した日付と日数の範囲を確認してください。"
            : "補充判断を取得できません。権限と接続を確認してください。"}
        </p>
        <a href="/planning">条件を戻す</a>　<a href="/">商品マスタへ戻る</a>
      </main>
    );
  const d: Board = await res.json();
  const selected =
    d.rows.find((r) => r.sku === params.sku && r.warehouse === params.warehouse) ??
    d.rows.find((r) => r.plan?.status === "ORDER") ??
    d.rows[0];
  const link = (row: Row) =>
    "?" +
    new URLSearchParams({
      asOf: d.asOf,
      lead: String(d.policy.lead),
      safety: String(d.policy.safety),
      review: String(d.policy.review),
      sku: row.sku,
      warehouse: row.warehouse,
    }) +
    "#detail";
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
      <main className="planning">
        <small>PLANNING　/　06</small>
        <h1>{d.planner ? "補充判断" : "倉庫・SKU別の粗利"}</h1>
        <p>
          確定出荷と物流実績　{d.start} 〜 {d.asOf}（日本時間・28暦日）
        </p>
        <form method="get">
          <label>
            基準日
            <input
              type="date"
              min="1970-01-01"
              max={d.latest}
              defaultValue={d.asOf}
              name="asOf"
              required
            />
          </label>
          {d.planner &&
            (
              [
                ["lead", "納入日数"],
                ["safety", "安全在庫日数"],
                ["review", "見直し間隔（日）"],
              ] as const
            ).map(([key, label]) => (
              <label key={key}>
                {label}
                <input
                  type="number"
                  name={key}
                  min={key === "safety" ? 0 : 1}
                  max={90}
                  defaultValue={d.policy[key]}
                  required
                />
              </label>
            ))}
          {selected && (
            <>
              <input type="hidden" name="sku" value={selected.sku} />
              <input type="hidden" name="warehouse" value={selected.warehouse} />
            </>
          )}
          <button>再計算</button>
          <a href="/planning">初期値に戻す</a>
        </form>
        {d.planner && <p>未入荷の発注残を含む参考値です。自動発注は行いません。</p>}
        {!d.rows.length ? (
          <p>基準日までの物流実績がありません。</p>
        ) : (
          <>
            <section>
              <h2>
                {d.rows.length}件の集計
                {d.planner && (
                  <span>補充候補 {d.rows.filter((r) => r.plan?.status === "ORDER").length}件</span>
                )}
              </h2>
              <table aria-label="倉庫・SKU別集計">
                <thead>
                  <tr>
                    <th>倉庫</th>
                    <th>SKU</th>
                    {d.planner &&
                      ["判断", "利用可能", "未入荷", "発注点", "提案数"].map((h) => (
                        <th key={h}>{h}</th>
                      ))}
                    {d.finance && <th>粗利（円）</th>}
                  </tr>
                </thead>
                <tbody>
                  {d.rows.map((r) => (
                    <tr key={r.warehouse + "/" + r.sku} aria-current={d.planner && selected === r}>
                      <td>{r.warehouse}</td>
                      <td>{d.planner ? <a href={link(r)}>{r.sku}</a> : r.sku}</td>
                      {r.plan && (
                        <>
                          <td>{labels[r.plan.status]}</td>
                          <td>{n(r.plan.supply.sellable)}</td>
                          <td>{n(r.plan.supply.inbound)}</td>
                          <td>{r.plan.forecast ? n(r.plan.forecast.point) : "—"}</td>
                          <td>{r.plan.forecast ? n(r.plan.forecast.proposal) : "—"}</td>
                        </>
                      )}
                      {d.finance && (
                        <td>
                          {r.gross == null
                            ? "対象仕訳なし"
                            : BigInt(r.gross).toLocaleString("ja-JP")}
                        </td>
                      )}
                    </tr>
                  ))}
                </tbody>
              </table>
            </section>
            {selected && d.planner && (
              <div id="detail">
                <Detail row={selected} board={d} />
              </div>
            )}
          </>
        )}
      </main>
    </>
  );
}
