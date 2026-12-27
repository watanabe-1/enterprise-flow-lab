import { cookies } from "next/headers";
import { redirect } from "next/navigation";
import OperationForms from "../operation-forms";
import "../production/production.css";
import "./trial.css";

const states: Record<string, string> = {
  MATCH: "一致",
  VALUE: "取引額の差異",
  BALANCE: "債権債務の差異",
  MISSING_PARENT: "親会社に伝票なし",
  MISSING_SUB: "子会社の報告なし",
  UNSUPPORTED: "逆方向の売買または未返金あり",
};
type Match = {
  document: string;
  sales: string | null;
  ar: string | null;
  purchase: string | null;
  ap: string | null;
  status: string;
};
type Revision = {
  document: string;
  revision: number;
  purchase: string;
  paid: string;
  resale: string;
  actor: string;
};
type Trial = {
  code: string;
  name: string;
  parent: string;
  subsidiary: string;
  adjustment: string;
  consolidated: string;
};
type Board = {
  login: string;
  month: string;
  months: string[];
  matches: Match[];
  history: Revision[];
  trial: Trial[];
};
const amount = (v: string | null) => (v === null ? "—" : BigInt(v).toLocaleString("ja-JP"));

export default async function ConsolidationPage({
  searchParams,
}: {
  searchParams: Promise<{ month?: string }>;
}) {
  const token = (await cookies()).get("flow")?.value;
  if (!token) redirect("/");
  const { month } = await searchParams;
  const res = await fetch(
    (process.env.API_URL ?? "http://localhost:8080") +
      "/api/consolidation" +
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
        <a href="/">商品マスタ</a>
        <p role="alert">確定済みの月と経理権限、接続を確認してください。</p>
        <a href="/consolidation">最新月を表示</a>
      </main>
    );
  const data: Board = await res.json();
  return (
    <>
      <header>
        <div>
          <strong>Enterprise Flow Lab</strong>
          <a href="/">商品マスタ</a>
          <a href="/closing">月締め</a>
          <span>{data.login}</span>
          <form method="post" action="/auth/logout">
            <button>ログアウト</button>
          </form>
        </div>
      </header>
      <main className="factory consolidation">
        <h1>連結照合</h1>
        <p>
          この演習では青環デバイス商事を親会社、帆丘設計（HOKA）を子会社として扱います。子会社は全数を外部へ現金販売した前提です。
        </p>
        {!data.months.length ? (
          <p>月締め確定後に照合できます。</p>
        ) : (
          <>
            <form method="get" action="/consolidation">
              <label>
                確定月{" "}
                <select name="month" defaultValue={data.month}>
                  {data.months.map((m) => (
                    <option key={m}>{m}</option>
                  ))}
                </select>
              </label>{" "}
              <button>表示</button>
            </form>
            <h2>{data.month} 末の累計　内部取引（円）</h2>
            {!data.matches.length && <p>照合対象はありません。</p>}
            {data.matches.map((r) => (
              <article key={r.document}>
                <strong>
                  {r.document}　{states[r.status]}
                </strong>
                <p>
                  親会社　売上 {amount(r.sales)}　売掛残 {amount(r.ar)}
                  <br />
                  子会社　仕入 {amount(r.purchase)}　買掛残 {amount(r.ap)}
                </p>
              </article>
            ))}
            {data.trial.length > 0 ? (
              <section>
                <h2>連結試算表</h2>
                <p>単位は円です。借方を正、貸方を負で表示します。</p>
                <div className="trial-scroll">
                  <table aria-label="連結試算表">
                    <thead>
                      <tr>
                        <th>科目</th>
                        <th>親会社</th>
                        <th>子会社</th>
                        <th>消去</th>
                        <th>連結</th>
                      </tr>
                    </thead>
                    <tbody>
                      {data.trial.map((r) => (
                        <tr key={r.code}>
                          <th>{r.name}</th>
                          <td>{amount(r.parent)}</td>
                          <td>{amount(r.subsidiary)}</td>
                          <td>{amount(r.adjustment)}</td>
                          <td>{amount(r.consolidated)}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              </section>
            ) : data.matches.length > 0 ? (
              <p role="alert">
                不一致があるため消去を保留しています。元伝票と子会社の報告を確認してください。
              </p>
            ) : null}
            <OperationForms
              key={data.month}
              login={data.login}
              path="consolidation"
              actions={["SUBMIT"]}
              fixed={{ month: data.month }}
              options={{
                SUBMIT: [
                  data.month + " 末の子会社報告を記録",
                  "document revision purchase paid resale",
                  "親会社の出荷番号を使用します。初回は現在版に0を、訂正は履歴の最新版を入力します。誤った報告の取消は3金額をすべて0にします。",
                ],
              }}
              labels={{
                month: "確定月",
                document: "出荷番号",
                revision: "現在版",
                purchase: "仕入額（円）",
                paid: "支払済額（円）",
                resale: "外部売上（円）",
              }}
            />
            <section>
              <h2>子会社の報告履歴</h2>
              {!data.history.length && <p>報告はありません。</p>}
              {data.history.map((r) => (
                <article key={r.document + "-" + r.revision}>
                  {r.document}　第{r.revision}版　{r.actor}
                  <p>
                    仕入 {amount(r.purchase)} 円　支払 {amount(r.paid)} 円　外部売上{" "}
                    {amount(r.resale)} 円
                  </p>
                </article>
              ))}
            </section>
          </>
        )}
      </main>
    </>
  );
}
