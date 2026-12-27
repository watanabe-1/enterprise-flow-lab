import { cookies } from "next/headers";
import { redirect } from "next/navigation";
import OperationForms from "../operation-forms";
import "../production/production.css";
type Line = {
  code: string;
  name: string;
  budget: string | null;
  actual: string;
  variance: string | null;
  actor: string | null;
  confirmed_at: string | null;
};
type Detail = {
  entry: string;
  code: string;
  business_date: string;
  document: string;
  debit: string;
  credit: string;
  amount: string;
};
type Report = {
  month: string;
  next: string;
  login: string;
  editable: boolean;
  closed: boolean;
  rows: Line[];
  details: Detail[];
};
const yen = (v: string | null) =>
  v === null ? "未設定" : BigInt(v).toLocaleString("ja-JP") + " 円";

export default async function BudgetPage({
  searchParams,
}: {
  searchParams: Promise<{ month?: string }>;
}) {
  const token = (await cookies()).get("flow")?.value;
  if (!token) redirect("/");
  const { month } = await searchParams;
  const path = "/api/budgets" + (month ? "?month=" + encodeURIComponent(month) : "");
  const res = await fetch((process.env.API_URL ?? "http://localhost:8080") + path, {
    headers: { Authorization: "Bearer " + token },
    cache: "no-store",
    signal: AbortSignal.timeout(10000),
  }).catch(() => null);
  if (!res?.ok)
    return (
      <main>
        <a href="/budgets">当月を表示</a>　<a href="/">商品マスタ</a>
        <p role="alert">予実表を取得できません。対象月、権限、接続を確認してください。</p>
      </main>
    );
  const data: Report = await res.json();
  const first = data.rows[0];
  const labels = Object.fromEntries(
    data.rows.map((r) => [r.code.toLowerCase(), r.name + "（円）"]),
  );
  return (
    <>
      <header>
        <div>
          <strong>Enterprise Flow Lab</strong>
          <a href="/">商品マスタ</a>
          <a href="/accounting">会計と決済</a>
          <span>{data.login}</span>
          <form method="post" action="/auth/logout">
            <button>ログアウト</button>
          </form>
        </div>
      </header>
      <main className="factory">
        <h1>予算と実績</h1>
        <form action="/budgets" method="get">
          <label>
            対象月{" "}
            <input
              name="month"
              type="month"
              min="1970-01"
              max="2099-12"
              required
              defaultValue={data.month}
            />
          </label>{" "}
          <button>表示</button>　<a href={"/budgets?month=" + data.next}>翌月の予算</a>
        </form>
        <h2>
          {data.month}　{data.closed ? "締め済み" : "未締め"}
        </h2>
        <p>
          {first?.actor && first.confirmed_at
            ? "予算確定　" +
              first.actor +
              "　" +
              new Date(first.confirmed_at).toLocaleString("ja-JP", { timeZone: "Asia/Tokyo" })
            : "予算は未設定です。"}
        </p>
        {data.editable && (
          <OperationForms
            key={data.month}
            login={data.login}
            path="budgets"
            actions={["CONFIRM"]}
            fixed={{ month: data.month }}
            labels={{ ...labels, month: "予算月" }}
            options={{
              CONFIRM: [
                data.month + " の予算を確定",
                "sales cost depr gain loss",
                "全科目を0以上の整数円で入力します。確定後は変更できません。",
              ],
            }}
          />
        )}
        <p>
          差額は実績から予算を引いた金額です。費用のプラスは予算超過を表します。科目を開くと元の仕訳を確認できます。
        </p>
        {data.rows.map((r) => (
          <article key={r.code}>
            <details>
              <summary>
                <strong>{r.name}</strong>　予算 {yen(r.budget)}　実績 {yen(r.actual)}　差額{" "}
                {r.variance === null ? "—" : yen(r.variance)}
              </summary>
              {!data.details.some((d) => d.code === r.code) && <p>該当する仕訳はありません。</p>}
              {data.details
                .filter((d) => d.code === r.code)
                .map((d) => (
                  <p key={d.entry}>
                    仕訳 {d.entry}　{d.business_date}　{d.document}　借方 {d.debit} ／ 貸方{" "}
                    {d.credit}　{yen(d.amount)}
                  </p>
                ))}
            </details>
          </article>
        ))}
      </main>
    </>
  );
}
