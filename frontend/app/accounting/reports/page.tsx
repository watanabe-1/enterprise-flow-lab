import { cookies } from "next/headers";
import { redirect } from "next/navigation";
import { Print, Carry } from "./actions";
import "../books.css";
type Line = {
  partner: string;
  account: string;
  business_date: string;
  document: string;
  sku: string;
  reference: string;
  amount: string;
  total: string;
};
type Bills = { closed: boolean; due: string; lines: Line[] };
type Year = {
  year: number;
  complete: boolean;
  carry: { account: string; name: string; ending: string; opening: string | null }[];
  months: {
    month: string;
    name: string;
    carry: string;
    debit: string;
    credit: string;
    balance: string;
  }[];
};
const yen = (s: string) => BigInt(s).toLocaleString("ja-JP");

function Statements({ month, data }: { month: string; data: Bills }) {
  const groups = new Map<string, Line[]>();
  for (const line of data.lines) {
    const key = JSON.stringify([line.account, line.partner]);
    if (!groups.has(key)) groups.set(key, []);
    groups.get(key)!.push(line);
  }
  return (
    <section>
      <p>
        {month}　{data.closed ? "確定" : "未締めの試算"}　決済予定日 {data.due || "暦未登録"}
      </p>
      {!groups.size && <p>当月の計上はありません。</p>}
      {Array.from(groups, ([key, lines]) => {
        const head = lines[0];
        return (
          <article className="statement" key={key}>
            <h2>
              {head.account === "AP" ? "支払予定" : "請求書"}　{head.partner}　{month}{" "}
              {data.closed ? "" : "（試算）"}
            </h2>
            <p>決済予定日 {data.due || "暦未登録"}　／　金額は円、返品はマイナス表示</p>
            <table>
              <thead>
                <tr>
                  <th>計上日</th>
                  <th>実績伝票</th>
                  <th>消込対象</th>
                  <th>品番</th>
                  <th>金額</th>
                </tr>
              </thead>
              <tbody>
                {lines.map((l) => (
                  <tr key={l.reference}>
                    <td>{l.business_date}</td>
                    <td>{l.reference}</td>
                    <td>{l.document}</td>
                    <td>{l.sku}</td>
                    <td>{yen(l.amount)}</td>
                  </tr>
                ))}
              </tbody>
              <tfoot>
                <tr>
                  <th colSpan={4}>当月取引額（消込前）</th>
                  <td>{yen(head.total)}</td>
                </tr>
              </tfoot>
            </table>
          </article>
        );
      })}
      {data.closed && data.due && groups.size > 0 && <Print />}
    </section>
  );
}

export default async function Page({
  searchParams,
}: {
  searchParams: Promise<{ month?: string; year?: string }>;
}) {
  const token = (await cookies()).get("flow")?.value;
  if (!token) redirect("/");
  const { month, year: requestedYear } = await searchParams;
  // A printable monthly statement must never contain internal closing balances.
  const year = month ? undefined : requestedYear;
  const api = process.env.API_URL ?? "http://localhost:8080";
  async function get<T>(path: string): Promise<T | null> {
    const res = await fetch(api + "/api/" + path, {
      headers: { Authorization: "Bearer " + token },
      cache: "no-store",
      signal: AbortSignal.timeout(12000),
    }).catch(() => null);
    return res?.ok ? res.json() : null;
  }
  const profile = await get<{ login: string }>("me");
  const bills = month
    ? await get<Bills>("accounting/bills?month=" + encodeURIComponent(month))
    : null;
  const annual = year
    ? await get<Year>("accounting/annual?year=" + encodeURIComponent(year))
    : null;
  return (
    <main className="warehouse books reports">
      <nav>
        <a href="/accounting">会計と決済へ戻る</a>
      </nav>
      <h1>請求・支払予定と年次決算</h1>
      <form>
        <label>
          計上月
          <input type="month" required name="month" defaultValue={month} />
        </label>
        <button>取引先別に表示</button>
      </form>
      <form>
        <label>
          事業年度（1月〜12月）
          <input type="number" required min="1970" max="2099" name="year" defaultValue={year} />
        </label>
        <button>決算を照合</button>
      </form>
      {month &&
        (bills ? (
          <Statements month={month} data={bills} />
        ) : (
          <p role="alert">計上月、経理権限と接続を確認してください。</p>
        ))}
      {year &&
        (annual ? (
          <section>
            <h2>
              {annual.year}年期末と翌期首　{annual.complete ? "繰越完了" : "未完了"}
            </h2>
            <p>借方を正、貸方を負の円で表示。繰越利益は期末までの損益累計です。</p>
            <table>
              <thead>
                <tr>
                  <th>科目</th>
                  <th>期末振替後</th>
                  <th>翌期首</th>
                  <th>差額</th>
                </tr>
              </thead>
              <tbody>
                {annual.carry.map((c) => (
                  <tr key={c.account}>
                    <td>{c.name}</td>
                    <td>{yen(c.ending)}</td>
                    <td>{c.opening === null ? "未処理" : yen(c.opening)}</td>
                    <td>
                      {c.opening === null ? "—" : String(BigInt(c.opening) - BigInt(c.ending))}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
            {!annual.complete && profile && <Carry login={profile.login} year={annual.year} />}
            <details>
              <summary>月別試算表（損益振替前の累計）</summary>
              <table>
                <thead>
                  <tr>
                    <th>月</th>
                    <th>科目</th>
                    <th>月初</th>
                    <th>借方</th>
                    <th>貸方</th>
                    <th>月末</th>
                  </tr>
                </thead>
                <tbody>
                  {annual.months.map((m) => (
                    <tr key={m.month + m.name}>
                      <td>{m.month.slice(0, 7)}</td>
                      <td>{m.name}</td>
                      <td>{yen(m.carry)}</td>
                      <td>{yen(m.debit)}</td>
                      <td>{yen(m.credit)}</td>
                      <td>{yen(m.balance)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </details>
          </section>
        ) : (
          <p role="alert">
            決算を表示できません。経理権限、12月までの月締め、照合差異と接続を確認してください。
          </p>
        ))}
    </main>
  );
}
