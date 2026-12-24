"use client";

import { useEffect, useRef, useState } from "react";

type Member = { login: string; organization: string; approver: boolean };
type Doc = {
  number: string;
  sku: string;
  applicant: string;
  organization: string;
  quantity: number;
  state: "PENDING" | "APPROVED";
  submittedAt: string;
};
type EventRow = {
  actor: string;
  organization: string;
  occurredAt: string;
  previousState: string | null;
  currentState: string;
};
type Input = { requestKey: string; sku: string; quantity: number };
const state = (value: string) => (value === "PENDING" ? "承認待ち" : "承認済み");
const date = (value: string) => new Date(value).toLocaleString("ja-JP", { timeZone: "Asia/Tokyo" });

function newKey() {
  const bytes = crypto.getRandomValues(new Uint8Array(16));
  bytes[6] = (bytes[6] & 15) | 64;
  bytes[8] = (bytes[8] & 63) | 128;
  const hex = Array.from(bytes, (n) => n.toString(16).padStart(2, "0")).join("");
  return [
    hex.slice(0, 8),
    hex.slice(8, 12),
    hex.slice(12, 16),
    hex.slice(16, 20),
    hex.slice(20),
  ].join("-");
}

export default function Desk({
  member,
  initial,
  products,
}: {
  member: Member;
  initial: Doc[];
  products: { sku: string; name: string }[];
}) {
  const [docs, setDocs] = useState(initial);
  const [pending, setPending] = useState<Input | null>(null);
  const [ready, setReady] = useState(false);
  const [message, setMessage] = useState("");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const lock = useRef(false);
  const [detail, setDetail] = useState<{ doc: Doc; events: EventRow[] } | null>(null);
  const form = useRef<HTMLFormElement>(null);
  const storage = "purchase-pending:" + member.login;
  useEffect(() => {
    try {
      const saved = sessionStorage.getItem(storage);
      if (saved) setPending(JSON.parse(saved));
      setReady(true);
    } catch {
      setError("再送情報を読み取れません。ブラウザの保存設定と申請一覧を確認してください。");
    }
  }, [storage]);

  function clear() {
    sessionStorage.removeItem(storage);
    setPending(null);
    form.current?.reset();
  }
  async function perform(action: "submit" | "history" | "approve", doc?: Doc, input?: Input) {
    if (lock.current) return;
    lock.current = true;
    setBusy(true);
    setError("");
    setMessage("");
    try {
      if (input) {
        sessionStorage.setItem(storage, JSON.stringify(input));
        setPending(input);
      }
      const response = await fetch("/requests/operations", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ action, expectedLogin: member.login, number: doc?.number, input }),
        signal: AbortSignal.timeout(12000),
      });
      if (!response.ok) {
        const result = await response.json().catch(() => ({}));
        if (response.status === 401) setError("認証期限が切れました。再ログインしてください。");
        else if (response.status === 403) setError("この操作を行う権限がありません。");
        else if (result.code === "unavailable")
          setError("廃止済みまたは存在しない商品です。新規申請と承認はできません。");
        else if (result.code === "different_content")
          setError("依頼キーが別の内容で使用されています。一覧を確認してください。");
        else if (response.status === 409)
          setError("すでに処理されました。一覧を更新してください。");
        else if (response.status === 400) setError("商品と数量を確認してください。");
        else setError("処理結果を確認できません。一覧を更新してください。");
        if (input && [400, 409].includes(response.status)) {
          sessionStorage.removeItem(storage);
          setPending(null);
        }
        return;
      }
      if (action === "history" && doc) {
        setDetail({ doc, events: await response.json() });
        return;
      }
      const updated: Doc = await response.json();
      setDocs((old) => [updated, ...old.filter((d) => d.number !== updated.number)]);
      setDetail(null);
      if (input) clear();
      setMessage(
        updated.number +
          (action === "approve"
            ? " を承認しました。"
            : response.status === 201
              ? " を申請しました。"
              : " の受付済み申請を確認しました。"),
      );
    } catch {
      setError("通信結果が不明です。申請は同じ内容で再送できます。");
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }
  const canApprove = (doc: Doc) =>
    member.approver &&
    doc.applicant !== member.login &&
    doc.organization === member.organization &&
    doc.state === "PENDING";
  return (
    <div className="requests" aria-busy={busy}>
      <section>
        <h2>新規申請</h2>
        {pending ? (
          <div className="retry">
            <p>
              結果確認中　{pending.sku}　×　{pending.quantity} 個
            </p>
            <button
              className="primary"
              disabled={busy}
              onClick={() => perform("submit", undefined, pending)}
            >
              同じ依頼を再送
            </button>
          </div>
        ) : (
          <form
            ref={form}
            onSubmit={(e) => {
              e.preventDefault();
              const data = new FormData(e.currentTarget);
              perform("submit", undefined, {
                sku: String(data.get("sku")),
                quantity: Number(data.get("quantity")),
                requestKey: newKey(),
              });
            }}
          >
            <label>
              商品
              <select name="sku" required defaultValue="">
                <option value="" disabled>
                  商品を選択
                </option>
                {products.map((p) => (
                  <option key={p.sku} value={p.sku}>
                    {p.sku}　{p.name}
                  </option>
                ))}
              </select>
            </label>
            <label>
              数量
              <input
                type="number"
                name="quantity"
                min={1}
                max={2147483647}
                step={1}
                required
                defaultValue={1}
              />
            </label>
            <button disabled={!ready || busy} className="primary">
              申請する
            </button>
          </form>
        )}
      </section>
      {error && <p role="alert">{error}</p>}
      <div role="status">{busy ? "処理中…" : message}</div>
      {detail && (
        <section aria-label="操作履歴">
          <div className="intro">
            <h2>{detail.doc.number} の操作履歴</h2>
            <button onClick={() => setDetail(null)}>閉じる</button>
          </div>
          <ol>
            {detail.events.map((e) => (
              <li key={e.currentState}>
                <b>
                  {e.previousState ? state(e.previousState) + " → " : ""}
                  {state(e.currentState)}
                </b>
                　{e.organization} / {e.actor}　{date(e.occurredAt)} JST
              </li>
            ))}
          </ol>
        </section>
      )}
      <section>
        <div className="intro">
          <h2>
            申請一覧 <span>{docs.length} 件</span>
          </h2>
          <a href="/requests">一覧を更新</a>
        </div>
        <p>
          {member.approver
            ? "自分と同じ組織の申請を表示します。自分の申請は承認できません。"
            : "自分が申請した伝票を表示します。"}
        </p>
        {docs.length === 0 ? (
          <p>申請はありません。</p>
        ) : (
          <table aria-label="申請一覧">
            <thead>
              <tr>
                <th>伝票番号</th>
                <th>SKU</th>
                <th>数量</th>
                <th>申請者</th>
                <th>状態</th>
                <th>操作</th>
              </tr>
            </thead>
            <tbody>
              {docs.map((d) => (
                <tr key={d.number}>
                  <td>
                    <code>{d.number}</code>
                  </td>
                  <td>{d.sku}</td>
                  <td>{d.quantity}</td>
                  <td>{d.applicant}</td>
                  <td>
                    <span className={d.state === "APPROVED" ? "serial" : "bulk"}>
                      {state(d.state)}
                    </span>
                  </td>
                  <td>
                    <button disabled={busy} onClick={() => perform("history", d)}>
                      履歴
                    </button>
                    {canApprove(d) && (
                      <button
                        disabled={busy}
                        className="primary"
                        onClick={() => {
                          if (
                            window.confirm(
                              d.number + "　" + d.sku + " × " + d.quantity + " 個を承認しますか？",
                            )
                          )
                            perform("approve", d);
                        }}
                      >
                        承認
                      </button>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </section>
    </div>
  );
}
