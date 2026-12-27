import { newKey } from "../request-key";
import type { Payload } from "./counts";
export type Schedule = {
  document: string;
  plan: {
    confirmedDay: string;
    revision: number;
    status: "OPEN" | "CLOSED" | "MISSING";
    earliest: string | null;
  };
  history: {
    revision: number;
    due: string;
    reason: string;
    actor: string;
    recorded: string;
    remainingAtDue: number;
  }[];
  actual: { document: string; day: string; units: number }[];
  remaining: number;
  editable: boolean;
};
export function Dates({
  row,
  send,
  today,
}: {
  row?: Schedule;
  send: (data: Payload) => void;
  today: string;
}) {
  if (!row) return null;
  const current = row.history.at(-1);
  const { status, earliest } = row.plan;
  const day = { OPEN: "営業日", CLOSED: "休業日", MISSING: "未登録" }[status];
  const unavailable =
    status === "MISSING"
      ? "受付日の暦が未登録のため、予定を計算できません。"
      : earliest === null
        ? "暦の登録期間内に次の営業日がないため、予定を計算できません。"
        : null;
  return (
    <details>
      <summary>
        {current ? "予定 " + current.due : (unavailable ?? "予定がありません。")}　残{" "}
        {row.remaining} 個　
        {current && row.remaining > 0 && current.due < today ? "遅延" : ""}
      </summary>
      <p>
        受付 {row.plan.confirmedDay}（{day}・暦第{row.plan.revision}版）
        {status !== "MISSING" && "　17時以降は翌営業日扱い"}
      </p>
      {current && unavailable && <p>{unavailable}</p>}
      {current && (
        <ol>
          {row.history.map((h) => (
            <li key={h.revision}>
              予定 {h.due}　{h.reason}（{h.actor}・
              {new Date(h.recorded).toLocaleString("ja-JP", { timeZone: "Asia/Tokyo" })}）　
              {h.due < today ? "期日終了時" : "現在まで"}の未達 {h.remainingAtDue} 個
            </li>
          ))}
        </ol>
      )}
      {row.actual.map((a) => (
        <p key={a.document}>
          実績 {a.day}　{a.document}　{a.units} 個
        </p>
      ))}
      {row.editable && current && status !== "MISSING" && earliest !== null && (
        <form
          key={current.revision}
          onSubmit={(e) => {
            e.preventDefault();
            const data = new FormData(e.currentTarget);
            send({
              action: "SCHEDULE",
              key: newKey(),
              document: row.document,
              revision: current.revision,
              due: String(data.get("due")),
              reason: String(data.get("reason")),
            });
          }}
        >
          <label>
            新しい予定日
            <input type="date" name="due" min={today > earliest ? today : earliest} required />
          </label>
          <label>
            変更理由
            <input name="reason" maxLength={120} required />
          </label>
          <button>予定を変更</button>
        </form>
      )}
    </details>
  );
}
