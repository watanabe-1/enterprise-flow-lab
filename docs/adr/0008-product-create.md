# ADR 0008 商品登録の一意性をDBで保証する

## 背景

[M01](../requirements/product.md)では廃止品も同じSKUを予約する。2人の登録者が同時に一覧を確認した場合、画面の重複検査や事前SELECTはどちらにも未使用と答え得る。

## 決定

既存の主キーを維持し、[PostgreSQLのINSERT](https://www.postgresql.org/docs/17/sql-insert.html)で競合対象をskuに限定してON CONFLICT DO NOTHINGを使う。MyBatisの更新件数1を成功、0を409とする。ほかのDB障害を重複扱いしない。登録処理をSpringのトランザクション境界とし、M05で監査を同じ境界に追加する。

リクエストは[Spring Boot管理のValidation](https://docs.spring.io/spring-boot/reference/io/validation.html)を使用する。既存のBOMで版を合わせ、[Hibernate Validator](https://hibernate.org/validator/)を使う。Apache 2.0、追加のサービス費用なし。手作業での項目別分岐を減らし、欠落とfalseを区別する。既知の入力不正は400とし、画面側検査を省略してもサーバーで拒否する。未知の項目を拒否し、廃止状態や版をクライアントから設定させない。

## 影響と再検討

V2では新規SKU形式の制約を追加する。既存値が合わない場合はFlywayを止め、担当者と履歴参照を確認する。自動変換は行わない。移行前の調査は読み取り専用で行う。

~~~sql
SELECT sku FROM product WHERE sku !~ '^[A-Z0-9]+(-[A-Z0-9]+)*$';
~~~

DB移植時には競合構文と件数の意味を再検証する。複数法人でSKUを共有しない要件が出たら主キーの範囲を再検討する。切り戻し時は書き込みを停止し、V2は残して参照機能との互換性を検証する。適用済みの移行履歴は編集しない。
