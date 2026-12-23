# Phase 0 移行レビュー

2026-12-24　**Phase 1の学習・開発に移行可**。[目標と完了条件](phase-0-goal.md)に対して、ローカルの実測とGitHub上の確認を区別する。本人の理解度は実習後に本人が記録する。外部配布・本番利用はこの判定の対象外。

|ID|判定|成果物・確認できたこと|残る確認|
|---|---|---|---|
|P0-01|確認済み|[依存更新](../development/releases.md)、空DBと再起動の照合、Dependabotの初回5ジョブ成功と[不一致の検出](https://github.com/watanabe-1/enterprise-flow-lab/pull/4)|更新PRの採否は個別に判断|
|P0-02|確認済み|[規約](../../CONTRIBUTING.md)、[変更履歴](../../CHANGELOG.md)、保護設定、規約テスト3件。[Issue #6](https://github.com/watanabe-1/enterprise-flow-lab/issues/6) → [PR #7](https://github.com/watanabe-1/enterprise-flow-lab/pull/7) → [CI](https://github.com/watanabe-1/enterprise-flow-lab/actions/runs/51391460626) → [Squash](https://github.com/watanabe-1/enterprise-flow-lab/commit/2fb612f7b920d04a8bbc2f84d668db47a98b6232)|リリースは別途判断|
|P0-03|確認済み|[整形と規約](../development/quality.md)。一時的な未整形JSを拒否。PR #16の411fcd9で既存CSSをローカルとCIが同じ理由で拒否し、d203290の整形で通過|適用済みSQLは自動整形対象外|
|P0-04|確認済み|[検証方法](../development/quality.md)と[判断記録](../adr/0006-quality.md)。空・障害・正常の単体、実DB、Chromium再実行、カバレッジを確認|権限・並行更新はP1以降|
|P0-05|確認済み|[共通検査](../../scripts/verify.mjs)をWindowsとUbuntuで実行。[失敗](https://github.com/watanabe-1/enterprise-flow-lab/actions/runs/51392007602)でBLOCKED、[修正後の成功](https://github.com/watanabe-1/enterprise-flow-lab/actions/runs/51392200883)でCLEAN、[Squash](https://github.com/watanabe-1/enterprise-flow-lab/commit/572df4228d929141ac137965d8ff3a9307751d95)を確認|所要時間の伸びを継続監視|
|P0-06|確認済み|[検査範囲と対応](../../SECURITY.md)、架空の資格情報の検出とOS調査は下記参照|未修正の検出を次回更新時に再評価。配布は対象外|
|P0-07|確認済み|[教材のひな形](../development/writing.md)、[用語集](../business/glossary.md)、[技術管理表](../technologies/register.md)、[操作手順](../development/local.md)、内部リンク検査|外部URLは更新時に確認|
|P0-08|確認済み|[AGENTS.md](../../AGENTS.md)と[PRひな形](../../.github/pull_request_template.md)に沿い、[Issue #8](https://github.com/watanabe-1/enterprise-flow-lab/issues/8)と[PR #16](https://github.com/watanabe-1/enterprise-flow-lab/pull/16)で本人・AI・検証・残事項を分離|M01の業務判断は本人に残す|
|P0-09|確認済み|[検証コマンド](../development/quality.md)をWindowsとLinuxコンテナで実測。[M01〜M06](backlog.md)のGitHub Issue #10〜15の前提、成果物、完了条件、本人の問いを照合|実装はPhase 1|

## 再現記録

- Windowsの一時クローンで既存の開発用DBから分離したComposeを起動。最初の検証は2a1d085で実施。AC-001、HA-001、PC-001、PH-001、SIM-001の5件をSQL、API、HTMLで照合した。停止後に同じボリュームを使って再起動し5件のまま一致した。
- 品質検証のローカル基準は5bf8166で、[PR #16の修正後](https://github.com/watanabe-1/enterprise-flow-lab/pull/16)とツリーが一致することを確認した。Node.js 24.24.0、Bun 1.4.5、Maven 3.9.11、Temurin 21で確認した。Windowsホストのfastはキャッシュ利用時に約8秒、結合とOS検査は計約164秒。別の新規クローンでも空DBでV1を1回適用し、5件の照合とChromiumでの再読込が成功した。再起動後は適用不要となり、5件が一致した。初回の依存取得、Dockerの負荷、検査DB更新で時間は変動する。
- GitHubのverifyは[初回](https://github.com/watanabe-1/enterprise-flow-lab/actions/runs/51381983816)が100秒、検査拡張後が144秒。統合ステップ90秒、OS検査21秒。後者はローカルと同じ件数だった。条件の異なる単発の計測なので性能比較の基準値にはしない。[実行方式の判断](../adr/0007-verification.md)を参照。
- Linux amd64のDev Container構成をCompose CLIで起動した。Maven clean verifyで結合2件、Bunの単体4件、型検査が通った。spring-boot:runとbun run devを同時起動し、コンテナ内のlocalhostから5商品を照合した。VS CodeのGUI操作は検証範囲外。
- Playwrightの初回はNext.jsの読み上げ用通知までエラーとして拾った。商品領域に検査対象を限定し、Chromiumで2回連続成功。JaCoCoの行数は商品レコード1/1、Controller 4/4、起動クラス1/3。Bunの計測範囲はpage.tsxの関数・行各100%。全ソースの網羅率とは異なる。
- actions用4種の静的検査に合格。pinactとzizmorはオフラインで、zizmorの表示には抑制1件を含む。壊れた相対リンクを一時的に追加すると検査が失敗し、除去すると通った。

## セキュリティ検査の評価

- Gitleaks 8.30.1は一時的な架空文字列で終了コード42、その後のインデックス検査で検出なし。Bun 1.4.5で監査した78パッケージに高以上の指摘なし。GitHubのSecret ScanningとPush Protectionは有効。通常の更新PRと別のDependabot Security Updatesは調査時点で無効。
- Trivy 0.77.0の2026-12-23更新DBで、実行イメージのOSパッケージを2回検査した。数値はパッケージごとの指摘数で、重複を除いたCVE数ではない。

|対象|HIGH|CRITICAL|判断と再確認|
|---|---:|---:|---|
|PostgreSQL 17.12 Alpine|3|0|BusyBox関連3件。修正候補1.38.0-r12を含む17系イメージを次回比較する|
|Maven 3.9.11 Temurin 21 Ubuntu|21|0|apt、GnuPG、OpenSSL、glibc等。JDK 21を維持して修正パッケージを含むタグを確認する|
|Node.js 24.24.0 Debian 12|11|1|検査時点で修正版の表示なし。Debianの告知と次のイメージ更新で再評価する|

CRITICALはCVE-2023-45853。[Debianの追跡票](https://security-tracker.debian.org/tracker/CVE-2023-45853)はbookwormのzlibで対象のMiniZipをビルドしていないと説明している。コンテナのzlib1g 1:1.2.13.dfsg-1+deb12u1の配布ファイル一覧と/usr配下にMiniZipのファイルを確認できなかった。このパッケージ経由の影響は低いと評価し、検出自体は抑制しない。全ライブラリの安全性を示す結果ではない。

HIGHの個別到達性は未確定。ループバック・架空データ・ローカル学習に限定し、配布は保留する。月次の最初の更新レビューと配布判断前に修正状況を見直し、同じ3サービスで再検査する。

## 移行の判断

9領域の証拠を確認した。[引き継ぎIssue #9](https://github.com/watanabe-1/enterprise-flow-lab/issues/9)で最終の文書レビューとマージを追跡する。移行時の本人課題は[M01](https://github.com/watanabe-1/enterprise-flow-lab/issues/10)の境界値表と出荷済み商品のコード変更可否の説明。既存の依存更新は[運用手順](../development/releases.md)に沿って別途判断する。
