export type Day = {
  day: string;
  shipped: number;
  stock: number;
  returned: number;
  holds: number;
  shortages: number;
};
export default function Trend({ days }: { days: Day[] }) {
  const max = Math.max(1, ...days.flatMap((d) => [d.stock, d.shipped]));
  const x = (i: number) => 40 + ((i + 0.5) * 680) / days.length;
  const halfWidth = Math.min(18, 210 / days.length);
  const y = (v: number) => 146 - (v / max) * 124;
  return (
    <>
      <figure className="plan-chart">
        <figcaption>
          日別推移（個）　<span>■ 出荷数</span>　<strong>━ 日末在庫数</strong>
        </figcaption>
        <svg
          viewBox="0 0 740 180"
          role="img"
          aria-label="出荷数の棒グラフと日末在庫数の折れ線。数値は日別明細を参照"
        >
          {[0, Math.floor(max / 2), max]
            .filter((v, i, a) => a.indexOf(v) === i)
            .map((v) => (
              <g key={v}>
                <line x1={40} x2={720} y1={y(v)} y2={y(v)} stroke="#d2e0e7" />
                <text x={34} y={y(v) + 4} textAnchor="end">
                  {v}
                </text>
              </g>
            ))}
          {days.map((d, i) => (
            <g key={d.day}>
              <title>
                {d.day}　出荷 {d.shipped}個　日末在庫 {d.stock}個
              </title>
              <rect
                x={x(i) - halfWidth}
                y={y(d.shipped)}
                width={2 * halfWidth}
                height={146 - y(d.shipped)}
                fill="#168479"
                rx={2}
              />
              {((i % 7 === 0 && i < days.length - 2) || i === days.length - 1) && (
                <text x={x(i)} y={169} textAnchor="middle">
                  {d.day.slice(5).replace("-", "/")}
                </text>
              )}
            </g>
          ))}
          <polyline
            fill="none"
            stroke="#344d89"
            strokeWidth="3"
            points={days.map((d, i) => x(i) + "," + y(d.stock)).join(" ")}
          />
        </svg>
      </figure>
      <details>
        <summary>日別明細を表示</summary>
        <div className="plan-scroll">
          <table aria-label="日別明細">
            <thead>
              <tr>
                {["業務日", "出荷数", "日末在庫数", "返品数", "引当保留件数", "欠品報告件数"].map(
                  (h) => (
                    <th key={h}>{h}</th>
                  ),
                )}
              </tr>
            </thead>
            <tbody>
              {days.map((d) => (
                <tr key={d.day}>
                  <th scope="row">{d.day}</th>
                  {[d.shipped, d.stock, d.returned, d.holds, d.shortages].map((n, i) => (
                    <td key={i}>{n.toLocaleString("ja-JP")}</td>
                  ))}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </details>
    </>
  );
}
