import { cookies } from "next/headers";
import { redirect } from "next/navigation";
import Board from "./board";
export default async function Page() {
  const token = (await cookies()).get("flow")?.value;
  if (!token) redirect("/");
  const base = process.env.API_URL ?? "http://localhost:8080";
  const get = async (path: string) => {
    const response = await fetch(base + "/api/" + path, {
      cache: "no-store",
      headers: { Authorization: "Bearer " + token },
      signal: AbortSignal.timeout(8000),
    }).catch(() => null);
    return response?.ok ? response.json() : null;
  };
  const board = await get("logistics");
  const [partners, shelves, products, orders, suppliers, customers] = board
    ? await Promise.all([
        get("partners"),
        get("shelves"),
        get("products"),
        board.purchasing ? get("purchase-requests") : Promise.resolve({ requests: [] }),
        get("partners?role=SUPPLIER"),
        get("partners?role=CUSTOMER"),
      ])
    : [];
  if (!board || !partners || !shelves || !products || !orders || !suppliers || !customers)
    return (
      <main>
        <p role="alert">在庫情報を取得できません。権限・ログイン状態と接続を確認してください。</p>
        <a href="/">商品マスタへ戻る</a>
      </main>
    );
  return (
    <>
      <header>
        <div>
          <strong>Enterprise Flow Lab</strong>
          <a href="/">商品マスタ</a>
          {board.purchasing && <a href="/requests">発注申請</a>}
          <span>{board.login}</span>
          <form method="post" action="/auth/logout">
            <button>ログアウト</button>
          </form>
        </div>
      </header>
      <main className="warehouse">
        <small>LOGISTICS　/　02</small>
        <h1>入出庫と在庫</h1>
        <Board
          {...board}
          today={new Date().toLocaleDateString("sv-SE", { timeZone: "Asia/Tokyo" })}
          partners={partners}
          shelves={shelves}
          products={products}
          orders={orders.requests}
          suppliers={suppliers}
          customers={customers}
        />
      </main>
    </>
  );
}
