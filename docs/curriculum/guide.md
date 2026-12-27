# 実習ガイド

[保守演習](../requirements/phase-20-maintenance.md)の確認問題（未回答）。同じ高リスク1件でも、識別子や修正情報が変わったらなぜ再評価するのか。

各章は代表課題1件。各課題をIssueに分け、テスト前に予想値を書き、結果との差を説明する。確認問題は本人が回答し、発展は任意。[業務モデル](../business/company.md)・[会計演習](../accounting/policy.md)・[技術台帳](../technologies/register.md)を併読する。

## P0

**再現できる商品照会**（前提はJava・SQLの読解）

以下は代表実習の完了条件。開発基盤全体の進捗は[Phase 0の目標と完了条件](../requirements/phase-0-goal.md)で確認する。

- 業務で学ぶこと　SKUと追跡単位
- 技術　Compose、Next.js、Spring MVC、MyBatis、Flyway
- 実装手順　起動→SQLとJSONを照合→HTMLを確認
- 成果物　商品一覧と疎通スクリプト
- 完了条件　初期5件が一致し再起動しても増えない
- 確認問題　APIのlocalhostはどのプロセスを指すか？
- 発展課題　DB停止時の表示を記録

## P1

**商品を安全に保守する**（前提はP0）。[操作実習](../development/products.md)と[検証記録](../requirements/phase-1-review.md)を参照する。

- 業務で学ぶこと　商品コードの一意性、権限分離
- 技術　OpenAPI、Bean Validation、Keycloak、Spring Security
- 実装手順　項目定義→境界値テスト→登録→認可
- 成果物　CRUD画面、API契約、監査履歴
- 完了条件　重複409、権限不足403、成功時のみ履歴1件
- 確認問題　監査記録が失敗したら登録はどうするか？
- 発展課題　組織別承認と採番を設計

## P1.5

[シナリオ](request-scenarios.md)で申請数と成功履歴数を予測し、[操作実習](../development/requests.md)で伝票番号・操作者・所属を記録する。商品が廃止された時点を変えて結果を比較する。本人の回答と[実装の検証記録](../requirements/phase-1-5-review.md)を分けて残す。

## P2

**入荷から出荷を追う**（前提はPhase 1.5の発注申請と承認）

[Phase 2の目標と完了条件](../requirements/phase-2-goal.md)の数量例を使い、[操作実習](../development/logistics.md)で実行前の予測と操作後の履歴を比較する。

- 業務で学ぶこと　発注残、検収、販売可能数
- 技術　明示SQL、行ロック、トランザクション
- 実装手順　発注→分納→受注→同時引当→出荷
- 成果物　伝票と在庫履歴、競合テスト
- 完了条件　残1個に2件同時要求で成功1件、履歴から残数再現
- 確認問題　引当で実在庫を減らさない理由は何か？
- 発展課題　移送中の紛失を処理

## P2.5

**ピッキング欠品から受注を維持して出荷する**

[Phase 2.5の目標と完了条件](../requirements/phase-2-5-goal.md)の2棚の例で、引当先と調査対象を別々に追う。[検証シナリオ](stock-count-scenarios.md)に沿い、実行前に誤格納・紛失・誤報の各ケースで帳簿数量、実測数、引当可能数を予測し、実測との差を記録する。

## P3

**物流と会計をつなぐ**（前提はP2・P2.5、四則演算）

[手計算と方針](../accounting/posting.md)を確認し、[経理の操作実習](../development/accounting.md)に予測と実測を記録する。

- 業務で学ぶこと　売掛・買掛、原価、貸借、消込
- 技術　イベントID、一意制約、集計SQL
- 実装手順　手書き仕訳→自動化→元帳→決済→試算
- 成果物　仕訳帳・補助元帳・BS・PL・CF
- 完了条件　会計演習の残高に一致、再送しても二重計上ゼロ
- 確認問題　利益と営業CFの差はどこから生じるか？
- 発展課題　返品訂正と個別法を比較

## P4

**締めを再開可能にする**（前提はP3）

[予測欄](closing.md)と[集計・照合の設計](../specifications/closing.md)で、業務日単位の処理結果を比較する。

- 業務で学ぶこと　期間確定、未消込、決算整理
- 技術　Spring Batch、CSV、ローカルファイル
- 実装手順　対象日固定→日次集計→故障注入→再開→月締め
- 成果物　ジョブ定義、照合表、再開手順
- 完了条件　中断後と一括実行の合計が一致、締済月の更新拒否
- 確認問題　チェックポイントはどこに置くか？
- 発展課題　減価償却・税・年次繰越

## P5

**遅延と重複を扱う**（前提はP2、P4の集計）

[本人の予測欄](shipment-stream.md)と[出荷速報の比較実験](../../experiments/shipments/README.md)で、通知の件数と出荷の件数を比較する。

- 業務で学ぶこと　出荷速報と確定値
- 技術　Kafka、Outbox、Beam、Flink
- 実装手順　同じ出荷をファイルとイベントで投入→遅延・重複→再集計
- 成果物　比較パイプラインと再処理記録
- 完了条件　順不同・再送後も日次確定数と一致
- 確認問題　遅着分をいつ確定するか？
- 発展課題　S3互換保存とNestJS集約の費用を比較

## P6

**補充を判断する**（前提はP2・P3、P5は任意）

[本人の予測欄](replenishment.md) → [操作と比較](../development/replenishment.md) → [計算根拠](../specifications/replenishment.md)。

- 業務で学ぶこと　欠品、回転率、粗利、安全在庫
- 技術　時系列集計、移動平均、可視化
- 実装手順　履歴を時点分割→予測→発注点計算→実績比較
- 成果物　SKU別補充提案とKPI画面
- 完了条件　未来データ混入ゼロ、手計算の発注点と一致
- 確認問題　出荷ゼロと需要ゼロは同じか？
- 発展課題　ABC別のサービス水準とS&OP

## P7

**再配備を練習する**（前提はP0、Linux基礎）

[目標](../requirements/phase-7-goal.md) → [本人の予測](redeployment.md) → [Composeとkindの実測](../../experiments/redeploy/README.md)

- 業務で学ぶこと　倉庫稼働中の停止影響
- 技術　Linux VM、Bash、Kubernetes。Podmanは比較課題
- 実装手順　Linux VM→ローカルクラスタ→死活監視→再起動
- 成果物　手順書とマニフェスト
- 完了条件　再配備後も5商品を参照可能
- 確認問題　readinessとlivenessをどう分けるか？
- 発展課題　RHEL系・MIRACLE LINUXとOpenShiftの権限差を検証

## P8

**変更を安全に届ける**（前提はP7、P0のCI）

[目標](../requirements/phase-8-goal.md) → [本人の予測欄](delivery.md) → [配備と復元](../../experiments/delivery/README.md) → [実測](../requirements/phase-8-review.md)

- 業務で学ぶこと　リリース判定と復旧
- 技術　Git、Trivy、kindで実測。[Harbor、Argo CD、代替CI](../operations/delivery-tools.md)は比較課題
- 実装手順　検証→イメージ作成・検査→ローカル配備→旧版復元
- 成果物　パイプラインと復旧記録
- 完了条件　失敗版の配備を止め、旧版で疎通成功
- 確認問題　DB変更を伴う場合に何が戻せないか？
- 発展課題　GitLab CI/CD、Jenkins、Concourseで同一ジョブを比較

## P9

[出荷実績の計測・復元と予測欄](../../experiments/performance/README.md)

**性能と耐障害性を測る**（前提はP2以上、P4推奨）

- 業務で学ぶこと　締め時間と処理能力
- 技術　EXPLAIN ANALYZE、JVM、負荷試験
- 実装手順　件数を増やす→基準測定→索引変更→再測定→復旧
- 成果物　実行計画、資源使用量、復元結果
- 完了条件　同一結果で変更前後の時間・CPU・メモリを記録
- 確認問題　選択率で索引の効果が変わる理由は何か？
- 発展課題　Oracle・SQL Server、JPA、Gradleで一要因ずつ比較

## P10

[物流の実績照会を切り出す判断](../adr/0022-shipment-totals.md)と[検証結果](../requirements/phase-9-10-review.md)

**境界を見直す**（前提はP9の測定と業務要件）

- 業務で学ぶこと　製造・固定資産・人事の責任分界
- 技術　リファクタリング、必要時のみSaga
- 実装手順　課題選定→ADR→小規模実装→回帰検証
- 成果物　拡張モジュールと教材改訂
- 完了条件　既存シナリオが通り、採否を数値と要件で説明
- 確認問題　独立配備の便益は障害対応コストを上回るか？
- 発展課題　製造原価を会計へ連携

## P11〜15

[国内取引の実習](domestic-cycle.md)で営業日、分納、取引先別請求、返金、年次繰越を順に扱う。[仕様と入力例](../specifications/domestic-cycle.md) → [操作](../development/domestic-cycle.md) → [テスト記録](../requirements/phase-11-15-review.md)。

## P17〜20

[運用・海外調達・製造原価の予測欄](production.md)を開き、[入力例](../specifications/production.md)を使って数量と円の動きを記録する。[検証記録](../requirements/phase-17-20-review.md)と照合する。

## P16

[復旧時の予測欄](recovery.md)で、退避時点と最新の支払後の残高を分けて考える。[別サーバーへの復元](../../experiments/recovery/README.md)で差異を検出し、[時間と再開条件](../requirements/phase-16-goal.md)を照合する。
