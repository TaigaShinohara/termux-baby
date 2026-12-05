# インストール前に必ずお読みください / Read before installing

## 日本語

Termux Baby は、公式 Termux と**同じアプリID（`com.termux`）**を使い、**別の署名鍵**で署名しています。そのため次の制約があります。

1. **公式 Termux（F-Droid / GitHub / Google Play 版）が入っている端末には、上書きインストールできません。**
   Android が「アプリはインストールされていません」「パッケージが既存のパッケージと競合しています」などのエラーで拒否します。
2. **インストールするには、先に公式 Termux をアンインストールする必要があります。アンインストールすると、Termux の中のデータ（ホームフォルダ `~`、インストールしたパッケージ、設定）はすべて消えます。** 元に戻せません。
3. **公式の Termux プラグイン（Termux:API、Termux:Widget、Termux:Boot、Termux:Styling、Termux:Float、Termux:Tasker）は Termux Baby と一緒に使えません。** 署名が違うため、Android が共存を許しません。
4. Termux Baby を消して公式 Termux に戻すときも、同じくデータは消えます。

### 公式 Termux から乗り換える手順

1. 公式 Termux で、残したいファイルをバックアップします。例：
   ```bash
   termux-setup-storage
   tar -czf /sdcard/termux-home-backup.tar.gz -C ~ .
   ```
   （`/sdcard` に保存されたファイルは、アプリを消しても残ります）
2. バックアップファイルが `/sdcard` にあることを、ファイルアプリで確認します。
3. 公式 Termux と、入れている Termux プラグインをすべてアンインストールします。
4. Termux Baby をインストールし、最初の準備が終わるまで待ちます。
5. 必要なら戻します：
   ```bash
   termux-setup-storage
   tar -xzf /sdcard/termux-home-backup.tar.gz -C ~
   ```
   パッケージは `pkg install <名前>` で入れ直してください。

迷ったら、**公式 Termux を使っている端末には入れず、別の端末や使っていない端末で試す**のがいちばん安全です。

## English

Termux Baby uses the **same application ID as upstream Termux (`com.termux`)** but is signed with a **different key**. As a result:

1. **It cannot be installed over an existing upstream Termux** (F-Droid, GitHub or Google Play builds). Android rejects it with "App not installed" or "package conflicts with an existing package".
2. **To install it you must first uninstall upstream Termux, which permanently deletes all Termux data** (home folder `~`, installed packages, settings).
3. **Official Termux plugins (Termux:API, Termux:Widget, Termux:Boot, Termux:Styling, Termux:Float, Termux:Tasker) cannot be used with Termux Baby**, because their signatures differ.
4. Going back from Termux Baby to upstream Termux deletes the data the same way.

### Moving from upstream Termux

1. In upstream Termux, back up what you want to keep, for example:
   ```bash
   termux-setup-storage
   tar -czf /sdcard/termux-home-backup.tar.gz -C ~ .
   ```
2. Confirm the backup file exists in `/sdcard` with a file manager.
3. Uninstall upstream Termux and every Termux plugin.
4. Install Termux Baby and wait for the first-time setup to finish.
5. Restore if needed:
   ```bash
   termux-setup-storage
   tar -xzf /sdcard/termux-home-backup.tar.gz -C ~
   ```
   Reinstall packages with `pkg install <name>`.

If unsure, **do not install Termux Baby on a device where you use upstream Termux**; try it on a spare device instead.
