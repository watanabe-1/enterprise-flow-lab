import http from "k6/http";
import { check } from "k6";

export const options = {
  vus: 2,
  iterations: 40,
  thresholds: {
    checks: ["rate==1"],
    http_req_failed: ["rate==0"],
    iterations: ["count==40"],
  },
};

export default function () {
  const result = http.get("http://127.0.0.1:9090/", { timeout: "5s" });
  check(result, { totals: (r) => r.status === 200 && r.body === __ENV.EXPECTED });
}

export function handleSummary(data) {
  const m = data.metrics;
  return {
    stdout: JSON.stringify({
      p95: m.http_req_duration.values["p(95)"],
      requests: m.http_reqs.values.count,
      passed: m.checks.values.passes,
    }),
  };
}
