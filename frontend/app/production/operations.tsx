"use client";
import { useRouter } from "next/navigation";
import { useState, useRef, useEffect } from "react";
import { newKey } from "../request-key";
const options: Record<string, [string, string, string]> = {
  IMPORT: [
    "輸入契約を登録",
    "order usd rate",
    "入荷前に、発注単価と一致する換算条件を登録します。円換算は商品1個ごとに四捨五入します。",
  ],
  PAY_USD: [
    "外貨で支払う",
    "receipt rate",
    "検収済みの入荷1件を全額決済します。決済額は数量を掛けてから円に四捨五入します。取消はできません。",
  ],
  BOM: [
    "部品表を登録",
    "product component per standard",
    "数量管理の製品と部品を有償取引に固定します。登録後は変更できません。",
  ],
  PLAN: [
    "製造を指図",
    "product quantity partner warehouse bin",
    "部品表のある製品と加工先の仕入先コードを指定します。",
  ],
  START: ["製造に着手", "number", "着手時に材料は引き当てません。"],
  SUPPLY: [
    "外注先へ材料を支給",
    "number",
    "着手済み指図の材料を全数払い出します。支給後は外注検収で製品を受け入れます。",
  ],
  INSPECT: [
    "外注完成分を検収",
    "number quantity fee",
    "今回の完成数とその分の加工費を入力します。未完成分は仕掛品として残ります。",
  ],
  FINISH: [
    "完成を記録",
    "number labor overhead",
    "指図の全数量を完成させます。加工費は指図全体の金額です。材料払出と製品受入を同時に記帳します。",
  ],
};
const labels: Record<string, string> = {
  order: "発注番号",
  usd: "USD単価",
  rate: "レート（円／USD）",
  receipt: "入荷番号",
  product: "製品コード",
  component: "部品コード",
  per: "製品1個の必要数",
  standard: "標準単価（円）",
  quantity: "製造数",
  partner: "加工先",
  warehouse: "倉庫",
  bin: "棚番",
  number: "製造指図番号",
  labor: "加工労務費（円）",
  fee: "今回の加工費（円）",
  overhead: "間接費（円）",
};
export default function Operations({ actions, login }: { actions: string[]; login: string }) {
  const router = useRouter();
  const [message, setMessage] = useState("");
  const [busy, setBusy] = useState(false);
  const [retry, setRetry] = useState<string | null>(null);
  const sending = useRef(false);
  const storage = "production.pending." + login;
  const [ready, setReady] = useState(false);
  useEffect(() => {
    try {
      const saved = sessionStorage.getItem(storage);
      setRetry(saved);
      if (saved) setMessage("前回の結果を確認し、未確認なら同じ依頼を再送してください。");
      setReady(true);
    } catch {
      setMessage("ブラウザの一時保存を有効にして再読み込みしてください。");
    }
  }, [storage]);
  async function send(body: string) {
    if (sending.current) return;
    sending.current = true;
    setBusy(true);
    setMessage("");
    try {
      sessionStorage.setItem(storage, body);
      const response = await fetch("/logistics/operations", {
        signal: AbortSignal.timeout(15000),
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body,
      });
      if (response.ok) {
        const result = await response.json();
        sessionStorage.removeItem(storage);
        setRetry(null);
        setMessage(result.number + " を記録しました。");
        router.refresh();
      } else if (response.status === 401 || (retry && response.status === 403)) {
        setRetry(body);
        setMessage(
          "認証と権限を確認してください。別タブで " +
            login +
            " として再ログイン後、この画面で同じ依頼を再送してください。",
        );
      } else if (response.status === 409 || response.status === 400 || response.status === 403) {
        sessionStorage.removeItem(storage);
        setRetry(null);
        setMessage(
          response.status === 409
            ? "状態、在庫、価格、残高と登録済みの内容を確認してください。"
            : response.status === 403
              ? "担当者の権限を確認してください。"
              : "入力した番号と数値を確認してください。",
        );
      } else throw Error();
    } catch {
      setRetry(body);
      setMessage("結果を確認できません。同じ依頼を再送してください。");
    } finally {
      setBusy(false);
      sending.current = false;
    }
  }
  return (
    <>
      <fieldset disabled={!ready || busy || !!retry}>
        {Object.keys(options)
          .filter((k) => actions.includes(k))
          .map((action) => {
            const [title, fields, description] = options[action];
            return (
              <form
                key={action}
                onSubmit={(e) => {
                  e.preventDefault();
                  const data = Object.fromEntries(new FormData(e.currentTarget));
                  if (
                    !confirm(
                      title +
                        "\n" +
                        Object.entries(data)
                          .map(([key, value]) => labels[key] + "　" + value)
                          .join("\n"),
                    )
                  )
                    return;
                  void send(
                    JSON.stringify({
                      login,
                      path: "production",
                      input: { action, key: newKey(), ...data },
                    }),
                  );
                }}
              >
                <h2>{title}</h2>
                <p>{description}</p>
                <div>
                  {fields.split(" ").map((field) => (
                    <label key={field}>
                      {labels[field]}
                      <input name={field} required maxLength={64} autoComplete="off" />
                    </label>
                  ))}
                  <button className="primary">{title}</button>
                </div>
              </form>
            );
          })}
      </fieldset>
      <p role="status">{busy ? "記録中…" : message}</p>
      {retry && (
        <div>
          <a href="/auth/login" target="_blank" rel="noopener noreferrer">
            別タブで再ログイン
          </a>
          　
          <button disabled={busy} onClick={() => void send(retry)}>
            同じ依頼を再送
          </button>
        </div>
      )}
    </>
  );
}
