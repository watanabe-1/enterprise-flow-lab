# ADR 0007　ローカルとCIの検査を共通化する

Phase 0で採用。Windowsの個人PCとUbuntuのGitHub Actionsで検査の違いを減らす。

## 操作とCI

既存のNode.jsでプロセスを順番に実行し、最初のエラーを終了コードで伝える。Bun scriptsはfrontendの操作に使い、ルートへの依存定義の追加を避ける。Task・JustはCLIの追加、MakeはWindowsのシェル差が生じるので保留した。Dev ContainerにはDockerソケットを渡さず、ホストでComposeの起動・停止を行う。

初回CIのverifyは100秒。新しい検査はまず高速な検査を行い、成功後に統合テストとイメージ検査を行う。ジョブ分割でイメージを再構築するコストと結果の差異が生じるため同一ジョブで実行する。PRごとに古い実行をキャンセルする。ローカルはMaven・Trivyのキャッシュを再利用する。CIで外部PRと共有する永続キャッシュやパスによる必須検査の省略は導入しない。待ち時間が問題になったら各ステップの実測から再判断する。

## セキュリティ

[GitHubのSecret Scanning](https://docs.github.com/en/code-security/secret-scanning/introduction/about-secret-scanning)とPush Protectionを確認。送信前の検査には[Gitleaks](https://github.com/gitleaks/gitleaks)のMIT版CLIを使う。[Trivy](https://github.com/aquasecurity/trivy)はApache-2.0でOSパッケージを検査できる。ホストDockerの制御権を渡さず一時アーカイブを読むため、大きなイメージでは時間とディスクを要する。タグはscripts/security.mjsで固定し、月次で版・配布元・上流の告知を確認する。更新失敗時は検査設定を前版へ戻し、再検査前の配布を保留する。

CodeQLはソース解析の選択肢。言語別ビルドと検出後の対応体制を見直す時点で比較する。Dependabotの通常更新とセキュリティ更新は設定が独立している。現状の評価範囲と対応は[SECURITY.md](../../SECURITY.md)に記録する。
