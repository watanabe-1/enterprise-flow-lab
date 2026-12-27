"use client";
import { useState, useRef, useEffect, type FormEvent } from "react";
import { useRouter } from "next/navigation";
import { newKey } from "../request-key";
type Partner = {
  id: string;
  name: string;
  role: string;
  start: string;
  end: string;
  stopped: boolean;
};
type Shelf = { warehouse: string; bin: string };
import { Shortage, Reassign, Counts, countNames, type Payload, type Count } from "./counts";
type Send = (input: Payload, path?: "partners" | "shelves" | "logistics") => Promise<void>;

function Masters({
  partners,
  shelves,
  admin,
  send,
}: {
  partners: Partner[];
  shelves: Shelf[];
  admin: boolean;
  send: Send;
}) {
  const [selected, setSelected] = useState<Partner | null>(null);
  return (
    <details>
      <summary>取引先と棚番</summary>
      <section>
        <h2>取引先</h2>
        <table aria-label="取引先">
          <thead>
            <tr>
              <th>法人ID</th>
              <th>名称</th>
              <th>役割</th>
              <th>有効期間</th>
              <th>停止</th>
              {admin && <th>操作</th>}
            </tr>
          </thead>
          <tbody>
            {partners.map((p) => (
              <tr key={p.id + p.role}>
                <td>{p.id}</td>
                <td>{p.name}</td>
                <td>{p.role === "SUPPLIER" ? "仕入先" : "得意先"}</td>
                <td>
                  {p.start} 〜 {p.end}
                </td>
                <td>{p.stopped ? "停止" : "−"}</td>
                {admin && (
                  <td>
                    <button onClick={() => setSelected(p)}>編集</button>
                  </td>
                )}
              </tr>
            ))}
          </tbody>
        </table>
        {admin && (
          <form
            key={selected ? selected.id + selected.role : "new"}
            onSubmit={(event) => {
              event.preventDefault();
              const data = new FormData(event.currentTarget);
              send(
                {
                  id: String(data.get("id")),
                  name: String(data.get("name")),
                  role: String(data.get("role")),
                  start: String(data.get("start")),
                  end: String(data.get("end")),
                  stopped: data.has("stopped"),
                },
                "partners",
              );
            }}
          >
            <label>
              法人ID
              <input
                required
                name="id"
                readOnly={!!selected}
                defaultValue={selected?.id}
                pattern="[A-Z0-9\-]{1,32}"
              />
            </label>
            <label>
              名称
              <input
                required
                name="name"
                readOnly={!!selected}
                defaultValue={selected?.name}
                maxLength={100}
              />
            </label>
            <label>
              役割
              <select name="role" defaultValue={selected?.role}>
                <option value="SUPPLIER">仕入先</option>
                <option value="CUSTOMER">得意先</option>
              </select>
            </label>
            <label>
              開始日
              <input required name="start" type="date" defaultValue={selected?.start} />
            </label>
            <label>
              終了日
              <input required name="end" type="date" defaultValue={selected?.end} />
            </label>
            <label>
              利用停止
              <input name="stopped" type="checkbox" defaultChecked={selected?.stopped} />
            </label>
            <button className="primary">役割を保存</button>
            {selected && (
              <button type="button" onClick={() => setSelected(null)}>
                新規に戻る
              </button>
            )}
          </form>
        )}
      </section>
      <section>
        <h2>倉庫と棚番</h2>
        <ul>
          {shelves.map((s) => (
            <li key={s.warehouse + "/" + s.bin}>
              {s.warehouse} / {s.bin}
            </li>
          ))}
        </ul>
        {admin && (
          <form
            onSubmit={(event) => {
              event.preventDefault();
              const data = new FormData(event.currentTarget);
              send(
                { warehouse: String(data.get("warehouse")), bin: String(data.get("bin")) },
                "shelves",
              );
            }}
          >
            <label>
              倉庫
              <select name="warehouse">
                {Array.from(new Set(shelves.map((s) => s.warehouse))).map((code) => (
                  <option key={code}>{code}</option>
                ))}
              </select>
            </label>
            <label>
              棚番
              <input name="bin" required maxLength={32} />
            </label>
            <button className="primary">棚番を追加</button>
          </form>
        )}
      </section>
    </details>
  );
}
type Stock = Shelf & {
  sku: string;
  serial: string;
  waiting: number;
  available: number;
  isolated: number;
  reserved: number;
  physical: number;
  frozen: boolean;
  sellable: number;
};
type DocumentRow = Shelf & {
  sku: string;
  serial: string;
  number: string;
  state: string;
  source: string | null;
  quantity: number;
  processed: number;
  kind: string;
  partner_id: string;
  reason?: string;
  actor: string;
};
import { Dates, type Schedule } from "./schedule";
type Info = {
  schedules: Schedule[];
  today: string;
  counts: Count[];
  purchasing: boolean;
  warehouse: boolean;
  admin: boolean;
  sales: boolean;
  login: string;
  partners: Partner[];
  customers: Partner[];
  suppliers: Partner[];
  products: { sku: string; name: string }[];
  shelves: Shelf[];
  orders: { applicant: string; number: string; sku: string; state: string; quantity: number }[];
  stock: Stock[];
  documents: DocumentRow[];
  events: (Stock & {
    source: string | null;
    id: number;
    actor: string;
    action: string;
    measurement: number | null;
    occurred_at: string;
    business_date: string;
    number: string;
    current_state: string;
  })[];
};
const names: Record<string, string> = {
  ...countNames,
  SCHEDULE: "予定変更",
  DONE: "完成",
  CONSUME: "材料払出",
  SUPPLY: "外注支給",
  CAPITALIZE: "自社利用へ振替",
  INSPECT: "外注検収",
  BUILD: "製品受入",
  ORDER: "発注確定",
  RECEIVE: "入荷",
  ACCEPT: "検収合格",
  REJECT: "不良隔離",
  STORE: "格納",
  SALE: "受注登録",
  RESERVE: "引当",
  CANCEL: "受注取消",
  PICK: "ピッキング",
  PACK: "梱包",
  SHIP: "出荷確定",
  RETURN: "返品受付",
  RELEASE: "再販可",
  DEFECT: "再販不可",
  ADJUST: "差異申請",
  AUTHORIZE: "差異承認",
  OPEN: "発注済み",
  PARTIAL: "一部入荷",
  RECEIVED: "入荷完了",
  WAITING: "未検収",
  CHECKED: "格納待ち",
  STORED: "格納済み",
  REJECTED: "不良隔離済み",
  NEW: "受注済み",
  RESERVED: "引当済み",
  HOLD: "在庫不足・保留",
  CANCELLED: "取消済み",
  PICKED: "ピッキング済み",
  PACKED: "梱包済み",
  SHIPPED: "出荷済み",
  RETURNED: "返品済み",
  PART_RETURNED: "一部返品",
  QUARANTINED: "返品検査待ち",
  RESTOCKED: "再販可能",
  DEFECTIVE: "再販不可",
  PROPOSED: "差異承認待ち",
  ADJUSTED: "調整済み",
};
function choices(d: DocumentRow, p: Info) {
  const list: string[] = [];
  if (p.sales && d.kind === "SALE") {
    if (["NEW", "HOLD"].includes(d.state)) list.push("RESERVE");
    if (["NEW", "HOLD", "RESERVED", "PICKED", "PACKED"].includes(d.state)) list.push("CANCEL");
  }
  if (p.warehouse) {
    if (d.kind === "ORDER" && d.processed < d.quantity) list.push("RECEIVE");
    if (d.state === "WAITING") list.push("ACCEPT", "REJECT");
    if (d.state === "CHECKED") list.push("STORE");
    if (d.state === "RESERVED") list.push("PICK");
    if (d.state === "PICKED") list.push("PACK");
    if (d.state === "PACKED") list.push("SHIP");
    if (d.kind === "SHIPMENT" && d.processed < d.quantity) list.push("RETURN");
    if (d.state === "QUARANTINED") list.push("RELEASE", "DEFECT");
  }
  if (p.admin && d.state === "PROPOSED" && d.actor !== p.login) list.push("AUTHORIZE");
  return list;
}
export default function Board(p: Info) {
  const router = useRouter();
  const lock = useRef(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [note, setNote] = useState("");
  const sendCount = (input: Payload) => send(input);
  const [pending, setPending] = useState<Payload | null>(null);
  const [ready, setReady] = useState(false);
  const storage = "flow-logistics-" + p.login;
  useEffect(() => {
    try {
      const saved = sessionStorage.getItem(storage);
      if (saved) setPending(JSON.parse(saved));
      setReady(true);
    } catch {
      setError("再送情報を確認できません。保存設定を確認してください。");
    }
  }, [storage]);
  const send: Send = async (input, path = "logistics") => {
    if (lock.current) return;
    lock.current = true;
    setBusy(true);
    setError("");
    setNote("");
    try {
      if (path === "logistics") {
        sessionStorage.setItem(storage, JSON.stringify(input));
        setPending(input);
      }
      const response = await fetch("/logistics/operations", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ path, input, login: p.login }),
        signal: AbortSignal.timeout(16000),
      });
      if (response.status >= 500) throw Error();
      if (!response.ok) {
        if ([400, 409].includes(response.status) && path === "logistics") {
          sessionStorage.removeItem(storage);
          setPending(null);
        }
        setError(
          response.status === 401
            ? "再ログインしてください。"
            : response.status === 403
              ? "担当者と操作権限を確認してください。"
              : input.action === "SCHEDULE"
                ? response.status === 409
                  ? "予定の版または伝票状態が変わりました。最新の状態を確認してください。"
                  : "予定日は本日と初回予定日以降の営業日を指定し、変更理由を入力してください。"
                : response.status === 409
                  ? "処理できません。凍結、重複、伝票状態、単価の有無、商品・取引先の有効性と残数を確認してください。"
                  : "入力した数量、個体番号、期間や伝票番号を確認してください。",
        );
      } else {
        const result = await response.json();
        if (path === "logistics") {
          sessionStorage.removeItem(storage);
          setPending(null);
        }
        setNote(result.number ? result.number + "　" + names[result.state] : "保存しました。");
      }
      router.refresh();
    } catch {
      setError("通信結果を確認できません。伝票と履歴を照合してください。");
    } finally {
      setBusy(false);
      lock.current = false;
    }
  };
  function submit(e: FormEvent<HTMLFormElement>, action: string, d?: DocumentRow) {
    e.preventDefault();
    const data = new FormData(e.currentTarget);
    const input: Payload = { action, key: newKey() };
    for (const [key, value] of data.entries()) {
      if (key === "location") {
        const [warehouse, bin] = String(value).split("/");
        input.warehouse = warehouse;
        input.bin = bin;
      } else if (value !== "")
        input[key] = ["quantity", "unitPrice"].includes(key) ? Number(value) : String(value);
    }
    if (d) input.ref = d.number;
    if (action === "RETURN" && d) {
      input.sku = d.sku;
      input.partner = d.partner_id;
      input.serial = d.serial;
    }
    if (
      ["CANCEL", "SHIP", "AUTHORIZE", "DEFECT", "REJECT"].includes(action) &&
      !window.confirm(d?.number + " の" + names[action] + "を確定しますか？")
    )
      return;
    send(input);
  }
  const location = (
    <label>
      倉庫 / 棚
      <select required name="location">
        {p.shelves.map((s) => (
          <option key={s.warehouse + "/" + s.bin}>{s.warehouse + "/" + s.bin}</option>
        ))}
      </select>
    </label>
  );
  const serial = (
    <label>
      個体番号（個品のみ）
      <input name="serial" maxLength={64} />
    </label>
  );
  const quantity = (max = 2147483647) => (
    <label>
      数量
      <input type="number" name="quantity" required min="1" max={max} defaultValue="1" />
    </label>
  );
  const partner = (list: Partner[]) => (
    <label>
      取引先
      <select required name="partner">
        {list.map((v) => (
          <option key={v.id} value={v.id}>
            {v.name}
          </option>
        ))}
      </select>
    </label>
  );
  return (
    <div className="requests" aria-busy={busy}>
      <div className="intro">
        <p>
          伝票 {p.documents.length} 件　/　履歴 {p.events.length} 件
        </p>
        <button onClick={() => router.refresh()}>最新の状態を表示</button>
      </div>
      <div role="status">{note}</div>
      {error && <p role="alert">{error}</p>}
      {pending && (
        <section>
          <p>
            {names[String(pending.action)]}　{pending.ref || pending.sku || pending.document}
            　結果確認中
          </p>
          <button disabled={busy} onClick={() => send(pending)}>
            同じ依頼を再送
          </button>
        </section>
      )}
      <fieldset disabled={!ready || busy || !!pending}>
        <Masters {...p} send={send} />
        {p.purchasing && (
          <section>
            <h2>承認済み申請から発注</h2>
            <form onSubmit={(e) => submit(e, "ORDER")}>
              <label>
                申請番号
                <select name="ref" required defaultValue="">
                  <option disabled value="">
                    自分の申請を選択
                  </option>
                  {p.orders
                    .filter(
                      (o) =>
                        o.applicant === p.login &&
                        o.state === "APPROVED" &&
                        !p.documents.some((d) => d.number === o.number),
                    )
                    .map((o) => (
                      <option key={o.number} value={o.number}>
                        {o.number}　{o.sku} × {o.quantity}
                      </option>
                    ))}
                </select>
              </label>
              {partner(p.suppliers)}
              <label>
                仕入単価（円）
                <input
                  name="unitPrice"
                  type="number"
                  min={1}
                  max={100000000}
                  placeholder="空欄は数量演習"
                />
              </label>
              {location}
              <button className="primary">発注確定</button>
            </form>
          </section>
        )}
        {p.sales && (
          <section>
            <h2>受注登録</h2>
            <form onSubmit={(e) => submit(e, "SALE")}>
              {partner(p.customers)}
              <label>
                販売単価（円）
                <input
                  name="unitPrice"
                  type="number"
                  min={1}
                  max={100000000}
                  placeholder="空欄は数量演習"
                />
              </label>
              {location}
              <label>
                商品
                <select required name="sku" defaultValue="">
                  <option value="" disabled>
                    商品を選択
                  </option>
                  {p.products.map((v) => (
                    <option value={v.sku} key={v.sku}>
                      {v.sku}　{v.name}
                    </option>
                  ))}
                </select>
              </label>
              {serial}
              {quantity()}
              <button className="primary">受注登録</button>
            </form>
          </section>
        )}
        {!p.purchasing && (
          <section>
            <h2>在庫残高</h2>
            <table aria-label="在庫残高">
              <thead>
                <tr>
                  <th>倉庫 / 棚</th>
                  <th>SKU / 個体</th>
                  <th>帳簿数量</th>
                  <th>未格納</th>
                  <th>隔離</th>
                  <th>引当済</th>
                  <th>販売可能</th>
                </tr>
              </thead>
              <tbody>
                {p.stock.map((s) => (
                  <tr key={[s.warehouse, s.bin, s.sku, s.serial].join("/")}>
                    <td>
                      {s.warehouse} / {s.bin}
                    </td>
                    <td>
                      {s.sku} {s.serial}
                    </td>
                    <td>{s.physical}</td>
                    <td>{s.waiting}</td>
                    <td>{s.isolated}</td>
                    <td>{s.reserved}</td>
                    <td>
                      <b>{s.sellable}</b>
                      {s.frozen && "（凍結 " + s.available + "）"}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </section>
        )}
        {(p.purchasing || p.sales) && (
          <p>
            部品表に登録した製品と材料は初回から単価が必要です。その他の商品は初回の発注・受注で方式が決まります。会計実習は毎回単価を入力し、数量のみの演習は空欄にしてください。
          </p>
        )}
        {(p.warehouse || p.admin) && <Counts {...p} send={sendCount} />}
        <section>
          <h2>伝票一覧</h2>
          {!p.documents.length && <p>伝票はありません。</p>}
          {p.documents
            .filter((d) => d.kind !== "COUNT")
            .map((d) => (
              <article key={d.number} aria-label={d.number}>
                <div className="intro">
                  <b>
                    <code>{d.number}</code>　{d.sku} {d.serial} × {d.quantity}
                  </b>
                  <span>{names[d.state]}</span>
                </div>
                <p>
                  {d.source && "元伝票 " + d.source + "　"}
                  {d.partner_id}　{d.warehouse}/{d.bin}　{d.actor}　{d.reason}
                  {d.kind === "ORDER" && "未入荷 " + (d.quantity - d.processed)}
                </p>
                <Dates
                  row={p.schedules.find((row) => row.document === d.number)}
                  send={sendCount}
                  today={p.today}
                />
                {p.warehouse && d.kind === "SALE" && d.state === "RESERVED" && (
                  <Shortage number={d.number} quantity={d.quantity} send={sendCount} />
                )}
                {p.sales &&
                  d.kind === "SALE" &&
                  d.state === "HOLD" &&
                  p.events.some((e) => e.action === "SHORTAGE" && e.source === d.number) && (
                    <Reassign doc={d} stock={p.stock} send={sendCount} />
                  )}
                {choices(d, p).map((a) => (
                  <form key={a} onSubmit={(e) => submit(e, a, d)}>
                    {(a === "RECEIVE" || a === "RETURN") && quantity(d.quantity - d.processed)}
                    {a === "RECEIVE" && serial}
                    <button
                      className={
                        a === "CANCEL" || a === "REJECT" || a === "DEFECT" ? "danger" : "primary"
                      }
                    >
                      {names[a]}
                    </button>
                  </form>
                ))}
              </article>
            ))}
        </section>
        {p.warehouse && (
          <details>
            <summary>在庫差異・廃止整理の申請</summary>
            <form onSubmit={(e) => submit(e, "ADJUST")}>
              {location}
              <label>
                SKU
                <input name="sku" required />
              </label>
              {serial}
              <label>
                増減数（減少は負数）
                <input name="quantity" type="number" required />
              </label>
              <label>
                理由
                <input required name="reason" maxLength={100} />
              </label>
              <button>差異申請</button>
            </form>
          </details>
        )}
      </fieldset>
      <section>
        <h2>操作履歴</h2>
        <p>増減数は未格納・隔離・未引当（凍結分を含む）・引当済の順です。</p>
        <table aria-label="操作履歴">
          <thead>
            <tr>
              <th>業務日 / 時刻（日本）</th>
              <th>伝票</th>
              <th>担当</th>
              <th>操作</th>
              <th>SKU / 個体</th>
              <th>増減数</th>
            </tr>
          </thead>
          <tbody>
            {p.events.map((e) => (
              <tr key={e.id}>
                <td>
                  {e.business_date}{" "}
                  {new Date(e.occurred_at).toLocaleTimeString("ja-JP", { timeZone: "Asia/Tokyo" })}
                </td>
                <td>
                  {e.number} {e.bin}
                  {e.source && e.source !== e.number && "　元伝票 " + e.source}
                </td>
                <td>{e.actor}</td>
                <td>
                  {names[e.action] ?? (e.action.startsWith("CYCLE_") ? "循環棚卸" : e.action)}
                  {e.measurement !== null && " 実測 " + e.measurement}
                </td>
                <td>
                  {e.sku} {e.serial}
                </td>
                <td>{[e.waiting, e.isolated, e.available, e.reserved].join(" / ")}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </section>
    </div>
  );
}
