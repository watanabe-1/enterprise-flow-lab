# Phase 20.6〜26 検証記録

本人が選んだ条件は自社材料の支給、月末仕掛品の繰越、完成検収時の加工費計上。AIが設計・実装・検査と資料更新を担当した。以下は自動検査の記録で、本人の演習は未回答。

## GitHub Actions

各PRで差分を確認し、検査成功と未解決のレビュー指摘がないことを確認してSquashマージした。第三者の承認は受けていない。統合直後のファイルは検査したPRと一致した。

|段階|PR|統合先|PR検査|統合後検査|
|---|---|---|---|---|
|20.6|[#115](https://github.com/watanabe-1/enterprise-flow-lab/pull/115)|[c39b6d3](https://github.com/watanabe-1/enterprise-flow-lab/commit/c39b6d3)|[成功](https://github.com/watanabe-1/enterprise-flow-lab/actions/runs/52115686733)|[成功](https://github.com/watanabe-1/enterprise-flow-lab/actions/runs/52116967751)|
|21|[#116](https://github.com/watanabe-1/enterprise-flow-lab/pull/116)|[763c152](https://github.com/watanabe-1/enterprise-flow-lab/commit/763c152)|[成功](https://github.com/watanabe-1/enterprise-flow-lab/actions/runs/52117094414)|[成功](https://github.com/watanabe-1/enterprise-flow-lab/actions/runs/52117981487)|
|22|[#117](https://github.com/watanabe-1/enterprise-flow-lab/pull/117)|[c8a2901](https://github.com/watanabe-1/enterprise-flow-lab/commit/c8a2901)|[成功](https://github.com/watanabe-1/enterprise-flow-lab/actions/runs/52118036411)|[成功](https://github.com/watanabe-1/enterprise-flow-lab/actions/runs/52118904408)|
|23|[#118](https://github.com/watanabe-1/enterprise-flow-lab/pull/118)|[9ea5535](https://github.com/watanabe-1/enterprise-flow-lab/commit/9ea5535)|[成功](https://github.com/watanabe-1/enterprise-flow-lab/actions/runs/52118955778)|[成功](https://github.com/watanabe-1/enterprise-flow-lab/actions/runs/52119924412)|
|24|[#119](https://github.com/watanabe-1/enterprise-flow-lab/pull/119)|[c6fe828](https://github.com/watanabe-1/enterprise-flow-lab/commit/c6fe828)|[成功](https://github.com/watanabe-1/enterprise-flow-lab/actions/runs/52120085671)|[成功](https://github.com/watanabe-1/enterprise-flow-lab/actions/runs/52120982453)|
|25|[#120](https://github.com/watanabe-1/enterprise-flow-lab/pull/120)|[71914a8](https://github.com/watanabe-1/enterprise-flow-lab/commit/71914a8)|[成功](https://github.com/watanabe-1/enterprise-flow-lab/actions/runs/52121030191)|[成功](https://github.com/watanabe-1/enterprise-flow-lab/actions/runs/52122039546)|
|26|[#121](https://github.com/watanabe-1/enterprise-flow-lab/pull/121)|[f44c306](https://github.com/watanabe-1/enterprise-flow-lab/commit/f44c306)|[成功](https://github.com/watanabe-1/enterprise-flow-lab/actions/runs/52122097280)|[成功](https://github.com/watanabe-1/enterprise-flow-lab/actions/runs/52123367679)|

## 個別検査と実測値

- [総合演習](phase-25-cycle.md)の EnterpriseCycleTest は1件成功。月締め中断後の再開と翌期繰越の再実行を経て、出荷1件、決済3件、仕掛品600円、売掛金600円、預金200円、繰越利益貸方1,400円、連結売上4,000円を確認した。
- [復旧試験](phase-26-recovery.md)の CycleReadbackTest は1件成功。Phase 26の統合後に記録した値を示す。復元先で年度決算・連結・単体帳簿を経理権限で読み取った。

|項目|基準|実測|
|---|---|---|
|連結照会p95（前後各80件）|各1,000 ms以内|復旧前 5.484 ms、復旧後 7.797 ms|
|退避開始から障害注入まで|60秒以内|0.240秒|
|新規接続拒否の検出|10秒以内|0.079秒|
|障害注入から再測定完了まで|300秒以内|14.735秒|
|内容と採番の照合|差異0件|通常表と未決済一覧の計41件、採番14件で差異0件|

## 継続して確認する点

[監査の高判定2件](phase-20-maintenance.md)は認証用JDKと出荷用Beamに同梱されたGuavaに残る。外部配布は保留し、更新通知時または2027年1月4日の早い方で再確認する。切戻しは各段階の仕様に従い、適用済みの移行や履歴を削除しない。連結は全量外販を前提とした架空2社、復旧は更新を止めた専用DBでの試験に限る。
