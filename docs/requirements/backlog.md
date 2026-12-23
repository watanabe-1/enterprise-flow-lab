# Phase 1の開発課題

[M01](https://github.com/watanabe-1/enterprise-flow-lab/issues/10) → [M02](https://github.com/watanabe-1/enterprise-flow-lab/issues/11) → [M03](https://github.com/watanabe-1/enterprise-flow-lab/issues/12) → [M04](https://github.com/watanabe-1/enterprise-flow-lab/issues/13) → [M05](https://github.com/watanabe-1/enterprise-flow-lab/issues/14) → [M06](https://github.com/watanabe-1/enterprise-flow-lab/issues/15)

P0の前提は[商品照会仕様](../specifications/catalog.md)。目的は物流で使える商品属性を一意に保守し、後から更新者を追えるようにすること。以下は未実装。各行を独立したIssueとし、P1の技術・前提・発展課題は[実習ガイド](../curriculum/guide.md#p1)を引き継ぐ。Phase 1マイルストーンでM01はlearningとdocumentation、M02はdocumentation、M03〜M06はenhancementを使う。

|ID・前提|作業と成果物|完了条件|本人への問い|
|---|---|---|---|
|M01・P0|本人がSKUの形式・変更可否・廃止規則を決め、項目定義と境界値表を作る|空白、ハイフンのみ、重複、32・33文字、履歴ありの期待値を記載し現行制約との差を説明|出荷済みの商品のコードを変更できるか|
|M02・M01|登録と照会のOpenAPI、Bean Validationとエラー例を作る|正常201・形式400・重複409のリクエストと応答例をレビュー|同時登録時の最終判定はどこか|
|M03・M02|MyBatis登録と追加マイグレーション、APIテスト|同一SKUの並行登録で1件だけ成功。不正値の保存ゼロ|事前SELECTだけで防げるか|
|M04・M03|KeycloakとSpring Securityで購買・倉庫・販売・経理・管理者の権限表を実装|未認証401、参照者更新403、管理者成功を各テスト|認証と業務認可の違いは何か|
|M05・M04|変更・廃止と監査を同時に保存|競合時に上書きせず、監査失敗時も更新ゼロ|物理削除で失う情報は何か|
|M06・M05|検索・登録・編集画面とPlaywrightの操作テスト|登録→検索→編集→廃止を再現しエラー時に入力保持|二重送信をどこで防ぐか|

次に取引先、倉庫と棚番、組織・利用者、勘定科目・通貨・税・営業日を同様に分割。P2着手前に採番、承認、操作履歴を整える。

M01の決定事項は[商品の識別と廃止](product.md)、M02の画面・テーブル・API契約は[基本設計](../specifications/product-design.md)を参照する。

M03の登録と移行の判断は[ADR 0008](../adr/0008-product-create.md)を参照する。書き込みテストは `node scripts/verify.mjs integration` で検証用プロジェクトに限定し、ランダムな32文字のSKUを使う。通常起動では書き込みテストを無効にする。

## レビュー時の確認例

|課題|入力・操作と追加の確認観点|
|---|---|
|M01|PH-001の出荷後に品番を変えたい。現行正規表現と履歴参照への影響を本人が説明する。登録機能は作らない|
|M02|AC-002を初回登録し、必須値なし・同一内容再送と比較する。エラー項目を画面から識別できるか|
|M03|別接続から同じSKUを同時に送る。成功1・競合1・DB1件を独立したDBで確認する|
|M04|同一の登録を匿名・倉庫・管理者で試す。認証情報をログやテスト成果物に残さない|
|M05|同一商品の変更を2画面から送信。片方の競合と監査失敗の両方で不正な部分更新がないことを確認する|
|M06|不正入力後に訂正し、二重クリック・再読込でも同じ商品が増えないことをブラウザで確認する|
