"use client";
import { useRouter } from "next/navigation";
import { useState, useRef, useEffect } from "react";
import { newKey } from "./request-key";
export default function OperationForms({
  actions,
  login,
  path,
  options,
  labels,
  fixed,
}: {
  actions: string[];
  login: string;
  path: string;
  options: Record<string, [string, string, string]>;
  labels: Record<string, string>;
  fixed?: Record<string, string>;
}) {
  const router = useRouter();
  const [message, setMessage] = useState("");
  const [busy, setBusy] = useState(false);
  const [retry, setRetry] = useState<string | null>(null);
  const sending = useRef(false);
  const storage = path + ".pending." + login;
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
                      path,
                      input: { action, key: newKey(), ...data },
                    }),
                  );
                }}
              >
                <h2>{title}</h2>
                <p>{description}</p>
                {Object.entries(fixed ?? {}).map(([name, value]) => (
                  <input type="hidden" key={name} name={name} value={value} />
                ))}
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
