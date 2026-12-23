"use client";

import { useEffect, useState, useRef, type FormEvent } from "react";

export type Product = {
  sku: string;
  name: string;
  serialized: boolean;
  version: number;
  retired: boolean;
};
type Mode = "detail" | "create" | "rename" | "retire";
const titles = { detail: "商品詳細", create: "商品登録", rename: "名称変更", retire: "廃止の確認" };
const labels = { create: "登録する", rename: "変更を保存", retire: "廃止を確定" };
const tracking = (p: Product) => (p.serialized ? "個品管理" : "数量管理");

export default function Inventory({ initial, admin }: { initial: Product[]; admin: boolean }) {
  const [items, setItems] = useState(initial);
  const [search, setSearch] = useState("");
  const [include, setInclude] = useState(false);
  const [selected, setSelected] = useState<Product | null>(null);
  const [mode, setMode] = useState<Mode>("detail");
  const [message, setMessage] = useState("");
  const [problem, setProblem] = useState("");
  const [busy, setBusy] = useState(false);
  const dialog = useRef<HTMLDialogElement>(null);
  const pending = useRef(false);
  useEffect(() => {
    if (dialog.current?.open) dialog.current.querySelector<HTMLElement>("input,button")?.focus();
  }, [mode, selected]);
  const term = search.trim().toLowerCase();
  const visible = items.filter(
    (p) =>
      (include || !p.retired) &&
      (p.sku.toLowerCase().includes(term) || p.name.toLowerCase().includes(term)),
  );

  function open(next: Mode, p: Product | null) {
    setSelected(p);
    setMode(next);
    setMessage("");
    setProblem("");
    dialog.current?.showModal();
  }
  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (pending.current || mode === "detail") return;
    const form = event.currentTarget;
    const data = new FormData(form);
    const sku = selected?.sku ?? String(data.get("sku"));
    const name = String(data.get("name") ?? "");
    if (mode === "create" && (!/^[A-Z0-9]+(-[A-Z0-9]+)*$/.test(sku) || sku.length > 32)) {
      setProblem("SKUは半角英大文字・数字を使い、区切りはハイフン1つにしてください。");
      form.querySelector<HTMLInputElement>("[name=sku]")?.focus();
      return;
    }
    if (mode !== "retire" && !name.trim()) {
      setProblem("商品名を入力してください。");
      form.querySelector<HTMLInputElement>("[name=name]")?.focus();
      return;
    }
    const input =
      mode === "create"
        ? { sku, name, serialized: data.get("tracking") === "serial" }
        : mode === "rename"
          ? { name, version: selected!.version }
          : { version: selected!.version };
    pending.current = true;
    setBusy(true);
    setProblem("");
    try {
      const response = await fetch("/products", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ action: mode, sku, input }),
        signal: AbortSignal.timeout(10000),
      });
      if (!response.ok) {
        const error = await response.json().catch(() => ({}));
        if (response.status === 401)
          setProblem("認証期限が切れました。入力内容を控えて再ログインしてください。");
        else if (response.status === 403) setProblem("この操作の権限がありません。");
        else if (error.code === "duplicate")
          setProblem("このSKUは使用済みです。廃止品も含めて確認してください。");
        else if (response.status === 409)
          setProblem("他の操作で更新されています。入力内容を控えて再読み込みしてください。");
        else if (response.status === 400)
          setProblem(
            error.field === "name" ? "商品名を確認してください。" : "入力内容を確認してください。",
          );
        else setProblem("保存結果を確認できません。再読み込みして状態を確認してください。");
        return;
      }
      const saved: Product = await response.json();
      setItems((list) =>
        [...list.filter((p) => p.sku !== sku), saved].sort((a, b) =>
          a.sku < b.sku ? -1 : a.sku > b.sku ? 1 : 0,
        ),
      );
      if (mode === "create") setSearch("");
      setMessage(
        sku +
          {
            create: " を登録しました。",
            rename: " の名称を変更しました。",
            retire: " を廃止しました。",
          }[mode],
      );
      dialog.current?.close();
    } catch {
      setProblem("通信できません。再送前に商品の状態を確認してください。");
    } finally {
      pending.current = false;
      setBusy(false);
    }
  }

  return (
    <>
      <div className="intro">
        <div>
          <small>MASTER DATA　/　01</small>
          <h1>商品マスタ</h1>
        </div>
        {admin ? (
          <button className="primary" onClick={() => open("create", null)}>
            ＋ 商品を登録
          </button>
        ) : (
          <span className="readonly">参照専用</span>
        )}
      </div>
      <p>SKUを選ぶと、管理方法と登録内容を確認できます。</p>
      <div role="status">{message}</div>
      <section>
        <div className="toolbar">
          <label className="search">
            商品検索
            <input
              type="search"
              placeholder="SKU・商品名で検索"
              value={search}
              onChange={(e) => setSearch(e.target.value)}
            />
          </label>
          <label>
            <input
              type="checkbox"
              checked={include}
              onChange={(e) => setInclude(e.target.checked)}
            />{" "}
            廃止品を含める
          </label>
        </div>
        <h2>
          商品一覧 <span aria-live="polite">{visible.length} 件</span>
        </h2>
        <table aria-label="商品一覧">
          <thead>
            <tr>
              <th>SKU</th>
              <th>商品名</th>
              <th>管理方法</th>
              <th>状態</th>
            </tr>
          </thead>
          <tbody>
            {visible.map((p) => (
              <tr key={p.sku}>
                <td>
                  <button className="sku" onClick={() => open("detail", p)}>
                    <code>{p.sku}</code>
                  </button>
                </td>
                <td>{p.name}</td>
                <td>
                  <span className={p.serialized ? "serial" : "bulk"}>{tracking(p)}</span>
                </td>
                <td>{p.retired ? "廃止" : "有効"}</td>
              </tr>
            ))}
          </tbody>
        </table>
        {!visible.length && (
          <p className="empty">
            {items.length ? "条件に一致する商品はありません。" : "登録された商品はありません。"}
          </p>
        )}
      </section>
      <dialog
        aria-labelledby="dialogTitle"
        ref={dialog}
        onCancel={(e) => {
          if (pending.current) e.preventDefault();
        }}
        onClose={() => {
          setMode("detail");
          setSelected(null);
          setProblem("");
        }}
      >
        <form key={mode} onSubmit={save} aria-busy={busy}>
          <h2 id="dialogTitle">{titles[mode]}</h2>
          {selected && (
            <dl>
              <dt>SKU</dt>
              <dd>
                <code>{selected.sku}</code>
              </dd>
              <dt>商品名</dt>
              <dd>{selected.name}</dd>
              <dt>管理方法</dt>
              <dd>{tracking(selected)}</dd>
              <dt>状態</dt>
              <dd>
                {selected.retired ? "廃止" : "有効"}　/　版 {selected.version}
              </dd>
            </dl>
          )}
          {mode === "create" && (
            <label>
              SKU
              <input name="sku" required maxLength={32} placeholder="例　AC-002" />
              <small>半角英大文字・数字・区切りのハイフン。登録後は変更できません。</small>
            </label>
          )}
          {(mode === "create" || mode === "rename") && (
            <label>
              商品名
              <input name="name" required maxLength={100} defaultValue={selected?.name} />
            </label>
          )}
          {mode === "create" && (
            <label>
              管理方法
              <select name="tracking" defaultValue="" required>
                <option value="" disabled>
                  選択してください
                </option>
                <option value="serial">個品管理</option>
                <option value="bulk">数量管理</option>
              </select>
              <small>登録後は変更できません。</small>
            </label>
          )}
          {mode === "retire" && (
            <p>廃止後は参照専用になります。SKUの再利用や元に戻す操作はできません。</p>
          )}
          {problem && <p role="alert">{problem}</p>}
          <div className="actions">
            <button type="button" disabled={busy} onClick={() => dialog.current?.close()}>
              {mode === "detail" ? "閉じる" : "キャンセル"}
            </button>
            {mode === "detail" && selected && !selected.retired && admin && (
              <>
                <button type="button" className="danger" onClick={() => setMode("retire")}>
                  廃止する
                </button>
                <button type="button" className="primary" onClick={() => setMode("rename")}>
                  名称を変更
                </button>
              </>
            )}
            {mode !== "detail" && (
              <button
                type="submit"
                className={mode === "retire" ? "danger" : "primary"}
                disabled={busy}
              >
                {busy ? "保存中…" : labels[mode]}
              </button>
            )}
          </div>
        </form>
      </dialog>
    </>
  );
}
