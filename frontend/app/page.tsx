import { cookies } from "next/headers";
import Catalog from "./catalog";

export const dynamic = "force-dynamic";

export default async function Home() {
  const token = (await cookies()).get("flow")?.value;
  if (!token)
    return (
      <main className="login">
        <small>青環デバイス商事</small>
        <h1>商品マスタ</h1>
        <p>担当者アカウントで商品を検索・管理できます。</p>
        <a href="/auth/login">ログイン</a>
      </main>
    );
  const me = await fetch((process.env.API_URL ?? "http://localhost:8080") + "/api/me", {
    headers: { authorization: "Bearer " + token },
    cache: "no-store",
    signal: AbortSignal.timeout(4000),
  }).catch(() => null);
  if (!me?.ok)
    return (
      <main className="login">
        <h1>商品マスタ</h1>
        <p role="alert">
          {me?.status === 401 ? "認証期限が切れました。" : "利用権限または接続を確認してください。"}
        </p>
        <a href="/auth/login">再ログイン</a>
      </main>
    );
  const roles = await me.json();
  return (
    <Catalog
      warehouse={roles.warehouse === true}
      accounting={roles.accounting === true}
      logistics={roles.logistics === true}
      token={token}
      admin={roles.admin === true}
      purchasing={roles.purchasing === true}
    />
  );
}
