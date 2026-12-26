"use client";
import { useState } from "react";
import { useRouter } from "next/navigation";

export default function Control({
  login,
  month,
  action,
  label,
}: {
  login: string;
  month: string;
  action: string;
  label: string;
}) {
  const router = useRouter();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  async function submit() {
    if (
      action === "CLOSE" &&
      !window.confirm(month + " の繰越明細と残高を確認しましたか。確定後はこの月を変更できません。")
    )
      return;
    setBusy(true);
    const res = await fetch("/logistics/operations", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ login, path: "closing", input: { month, action } }),
    }).catch(() => null);
    setError(
      res?.ok
        ? ""
        : res?.status === 409
          ? "実行中または確定条件を満たしていません。表示を更新してください。"
          : "処理結果を確認してください。失敗時は原因を解消して再開できます。",
    );
    if (res?.ok && action === "CLOSE")
      window.location.replace("/closing?month=" + encodeURIComponent(month));
    else router.refresh();
    setBusy(false);
  }
  return (
    <>
      <button disabled={busy} onClick={submit}>
        {busy ? "処理中…" : label}
      </button>
      {error && <p role="alert">{error}</p>}
    </>
  );
}
