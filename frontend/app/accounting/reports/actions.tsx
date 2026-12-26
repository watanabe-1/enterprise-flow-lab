"use client";
import { useState } from "react";
import { useRouter } from "next/navigation";

export function Carry({ login, year }: { login: string; year: number }) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(false);
  const router = useRouter();
  return (
    <>
      <button
        className="primary"
        disabled={busy}
        onClick={async () => {
          setBusy(true);
          setError(false);
          try {
            const response = await fetch("/logistics/operations", {
              method: "POST",
              headers: { "Content-Type": "application/json" },
              body: JSON.stringify({ path: "accounting/annual", login, input: { year } }),
              signal: AbortSignal.timeout(15000),
            });
            if (!response.ok) setError(true);
          } catch {
            setError(true);
          } finally {
            router.refresh();
            setBusy(false);
          }
        }}
      >
        翌期首の繰越を実行・再開
      </button>
      {error && (
        <p role="alert">繰越結果を確認できません。再読込後、締めと照合結果を確認してください。</p>
      )}
    </>
  );
}
export function Print() {
  return <button onClick={() => window.print()}>印刷・PDF保存</button>;
}
