<div align="center">

<p align="center"><a href="README.md">English</a> | <b>日本語</b></p>

<h1 align="center">TSMP-Scoreboard</h1>

<h3 align="center">建築・採掘サーバー向けの、ランキング・エリア・プロジェクト・巻き戻しログ。</h3>

<p align="center">ブロックの設置・採掘・整地を、自前の SQLite で数える Paper 26.3 プラグインです。ランキング、エリアごとの進捗を表示し、変更の巻き戻しもできます。Tech SMP 向けに作りました。</p>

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
- **進捗**: サイドバーと HUD に、エリアの進捗(%)と残りブロック数を出します。
- **プロジェクト**: 期間を区切った集計で、数える範囲(レンジ)を自分で持ちます(開始・終了・リセット)。`/tsmp project area` で直方体を 1 つ以上足すと、その中だけを数えます(複数のレンジにまたがっても 1 回です)。参加者ごとに、置いた数・壊した数・活動時間を残します。範囲が 0 個のプロジェクトは何も数えないので、設定し忘れてサーバー全体を数えることはありません。全域を数えるには `--all` が必要です。
- **巻き戻しログ**: 誰が・いつ・どこで・何を置いた/壊したかを、SQLite に非同期で記録します。範囲・人・期間で検索でき、確認のうえで巻き戻せます(管理者のみ、1 回の件数に上限あり)。
- **全員向けサイドバー**: 管理者が 1 つのランキングを全員のサイドバーに出せます。あとから入った人にも出ます(`/tsmp sidebar all`)。個人の設定は書き換えず、終わると元に戻ります。
- **個人向けの表示**: ブロック種別ごとのセッション集計、自分だけのサイドバー、手持ちブロックの個数と範囲内の残りを出すボスバー・アクションバー。どれもプレイヤーごとにオン・オフできます。
- **ランキングボード**: ワールドに `TextDisplay` のボードを置けます。更新はチャンクが読み込まれているときだけです。
- **PlaceholderAPI**: `%tsmp_...%` を提供します(任意の依存)。
- **タブ補完**: 入力位置に合わせて、既存のプロジェクト・レンジ・エリア・ボード・ブロック・項目・プレイヤー名を出します。権限は位置ごとに確かめ、前方一致を先に、そのあと部分一致で並べます。キャッシュはしません。
- **わかりやすいエラー**: 存在しないプロジェクトやエリアを指した項目には、そう伝えて作り方を示します。種類が違うときは使える種類を並べ、例には今ある項目を使います。
- **CSV 出力**: ランキングを CSV に書き出します。
- **不正集計の対策**: 同じブロックを短時間で「置いてすぐ壊す」「壊してすぐ置く」と、数から取り消します。ピストン・TNT・クリエイティブ・`/fill` は、それぞれ数えるかを設定で選べます。
- **サーバーへの負荷が小さい**: メインスレッドでは DB に触りません。集計はメモリでまとめて書き込み、エリア判定はチャンク単位の AABB 索引で行います。

## 導入

Paper 26.3 と Java 25 が必要です。PlaceholderAPI は任意で、プレースホルダーを使うときだけ要ります。

1. [Releases](https://github.com/Lapius7/TSMP-Scoreboard-plugin/releases) から `tsmp-scoreboard-0.2.0.jar` を取り、`plugins/` に入れます。
2. サーバーを再起動します。`plugins/TSMP-Scoreboard/` に `config.yml`・`lang.yml`・`tsmp.db` ができます。
3. プロジェクトを始めます: `/tsmp project start <名前>`
4. 範囲を足します。`/tsmp wand` で棒を受け取り、左クリックで 1 点目、右クリックで反対側の角を選んで `/tsmp project area <名前> add` を実行します。座標でも指定できます: `/tsmp project area <名前> add <ワールド|all> x1 y1 z1 x2 y2 z2`
5. 表示します: `/tsmp board create <id> project.<名前>.place`。自分だけなら `/tsmp sidebar project.<名前>.place` です。

0.1.0 からの更新は自動です。エリアに結び付けていたプロジェクトはそのエリアを範囲として引き継ぎ、全域を数えていたプロジェクトは全域のままです。戻せるように、先に `tsmp.db` をコピーしておくと安心です。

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
| `/tsmp sidebar all <項目> [タイトル] [world:<名前>] [area:<名前>] [rows:<数>]` / `sidebar all off` | `tsmp.sidebar.all`(OP) | 1 つのランキングを全員のサイドバーに出す、または止める |
| `/tsmp hud [off\|actionbar\|bossbar]` | `tsmp.use` | 手持ちの個数と、エリアの残りを表示 |
| `/tsmp area list\|types\|info\|progress\|stats\|top\|inside <名前>` | `tsmp.use` | エリアの閲覧 |
| `/tsmp area create\|redefine\|type\|tp\|reset\|delete <名前>` | `tsmp.area`(OP) | エリアの管理(選択は `pos1` / `pos2` / `wand`) |
| `/tsmp project list\|info\|top\|report [名前]` | `tsmp.use` | プロジェクトの閲覧 |
| `/tsmp project start <名前> [エリア\|--all]` | `tsmp.project`(OP) | プロジェクトを始める(終了済みなら再開)。既存のエリアを紐づけるか、`--all` で全域を数える |
| `/tsmp project area <名前> list\|add\|link\|remove\|all` | `tsmp.project`(OP) | プロジェクトの範囲の管理。`add` で直方体を足す(棒または座標)、`link` で既存エリアを紐づけ、`remove <範囲> confirm`、`all on\|off` |
| `/tsmp project end\|reset\|delete <名前>` | `tsmp.project`(OP) | 終了・リセット・削除(`reset`・`delete` は `confirm` が必要) |
| `/tsmp log lookup [p:<名前>] [a:<エリア>] [t:<1h>] [r:<半径>]` | `tsmp.log`(OP) | ブロックログの検索 |
| `/tsmp log rollback <同じ条件>` のあと `/tsmp log confirm` | `tsmp.rollback`(OP) | 巻き戻し(確認は 30 秒以内。中止は `/tsmp log cancel`) |
| `/tsmp board list\|create\|remove\|move\|set\|refresh` | `tsmp.board`(OP) | ランキングボードの管理 |
| `/tsmp export [項目\|all]` | `tsmp.export`(OP) | `plugins/TSMP-Scoreboard/exports/` に CSV を書き出し |
| `/tsmp reload` / `/tsmp status` | `tsmp.reload`(OP) | 設定と lang の再読み込み、内部状態の表示 |

`tsmp.admin` は、上の OP 権限をすべて含む親ノードです。タブ補完には、実行者が使えるものだけが出ます。

### プロジェクトと範囲

プロジェクトが親で、数える直方体がその**範囲(レンジ)**です。`project area add` で作った範囲はプロジェクトのもので、`<プロジェクト>-1`、`<プロジェクト>-2` のように名前が付きます。`project area link` は、`/tsmp area create` で作った既存のエリアを使い回します。そのエリアを削除すると、プロジェクトからも外れます。

- 同じプロジェクトの範囲どうしは重ねられません。複数の範囲に入るブロックも 1 回しか数えません。
- 終了したプロジェクトは編集できません。もう一度 `project start` すると再開します。
- `project start`・`project area`・`reset`・`delete`・範囲の削除は、引数が足りない・違うときに使い方と例を出し、プロジェクト・範囲・エリアの名前を補完します。
- 項目の書き方は変わりません: `project.<名前>.place`、`area.<名前>.break` など。

### 全員向けサイドバー

`/tsmp sidebar all <項目> [タイトル] [world:<名前>] [area:<名前>] [rows:<数>]` で、1 つのランキングを全員のサイドバーに出します。あとから入った人にも出ます。`/tsmp sidebar all off` で終わります。もう一度 `sidebar all` を実行すると置き換わります。

- 個人の設定は書き換えません。放送中の `/tsmp sidebar off` は、その人の放送だけを隠します。放送が終わると、その人のサイドバーに戻ります。
- `sidebar.all.persist`(既定 on)で再起動後も続け、`sidebar.all.allow-personal-hide`(既定 on)で各自が隠せるかを選び、`sidebar.all.announce`(既定 on)で開始と終了を、実行者の名前つきで全員に知らせます。
- `/tsmp board` は変わりません。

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
| `%tsmp_progress_<エリア>%` / `remaining_<エリア>` | 進捗(%)、残りブロック数 |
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
| `sidebar.all.persist` / `allow-personal-hide` / `announce` | `true` / `true` / `true` | 全員向けサイドバー: 再起動後も続ける / 各自が隠せる / 開始と終了を知らせる |
| `project.idle-seconds` | `120` | これより長く手が止まった時間は、活動時間に入れない |
| `log.retention-days` / `log.max-rows` | `14` / `2000000` | ブロックログを残す期間と件数 |
| `rollback.max-blocks` / `blocks-per-tick` | `20000` / `500` | 1 回の巻き戻しの上限と速さ |
| `boards.interval-seconds` | `5` | ボードの更新間隔(読み込み済みチャンクのみ) |
| `hud.default` / `sidebar.default` | `off` | 新しいプレイヤーの初期状態 |

## テスト

別の Paper 26.3 サーバーに、このリポジトリに含まないテスト用プラグインを入れて確認しました。Proxy で作った擬似プレイヤーから、本物のコマンド実行とタブ補完を呼び、本物のブロックに対して `BlockPlaceEvent` を発火して確かめます。0.2.0 では、サーバーを 4 回起動して 233 項目が通りました(209 + 11 + 6 + 7)。内容は次のとおりです。

- 0.1.0 の DB からの更新(エリアに紐づいたプロジェクト、全域を数えるもの、終了済みのものを含む)
- プロジェクトと範囲の流れ(確認、エラー文、範囲の内側と外側の集計)
- 管理者・一般・権限なしの各位置でのタブ補完
- すべての項目指定コマンドで同じになる、項目エラーの文面
- 全員向けサイドバー(参加時の自動表示、個人設定との両立と隠す操作、置き換え、終了、world・area の絞り込み、再起動後の継続、`persist` と `allow-personal-hide` の切り替え)
- 0.1.0 の `lang.yml` をそのまま引き継いだ場合(廃止した残り時間の文面は既定値に戻る)

0.1.0 で行った 93 項目(集計、水増し対策、エリア、ログと巻き戻し、ボード、HUD の文字列)は、このリリースでは再実行していません。

**未検証のもの**:

- 実クライアントでの表示(サイドバー、ボスバー、アクションバー、棒のクリック)。26.3 に対応するクライアントライブラリがまだ無いので、プラグインが組み立てる文字列とスコアボードの行だけを確かめました。
- ピストンの計上。
- 開始・終了のお知らせ(`sidebar.all.announce`)。擬似プレイヤーはサーバーのオンライン一覧に載らないため、テストでは誰にも届きませんでした。
- 多数の実プレイヤーが同時に遊ぶときの動作。

## 注意点

- 集計は、このプラグイン自身の記録です。ゲーム標準の統計は使いません。
- 数え始めるのは、導入してからです。過去の作業は取り込みません。
- ブロックログは大きくなります。ディスクに合わせて `log.retention-days` と `log.max-rows` を決めてください。
