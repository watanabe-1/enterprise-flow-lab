import { cookies } from "next/headers";
import { redirect } from "next/navigation";
import Desk from "./desk";

export default async function Requests() {
  const token = (await cookies()).get("flow")?.value;
  if (!token) redirect("/");
  const base = process.env.API_URL ?? "http://localhost:8080";
  const get = (path: string) =>
    fetch(base + "/api/" + path, {
      cache: "no-store",
      headers: { Authorization: "Bearer " + token },
      signal: AbortSignal.timeout(6000),
    }).catch(() => null);
  const [inbox, products] = await Promise.all([get("purchase-requests"), get("products")]);
  if (!inbox?.ok || !products?.ok)
    return (
      <main>
        <h1>発注申請</h1>
        <p role="alert">
          {inbox?.status === 403
            ? "購買担当者だけが利用できます。"
            : "ログイン状態と接続を確認してください。"}
        </p>
        <a href="/">商品マスタへ戻る</a>
      </main>
    );
  const { member, requests } = await inbox.json();
  return (
    <>
      <header>
        <div>
          <strong>Enterprise Flow Lab</strong>
          <a href="/">商品マスタ</a>
          <span>
            {member.organization}　/　{member.login}
          </span>
          <form method="post" action="/auth/logout">
            <button>ログアウト</button>
          </form>
        </div>
      </header>
      <main>
        <small>PURCHASING　/　01</small>
        <h1>発注申請</h1>
        <p>承認は社内手続きです。仕入先への送信や在庫の増減はありません。</p>
        <Desk member={member} initial={requests} products={await products.json()} />
      </main>
    </>
  );
}
