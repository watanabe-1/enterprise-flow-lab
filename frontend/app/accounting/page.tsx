import { cookies } from "next/headers";
import { redirect } from "next/navigation";
import Books from "./books";
export default async function Page() {
  const token = (await cookies()).get("flow")?.value;
  if (!token) redirect("/");
  const res = await fetch((process.env.API_URL ?? "http://localhost:8080") + "/api/accounting", {
    headers: { Authorization: "Bearer " + token },
    cache: "no-store",
    signal: AbortSignal.timeout(10000),
  }).catch(() => null);
  if (!res?.ok)
    return (
      <main>
        <p role="alert">帳簿を取得できません。経理権限と接続を確認してください。</p>
        <a href="/">商品マスタへ戻る</a>
      </main>
    );
  const data = await res.json();
  return (
    <>
      <header>
        <div>
          <strong>Enterprise Flow Lab</strong>
          <a href="/">商品マスタ</a>
          <span>{data.login}</span>
          <form method="post" action="/auth/logout">
            <button>ログアウト</button>
          </form>
        </div>
      </header>
      <main className="warehouse books">
        <small>ACCOUNTING　/　03</small>
        <h1>会計と決済</h1>
        <p>
          <a href="/accounting/reports">請求書・支払予定と年次決算を開く</a>
        </p>
        <Books {...data} />
      </main>
    </>
  );
}
