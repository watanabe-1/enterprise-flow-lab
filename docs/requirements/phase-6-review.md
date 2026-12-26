# Phase 6 移行レビュー

**Phase 7「再配備を練習する」の実習を開始できる。** [目標](phase-6-goal.md)の手計算と実測が一致し、後日の取引を加えても基準日の補充提案は変化しなかった。検証したのは架空取引による計算と時点分離であり、実需の予測精度は未評価。

2026年12月26日、[前段の確認](phase-5-review.md)と[実装PR #77](https://github.com/watanabe-1/enterprise-flow-lab/pull/77)、[統合コミット](https://github.com/watanabe-1/enterprise-flow-lab/commit/4d9646071112623fc55e7203167918baa68c2b29)、[必須CI](https://github.com/watanabe-1/enterprise-flow-lab/actions/runs/51893240975)を照合した。[移行判定 #76](https://github.com/watanabe-1/enterprise-flow-lab/issues/76)で追跡する。

## 本人の決定と実装上の判断

本人は日本時間で終了した28暦日の確定出荷を倉庫・SKU別に使用することを選択。返品、引当保留、欠品報告は分けて観察する。納入7日、安全在庫3日分、見直し間隔7日を初期値とし、未入荷を含む判断数量が発注点以下なら次の見直し分まで提案する。購買と管理者は提案を参照し、経理が粗利を確認する。自動発注は行わない。

AIが[時点復元と評価の分離](../adr/0019-planning-cutoff.md)、[端数・例外の仕様](../specifications/replenishment.md)、手計算、実装、試験、差分レビューと教材更新を担当。日ごとの出荷数はPhase 5の速報経路を経由せず、物流の確定実績から求める。未入荷発注残は全数が届く仮定で、納期の確認を促す。既存の承認権限を変更していない。

## 条件別の判定

|課題|証拠|
|---|---|
|[#72 判断基準](https://github.com/watanabe-1/enterprise-flow-lab/issues/72)|[4月の例](../../backend/src/test/resources/planning.sql)で東湾DCの期間出荷56個、平均日末在庫40個、期間回転率1.40回。日平均2個、納入期間14個、安全在庫6個、発注点20個。利用可能12個＋未入荷8個＝20個の境界で目標34個まで14個を提案|
|[#73 履歴の復元](https://github.com/watanabe-1/enterprise-flow-lab/issues/73)|[実DB試験](../../backend/src/test/java/lab/flow/planning/PlanningHistoryTest.java)で業務日と実績時刻の片方だけが未来の行をそれぞれ投入。後日入荷・現在庫の変更・廃止も加え、過去の集計全体が一致。2月28日23時59分と翌日0時を分離。翌日出荷4個と返品1個は28日の集計に影響なし|
|#73 例外|凍結した12個は基準日には利用不可、解除日には12個が利用可能。引当保留と欠品報告を各1件検出。同一SKUの西丘DCの発注残3個を東湾DCから分離。平均在庫ゼロでは回転率を算出せず、出荷ゼロの提案は0|
|[#74 算出と比較](https://github.com/watanabe-1/enterprise-flow-lab/issues/74)|[実HTTP試験](../../backend/src/test/java/lab/flow/planning/PlanningTest.java)で4月29日の出荷10個を追加。4月28日までの入力・提案が全項目一致。次の7日間の予測14個に対する差は−14個から−4個に変化。評価期間未終了は未評価。履歴不足と廃止は提案対象外。[丸め試験](../../backend/src/test/java/lab/flow/planning/MovingAverageTest.java)で計算途中の丸めを防止|
|#74 権限|未認証401、倉庫と営業403。日数範囲外・小数・不正日・当日指定400。購買と管理者には粗利項目を返さず、経理には補充提案を返さない|
|[#75 担当別画面](https://github.com/watanabe-1/enterprise-flow-lab/issues/75)|[Chromium](../../frontend/tests/planning.spec.ts)で28日分の明細とグラフ、納期確認、条件変更後の再読込を確認。納入6日で発注点18個、提案0個。2月の6個出荷例は納入14日で発注点4個・提案2個、経理の粗利3,000円。数量演習は対象仕訳なし|
|#75 既存取引の保護|[月締め後の検査](../../scripts/closing.mjs)で商品、在庫、物流伝票・実績、Outbox、仕訳、消込、締済日、日別と科目別の集計、承認、購買申請の計12表が照会前後で一致|

## 回帰検査・残課題

ローカルで `node scripts/verify.mjs` の全工程を実行。秘密情報検査、文書リンク、契約、CI構文、型検査、GitとBunの単体試験、PostgreSQL・HTTP・Chromiumの結合試験、月締めと出荷速報を確認した。Mavenの通常試験は64件中62件成功、2件は専用の実行条件付き。速報用のデータ準備は別途結合試験で実行し、Phase 4の別JVM強制停止試験は今回再実行していない。補充の7件が成功し、JaCoCoで対象133行を実行。通常環境も更新前後で業務19表の一致を確認した。実装PRの初回はMaven依存取得のHTTP 429で停止し、同じコミットで再実行した。

TrivyのOS検査ではHIGH 36件（DB 3、バックエンド21、フロントエンド11、認証1）、CRITICAL 1件（フロントエンドのzlib1g、CVE-2023-45853、修正版表示なし）。ブローカーは両区分0件。[前回の検査](phase-5-review.md#リスクと復旧)と同じ件数。外部配布は保留し、次の月次更新時とイメージ変更時にMavenイメージのpasswd更新候補、minizipの利用有無、HIGHの未確認の利用経路を再確認する。

- 既存の実績時刻を当時の可視時刻とみなす。業務APIを経由しない時刻の遡及変更や日付をまたぐコミットは再現できない。基準日を変えるたびに履歴を読み直すため、大量データの性能は未計測。
- [操作手順](../development/replenishment.md)に従い、結果に疑義があれば提案の利用を停止する。条件、元伝票、実績時刻と凍結を比較し、取消PRで参照処理を戻す。発注や締済日を巻き戻さない。
- 仕入先別の納期管理、欠品による機会損失の推計、ABC別サービス水準、S&OPは後続。次の[Phase 7](../curriculum/guide.md#p7)は再配備の実習。本人の学習状況は未記録。

## 次の本人課題（未回答）

**出荷ゼロと需要ゼロは同じか。** [実習の予測欄](../curriculum/replenishment.md)に自分の判断と根拠を記録する。前段の遅着分とチェックポイントの問いも未回答で引き継ぐ。
