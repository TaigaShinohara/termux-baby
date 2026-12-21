# Termux Baby の共通部品

[画面方針](ART_DIRECTION.md) に従う。正本は [レイアウト](../app/src/main/res/layout)、[スタイル](../app/src/main/res/values/baby_styles.xml)、[状態の制御](../app/src/main/java/com/termux/app/baby)。

| 部品 | 役割と使い分け | 実装 |
|---|---|---|
| モード切替 | 選択中のモードを示し、入力とカードを往復する | activity_termux、TermuxActivity |
| 操作カード | ホームでは実行、長押しで管理。次の一枚、実行中、習得、再実行を区別。初回の見本だけは操作不可 | item_baby_action_card、BabyModeController、BabyOnboardingPagerAdapter |
| 目的の選択 | 目的を選ぶとチェックと短い返答で知らせる。実行には使わない | item_baby_onboarding_choice |
| 一覧行 | 図鑑で意味の開閉とピン留め、ツールで導入済みと導入操作を表示。ホームの枠を重ねない | Widget.Baby.SheetRow、item_baby_helper_recipe、item_baby_installer_tool |
| 結果シート | 進行中、成功、失敗を文字と記号で示す。復旧は必要時、出力は開いた時に表示 | sheet_baby_runner、BabyCommandRunnerSheet |
| ボタン | 決定は PrimaryButton、併置する選択は SecondaryButton、補助は TextButton。実行不可と処理中は各画面で制御 | baby_styles、sheet_baby_note、view_baby_home |

## 情報の配分

ホームで操作名とコマンドは選択と学習に必要。補足は検索や操作範囲の理解を助けるため図鑑に残す。ホームでは同じ動作の言い直しを省き、検索条件やインストール対象など判断に関わる差分を残す。修復、確認、停止、読み上げは保護する。

初期の「まずは見てみる」では、フォルダ・ファイル・検索・日時・ネット・ツールの6枚。タイトル、コマンド、補足をそれぞれ1項目とすると、補足の重複は4/18から0/14へ。検索条件とツールの例は残す。カードの選択肢は6件のまま。見た目の変化は app/src/test/screenshots の同一条件の画像で比較できる。

操作名と補足の文字数を、省略表示になる前の文字列で比較すると、日本語は123字から57字、英語は248字から136字。コマンド、状態、ボタンを除いた同じ6枚の合計で、画面全体の可視文字数とは異なる。上部は小さな幅でアプリ名が途中までしか表示できなかったため、モードと操作を優先した。コマンドの一覧とチャット履歴は item_baby_command_ref で同じ行のスタイルを使う。
