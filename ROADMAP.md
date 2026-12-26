# ロードマップ

[Phase 0](docs/requirements/phase-0-review.md)と[Phase 1](docs/requirements/phase-1-review.md)の実装を検証済み。[Phase 1.5の移行レビュー](docs/requirements/phase-1-5-review.md)で[採番](https://github.com/watanabe-1/enterprise-flow-lab/issues/22)、[承認](https://github.com/watanabe-1/enterprise-flow-lab/issues/23)、[伝票履歴](https://github.com/watanabe-1/enterprise-flow-lab/issues/24)を検証済み。[Phase 2の実習](docs/development/logistics.md)では取引先、棚番、分納から同時引当・返品までを追う。[Phase 2の移行レビュー](docs/requirements/phase-2-review.md)でPhase 3の実習開始可と判定した。追加した[Phase 2.5の移行レビュー](docs/requirements/phase-2-5-review.md)でも誤格納・紛失の数量差と受注継続を確認した。[Phase 3の移行レビュー](docs/requirements/phase-3-review.md)で試算表と決済を照合し、Phase 4の実習開始可と判定した。[Phase 4の移行レビュー](docs/requirements/phase-4-review.md)で中断再開と月末残高を照合し、Phase 5の実習開始可と判定した。[Phase 5の移行レビュー](docs/requirements/phase-5-review.md)で出荷速報の再集計を確認し、Phase 6の実習開始可と判定した。[Phase 6の移行レビュー](docs/requirements/phase-6-review.md)で発注点と実績比較を確認し、Phase 7の実習開始可と判定した。[Phase 7の移行レビュー](docs/requirements/phase-7-review.md)で再配備と障害復旧を確認し、Phase 8の実習開始可と判定した。[Phase 8の移行レビュー](docs/requirements/phase-8-review.md)で失敗版の停止と旧版への復元を確認し、Phase 9の実習開始可と判定した。[Phase 9・10の検証記録](docs/requirements/phase-9-10-review.md)で出荷集計の性能、復元後の全行一致、物流照会の分離後の回帰を確認した。学習完了は本人が実習後に記録する。

|Phase|代表実習|出口条件|
|---|---|---|
|0|[再現できる商品照会](docs/curriculum/guide.md#p0)|新規環境から商品照会を再現し、変更をローカルとCIで検証できる。[移行レビュー](docs/requirements/phase-0-goal.md#phase-1への移行レビュー)で判定する|
|1|[商品を安全に保守する](docs/curriculum/guide.md#p1)|重複409、権限不足403、成功時のみ履歴1件。[Phase 1の目標と完了条件](docs/requirements/phase-1-goal.md)に沿って移行を判定する|
|1.5|[共通業務基盤・マスタ整備](docs/requirements/phase-1-5-goal.md)|同一申請の保存1件、本人承認の拒否、成功時のみ履歴1件。廃止後の参照条件を確定する|
|2|[入荷から出荷を追う](docs/curriculum/guide.md#p2)|[Phase 2の目標と完了条件](docs/requirements/phase-2-goal.md)に沿い、残1個に2件同時要求で成功1件、履歴から残数再現|
|2.5|[欠品から再引当・棚卸へ](docs/curriculum/guide.md#p25)|[Phase 2.5の目標と完了条件](docs/requirements/phase-2-5-goal.md)に沿い、受注を維持し、誤格納と紛失による数量変化を区別できる|
|3|[物流と会計をつなぐ](docs/curriculum/guide.md#p3)|[Phase 3の目標](docs/requirements/phase-3-goal.md)に沿い、会計演習の残高に一致、再送しても二重計上ゼロ|
|4|[締めを再開可能にする](docs/curriculum/guide.md#p4)|[Phase 4の目標](docs/requirements/phase-4-goal.md)に沿い、中断後と一括実行の合計が一致、締済月の更新拒否|
|5|[遅延と重複を扱う](docs/curriculum/guide.md#p5)|[Phase 5の目標](docs/requirements/phase-5-goal.md)に沿い、[比較実験](experiments/shipments/README.md)で順不同・再送後も日次確定数と一致|
|6|[補充を判断する](docs/curriculum/guide.md#p6)|[Phase 6の目標](docs/requirements/phase-6-goal.md)と[実習](docs/development/replenishment.md)で未来データ混入ゼロ、手計算の発注点と一致|
|7|[再配備を練習する](docs/curriculum/guide.md#p7)|[Phase 7の目標](docs/requirements/phase-7-goal.md)に従い再配備後も5商品を参照可能。[検証状況](docs/requirements/phase-7-review.md)|
|8|[変更を安全に届ける](docs/curriculum/guide.md#p8)|[Phase 8の目標](docs/requirements/phase-8-goal.md)に従い失敗版の配備を止め、旧版で疎通成功。[検証状況](docs/requirements/phase-8-review.md)|
|9|[性能と耐障害性を測る](docs/curriculum/guide.md#p9)|[出荷実績の測定と復元](experiments/performance/README.md)で同一結果、時間・CPU・メモリを記録|
|10|[境界を見直す](docs/curriculum/guide.md#p10)|[物流照会の境界](docs/adr/0022-shipment-totals.md)を見直し、既存シナリオと[採否の根拠](docs/requirements/phase-9-10-review.md)を確認|

主経路は0→1→1.5→2→2.5→3→4→5。Phase 2の移行判定後に、会計連携の前に[棚卸と物流の例外処理](docs/development/stock-counts.md)を学ぶ段階を追加した。6は3から、7→8は0から並行可。9は2以降に小規模測定から始める。10で継続判断。[次のIssue候補](docs/requirements/backlog.md)を参照。

## 未確定事項

- 国内円建ての[認識・端数・訂正方針](docs/accounting/posting.md)を決定。[月締めの手順](docs/development/closing.md)を定義。税・外貨の導入時期は未決。
- イメージ配布前に第三者表示を確認する。クラウド費用や外部デプロイは別途承認を得る。
