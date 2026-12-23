# Phase 0 移行レビュー

2026-12-24　**移行保留**。[目標と完了条件](phase-0-goal.md)に対して、ローカルの実測とGitHub上の確認を区別する。本人の理解度は実習後に本人が記録する。

|ID|判定|成果物・確認できたこと|残る確認|
|---|---|---|---|
|P0-01|確認済み|[依存更新](../development/releases.md)、空DBと再起動の照合、Dependabotの初回5ジョブ成功と[不一致の検出](https://github.com/watanabe-1/enterprise-flow-lab/pull/4)|更新PRの採否は個別に判断|
|P0-02|未確認|[規約](../../CONTRIBUTING.md)、[変更履歴](../../CHANGELOG.md)、保護設定、規約テスト3件|IssueからPRとSquash後の履歴までの追跡|
|P0-03|未確認|[整形と規約](../development/quality.md)。一時的な未整形JSで拒否、整形後の再検査は成功|PR上で同じ原因による失敗と修正を確認|
|P0-04|確認済み|[検証方法](../development/quality.md)と[判断記録](../adr/0006-quality.md)。空・障害・正常の単体、実DB、Chromium再実行、カバレッジを確認|権限・並行更新はP1以降|
|P0-05|未確認|[共通検査](../../scripts/verify.mjs)をWindowsで実行。[初回CI](https://github.com/watanabe-1/enterprise-flow-lab/actions/runs/51381983816)は変更前の証拠|拡張後のverifyの失敗・成功、マージ可否の変化|
|P0-06|確認済み|[検査範囲と対応](../../SECURITY.md)、架空の資格情報の検出とOS調査は下記参照|未修正の検出を次回更新時に再評価。配布は対象外|
|P0-07|確認済み|[教材のひな形](../development/writing.md)、[用語集](../business/glossary.md)、[技術管理表](../technologies/register.md)、[操作手順](../development/local.md)、内部リンク検査|公開前に最終リンクを確認|
|P0-08|未確認|[AGENTS.md](../../AGENTS.md)と[PRひな形](../../.github/pull_request_template.md)に本人・AI・検証・残事項を分けて記載|実際のIssueとPRで記録|
|P0-09|確認済み|[検証コマンド](../development/quality.md)をWindowsとLinuxコンテナで実測。[M01〜M06](backlog.md)のGitHub Issue #10〜15の前提、成果物、完了条件、本人の問いを照合|実装はPhase 1|

## 再現記録

- Windowsの一時クローンで既存の開発用DBから分離したComposeを起動。最初の検証は2a1d085で実施。AC-001、HA-001、PC-001、PH-001、SIM-001の5件をSQL、API、HTMLで照合した。停止後に同じボリュームを使って再起動し5件のまま一致した。
- 品質検証のローカル基準は5bf8166。Node.js 24.24.0、Bun 1.4.5、Maven 3.9.11、Temurin 21で確認した。Windowsホストのfastはキャッシュ利用時に約8秒、結合とOS検査は計約164秒。別の新規クローンでも空DBでV1を1回適用し、5件の照合とChromiumでの再読込が成功した。再起動後は適用不要となり、5件が一致した。初回の依存取得、Dockerの負荷、検査DB更新で時間は変動する。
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

未確認項目の証拠がそろうまでPhase 1開始の判定は保留する。移行時の本人課題は[M01](backlog.md)の境界値表と出荷済み商品のコード変更可否の説明。
