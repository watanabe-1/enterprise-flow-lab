type Product = { sku: string; name: string; serialized: boolean };

async function getProducts(token: string): Promise<Product[] | null> {
  try {
    const response = await fetch(`${process.env.API_URL ?? "http://localhost:8080"}/api/products`, {
      headers: { authorization: "Bearer " + token },
      cache: "no-store",
      signal: AbortSignal.timeout(4000),
    });
    if (response.ok) return await response.json();
    console.error("Catalog HTTP status", response.status);
  } catch (error) {
    console.error("Catalog unavailable", error);
  }
  return null;
}

export default async function Catalog({ token }: { token: string }) {
  const products = await getProducts(token);
  return (
    <>
      <header>
        <div>
          <strong>Enterprise Flow Lab</strong>
          <span>青環デバイス商事</span>
          <form method="post" action="/auth/logout">
            <button>ログアウト</button>
          </form>
        </div>
      </header>
      <main>
        <small>MASTER DATA　/　01</small>
        <h1>商品マスタ</h1>
        <p>入荷・出荷時にシリアル番号を記録する商品を確認できます。</p>
        {products === null ? (
          <p role="alert">
            商品を取得できません。API の起動を確認して再読み込みしてください。
            <a href="/auth/login">再ログイン</a>
          </p>
        ) : (
          <section>
            <h2>
              商品一覧 <span>{products.length} 件</span>
            </h2>
            <table aria-label="商品一覧">
              <thead>
                <tr>
                  <th>SKU</th>
                  <th>商品名</th>
                  <th>管理方法</th>
                </tr>
              </thead>
              <tbody>
                {products.map(({ sku, name, serialized }) => (
                  <tr key={sku}>
                    <td>
                      <code>{sku}</code>
                    </td>
                    <td>{name}</td>
                    <td>
                      <span className={serialized ? "serial" : "bulk"}>
                        {serialized ? "個品管理" : "数量管理"}
                      </span>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
            {!products.length && <p>登録された商品はありません。</p>}
          </section>
        )}
      </main>
    </>
  );
}
