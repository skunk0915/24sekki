# 二十四節気・七十二候 Webアプリケーション

日本の伝統的な暦である「二十四節気」と「七十二候」を表示し、季節の変わり目にWeb Pushプッシュ通知を配信するWebアプリケーションです。

## システム構成

- **インフラ / サーバー**: カゴヤVPS（Ubuntu 24.04 LTS）
- **公開URL**: `https://72kou.flow-t.net/` （または `https://72kou.133.18.144.38.sslip.io/`）
- **Webサーバー**: Nginx 1.24.0（SSL/TLS対応、Let's Encrypt証明書）
- **フロントエンド / 購読管理**: PHP 8.3-FPM, HTML/CSS(SCSS), JavaScript (PWA対応 / Service Worker)
- **プッシュ通知サーバー**: Node.js (Express, `web-push`), PM2 (`72kou-push`, Port 3007)
- **定期実行タスク**: crontab（5分おきに `check_notifications.php` を実行し、通知時刻・節気変更を監視）

## ディレクトリ構成

- `index.php`: メイン画面（現在の節気・候の表示、バックグラウンド復帰時の自動更新対応）
- `calendar.php`: こよみ一覧・カレンダー画面（通知設定UI含む）
- `service-worker.js`: PWA/Web Push用サービスワーカー（静的アセットのみキャッシュ、HTML/PHPはネットワーク優先、通知タップ時の暦詳細画面遷移）
- `subscribe.php`: ブラウザからのWeb Push購読登録エンドポイント
- `check_notifications.php`: cron定期実行スクリプト（通知判定および配信トリガー）
- `config.php`: サーバー全体設定
- `functions.php`: 共通関数（タイムゾーン Asia/Tokyo 設定、暦判定ロジック等）
- `push-server/`: Node.js プッシュ配信サーバー（ポート 3007で常駐稼働、対象暦URL付きプッシュ配信）
- `24sekki.csv`, `72kou.csv`: 二十四節気・七十二候のデータストア
- `seasonal_words.csv`: 七十二候にまつわる「季節のことば（季語・読み・解説文）」データストア（外部スプレッドシートから移行、高速化）
- `android-widget/`: Android ホーム画面ウィジェット＆アプリ（Kotlin / AppWidget / フルスクリーン WebView）
  - コンパクト（4×1）・標準（4×2）の2プロバイダを提供し、ホーム画面でのリサイズに応じてコンパクト／標準／大（季節のことばカード付き）へ自動適応
  - 全6テーマ対応（自動ライト・ダーク／和紙・墨／墨・漆黒／透過・白文字／透過・墨文字／季節写真背景）、ライブプレビュー付き配置・編集画面
  - アプリ基本画面は下部タブバーを置かず、公開中の `https://72kou.flow-t.net/` をフルスクリーン WebView でそのまま表示（ウィジェットタップ時は該当の節気・候URLを直接表示）
  - こよみ一覧画面（`calendar.php`）の「今日の暦」エリアでは、WebView で非対応となる Web Push の代わりに既存の時刻・頻度・ON/OFF UI を Android ネイティブ通知（`NotificationManager` + `AlarmManager` + `POST_NOTIFICATIONS`、節気初日優先・初候翌日ずらし・毎日通知・タップで該当ページ表示）へ自動接続し、同エリアに Android アプリ専用の「ウィジェット設定」ボタンを追加
  - ウィジェット表示用に既存 CSV 3種をビルド時に自動同期（`syncCalendarCsv`）、季節写真背景はオンライン取得＋端末内キャッシュ
  - ビルド: `node android-widget/build-apk.mjs`（`disk-queue.mjs` ＋ 内蔵SSD一時領域経由でテスト＆`android-widget/dist/sekki24-debug.apk` を出力）

## 改修履歴・運用メモ

- **Android ウィジェット季節写真テーマの角丸歪み修正**:
  写真テーマで固定サイズ Bitmap（`640×180` 等）に角丸と暗色グラデーションを焼き込み `ImageView` の `scaleType="fitXY"` で引き伸ばしていたため、実表示枠の縦横比に合わせて角丸が楕円に歪む問題を修正。全6ウィジェットレイアウトの `ImageView` を `centerCrop` へ変更し、暗色グラデーションはオーバーレイ drawable（`bg_widget_photo_scrim.xml`）へ分離、角丸はルート View の `clipToOutline="true"`（＋`20dp` 角丸背景 drawable）で正円にクリップする方式へ統一（プレビュー描画・`ImageCache.prepareWidgetPhotoBitmap` 含む）。

- **こよみ一覧（`calendar.php`）の現在の暦ハイライト欠落修正（月またぎ・うるう日対応）**:
  `calendar.php` のハイライト判定に `$current_month == $month` 条件が含まれていたため、前月列に配置された月またぎの節気・候（例: 12/1 時点の小雪 11/22〜12/6・朔風払葉 11/27〜12/1 など、年間約60日分）で `.current` クラスが付与されない不具合を修正。`get_today_sekki()` / `get_today_kou()` のインデックス一致で判定するように一元化し、あわせて `functions.php` の `get_today_kou()` にうるう日（2/29→第五候「霞始靆」）補正を追加して全366日で一意にハイライトされることを確認・カゴヤVPS本番環境へ反映済み。

- **Android ホーム画面ウィジェット＆アプリの追加（既存 Web アプリと画面統一）**:
  `android-widget/` に Kotlin ネイティブアプリを追加。RFC 4180 準拠 CSV パーサー、年跨ぎ（冬至・第六十六候）およびうるう日（2/29→第五候）対応の暦判定ロジック、全6テーマ×リサイズ自動適応ウィジェット、毎日0時（JST）自動更新、10MB上限ローテーションログを実装。アプリ本体は既存サイト（`https://72kou.flow-t.net/`）をそのままフルスクリーン WebView で表示し、こよみ一覧（`calendar.php`）内からネイティブのウィジェット設定画面を開ける構成へ統一。実機（SC-51F / Android 17）への APK インストール・起動・ディープリンク遷移・ウィジェット登録を確認済み。

- **プッシュ通知クリック時の遷移先不具合修正**:
  `24sekki.csv` の本文内に改行が含まれていたため、Node.jsプッシュサーバー側での単純な行分割（`split('\n')`）により節気データが不正に分割され、秋分のインデックスがズレて「立春」にフォールバック表示されてしまう問題を解消。ダブルクォート内の改行を安全にパースする共通CSVパーサー（`parseCsvContent`）を導入し、二十四節気（24件）および七十二候（72件）のインデックス整合性を担保。通知タップ時に正しい節気・候ページ（例: 秋分なら `/index.php?type=sekki&idx=15`）へ確実に遷移するように修正。
- **Android PWA アプリアイコンの Maskable 対応**:
  `manifest.json` に `purpose: "maskable"` のアイコンが未定義だったため、Android のホーム画面でレガシーアイコン扱い（丸切り抜き＋背景枠）になり OS アイコン枠と馴染まなかった問題を解消。全面グラデーションかつ中央セーフゾーン内に4つの季節モチーフを収めた専用アイコン（`img/favicon/icon-192-maskable.png`, `img/favicon/icon-512-maskable.png`）を作成・追加し、`service-worker.js` のキャッシュ更新（v14）および `manifest.json` のネットワーク優先取得に対応。
- **Android PWA フルスクリーン背景全面表示対応（iOS 互換維持）**:
  Android（Galaxy等）の PWA 起動時に無効な `theme_color: "transparent"` と `standalone` 表示により上下に白いシステムバー領域が出ていた問題を解消。`manifest.json` に `display_override: ["fullscreen", "standalone"]`（`display: "standalone"` 維持で iOS の既存挙動を保護）および `theme_color` / `background_color: "#000000"` を設定。各HTML（`index.php`, `calendar.php`, `kou.php`）へ `viewport-fit=cover` を追加し、SCSS（`css/style.scss`, `css/calendar.scss`）にて背景画像を `position: fixed` で全面表示しつつ本文・一覧コンテンツには `env(safe-area-inset-*)` と `100dvh` を適用してカメラ穴・ノッチ被りを防止。`service-worker.js` のキャッシュバージョンを v15 へ更新。


