<div align="center">

<p align="center"><a href="README.md">English</a> | <b>日本語</b></p>

<h1 align="center">TSMP-Scoreboard</h1>

<h3 align="center">建築・採掘サーバー向けの、ランキング・エリア・プロジェクト・巻き戻しログ。</h3>

<p align="center">ブロックの設置・採掘・整地を、自前の SQLite で数える Paper 26.3 プラグインです。ランキング、エリアごとの進捗と残り時間の目安を表示し、変更の巻き戻しもできます。Tech SMP 向けに作りました。</p>

<p align="center">
  <a href="https://github.com/Lapius7/TSMP-Scoreboard-plugin/releases"><img alt="Release" src="https://img.shields.io/github/v/release/Lapius7/TSMP-Scoreboard-plugin?label=release&style=flat-square&color=e8833a&logo=github"></a>
  <img alt="Paper 26.3" src="https://img.shields.io/badge/Paper-26.3-62b47a?style=flat-square">
  <img alt="Java 25" src="https://img.shields.io/badge/Java-25-ed8b00?style=flat-square&logo=openjdk&logoColor=white">
  <a href="https://github.com/Lapius7/TSMP-Scoreboard-plugin/stargazers"><img alt="Stars" src="https://img.shields.io/github/stars/Lapius7/TSMP-Scoreboard-plugin?style=flat-square&color=e3b341&logo=github"></a>
  <a href="https://github.com/Lapius7/TSMP-Scoreboard-plugin/commits/main"><img alt="Last commit" src="https://img.shields.io/github/last-commit/Lapius7/TSMP-Scoreboard-plugin?style=flat-square&color=3b82f6"></a>
</p>

<p align="center">
  <a href="#導入">導入</a> ·
  <a href="#コマンド">コマンド</a> ·
  <a href="#プレースホルダー">プレースホルダー</a> ·
  <a href="#設定">設定</a> ·
  <a href="#テスト">テスト</a> ·
  <a href="#注意点">注意点</a>
</p>

</div>

---

TSMP-Scoreboard は、プレイヤーが置いた・壊した・整地したブロックを、プレイヤー別・ブロック種別・エリア別・プロジェクト別に数えます。データはすべてプラグイン自身の SQLite に保存し、ほかのプラグインのデータは読みません。コマンド、メッセージ、表示もすべてこのプラグイン内にあり、メッセージは `lang.yml` で変えられます(既定は日本語)。

## 機能

- **ランキング**: 設置・採掘・整地の合計と、ブロック種別ごとの順位を出します(`/tsmp top`、`/tsmp block`)。
- **エリア**: 選択ツール(棒)または座標で、直方体の範囲を作ります。エリアごとに設置・破壊・整地の数を数えます。エリアには種別(全体・建築・整地・採掘)があり、数える操作を切り替えられます。
- **進捗と残り時間**: サイドバーと HUD に、エリアの進捗(%)、残りブロック数、直近の作業速度から見積もった残り時間を出します。
- **プロジェクト**: 期間を区切った集計です(開始・終了・リセット)。参加者ごとに、置いた数・壊した数・活動時間を残します。エリアに結び付ければ、その装置や建築の中だけを数えます。
- **巻き戻しログ**: 誰が・いつ・どこで・何を置いた/壊したかを、SQLite に非同期で記録します。範囲・人・期間で検索でき、確認のうえで巻き戻せます(管理者のみ、1 回の件数に上限あり)。
- **個人向けの表示**: ブロック種別ごとのセッション集計、自分だけのサイドバー、手持ちブロックの個数と範囲内の残りを出すボスバー・アクションバー。どれもプレイヤーごとにオン・オフできます。
- **ランキングボード**: ワールドに `TextDisplay` のボードを置けます。更新はチャンクが読み込まれているときだけです。
- **PlaceholderAPI**: `%tsmp_...%` を提供します(任意の依存)。
- **CSV 出力**: ランキングを CSV に書き出します。
- **不正集計の対策**: 同じブロックを短時間で「置いてすぐ壊す」「壊してすぐ置く」と、数から取り消します。ピストン・TNT・クリエイティブ・`/fill` は、それぞれ数えるかを設定で選べます。
- **サーバーへの負荷が小さい**: メインスレッドでは DB に触りません。集計はメモリでまとめて書き込み、エリア判定はチャンク単位の AABB 索引で行います。

## 導入

Paper 26.3 と Java 25 が必要です。PlaceholderAPI は任意で、プレースホルダーを使うときだけ要ります。

1. [Releases](https://github.com/Lapius7/TSMP-Scoreboard-plugin/releases) から `tsmp-scoreboard-0.1.0.jar` を取り、`plugins/` に入れます。
2. サーバーを再起動します。`plugins/TSMP-Scoreboard/` に `config.yml`・`lang.yml`・`tsmp.db` ができます。
3. `/tsmp wand` で棒を受け取り、左クリックで 1 点目、右クリックで反対側の角を選び、`/tsmp area create <名前>` を実行します。
4. `/tsmp project start <名前> <エリア>` でプロジェクトを始め、`/tsmp sidebar area.<名前>.place` で進み具合を見ます。

> [!NOTE]
> テストは、Paper 26.3 のテスト鯖で、擬似プレイヤーから本物のブロックイベントを発火して行いました([テスト](#テスト)を参照)。サイドバーと HUD は組み立てた文字列を確かめただけで、実クライアントの画面では見ていません。

## コマンド

`/tsmp`(別名 `/tsmpscore`)。`/tsmp help [ページ]` で、使えるコマンドだけが出ます。危険な操作には `confirm` が必要です。

| コマンド | 権限 | 内容 |
|---|---|---|
| `/tsmp me [プレイヤー]` | `tsmp.use`(全員) | 自分(または指定した人)の統計 |
| `/tsmp top <項目> [ページ]` | `tsmp.use` | 項目別ランキング(`mined`、`placed`、`level`、`move`、`time`、`block.STONE`、`placed.STONE`、`area.<名前>.<種類>`、`project.<名前>.<種類>`) |
| `/tsmp block <ブロック>` | `tsmp.use` | 1 種類のブロックのランキング |
| `/tsmp session [reset]` | `tsmp.use` | 今回の作業をブロック別に集計(自分だけに表示) |
| `/tsmp sidebar [off\|session\|<項目>]` | `tsmp.use` | 自分だけのサイドバーを切り替え |
| `/tsmp hud [off\|actionbar\|bossbar]` | `tsmp.use` | 手持ちの個数と、エリアの残りを表示 |
| `/tsmp area list\|types\|info\|progress\|stats\|top\|inside <名前>` | `tsmp.use` | エリアの閲覧 |
| `/tsmp area create\|redefine\|type\|tp\|reset\|delete <名前>` | `tsmp.area`(OP) | エリアの管理(選択は `pos1` / `pos2` / `wand`) |
| `/tsmp project list\|info\|top\|report [名前]` | `tsmp.use` | プロジェクトの閲覧 |
| `/tsmp project start\|end\|reset\|delete <名前>` | `tsmp.project`(OP) | プロジェクトの管理(`end`・`reset`・`delete` は `confirm` が必要) |
| `/tsmp log lookup [p:<名前>] [a:<エリア>] [t:<1h>] [r:<半径>]` | `tsmp.log`(OP) | ブロックログの検索 |
| `/tsmp log rollback <同じ条件>` のあと `/tsmp log confirm` | `tsmp.rollback`(OP) | 巻き戻し(確認は 30 秒以内。中止は `/tsmp log cancel`) |
| `/tsmp board list\|create\|remove\|move\|set\|refresh` | `tsmp.board`(OP) | ランキングボードの管理 |
| `/tsmp export [項目\|all]` | `tsmp.export`(OP) | `plugins/TSMP-Scoreboard/exports/` に CSV を書き出し |
| `/tsmp reload` / `/tsmp status` | `tsmp.reload`(OP) | 設定と lang の再読み込み、内部状態の表示 |

`tsmp.admin` は、上の OP 権限をすべて含む親ノードです。タブ補完には、実行者が使えるものだけが出ます。

### エリアの種別

| 種別 | 数える操作 | 進捗の基準 |
|---|---|---|
| `all`(全体) | 設置・破壊・整地・移動 | 置いた数 |
| `build`(建築) | 設置・破壊 | 置いた数 |
| `level`(整地) | 破壊・整地 | 整地した数 |
| `mine`(採掘) | 破壊 | 壊した数 |

種別は `config.yml` の `area-types` で定義します。変更や追加ができます。

### 巻き戻し

- 新しい順に戻します。ログの記録と現在の状態が一致するブロックだけを戻すので、あとから別の人が変えた場所には触りません。
- `tsmp.rollback` が必要で、30 秒以内の確認が要ります。`rollback.max-blocks`(既定 20000)を超える件数は拒否します。1 tick あたり `blocks-per-tick`(既定 500)ブロックずつ戻します。
- **ブロックエンティティの中身(チェスト、看板、旗など)は戻りません。** 戻るのはブロックの種類とブロックデータだけです。

## プレースホルダー

PlaceholderAPI が必要です。識別子は `tsmp`、`<spec>` は `/tsmp top` と同じ項目名です。

| プレースホルダー | 値 |
|---|---|
| `%tsmp_<spec>%` | プレイヤーのその項目の値(`%tsmp_mined%`、`%tsmp_block.STONE%` など) |
| `%tsmp_rank_<spec>%` | プレイヤーの順位(なければ `-`) |
| `%tsmp_top_name_<n>_<spec>%` / `%tsmp_top_value_<n>_<spec>%` | `n` 位の名前と値 |
| `%tsmp_label_<spec>%` | 項目の表示名 |
| `%tsmp_progress_<エリア>%` / `remaining_<エリア>` / `eta_<エリア>` | 進捗(%)、残りブロック数、残り時間の目安 |
| `%tsmp_area%` / `%tsmp_area_type%` / `%tsmp_project%` | いるエリア、その種別、進行中のプロジェクト |
| `%tsmp_session_break%` / `%tsmp_session_place%` | 今回の作業の合計 |

## 設定

`plugins/TSMP-Scoreboard/config.yml` です。変更後は `/tsmp reload` で反映します(DB のファイル名だけは起動時に読み込みます)。

| キー | 既定値 | 内容 |
|---|---|---|
| `flush-seconds` | `10` | 集計を SQLite へ書き込む間隔(非同期) |
| `count.creative` | `false` | クリエイティブの操作を数える |
| `count.explosion` | `false` | TNT による破壊を、点火した人に数える(ログには常に残る) |
| `count.piston` | `false` | ピストンが動かしたブロックを、最寄りのプレイヤーの「移動」に数える |
| `count.commands` | `false` | `/fill`・`/setblock` の体積を概算で数える(ほかのプラグインのコマンドは対象外) |
| `anti-abuse.undo-window-seconds` | `10` | 同じブロックに逆の操作が来たら、この秒数以内は両方を取り消す。`0` で無効 |
| `leveling.blocks` | 石・土・砂など | 壊すと整地としても数えるブロック |
| `ignore-blocks` / `ignore-worlds` | 火・光など / なし | 集計もログも対象外にする |
| `area-types.*` | all・build・level・mine | 種別ごとに数える操作 |
| `progress.eta-window-seconds` | `300` | 残り時間は、直近この秒数の速さで見積もる |
| `project.idle-seconds` | `120` | これより長く手が止まった時間は、活動時間に入れない |
| `log.retention-days` / `log.max-rows` | `14` / `2000000` | ブロックログを残す期間と件数 |
| `rollback.max-blocks` / `blocks-per-tick` | `20000` / `500` | 1 回の巻き戻しの上限と速さ |
| `boards.interval-seconds` | `5` | ボードの更新間隔(読み込み済みチャンクのみ) |
| `hud.default` / `sidebar.default` | `off` | 新しいプレイヤーの初期状態 |

## テスト

別の Paper 26.3 サーバーに、このリポジトリに含まないテスト用プラグインを入れて確認しました。Proxy で作った擬似プレイヤーから、本物のブロックに対して `BlockPlaceEvent` / `BlockBreakEvent` を発火し、PlaceholderAPI の値と `/tsmp` コマンドの出力で数値を調べます。1 回の実行で 93 項目が通りました。内容は次のとおりです。

- 集計と、設置・破壊の取り消し(水増し対策)
- クリエイティブ、エリアと種別、進捗と残り時間
- プロジェクトと活動時間、セッション集計と CSV
- TNT と `/fill`
- ログと巻き戻し(復元、あとから変わった場所のスキップ、上限超過の拒否、確認と中止)
- ボード、サイドバーと HUD の文字列、ヘルプとタブ補完

再起動したあとも、集計・エリア・プロジェクト・ログが残っていることを確かめました。

**未検証のもの**:

- 実クライアントでの表示(サイドバー、ボスバー、アクションバー、棒のクリック)。26.3 に対応するクライアントライブラリがまだ無いので、プラグインが組み立てる文字列だけを確かめました。
- ピストンの計上。
- 多数の実プレイヤーが同時に遊ぶときの動作。

## 注意点

- 集計は、このプラグイン自身の記録です。ゲーム標準の統計は使いません。
- 数え始めるのは、導入してからです。過去の作業は取り込みません。
- ブロックログは大きくなります。ディスクに合わせて `log.retention-days` と `log.max-rows` を決めてください。
