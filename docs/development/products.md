# 商品マスタの操作実習

[初期化とログイン](local.md#ログイン)を済ませる。個人PCの架空商品だけで実習する。[業務規則](../requirements/product.md)、[基本設計](../specifications/product-design.md)、[監査](../adr/0010-product-history.md)を参照する。

## 倉庫担当者

warehouseでログインし、商品検索に「PH」を入力する。SKUを選択して詳細を開き、管理方法を確認する。キーボードではTabでSKUへ移り、Enterで開き、Escapeで閉じる。参照専用の画面で登録・名称変更・廃止の操作が出ないことを確認してログアウトする。

## 管理者

1. adminでログインし「商品を登録」を選ぶ。SKUにAC--002、商品名にUSBケーブル、管理方法に数量管理を指定する。エラー後に商品名が残ることを確認する。
2. AC-001で使用済みの表示を確認し、未使用の品番に訂正して登録する。一度使ったSKUは再利用できない。操作前に廃止品も検索する。
3. SKUを検索して詳細から名称を変更する。別タブで先に更新された場合は入力を控え、再読込して最新の名称を比較する。通信が途切れた場合も再送前に一覧と履歴を確認する。
4. 廃止を選び、対象と内容を確認する。確定すると参照専用になる。通常検索では消え、「廃止品を含める」を選ぶと廃止状態で確認できる。
5. 履歴でCREATE、RENAME、RETIREが1件ずつ増えたことを確認する。実習に使った架空のSKUを指定する。

~~~sh
docker compose exec db psql -U flow -d flow -c "SELECT operation, actor, occurred_at, before_data, after_data FROM product_audit WHERE sku='AC-002' ORDER BY id"
~~~

ブラウザは送信中の操作を抑止し、Next.jsは同一オリジンを確認してリクエストを中継する。実際の操作可否はSpring Securityが検査する。本人の問いは「画面からの二重送信と、別端末から同じ品番を登録した場合の両方にどう対処するか」。実習結果を[記録例](writing.md)に沿って残す。
