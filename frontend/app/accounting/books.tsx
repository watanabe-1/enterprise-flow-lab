"use client";
import { useRouter } from "next/navigation";
import { useState, useRef, useEffect } from "react";
import { newKey } from "../request-key";
import "./books.css";
type Entry = { id: number; document: string; amount: string; business_date: string };
type Board = {
  login: string;
  closed: string;
  reports: Record<string, string>;
  accounts: { code: string; name: string; balance: string }[];
  items: {
    document: string;
    partner: string;
    sku: string;
    account: string;
    imported: boolean;
    outstanding: string;
    refund: string;
  }[];
  payments: (Entry & {
    imported: boolean;
    action: string;
    original: number | null;
    reversed_by: number | null;
  })[];
  stock: { sku: string; serial: string; quantity: string; valuation: string }[];
  journal: (Entry & {
    kind: string;
    debit: string;
    credit: string;
    sku: string;
    serial: string;
    actor: string;
    event_id: number | null;
    settlement_id: number | null;
    source: string | null;
    number: string | null;
    cause: string | null;
    original: string | null;
    approved_by: string | null;
  })[];
};
type Command = {
  key: string;
  action: string;
  amount?: string;
  document?: string;
  original?: number;
};
const yen = (n: string | bigint) => BigInt(n).toLocaleString("ja-JP");
const actions: Record<string, string> = {
  COLLECT: "入金",
  PAY: "支払",
  REPAY: "返金",
  REVERSE: "取消",
};
const causes: Record<string, string> = { LOSS: "紛失", OMISSION: "記録漏れ" };
export default function Books(p: Board) {
  const r = p.reports;
  const names = Object.fromEntries(p.accounts.map((a) => [a.code, a.name]));
  const router = useRouter();
  const storage = "payment/" + p.login;
  const [pending, setPending] = useState<Command | null>(null);
  const [note, setNote] = useState("");
  const [error, setError] = useState("");
  const [account, setAccount] = useState("");
  const [filter, setFilter] = useState("");
  const busy = useRef(false);
  useEffect(() => {
    const saved = sessionStorage.getItem(storage);
    if (saved) setPending(JSON.parse(saved));
  }, [storage]);
  async function send(input: Command) {
    if (busy.current) return;
    busy.current = true;
    setNote("");
    setError("");
    try {
      sessionStorage.setItem(storage, JSON.stringify(input));
      setPending(input);
      const res = await fetch("/logistics/operations", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ login: p.login, path: "accounting", input }),
        signal: AbortSignal.timeout(15000),
      });
      if (res.status >= 500) throw Error();
      if (res.ok)
        setNote(
          "決済 " + (await res.json()).id + "　" + actions[input.action] + "を記録しました。",
        );
      else
        setError(
          res.status === 409
            ? "未消込額、預金残高、締日、取消履歴を確認してください。"
            : "入力内容と経理権限を確認してください。",
        );
      sessionStorage.removeItem(storage);
      setPending(null);
      router.refresh();
    } catch {
      setError("処理結果が不明です。決済履歴を照合し、同じ依頼を再送してください。");
    } finally {
      busy.current = false;
    }
  }
  const entries = p.journal.filter(
    (j) =>
      (!account || j.debit === account || j.credit === account) &&
      [j.document, j.number, j.source, j.sku, j.original].some((v) => v?.includes(filter)),
  );
  return (
    <>
      <div className="intro">
        <p>全期間・円建て　締済日 {p.closed}</p>
        <button onClick={() => router.refresh()}>再読込</button>
      </div>
      <div className="summary">
        {(
          [
            [
              "貸借対照表 BS",
              [
                ["資産", r.assets],
                ["負債", r.liabilities],
                ["純資産（累積利益）", r.profit],
              ],
            ],
            [
              "損益計算書 PL",
              [
                ["売上", String(-BigInt(p.accounts.find((a) => a.code === "SALES")!.balance))],
                ["粗利", r.gross],
                ["累積利益", r.profit],
              ],
            ],
            [
              "営業キャッシュフロー CF",
              [
                ["入金純額", r.receipts],
                ["支払純額", r.payments],
                ["営業CF", r.cash],
              ],
            ],
          ] as [string, string[][]][]
        ).map(([title, rows]) => (
          <section key={title}>
            <h2>{title}</h2>
            {rows.map(([label, value]) => (
              <p key={label}>
                {label}
                <b>{yen(value)}</b>
              </p>
            ))}
          </section>
        ))}
      </div>
      <h2>残高試算表</h2>
      <table aria-label="残高試算表">
        <thead>
          <tr>
            <th>科目</th>
            <th>借方</th>
            <th>貸方</th>
          </tr>
        </thead>
        <tbody>
          {p.accounts.map((a) => (
            <tr key={a.code}>
              <td>{a.name}</td>
              <td>{BigInt(a.balance) > 0 ? yen(a.balance) : "—"}</td>
              <td>{BigInt(a.balance) < 0 ? yen(-BigInt(a.balance)) : "—"}</td>
            </tr>
          ))}
        </tbody>
        <tfoot>
          <tr>
            <th>合計</th>
            <td>{yen(r.debit)}</td>
            <td>{yen(r.credit)}</td>
          </tr>
        </tfoot>
      </table>
      <h2>取引先別補助元帳・消込</h2>
      {note && <p role="status">{note}</p>}
      {error && <p role="alert">{error}</p>}
      {pending && (
        <p>
          {actions[pending.action]} {pending.document ?? pending.original} {pending.amount}
          <button onClick={() => send(pending)}>同じ依頼を再送</button>
        </p>
      )}
      <fieldset disabled={!!pending}>
        {!p.items.length && <p>計上された掛取引はありません。</p>}
        {p.items.map((i) => {
          const action = i.account === "AR" ? "COLLECT" : "PAY";
          return (
            <article key={i.document} aria-label={i.document}>
              <div className="intro">
                <strong>
                  {i.partner}　{i.document}　{i.sku}
                </strong>
                <span>
                  {names[i.account]} 残 {yen(i.outstanding)} 円　返金債務 {yen(i.refund)} 円
                </span>
              </div>
              {i.refund !== "0" && (
                <button
                  className="danger"
                  onClick={() => {
                    if (
                      confirm(
                        i.document +
                          " に " +
                          yen(i.refund) +
                          " 円の返金を記録します。取消はできません。",
                      )
                    )
                      send({
                        key: newKey(),
                        action: "REPAY",
                        document: i.document,
                        amount: i.refund,
                      });
                  }}
                >
                  全額返金
                </button>
              )}
              {i.imported && i.outstanding !== "0" && <a href="/production">外貨決済へ</a>}
              {!i.imported && i.outstanding !== "0" && (
                <form
                  key={i.outstanding}
                  onSubmit={(e) => {
                    e.preventDefault();
                    const amount = String(new FormData(e.currentTarget).get("amount"));
                    if (
                      confirm(
                        i.document +
                          " に " +
                          amount +
                          " 円の" +
                          actions[action] +
                          "を記録しますか？",
                      )
                    )
                      send({ action, amount, document: i.document, key: newKey() });
                  }}
                >
                  <label>
                    消込額（円）
                    <input
                      name="amount"
                      required
                      inputMode="numeric"
                      pattern="[1-9][0-9]*"
                      defaultValue={i.outstanding}
                    />
                  </label>
                  <button className="primary">{actions[action]}</button>
                </form>
              )}
              <button
                onClick={() => {
                  setFilter(i.document);
                  setAccount("");
                  location.hash = "journal";
                }}
              >
                仕訳を確認
              </button>
            </article>
          );
        })}
        <h2>決済履歴</h2>
        {p.payments.map((s) => (
          <article key={s.id}>
            決済 {s.id}　{s.business_date}　{s.document}　{actions[s.action]} {yen(s.amount)} 円　
            {s.imported ? (
              "外貨決済（取消不可）"
            ) : s.action === "REPAY" ? (
              "返金済み"
            ) : s.action === "COLLECT" &&
              p.payments.some((x) => x.document === s.document && x.action === "REPAY") &&
              !s.reversed_by ? (
              "返金後のため取消不可"
            ) : s.original ? (
              "元決済 " + s.original
            ) : s.reversed_by ? (
              "取消済み " + s.reversed_by
            ) : (
              <button
                className="danger"
                onClick={() => {
                  if (confirm("決済 " + s.id + " の反対仕訳を作成しますか？"))
                    send({ action: "REVERSE", original: s.id, key: newKey() });
                }}
              >
                決済取消
              </button>
            )}
          </article>
        ))}
      </fieldset>
      <h2>在庫評価</h2>
      <table aria-label="在庫評価">
        <thead>
          <tr>
            <th>SKU / 個体</th>
            <th>所有数</th>
            <th>評価額</th>
          </tr>
        </thead>
        <tbody>
          {p.stock.map((s) => (
            <tr key={s.sku + "/" + s.serial}>
              <td>
                {s.sku} {s.serial}
              </td>
              <td>{yen(s.quantity)}</td>
              <td>{yen(s.valuation)}</td>
            </tr>
          ))}
        </tbody>
      </table>
      <h2 id="journal">仕訳帳・科目元帳</h2>
      <label>
        科目
        <select value={account} onChange={(e) => setAccount(e.target.value)}>
          <option value="">全科目</option>
          {p.accounts.map((a) => (
            <option key={a.code} value={a.code}>
              {a.name}
            </option>
          ))}
        </select>
      </label>
      <label>
        伝票番号・SKU
        <input value={filter} onChange={(e) => setFilter(e.target.value)} />
      </label>
      <div className="book-scroll">
        <table aria-label="仕訳帳">
          <thead>
            <tr>
              <th>番号 / 業務日</th>
              <th>伝票 / 実績</th>
              <th>商品・担当</th>
              <th>借方</th>
              <th>貸方</th>
              <th>円</th>
            </tr>
          </thead>
          <tbody>
            {entries.map((j) => (
              <tr key={j.id}>
                <td>
                  {j.id}　{j.business_date}
                </td>
                <td>
                  {[...new Set([j.document, j.number, j.source, j.original].filter(Boolean))].join(
                    " / ",
                  )}
                  <br />
                  {j.event_id ? "実績 " + j.event_id : "決済 " + j.settlement_id}{" "}
                  {j.cause && causes[j.cause]}
                  {j.kind === "FX_GAIN"
                    ? "為替差益"
                    : j.kind === "FX_LOSS"
                      ? "為替差損"
                      : j.kind === "MATERIAL"
                        ? "材料払出"
                        : j.kind === "FINISH"
                          ? "製品振替"
                          : ""}
                </td>
                <td>
                  {j.sku} {j.serial}
                  <br />
                  {j.actor}
                </td>
                <td>{names[j.debit]}</td>
                <td>{names[j.credit]}</td>
                <td>{yen(j.amount)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </>
  );
}
