import { expect, test } from "bun:test";
import { renderToStaticMarkup } from "react-dom/server";
import { Dates } from "../app/logistics/schedule";

const revision = {
  revision: 0,
  due: "2026-04-06",
  remainingAtDue: 4,
  reason: "初回受付",
  actor: "warehouse",
  recorded: "2026-04-04T10:00:00+09:00",
};

function render(plan, history = [], editable = false, today = plan.confirmedDay) {
  const row = {
    document: "PO-1",
    plan: { revision: 2, ...plan },
    history,
    actual: [{ document: "GR-1", day: plan.confirmedDay, units: 6 }],
    remaining: 4,
    editable,
  };
  return renderToStaticMarkup(<Dates row={row} today={today} send={() => {}} />);
}

test("an unregistered receipt day keeps actuals and the outstanding quantity visible", () => {
  const html = render({ confirmedDay: "2100-01-01", status: "MISSING", earliest: null });
  expect(html).toContain("<summary>受付日の暦が未登録");
  expect(html).not.toContain("休業日");
  expect(html).toContain("残 4 個");
  expect(html).toContain("実績 2100-01-01　GR-1　6 個");
  expect(html).not.toContain("<form");
});

test("an open day after the last cutoff is registered but has no next business day", () => {
  const html = render({ confirmedDay: "2099-12-31", status: "OPEN", earliest: null });
  expect(html).toContain("<summary>暦の登録期間内に次の営業日がない");
  expect(html).not.toContain("未登録");
  expect(html).toContain("2099-12-31");
  expect(html).toContain("残 4 個");
  expect(html).toContain("実績 2099-12-31　GR-1　6 個");
  expect(html).not.toContain("<form");
});

test("preserve existing history but never offer an edit without the earliest date", () => {
  const html = render(
    { confirmedDay: "2099-12-31", status: "OPEN", earliest: null },
    [{ ...revision, due: "2099-12-31", recorded: "2099-12-31T16:00:00+09:00" }],
    true,
  );
  expect(html).toContain("初回受付");
  expect(html).toContain("次の営業日がない");
  expect(html).not.toContain("<form");
});

test("an outstanding order is late only after its due date", () => {
  const plan = { confirmedDay: "2026-04-04", status: "CLOSED", earliest: revision.due };
  const dueToday = render(plan, [revision], false, revision.due);
  const nextDay = render(plan, [revision], false, "2026-04-07");
  expect(dueToday).toContain("残 4 個");
  expect(dueToday).not.toContain("遅延");
  expect(nextDay).toContain("残 4 個");
  expect(nextDay).toContain("遅延");
});

test("a weekend with a known next date allows changes only for an editable order", () => {
  const plan = { confirmedDay: "2026-04-04", status: "CLOSED", earliest: "2026-04-06" };
  const allowed = render(plan, [revision], true);
  expect(allowed).toContain("休業日");
  expect(allowed).toContain('min="2026-04-06"');
  expect(allowed).toContain("予定を変更");
  expect(render(plan, [revision], true, "2026-04-07")).toContain('min="2026-04-07"');
  expect(render(plan, [revision])).not.toContain("<form");
});
