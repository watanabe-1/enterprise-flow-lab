import Inventory, { type Product } from "./inventory";

export default async function Catalog({
  token,
  admin = false,
  purchasing = false,
  logistics = false,
  warehouse = false,
  accounting = false,
}: {
  token: string;
  admin?: boolean;
  purchasing?: boolean;
  logistics?: boolean;
  warehouse?: boolean;
  accounting?: boolean;
}) {
  let products: Product[] | null = null;
  try {
    const response = await fetch(
      (process.env.API_URL ?? "http://localhost:8080") + "/api/products?includeRetired=true",
      {
        headers: { authorization: "Bearer " + token },
        cache: "no-store",
        signal: AbortSignal.timeout(4000),
      },
    );
    if (response.ok) products = await response.json();
    else console.error("Catalog HTTP status", response.status);
  } catch {
    console.error("Catalog unavailable");
  }
  return (
    <>
      <header>
        <div>
          <strong>Enterprise Flow Lab</strong>
          {(purchasing || admin || accounting) && (
            <a href="/planning">{purchasing || admin ? "補充判断" : "粗利KPI"}</a>
          )}
          {(accounting || admin) && <a href="/closing">月締め</a>}
          {accounting && <a href="/accounting">会計と決済</a>}
          {accounting && <a href="/budgets">予算と実績</a>}
          {accounting && <a href="/consolidation">連結照合</a>}
          {(warehouse || accounting) && <a href="/assets">固定資産</a>}
          {(warehouse || accounting || purchasing || admin) && (
            <a href="/production">輸入・生産原価</a>
          )}
          {logistics && <a href="/logistics">入出庫と在庫</a>}
          {purchasing && <a href="/requests">発注申請</a>}
          <span>青環デバイス商事</span>
          <form method="post" action="/auth/logout">
            <button>ログアウト</button>
          </form>
        </div>
      </header>
      <main>
        {products === null ? (
          <p role="alert">
            商品を取得できません。API の起動を確認して再読み込みしてください。{" "}
            <a href="/auth/login">再ログイン</a>
          </p>
        ) : (
          <Inventory initial={products} admin={admin} />
        )}
      </main>
    </>
  );
}
