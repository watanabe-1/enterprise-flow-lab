import { cookies } from "next/headers";
import Catalog from "./catalog";

export const dynamic = "force-dynamic";

export default async function Home() {
  const token = (await cookies()).get("flow")?.value;
  if (!token)
    return (
      <main>
        <small>青環デバイス商事</small>
        <h1>商品マスタ</h1>
        <a href="/auth/login">ログイン</a>
      </main>
    );
  return <Catalog token={token} />;
}
