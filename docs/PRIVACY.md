# プライバシーポリシー / Privacy Policy — Termux Baby

最終更新 / Last updated: 2026-12-08
提供者 / Developer: TaigaShinohara
連絡先 / Contact: https://github.com/TaigaShinohara/termux-baby/issues （公開の場です。個人情報は書かないでください / public tracker, do not post personal data）

## 日本語

Termux Baby は Termux の非公式フォークです。

### 開発者が収集するデータ
ありません。開発者のサーバーはなく、解析・広告・クラッシュ自動送信の仕組みも組み込んでいません。

### 端末内に保存するデータ
メモ、作ったコマンド、設定、実行の記録、ターミナル内のファイルは、この端末のアプリ領域（共有ストレージに書き出した場合はそこ）に保存します。アプリはAndroidの自動バックアップを使いません。

### 通信が起きる場面（あなたが操作したとき）
- 最初の準備後の道具の追加・更新：Termux のパッケージ配布サーバー
- 「ネット確認」：`1.1.1.1`（Cloudflare）への ping
- 自分のIPアドレスを調べる操作：`ifconfig.me`
- AIツールの導入：npm、`antigravity.google`、`hope2333.github.io` などの配布元
- あなたがターミナルで実行したコマンドの通信先

通信先には、通常の通信と同じくIPアドレスなどが伝わります。導入したAIツール（Claude Code、Gemini CLI など）に入力した内容は各提供者に送られ、各社のプライバシーポリシーが適用されます。

### 権限
ストレージはファイルの読み書き（許可した場合のみ）、通知・起動維持・電池最適化の除外は実行中の処理を止めないため、他アプリの上に表示は裏からターミナルを開くために使います。その他の高度な権限は、上級者がパソコンから明示的に許可しない限り働きません。

### 削除
アプリをアンインストールするとアプリ領域のデータは消えます。共有ストレージに書き出したファイルは残るので、ファイルアプリで削除してください。開発者側に保存されたデータはありません。

## English

Termux Baby is an unofficial fork of Termux.

- **Data collected by the developer:** none. There is no developer server, analytics, advertising, or automatic crash reporting.
- **Stored on your device:** notes, custom commands, settings, run history and terminal files. Android auto-backup is disabled.
- **Network use, triggered by your actions:** Termux package servers (installing tools), a ping to `1.1.1.1` (connection check), `ifconfig.me` (show your IP address), AI tool distributors such as npm, `antigravity.google` and `hope2333.github.io`, and anything your own commands contact. Those services see your IP address. What you type into an installed AI tool goes to its provider under that provider's policy.
- **Permissions:** storage (only if you grant it) for files; wake lock, notifications and battery-optimization exemption to keep running tasks alive; display over other apps to open the terminal from the background. Other advanced permissions do nothing unless you grant them from a computer.
- **Deletion:** uninstalling removes app data. Delete files you exported to shared storage with a file manager.
