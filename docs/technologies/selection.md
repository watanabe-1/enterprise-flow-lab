# Phase 0 技術選定メモ

2026-12-27 のローカル検証。採用理由と保留条件は[ADR](../adr/0001-foundation.md)。バージョンの原本は pom.xml、bun.lock、aqua/aqua.yaml、.devcontainer/Dockerfile、compose.yaml。Springの管理対象は親POMに合わせる。

|構成|互換性と確認方法|
|---|---|
|Temurin Java 21、Maven 3.10.3、Spring Boot 4.2.1|[Boot 4.2系要件](https://docs.spring.io/spring-boot/4.2/system-requirements.html)のJava 17以上、Maven 3.6.3以上を満たす。verifyでMVCの実サーバーを検証|
|MyBatis Starter 4.1.0|[互換表](https://mybatis.org/spring-boot-starter/mybatis-spring-boot-autoconfigure/)と実際のMapper起動を確認。単純照会は注釈SQL、動的条件の増加時にXMLを検討|
|PostgreSQL 17.12、Flyway 12.11.0|[保守期間](https://www.postgresql.org/support/versioning/)内の17系。PostgreSQL用モジュールを明示追加し、初回適用と再起動で検証|
|Node.js 24.24.0、Next.js 16.5.3、React/DOM 19.3.1、TypeScript 5.9.3|[Next要件](https://nextjs.org/docs/app/getting-started/installation)のNode 20.9以上。[16系の保守方針](https://nextjs.org/support-policy)を参照。Bun 1.5.0のロック固定インストール、型検査、SSRビルドと疎通で確認|

## 利用条件と更新

- Spring Boot、MyBatis、Maven、TypeScript、今回のFlyway OSS依存（親POMで確認）はApache-2.0系。React、Next.jsはMIT。[PostgreSQL License](https://www.postgresql.org/about/licence/)も含め、商用利用時を含む再配布では各ライセンスの表示・通知条件を確認する。Flyway商用機能は使わない。
- JDKは[Temurin](https://adoptium.net/about/faq/)のGPLv2＋Classpath Exceptionを確認対象とし、JDK自体を再配布する場合は別途点検。Node同梱物、コンテナ内OS、推移依存、Actions、エディタ拡張の全件監査は未実施。[Docker Desktopの条件](https://docs.docker.com/subscription/desktop-license/)上の個人利用を想定。組織利用へ転用する場合は対象区分を再確認する。
- 月次と公開前に公式のサポート期間・脆弱性情報、依存ツリー、bun audit、イメージのライセンスを確認。タグは可変なので配布時はダイジェストも記録。更新は一系統ずつ空DB・既存DBでCIを再実行。
- コードと自作教材には再利用時の条件が簡潔な[MIT](../../LICENSE)を採用した。明示的な特許許諾を含む[Apache-2.0](https://choosealicense.com/licenses/apache-2.0/)も比較した。

## 発展検証の切り分け

定時点で入力を固定して再集計する締めにはSpring Batch、到着し続ける出荷速報にはストリーム処理を試す。Beamの変換定義とFlinkの実行・状態管理を分けて観察し、遅延到着、再処理、確定値との差を記録する。ローカルファイルから始め、S3互換環境だけではIAMや課金・可用性を検証できない点を残す。ローカルKubernetesではOpenShift固有の権限制約・Routeや商用サポートを検証済みとしない。比較実験は experiments/ に目的・条件・結果・撤去手順をそろえて追加する。
