# ストア審査準備レポート（確認日 2026-12-08）

提出はしていません。数字と方針は確認日時点の公式ページによります。

## 判定

| 配布先 | 判定 | 理由 |
|---|---|---|
| GitHub Releases（現行） | 直せば提出可能 | リリース署名の CI 実行と、実機での確認が残る |
| Google Play | 現在の構成では提出できない | 下の構造上の制約 |
| F-Droid 本体 | 現在の構成では提出できない | フォークは別のアプリID・名前・アイコンが必要 |
| Samsung Galaxy Store | 現在の構成では提出できない | target API 33 以上が必要 |
| Amazon Appstore | 未確認 | Fire 端末向けのみ。`com.termux` の登録状況が未確認 |

## Google Play に出すための構造上の制約

1. **アプリID `com.termux`** は本家が Play に掲載しています。別IDにすると `$PREFIX` が変わるため、bootstrap と全パッケージの独自ビルド・配布が必要です。
2. **target API 36 が必須**です（[公式](https://support.google.com/googleplay/android-developer/answer/11926878)）。本アプリは 28 です。29 以上ではアプリ領域のファイルを直接実行できません（[公式](https://developer.android.com/about/versions/10/behavior-changes-10)）。
3. **Play 以外からの実行コード取得は禁止**です（[公式](https://support.google.com/googleplay/android-developer/answer/9888379)）。`pkg`／`apt` が該当する可能性が高いです。
4. **権限**: `MANAGE_EXTERNAL_STORAGE`、`REQUEST_INSTALL_PACKAGES` は端末アプリでは認められにくい用途制限があります（[公式](https://support.google.com/googleplay/android-developer/answer/10467955)）。
5. **名称**: 「Termux Baby」は本家との混同を指摘される恐れがあります（[公式](https://support.google.com/googleplay/android-developer/answer/9888374)）。

## ストア外配布への影響

Android の開発者認証が 2027 年に全世界へ広がる予定です。同じアプリIDでは、利用の多い署名鍵の持ち主が登録で優先されるため、`com.termux` のフォークは通常の方法で導入できなくなる可能性があります（[公式](https://developer.android.com/developer-verification/guides/faq)）。アプリIDを変えるかどうかの判断が必要です。

## 用意した素材

- `fastlane/metadata/android/{ja-JP,en-US}/`: アプリ名、短い説明、詳しい説明、アイコン 512×512、フィーチャーグラフィック 1024×500、スマホ画面 4 枚
- [プライバシーポリシー](PRIVACY.md)（アプリの設定画面からも開けます）

## 残っている項目（担当: 開発者）

- 実機（32bit 端末、Android 7〜9 を含む）での確認。今回はエミュレータ（Android 15、16KB ページ）のみ
- AI ツール 4 種の導入の実行確認
- タブレット用スクリーンショット
- AI によるセッション名の自動作成が初期設定でオンです。ストアに出すなら、初期オフか初回の同意確認にするかの判断が必要です
- 言語を切り替えた直後、ホームのカードに残る前回結果の1行が切り替え前の言語のまま
- 高度な権限（`READ_LOGS`、`DUMP`、`WRITE_SECURE_SETTINGS`、`PACKAGE_USAGE_STATS`）を残すかの判断。削ると上級者向けの使い方が一部できなくなります
