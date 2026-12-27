# ロードマップ

## AIとの分担

2026年12月27日、分納後の予定日当日と翌日の遅延表示を含む[統合ブランチの検証結果](docs/technologies/register.md#2026-12-27-予定日の遅延表示)を確認した。

標準の検証先は[GitHub Actions](docs/development/quality.md#クラウドでの検証)。Codexで編集とレビューを行い、重い検証はGitHubのランナーで実行する。Codex Cloudへの実装移管は保留する。

[業務別の変更ガイド](docs/modules/README.md)から調査し、[独立した作業ツリーとレビュー手順](docs/development/agent-review.md)で検証する。[営業日の追加ケース](docs/requirements/business-date-cases.md)は既存の演習条件と本人の判断を分ける。登録期間末の予定表示を[分担開発と相互レビュー](docs/development/agent-review.md#営業日の表示を分担した例)で検証した。

## Phase 20.1〜20.6 セキュリティ保守

[棚卸し、更新、監査の自動化、権限分離、回帰検査](docs/requirements/phase-20-maintenance.md)。次回の例外再判定は2027年1月4日まで。

## Phase 17〜20 運用改善と海外調達・生産原価

[演習条件](docs/adr/0025-production.md) → [仕様と操作例](docs/specifications/production.md) → [本人の実習欄](docs/curriculum/production.md) → [検証記録](docs/requirements/phase-17-20-review.md)。本人の学習状況は未記録。

|段階|業務の変化|到達条件|
|---|---|---|
|17 運用|検証準備を並行化し、稼働状態と検出増加を確認|異常停止と重大検出を見逃さず、5イメージの検査を維持|
|18 海外調達|入荷前にUSD単価を固定し、検収ごとに外貨決済|為替差益・差損、買掛残、実際の預金増減が一致|
|19 生産|部品表、指図、着手、全数完成|未引当材料を消費し、完成品を同じ棚で受入。再送時は一度だけ反映|
|20 原価|材料費・加工労務費・間接費を製品に振替|実際原価と標準との差異を確認し、月締め照合の差異0件|

## Phase 20.6〜26 調達から決算・復旧まで

Phase 26まで実装し、各段階で統合後の検査に成功した。[検証記録と復旧の実測値](docs/requirements/phase-26-review.md)を参照。本人の実習記録は別に扱う。

|段階|対象|次へ進む条件|
|---|---|---|
|20.6 [依存保守](docs/requirements/phase-20-maintenance.md#206-出荷実験の依存更新)|更新候補6件と例外2件を再判定|圧縮方式を変えた出荷再送で反映1回、監査の例外拡大なし|
|21 [外注加工・仕掛品](docs/adr/0027-subcontract.md)|[材料支給、月越し、完成検収](docs/specifications/production.md#外注加工を月越しで検収する)|支給済みの材料を二重に払い出さず、月末仕掛残と翌月の製品原価を照合できる|
|22 [固定資産](docs/specifications/fixed-assets.md)|取得、使用開始、月次償却|台帳の取得額から累計償却額を引いた残高が元帳と一致し、再実行で増減しない|
|23 [予実管理](docs/specifications/budgets.md)|月別・科目別の予算と実績|確定予算を保存し、差額から元の仕訳へ戻れる|
|24 [複数法人・連結](docs/specifications/consolidation.md)|架空2社の残高と内部取引|相手先との不一致を検出し、内部取引の消去後も各社の元帳が不変|
|25 [総合演習](docs/requirements/phase-25-cycle.md)|調達、加工、販売、回収、決算|伝票・在庫・仕掛・債権債務・決算残高の差異0件。中断と再送も同じ結果|
|26 [性能・復旧・監視](docs/requirements/phase-26-recovery.md)|同じ取引を隔離環境で負荷測定し、障害を検出して復旧|照会p95が1秒以内、検出10秒以内、復旧300秒以内、明細差異0件|

## Phase 11〜16 国内法人取引と災害復旧

[Phase 11〜15の検証記録](docs/requirements/phase-11-15-review.md)に続き、[Phase 16](docs/requirements/phase-16-goal.md)で架空取引を別DBサーバーに復元する。納期を決めた根拠、請求額と入出金の差、期末残高を伝票から説明し、障害後も同じ数字を再現することが目標。

11〜15は[国内法人取引の演習条件](docs/adr/0023-domestic-cycle.md)、16は[復旧判定の条件](docs/adr/0024-recovery.md)で実装した。本人の[国内取引](docs/curriculum/domestic-cycle.md)と[復旧演習](docs/curriculum/recovery.md)の回答は未記録。

|順序|業務課題と成果物|次に進める条件|
|---|---|---|
|11 営業日|入荷予定・検収・出荷確定の基準時刻を定義し、架空の営業日カレンダーと境界値表を作る|休日、月末の日跨ぎ、翌日再送について、同じ伝票の判定を再現できる。暦の欠落と休業日を区別し、在庫・仕訳の更新は0件|
|12 納期と遅延|発注から入荷、受注から出荷までの予定日・実績日・変更理由を伝票ごとに照会する|連休を挟む発注10個のうち6個を期日内、4個を期日後に受け入れ、期日時点の未入荷4個と完納後の残0個を再現できる。予定変更で過去の実績は変わらない|
|13 請求と支払予定|得意先別に出荷と返品をまとめ、仕入先別に検収と支払予定を照合する。明細から元伝票に戻れるようにする|請求書の再発行で売上・仕訳の追加0件。9,000円の請求に6,000円を入金すると未消込は3,000円。仕入10,000円に7,000円を支払った後の買掛残も元帳と一致|
|14 返品と返金|入金前後の返品を分け、返金債務の発生から返金完了までを追跡する|独立した例で9,000円を全額入金後、1,500円分を返品。返金債務が1,500円から返金後0円になり、再送・同時要求でも預金減少は1回。返品数量は重ねて戻さない|
|15 期末と翌期繰越|国内円建ての簡易決算として、12か月の試算表、期末残高、翌期首の明細を照合する|売掛・買掛・商品・預金の期末と翌期首の差額が各0円。繰越の中断再開と一括実行が一致し、翌期の訂正で締済月が変わらない|
|16 [復旧と総合演習](experiments/recovery/README.md)|通常環境から隔離した別のDBサーバーへ復元し、再認証・期末照合・支払再送を行う|退避時点の伝票・在庫・仕訳・未決済明細の差異0件。退避間隔60秒以内、復旧300秒以内、再送後の未復元・重複0件。[検証記録](docs/requirements/phase-16-review.md)|

**順序の理由**　納期と決済期日は同じ暦を使うとは限らない。まず予定と確定の扱いを分け、次に[既存の消込・返品](docs/accounting/posting.md)を請求明細と結び付ける。未決済額を説明できてから期をまたぐ。[Phase 9の復元](docs/requirements/phase-9-10-review.md)は同じサーバー内の合成履歴が対象だったため、最後は別サーバーで業務再開まで確かめる。

### 営業日から分納までの実習順

|順序・前提|Issueの範囲|成果物と検査|
|---|---|---|
|1・既存の #27|入荷予定、検収日、出荷確定日の意味と、日本時間の基準時刻を決める。入出庫や仕訳は確定しない|金曜の締切直前・ちょうど・直後、連休、月末23時59分と翌月0時、応答喪失後の再送の入力例を用意。本人の判断、期待日、再現結果を別欄に記録する|
|2・#27の仕様合意後|営業日を参照する最小機能を作る。倉庫と取引先のどちらの暦を使うか、暦未登録時の扱いを記録する|休日と未登録を別ケースで検査。暦の改訂前に確定した伝票の判定を再現し、閲覧者による変更を拒否する|
|3・Phase 11の検証後|Phase 12の最初の対象を発注1件の分納に絞る。出荷側は次のIssueに分ける|予定変更前後、初回入荷、残数入荷、再送の順に操作し、[既存の物流履歴](docs/specifications/logistics.md)と期日別の残数を照合する|

**本人が最初に考える問い**　月末の締切後に検収し、翌営業日に同じ依頼を再送したとき、どの日付を保存するか。締済月に誤りが見つかった場合の訂正日はどう決めるか。

### 採用した演習条件と次の判断

- **11〜12**　倉庫共通の架空暦を採用し、日本時間17時で受付を区切る。既存の[補充判断](docs/adr/0019-planning-cutoff.md)の日数や[月締め](docs/adr/0017-daily-job.md)の対象日を一律に変更しない。
- **13〜14**　[会社設定](docs/business/company.md)に沿い月末締め翌月末決済、休日は翌営業日とする。返金は経理による全額実行とする。実際の銀行送金は対象外。
- **15〜16**　暦年決算とし損益は繰越利益に集約する。復元直後に退避後の支払1件だけが欠ける例を扱う。税・外貨・法定申告とホスト全損は別課題。

### 並行して続ける検証

- **毎月とイメージ変更時**　[前回のOS検出](docs/requirements/phase-9-10-review.md#共通検査と判定)について修正版と利用経路を確認し、[セキュリティ方針](SECURITY.md)に従う。重大な問題の影響が未確定の間は外部配布を保留する。
- **索引採用前**　[測定手順](experiments/performance/README.md)を使い、1日・7日・90日で倉庫数とSKU数を変え、照会と書込みの両方を測る。結果の一致と追加コストを記録して採否を決める。
- **各Phaseの終了時**　正常・例外・再送の結果を記録し、[共通検査](docs/development/quality.md)と差分レビューを実施する。仕様・教材・技術台帳を同期し、未解決点の移管先と戻し方を残す。本人の学習記録は本人の申告で更新する。

海外調達と製造原価を先行し、固定資産は次の候補とする。独立配備は[ADR 0022](docs/adr/0022-shipment-totals.md)の再検討条件が成立した時点で判断する。

## Phase 0〜10の検証記録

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

主経路は0→1→1.5→2→2.5→3→4→5。6は3から、7→8は0から並行可。9は2以降に小規模測定から始め、10で業務境界を見直した。[Phase 1の演習課題](docs/requirements/backlog.md)も参照できる。

## 未確定事項

- 国内円建ての[認識・端数・訂正方針](docs/accounting/posting.md)を決定。[月締めの手順](docs/development/closing.md)を定義。仕入のUSD決済はPhase 18。税、期末換算、他通貨は未決。
- イメージ配布前に第三者表示を確認する。クラウド費用や外部デプロイは別途承認を得る。
