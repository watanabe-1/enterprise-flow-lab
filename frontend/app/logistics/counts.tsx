import { useState, type FormEvent } from "react";
import { newKey } from "../request-key";

export type Payload = Record<string, string | number | boolean | string[]>;
export type Count = {
  number: string;
  warehouse: string;
  bin: string;
  sku: string;
  serial: string;
  source: string | null;
  origin: string;
  state: string;
  batch: string;
  baseline: number;
  found: number | null;
  planned: number;
  counted: number | null;
  recounted: number | null;
  cause: string | null;
  evidence: string | null;
  proposal_by: string | null;
  approved_by: string | null;
  damaged: number | null;
  original: string | null;
  paired: string | null;
  closed_at: string | null;
};
type Location = { warehouse: string; bin: string };
type Dispatch = (input: Payload) => Promise<void>;
export const countNames: Record<string, string> = {
  SHORTAGE: "欠品報告",
  FROZEN: "凍結中",
  REASSIGN: "再引当",
  SPOT: "臨時棚卸",
  CYCLE: "循環棚卸",
  COUNT: "初回計数",
  RECOUNT: "再計数",
  DISPUTED: "再確認が必要",
  MATCHED: "数量一致",
  DIFFERENCE: "差異あり",
  RESOLVE: "原因調査",
  REVIEW: "承認待ち",
  APPROVE: "差異承認",
  CLOSED: "調査完了",
  POST_ORIGINAL: "元伝票を反映",
  PAIR: "相手棚を指定",
  TRANSFER_IN: "移動先に反映",
};
const causes: Record<string, string> = {
  UNKNOWN: "調査中",
  FALSE_ALARM: "誤報",
  MATCH: "差異なし",
  DAMAGE: "破損",
  OMISSION: "記録漏れ",
  LOSS: "紛失",
  MISPLACED: "誤格納",
};
export function Shortage({
  number,
  quantity,
  send,
}: {
  number: string;
  quantity: number;
  send: Dispatch;
}) {
  return (
    <form
      onSubmit={(e) => {
        e.preventDefault();
        const found = Number(new FormData(e.currentTarget).get("found"));
        if (window.confirm(number + " を保留し、対象在庫の凍結と全数の引当解除を行いますか？"))
          send({ action: "SHORTAGE", ref: number, found, key: newKey() });
      }}
    >
      <label>
        発見数
        <input name="found" type="number" min={0} max={quantity - 1} required />
      </label>
      <button className="danger">欠品報告</button>
    </form>
  );
}
export function Reassign({
  doc,
  stock,
  send,
}: {
  doc: Location & { number: string; sku: string; serial: string; quantity: number };
  stock: (Location & { sku: string; serial: string; sellable: number })[];
  send: Dispatch;
}) {
  const choices = stock.filter(
    (s) =>
      s.warehouse === doc.warehouse &&
      s.bin !== doc.bin &&
      s.sku === doc.sku &&
      s.sellable >= doc.quantity,
  );
  if (!choices.length) return <p>同じ倉庫で全数を確保できる別棚がありません。</p>;
  return (
    <form
      onSubmit={(e) => {
        e.preventDefault();
        const option = choices[Number(new FormData(e.currentTarget).get("target"))];
        if (!option) return;
        const message =
          doc.number +
          " " +
          doc.bin +
          " " +
          doc.serial +
          " → " +
          option.bin +
          " " +
          option.serial +
          " に全数を再引当しますか？";
        if (!window.confirm(message)) return;
        send({
          action: "REASSIGN",
          ref: doc.number,
          bin: option.bin,
          previousSerial: doc.serial,
          serial: option.serial,
          confirmed: true,
          key: newKey(),
        });
      }}
    >
      <label>
        代替棚と個体
        <select name="target" required>
          {choices.map((s, i) => (
            <option value={i} key={s.bin + "/" + s.serial}>
              {s.bin}　{s.serial}　残{s.sellable}
            </option>
          ))}
        </select>
      </label>
      <button className="primary">再引当</button>
    </form>
  );
}
function Investigation({ c, counts, send }: { c: Count; counts: Count[]; send: Dispatch }) {
  const [cause, setCause] = useState("UNKNOWN");
  const gap = (c.recounted ?? c.counted ?? 0) - c.baseline;
  const options =
    gap === 0
      ? ["UNKNOWN", "MATCH", "FALSE_ALARM", "DAMAGE"]
      : gap < 0
        ? ["UNKNOWN", "LOSS", "MISPLACED", "OMISSION"]
        : ["UNKNOWN", "OMISSION"];
  const targets = counts.filter(
    (t) =>
      t.state === "DIFFERENCE" &&
      t.sku === c.sku &&
      t.warehouse === c.warehouse &&
      t.serial === c.serial &&
      t.bin !== c.bin &&
      (t.recounted ?? 0) - t.baseline === -gap,
  );
  function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const data = new FormData(e.currentTarget);
    const input: Payload = {
      action: "RESOLVE",
      ref: c.number,
      cause,
      evidence: String(data.get("evidence")),
      key: newKey(),
    };
    if (cause === "MISPLACED") input.paired = String(data.get("paired"));
    if (cause === "DAMAGE") input.quantity = Number(data.get("damage"));
    if (cause === "OMISSION") input.original = String(data.get("original"));
    send(input);
  }
  return (
    <form onSubmit={submit}>
      <label>
        原因
        <select value={cause} onChange={(e) => setCause(e.target.value)}>
          {options.map((code) => (
            <option key={code} value={code}>
              {causes[code]}
            </option>
          ))}
        </select>
      </label>
      {cause === "DAMAGE" && (
        <label>
          隔離数
          <input name="damage" required type="number" min={1} max={c.baseline} />
        </label>
      )}
      {cause === "OMISSION" && (
        <label>
          元伝票（未反映のAD番号）
          <input name="original" required />
        </label>
      )}
      {cause === "MISPLACED" && (
        <label>
          移動先の調査番号
          <select required name="paired">
            <option value="">超過した棚を選択</option>
            {targets.map((t) => (
              <option key={t.number} value={t.number}>
                {t.number} / {t.bin}
              </option>
            ))}
          </select>
        </label>
      )}
      <label>
        確認根拠
        <input name="evidence" required maxLength={100} />
      </label>
      <button className="primary">
        {cause === "UNKNOWN"
          ? "調査記録を保存"
          : gap === 0 && cause !== "DAMAGE"
            ? "確認して凍結解除"
            : "承認を申請"}
      </button>
    </form>
  );
}
export function Counts({
  counts,
  shelves,
  warehouse,
  admin,
  send,
}: {
  counts: Count[];
  shelves: Location[];
  warehouse: boolean;
  admin: boolean;
  send: Dispatch;
}) {
  const [wh, setWh] = useState(shelves[0]?.warehouse ?? "");
  const [cycle, setCycle] = useState(false);
  function begin(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const data = new FormData(e.currentTarget);
    const bins = data.getAll("bins").map(String);
    const input: Payload = {
      action: cycle ? "CYCLE" : "SPOT",
      warehouse: wh,
      sku: String(data.get("sku")),
      serial: String(data.get("serial")),
      key: newKey(),
    };
    if (cycle) input.bins = bins;
    else input.bin = bins[0];
    if (window.confirm("選択した対象を凍結して計数を開始しますか？")) send(input);
  }
  return (
    <section className="counts">
      <h2>棚卸と欠品調査</h2>
      {warehouse && (
        <details>
          <summary>棚卸を開始</summary>
          <form onSubmit={begin}>
            <label>
              種類
              <select
                value={cycle ? "CYCLE" : "SPOT"}
                onChange={(e) => setCycle(e.target.value === "CYCLE")}
              >
                <option value="SPOT">臨時棚卸</option>
                <option value="CYCLE">循環棚卸</option>
              </select>
            </label>
            <label>
              対象倉庫
              <select value={wh} onChange={(e) => setWh(e.target.value)}>
                {[...new Set(shelves.map((s) => s.warehouse))].map((w) => (
                  <option key={w}>{w}</option>
                ))}
              </select>
            </label>
            <label>
              対象棚{cycle ? "（2棚以上）" : ""}
              <select key={wh + cycle} name="bins" required multiple={cycle}>
                {shelves
                  .filter((s) => s.warehouse === wh)
                  .map((s) => (
                    <option key={s.bin}>{s.bin}</option>
                  ))}
              </select>
            </label>
            <label>
              対象SKU
              <input name="sku" required />
            </label>
            <label>
              個体番号（個品のみ）
              <input name="serial" />
            </label>
            <button>計数開始</button>
          </form>
        </details>
      )}
      {!counts.length && <p>調査対象はありません。</p>}
      {counts.map((c) => {
        const group = counts.filter((d) => d.batch === c.batch);
        const next = c.state === "FROZEN" ? "COUNT" : "RECOUNT";
        return (
          <article key={c.number} aria-label={c.number}>
            <div className="intro">
              <b>
                {c.number}　{countNames[c.origin]}　{c.source}　{c.warehouse}/{c.bin}　{c.sku}{" "}
                {c.serial}
              </b>
              <span>{countNames[c.state]}</span>
            </div>
            {group.length > 1 && (
              <p>
                循環棚卸 {c.batch}　完了 {group.filter((v) => v.state === "CLOSED").length} /{" "}
                {group.length} 棚
              </p>
            )}
            <p>
              {c.origin === "SHORTAGE" && "引当 " + c.planned + "　発見 " + c.found + "　"}基準{" "}
              {c.baseline}　初回 {c.counted ?? "未計数"}　再計数 {c.recounted ?? "未計数"}
              {c.counted !== null && "　差異 " + ((c.recounted ?? c.counted) - c.baseline)}
            </p>
            {c.cause && (
              <p>
                {causes[c.cause]}　{c.evidence}　{c.original}
                {c.damaged && "隔離 " + c.damaged}　{c.paired}　{c.proposal_by}　{c.approved_by}
              </p>
            )}
            {warehouse && ["FROZEN", "RECOUNT", "DISPUTED"].includes(c.state) && (
              <form
                key={c.state}
                onSubmit={(e) => {
                  e.preventDefault();
                  const data = new FormData(e.currentTarget);
                  send({
                    action: next,
                    ref: c.number,
                    quantity: Number(data.get("quantity")),
                    serial: String(data.get("serial") ?? ""),
                    key: newKey(),
                  });
                }}
              >
                <label>
                  実測数
                  <input
                    required
                    type="number"
                    name="quantity"
                    min={0}
                    max={c.serial ? 1 : 2147483647}
                  />
                </label>
                {c.serial && (
                  <label>
                    読取個体番号（1個時）
                    <input name="serial" />
                  </label>
                )}
                <button>{countNames[next]}</button>
              </form>
            )}
            {warehouse && ["MATCHED", "DIFFERENCE"].includes(c.state) && (
              <Investigation c={c} counts={counts} send={send} />
            )}
            {admin && c.state === "REVIEW" && (!c.paired || (c.recounted ?? 0) < c.baseline) && (
              <button
                className="primary"
                onClick={() => {
                  if (window.confirm(c.number + " の差異を承認し、凍結解除しますか？"))
                    send({ action: "APPROVE", ref: c.number, key: newKey() });
                }}
              >
                差異承認
              </button>
            )}
          </article>
        );
      })}
    </section>
  );
}
