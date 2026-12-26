# Phase 11〜15 国内法人取引の検証

本人が推奨案での実装を選択した。[受入条件](../../ROADMAP.md)を[演習仕様](../specifications/domestic-cycle.md)に落とし込んだ。次の数値はAIによるテスト結果であり、本人の判断・習得の記録は[未回答](../curriculum/domestic-cycle.md)のままにした。

|課題|検証した結果|
|---|---|
|[11 営業日 #27](https://github.com/watanabe-1/enterprise-flow-lab/issues/27)|[境界テスト](../../backend/src/test/java/lab/flow/calendar/BusinessCalendarTest.java)で金曜17時、翌月0時、連休、暦の新旧版、未登録を確認。初回受付の日時を再入力して同じ判定になった。暦照会に書込みなし|
|[12 納期 #95](https://github.com/watanabe-1/enterprise-flow-lab/issues/95)|[実HTTP](../../backend/src/test/java/lab/flow/LogisticsApiTest.java)で倉庫の予定変更、購買の変更拒否403、古い版409、完納後の同一依頼再送200。金曜6個・翌月曜4個の履歴を使い期日終了時残4個、現在残0個。営業には発注を表示しない|
|[13 請求 #96](https://github.com/watanabe-1/enterprise-flow-lab/issues/96)|9,000円に6,000円を入金後の売掛残3,000円。別の2月締めの例で検収10,000円・支払7,000円・買掛残3,000円。決済予定日は2024年4月1日。再発行しても仕訳は7件、後日訂正後も確定明細が一致|
|[14 返金 #97](https://github.com/watanabe-1/enterprise-flow-lab/issues/97)|全額入金後の返品で請求対象が7,500円、返金債務1,500円。部分返金を拒否し、全額の同時要求は200と409。再送後も返金1,500円、債務0円、入金純額7,500円、商品の戻り1個。入金と返金の取消を拒否|
|[15 年次繰越 #98](https://github.com/watanabe-1/enterprise-flow-lab/issues/98)|[決算テスト](../../backend/src/test/java/lab/flow/accounting/ClosingTest.java)で2024年の12か月分の承認済み資料をテスト用に構成。3科目保存後に制約違反を注入し、再開結果と一括実行が一致。翌期以降の訂正後も旧年度の数値は不変|

決算例は借方を正として売掛0、買掛−3,000、預金2,000、商品4,000、返金債務0、繰越利益−3,000円。翌期首と期末の差額は各0円。12回の月締め画面操作は行わず、月次処理自体は既存の中断再開試験で確認する。

## 検査と制約

並行作業から分離したComposeでPostgreSQL、認証、Maven、Next.jsを起動した。Mavenは69件中失敗0、スキップ2。5商品をSQL・API・画面で照合した。独立レビューで予定変更時の余分な送信項目と利益の表示期間を修正。画面の保存・再読込を[物流試験](../../frontend/tests/catalog.spec.ts)に追加した。[請求試験](../../frontend/tests/closing.spec.ts)では未締年度の案内とフレームワークの通知を区別するよう検査範囲を限定した。

[戻し方](../development/domestic-cycle.md#変更を取り消すとき)に従い、返金後の旧版への単純な切替は避ける。既存のOS検出は次回月次更新時とイメージ変更時に再確認し、影響未確定の間は配布を保留する。実送金・税・外貨・法定決算は対象外。Phase 16の別サーバー復旧は未実施。
