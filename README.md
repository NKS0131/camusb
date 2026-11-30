# CamUSB

Pixel などの Android で、カメラが内部ストレージに保存した写真・動画を、USB 接続の外部ストレージへ自動でコピー(または移動)するアプリです。root 不要で、標準カメラアプリをそのまま使えます。

## 仕組み

- Foreground Service が `MediaStore` を監視し、新しい画像・動画を検知します。
- 保存先は Storage Access Framework (SAF) で選んだ USB 内のフォルダです。
- コピー後にサイズが一致した場合だけ成功扱いとし、移動モードでもその場合に限って元ファイルを削除します。
- USB が未接続の間は何もせず、接続したときにまとめて同期します。

## 設定項目

- 元フォルダ (既定 `DCIM/Camera/`)
- 拡張子
- 保存先のサブフォルダ書式 (例 `yyyy/MM`)
- コピー / 移動
- 実行タイミング: 即時 / N 秒遅延 / USB 接続時のみ / 手動

初回起動時は既存の写真を対象外にします。含めたい場合は「既存分も全て同期」を押してください。

## ビルド

```
./gradlew assembleDebug
```

リリースビルドには、自前の署名鍵を `keystore.properties` で指定してください (リポジトリには含まれません)。

```
storeFile=release.jks
storePassword=...
keyAlias=...
keyPassword=...
```

## 権限

移動モードで確認ダイアログなしに元ファイルを削除するには「全ファイルアクセス」が必要です。adb で付与する場合:

```
adb shell pm grant jp.camusb.sync android.permission.READ_MEDIA_IMAGES
adb shell pm grant jp.camusb.sync android.permission.READ_MEDIA_VIDEO
adb shell pm grant jp.camusb.sync android.permission.POST_NOTIFICATIONS
adb shell appops set jp.camusb.sync MANAGE_EXTERNAL_STORAGE allow
```

## 動作環境

Android 11 (API 30) 以上。
