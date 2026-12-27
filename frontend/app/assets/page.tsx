import { cookies } from "next/headers";
import { redirect } from "next/navigation";
import OperationForms from "../operation-forms";
import "../production/production.css";

type Asset = {
  number: string;
  sku: string;
  warehouse: string;
  bin: string;
  acquired_on: string;
  started_on: string | null;
  months: number | null;
  cost: string | null;
  depreciation: string | null;
  remaining: string | null;
  last_month: string | null;
};
const yen = (amount: string | null) =>
  amount === null ? "—" : BigInt(amount).toLocaleString("ja-JP") + " 円";

export default async function Assets() {
  const token = (await cookies()).get("flow")?.value;
  if (!token) redirect("/");
  const response = await fetch((process.env.API_URL ?? "http://localhost:8080") + "/api/assets", {
    headers: { Authorization: "Bearer " + token },
    cache: "no-store",
    signal: AbortSignal.timeout(10000),
  }).catch(() => null);
  if (!response?.ok)
    return (
      <main>
        <a href="/">商品マスタ</a>
        <p role="alert">固定資産台帳を取得できません。権限と接続を確認してください。</p>
      </main>
    );
  const data: { login: string; warehouse: boolean; assets: Asset[] } = await response.json();
  return (
    <>
      <header>
        <div>
          <strong>Enterprise Flow Lab</strong>
          <a href="/">商品マスタ</a>
          <a href={data.warehouse ? "/logistics" : "/accounting"}>
            {data.warehouse ? "入出庫と在庫" : "会計と決済"}
          </a>
          <span>{data.login}</span>
          <form method="post" action="/auth/logout">
            <button>ログアウト</button>
          </form>
        </div>
      </header>
      <main className="factory">
        <h1>固定資産台帳</h1>
        <OperationForms
          path="assets"
          login={data.login}
          actions={[data.warehouse ? "ACQUIRE" : "START"]}
          options={{
            ACQUIRE: [
              "自社利用に振り替える",
              "sku warehouse bin",
              "有償の数量管理品1個を棚から払い出します。代金は購入時の伝票で決済します。",
            ],
            START: [
              "使用を開始する",
              "number months",
              "使用開始月から月締め時に定額で償却します。月数は取得額以下、最長600か月です。",
            ],
          }}
          labels={{
            number: "資産番号",
            months: "償却月数",
            sku: "商品コード",
            warehouse: "倉庫",
            bin: "棚番",
          }}
        />
        <section>
          <h2>取得と償却の状況</h2>
          {!data.assets.length && <p>自社利用に振り替えた商品はありません。</p>}
          {data.assets.map((a) => (
            <article key={a.number}>
              <strong>
                {a.number}　{a.sku}
              </strong>
              　{a.started_on ? (a.remaining === "0" ? "償却済" : "使用中") : "使用開始前"}
              <p>
                取得 {a.acquired_on}　払出元 {a.warehouse}・{a.bin}
              </p>
              {a.started_on && (
                <p>
                  使用開始 {a.started_on}　{a.months} か月　最終償却 {a.last_month ?? "未計上"}
                </p>
              )}
              {!data.warehouse && (
                <p>
                  取得額 {yen(a.cost)}　償却累計 {yen(a.depreciation)}　帳簿価額{" "}
                  <strong>{yen(a.remaining)}</strong>
                </p>
              )}
            </article>
          ))}
        </section>
      </main>
    </>
  );
}
