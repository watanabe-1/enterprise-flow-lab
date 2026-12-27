import { cookies } from "next/headers";
import { redirect } from "next/navigation";
import Operations from "./operations";
import "./production.css";
type Row = Record<string, string | number | null>;
type Board = {
  actions: string[];
  login: string;
  contracts?: Row[];
  orders?: Row[];
  boms?: Row[];
  inspections?: Row[];
};
const states: Record<string, string> = {
  PLANNED: "指図済",
  STARTED: "着手済",
  SUPPLIED: "外注加工中",
  RECEIVED: "外注検収完了",
  DONE: "完成",
  STORED: "格納済",
  CHECKED: "検収済",
  WAITING: "検収待ち",
  REJECTED: "検収不合格",
};
const amount = (v: Row[string]) => (v == null ? "—" : BigInt(v).toLocaleString("ja-JP") + " 円");
export default async function Page() {
  const token = (await cookies()).get("flow")?.value;
  if (!token) redirect("/");
  const res = await fetch((process.env.API_URL ?? "http://localhost:8080") + "/api/production", {
    headers: { Authorization: "Bearer " + token },
    cache: "no-store",
    signal: AbortSignal.timeout(10000),
  }).catch(() => null);
  if (!res?.ok)
    return (
      <main>
        <a href="/">商品マスタ</a>
        <p role="alert">権限と接続を確認してください。</p>
      </main>
    );
  const data: Board = await res.json();
  const cost = data.actions.includes("BOM") || data.actions.includes("PAY_USD");
  return (
    <>
      <header>
        <div>
          <strong>Enterprise Flow Lab</strong>
          <a href="/">商品マスタ</a>
          <a href={data.actions.includes("PAY_USD") ? "/accounting" : "/logistics"}>
            {data.actions.includes("PAY_USD") ? "会計と決済" : "入出庫と在庫"}
          </a>
          <span>{data.login}</span>
          <form method="post" action="/auth/logout">
            <button>ログアウト</button>
          </form>
        </div>
      </header>
      <main className="warehouse factory">
        <small>PRODUCTION　/　17–21</small>
        <h1>輸入・生産原価</h1>
        <Operations actions={data.actions} login={data.login} />
        {data.contracts && (
          <section>
            <h2>輸入契約と入荷明細</h2>
            {data.contracts.length === 0 && <p>対象の発注はありません。</p>}
            {data.contracts.map((r) => (
              <article key={r.number + "-" + r.receipt}>
                <strong>
                  {r.number}　{r.sku}
                </strong>
                　発注単価 {amount(r.unit_price)}
                <p>{r.usd ? r.usd + " USD × " + r.rate + " 円／USD" : "入荷前・契約未登録"}</p>
                {r.receipt && (
                  <p>
                    {r.receipt}　{r.quantity} 個　{states[String(r.state)] ?? "確認中"}　買掛残{" "}
                    {amount(r.outstanding)}
                  </p>
                )}
                {r.paid && (
                  <p>
                    支払レート {r.paid_rate} 円／USD　支払 {amount(r.paid)}　
                    {r.difference === "0"
                      ? "為替差額なし"
                      : (Number(r.difference) < 0 ? "為替差益 " : "為替差損 ") +
                        amount(String(r.difference).replace("-", ""))}
                  </p>
                )}
              </article>
            ))}
          </section>
        )}
        {data.boms && (
          <section>
            <h2>部品表</h2>
            {!data.boms.length && <p>部品表は未登録です。</p>}
            {data.boms.map((r) => (
              <article key={r.product}>
                <strong>{r.product}</strong> 1個につき {r.component} × {r.per_unit} 個　
                {cost && "標準単価 " + amount(r.standard)}
              </article>
            ))}
          </section>
        )}
        {data.orders && (
          <section>
            <h2>指図と原価明細</h2>
            {!data.orders.length && <p>製造指図はありません。</p>}
            {data.orders.map((r) => (
              <article key={r.number}>
                <strong>
                  {r.number}　{states[String(r.state)]}
                </strong>
                　{r.partner} ／ {r.warehouse}・{r.bin}
                <p>
                  {r.component} × {r.required} 個 → {r.product} × {r.quantity} 個
                </p>
                {r.issued_on && (
                  <p>
                    支給日 {r.issued_on}　検収済 {r.accepted} 個　未完成{" "}
                    {Number(r.quantity) - Number(r.accepted)} 個
                    {cost && "　仕掛残 " + amount(r.wip)}
                  </p>
                )}
                {r.state === "DONE" && (
                  <p>
                    {cost && "材料費 " + amount(r.material) + "　"}加工労務費 {amount(r.labor)}
                    　間接費 {amount(r.overhead)}
                  </p>
                )}
                {cost && (
                  <p>
                    {r.issued_on && "検収済分の"}標準 {amount(r.planned)}　実際 {amount(r.actual)}
                    　差異（実際 − 標準） <strong>{amount(r.variance)}</strong>
                  </p>
                )}
              </article>
            ))}
          </section>
        )}
        {data.inspections && data.inspections.length > 0 && (
          <section>
            <h2>外注検収と支払伝票</h2>
            {data.inspections.map((r) => (
              <article key={r.document}>
                <strong>{r.document}</strong>　指図 {r.number}　{r.accepted_on}　{r.quantity} 個
                <p>
                  {cost && "材料費 " + amount(r.material) + "　"}加工費 {amount(r.fee)}
                </p>
              </article>
            ))}
          </section>
        )}
      </main>
    </>
  );
}
