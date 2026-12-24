# Phase 1.5 移行レビュー（中間記録）

**Phase 2への移行は保留。** [完了条件](phase-1-5-goal.md)のうち、本人が決める業務規則は未確定。以下は実装前の比較基準であり、Phase 1.5の合格記録には含めない。

## 業務機能

|課題|判定|確定待ちの内容と必要な証拠|
|---|---|---|
|[採番と再送 #22](https://github.com/watanabe-1/enterprise-flow-lab/issues/22)|未確認|欠番の扱いと依頼キーの有効範囲を決める。並行登録、応答消失後の再送、内容相違、他人のキー使用について番号と保存件数を照合する|
|[承認 #23](https://github.com/watanabe-1/enterprise-flow-lab/issues/23)|未確認|申請・閲覧・承認の範囲を決める。本人と権限外の拒否、別人の承認、同時承認、異動後の追跡を検証する|
|[履歴と廃止 #24](https://github.com/watanabe-1/enterprise-flow-lab/issues/24)|未確認|廃止時の在庫、未完了発注、返品、承認待ちを操作別に決める。履歴と状態遷移の一対一対応、保存失敗時のロールバック、廃止後の参照を検証する|

## 共通条件

|項目|判定|実施済みの準備と残る検証|
|---|---|---|
|設計|未確認|[基本設計案](../specifications/purchase-requests.md)と[検証シナリオ](../curriculum/request-scenarios.md)を作成。本人の判断を反映した権限表、ER図、項目定義、API契約、ADRと実装の照合が必要|
|実装|未確認|比較元は[Phase 1のmain](https://github.com/watanabe-1/enterprise-flow-lab/commit/0e8aad761da6b900b3cd78bf4a7430d0e7e02e80)。発注申請の実装と追加マイグレーションは未着手|
|再現性と品質|未確認|[移行テスト](../../backend/src/test/java/lab/flow/PhaseOneMigrationTest.java)でV3までの再適用時に6商品と監査1件の全列一致を確認。新しい版への移行、空DB、再起動、実HTTP、別人による承認のE2E、カバレッジと必須CIは実装後に検証する|
|安全性|未確認|準備段階のGitleaksは検出なし。下記のOS指摘を追跡する。申請データの閲覧制限と認証情報の非露出は新機能で再検査する|
|引き継ぎ|未確認|実装後に操作手順・教材・台帳・変更履歴を同期し、各IssueにPR、コミット、実行結果を対応付ける。本人の演習は未判定|

## 実装前の比較基準

開発DBから分離した環境で既存5商品のDB・API・HTMLが一致し、Chromiumの既存2シナリオと商品監査3件の照合が成功した。JaCoCoの商品パッケージは47/48行。発注申請の網羅率は未測定。

TrivyのHIGH・CRITICAL合計はPostgreSQL 3件、Maven 21件、Node.js 12件、Keycloak 1件。Node.jsのCRITICALはCVE-2023-45853。[前回の評価](phase-1-review.md#セキュリティと残課題)を引き継ぎ、外部配布は保留する。Phase 1.5の最終検査と月次の更新レビューで差分と修正状況を再確認する。
