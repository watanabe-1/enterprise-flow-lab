# Enterprise Flow Lab

[Phase 20.1〜20.6 保守状況と利用条件](docs/requirements/phase-20-maintenance.md)

[Phase 21〜26](ROADMAP.md) では外注加工から固定資産・予実・連結までを扱う。[総合演習](docs/requirements/phase-25-cycle.md)の決算後に[別サーバーへの復旧と照会性能](docs/requirements/phase-26-recovery.md)を検証する。

[![CI](https://github.com/watanabe-1/enterprise-flow-lab/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/watanabe-1/enterprise-flow-lab/actions/workflows/ci.yml)

WMSで扱う入荷・出荷を起点に、調達から決済・決算までを自分で実装して学ぶ個人用の基幹業務システム。架空の電子機器商社「青環デバイス商事」で、物・情報・金銭の動きを伝票から追跡できるようにする。Java・PL/SQL・Oracleの実務経験を、SCM、簿記、財務会計、大量データ処理、クラウド運用、AIと協働する開発へ広げる。

**Phase 0〜20 商品管理から海外調達・製造原価まで**。Keycloakでログインし、PostgreSQLの架空商品をMyBatisとSpring MVC経由でNext.jsの日本語画面に表示する。商品登録は管理者に限定する。個人PCでのみ使い、実データは投入しない。

## 起動

Linuxコンテナを実行できるDockerとCompose v2以降、スクリプト用のNode.js 24を用意する。ホストで開発する場合は[手順](docs/development/tool-versions.md)に従い、aquaでNode.jsとBunを揃える。Java・Maven・PostgreSQLのホスト導入は不要。初回は依存の取得に数分かかる。

```sh
# 初回のみ。すでに .env がある場合は省略
node scripts/init.mjs
# Phase 0・1からの移行時にも実行。既存ファイルは保持する
node scripts/auth-init.mjs

docker compose up -d --build --wait --wait-timeout 1200
node scripts/smoke.mjs
```

[商品マスタ](http://127.0.0.1:3000) を開き、[ログイン手順](docs/development/local.md#ログイン)に従う。初期データでは個品管理3件・数量管理2件。起動時にFlyway、JUnit実DBテスト、型検査、Next.jsビルドを実行し、最後のスクリプトでAPIと画面を突合する。停止は `docker compose down`。DBは名前付きボリュームに残る。ローカルの.envと認証ファイルを保管する。

## 読む順番

1. [会社と業務ルール](docs/business/company.md) → [業務連携・ER図](docs/architecture/overview.md) → [取引から試算表まで](docs/accounting/policy.md)
2. [初期の商品照会仕様](docs/specifications/catalog.md) → [商品マスタ設計](docs/specifications/product-design.md) → [権限表](docs/adr/0009-catalog-security.md) → [開発・Dev Containers・障害対応](docs/development/local.md)
3. [ロードマップ](ROADMAP.md) → [Phase 0の目標と完了条件](docs/requirements/phase-0-goal.md) → [実習ガイド](docs/curriculum/guide.md) → [Phase 1の目標と完了条件](docs/requirements/phase-1-goal.md) → [Phase 1の課題 M01](docs/requirements/backlog.md)
4. [設計判断](docs/adr/0001-foundation.md) → [バージョン・ライセンス候補](docs/technologies/selection.md) → [技術管理表](docs/technologies/register.md)
5. [商品マスタの操作実習](docs/development/products.md) → [変更手順](CONTRIBUTING.md) と [AIエージェント向けルール](AGENTS.md)
6. [開発ツールの管理方針](docs/adr/0002-tool-version-management.md) と [Dockerの定期更新方針](docs/adr/0003-container-updates.md)、[Bunの採用方針](docs/adr/0004-bun.md)、[更新手順](docs/development/tool-versions.md)

## 変更の検証

[業務別の変更ガイド](docs/modules/README.md)から仕様、実装、テストをたどれる。商品画面・営業日・補充計算をまとめて確認する場合は `node scripts/verify.mjs unit` を使う。

通常は[GitHub Actionsで検証する](docs/development/quality.md#クラウドでの検証)。PCでDockerを起動せずに、整形・型・単体・実DB・ブラウザ・依存監査の結果を確認できる。上記の起動手順と個別テストはローカルで実習する場合に使う。

[品質基準と個別コマンド](docs/development/quality.md)・[セキュリティ方針](SECURITY.md)・[変更履歴](CHANGELOG.md)・[リリース手順](docs/development/releases.md)

[用語集](docs/business/glossary.md)・[文書とAIレビューのひな形](docs/development/writing.md)・[Phase 0検証記録](docs/requirements/phase-0-review.md)・[Phase 1検証記録と次の課題](docs/requirements/phase-1-review.md)

[申請・再送・別人承認を試す](docs/development/requests.md) → [Phase 1.5の目標と完了条件](docs/requirements/phase-1-5-goal.md)。[移行レビュー](docs/requirements/phase-1-5-review.md)でPhase 2の開始条件と前提マスタを確認できる。

[入出庫の操作手順](docs/development/logistics.md) → [Phase 2の目標と完了条件](docs/requirements/phase-2-goal.md) → [Phase 2の移行レビュー](docs/requirements/phase-2-review.md)。[Goal設定用テキスト](docs/requirements/phase-2-goal.md#codexのgoal設定用)も参照できる。

[欠品報告から再引当・差異承認までの操作手順](docs/development/stock-counts.md)と[Phase 2.5 在庫差異・棚卸・物流例外処理](docs/requirements/phase-2-5-goal.md)。[移行レビュー](docs/requirements/phase-2-5-review.md)で紛失と誤格納の数量差とPhase 3の開始条件を確認できる。

[物流から試算表までの操作](docs/development/accounting.md) → [Phase 3の目標と完了条件](docs/requirements/phase-3-goal.md) → [計上方針](docs/accounting/posting.md) → [Phase 3移行レビュー](docs/requirements/phase-3-review.md)。

[Phase 4の目標](docs/requirements/phase-4-goal.md) → [月締めの操作と障害対応](docs/development/closing.md) → [日次集計の検証シナリオ](docs/curriculum/closing.md) → [Phase 4移行レビュー](docs/requirements/phase-4-review.md)。

[Phase 5の目標](docs/requirements/phase-5-goal.md) → [出荷速報の予測欄](docs/curriculum/shipment-stream.md) → [KafkaとBeam・Flinkの比較実験](experiments/shipments/README.md) → [Phase 5移行レビュー](docs/requirements/phase-5-review.md)。

[Phase 6の目標](docs/requirements/phase-6-goal.md) → [本人の予測欄](docs/curriculum/replenishment.md) → [補充判断とKPIの操作](docs/development/replenishment.md) → [Phase 6移行レビュー](docs/requirements/phase-6-review.md)。

[Phase 7の目標](docs/requirements/phase-7-goal.md) → [再配備の予測欄](docs/curriculum/redeployment.md) → [Composeとkindでの再配備](experiments/redeploy/README.md) → [Phase 7移行レビュー](docs/requirements/phase-7-review.md)。

[Phase 8の目標](docs/requirements/phase-8-goal.md) → [本人の予測欄](docs/curriculum/delivery.md) → [配備候補の検査と旧版復元](experiments/delivery/README.md) → [移行レビュー](docs/requirements/phase-8-review.md)。

[Phase 9・10の目標](docs/requirements/phase-9-10-goal.md) → [出荷実績の測定と復元](experiments/performance/README.md) → [物流と企画の境界](docs/adr/0022-shipment-totals.md) → [検証記録](docs/requirements/phase-9-10-review.md)。

[Phase 11〜15の受入設計](docs/specifications/domestic-cycle.md) → [本人の予測欄](docs/curriculum/domestic-cycle.md) → [予定日から翌期首までの操作](docs/development/domestic-cycle.md) → [検証記録](docs/requirements/phase-11-15-review.md)。

[Phase 16の目標](docs/requirements/phase-16-goal.md) → [復旧前の予想](docs/curriculum/recovery.md) → [別サーバーへの復元と再開判定](experiments/recovery/README.md) → [検証記録](docs/requirements/phase-16-review.md)。

[Phase 17〜20 運用改善・輸入・生産原価](docs/specifications/production.md) → [実習欄](docs/curriculum/production.md) → [検証と戻し方](docs/requirements/phase-17-20-review.md)。

## リポジトリ

|場所|内容|
|---|---|
|frontend/app|Next.js App Router、表示とAPI取得|
|backend/src/main|Java業務モジュール、設定、Flyway SQL|
|backend/src/test|実HTTP・PostgreSQL結合テスト|
|compose.yaml、.devcontainer|通常起動と開発用ワークスペース|
|scripts、.github/workflows|ローカル初期化、疎通確認、GitHub Actions|
|experiments/shipments|ローカルの出荷速報と確定値の比較|
|docs|業務、要件、仕様、設計判断、会計演習、技術と学習記録|

バッチ、BFF、データパイプライン、インフラ、検証SQL、横断テスト、ベンチマーク、その他の比較実験の独立ディレクトリは最初の成果物と一緒に追加する。

## ライセンス

コードと自作教材には[MIT License](LICENSE)を適用する。第三者のソフトウェアは各ライセンスに従う。
