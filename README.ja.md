<div align="center">

<p align="center"><a href="README.md">English</a> | <b>日本語</b></p>

<h1 align="center">TSMP-Scoreboard</h1>

<h3 align="center">建築・採掘サーバー向けの、ランキング・ゾーン・プロジェクト・巻き戻しログ。</h3>

<p align="center">ブロックの設置・採掘・整地を、自前の SQLite で数える Paper 26.3 プラグインです。ランキング、ゾーンごとの進捗を表示し、変更の巻き戻しもできます。Tech SMP 向けに作りました。</p>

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

TSMP-Scoreboard は、プレイヤーが置いた・壊した・整地したブロックを、プレイヤー別・ブロック種別・ゾーン別・プロジェクト別に数えます。データはすべてプラグイン自身の SQLite に保存し、ほかのプラグインのデータは読みません。コマンド、メッセージ、表示もすべてこのプラグイン内にあり、メッセージは `lang.yml` で変えられます(既定は日本語)。

## 機能

- **ランキング**: 設置・採掘・整地の合計と、ブロック種別ごとの順位を出します(`/tsmp top`、`/tsmp block`)。
- **ゾーン**: 選択ツール(棒)または座標で、直方体の範囲を作ります。ゾーンごとに設置・破壊・整地の数を数えます。ゾーンには種別(全体・建築・整地・採掘)があり、数える操作を切り替えられます。
- **進捗**: サイドバーと HUD に、ゾーンの進捗(%)と残りブロック数を出します。サイドバーの項目はその項目の種類で数え、`project.<name>.break` なら壊した数を範囲の体積に対して出します。
- **プロジェクト**: 期間を区切った集計で、数える範囲(レンジ)を自分で持ちます(開始・終了・リセット)。`/tsmp project area` で直方体を 1 つ以上足すと、その中だけを数えます(複数のレンジにまたがっても 1 回です)。参加者ごとに、置いた数・壊した数・活動時間を残します。範囲が 0 個のプロジェクトは何も数えないので、設定し忘れてサーバー全体を数えることはありません。全域を数えるには `--all` が必要です。項目 `time` はサーバー全体でも記録します(以前は空のままでした)。サイドバーで記録が無いときは「記録なし」だけでなく、理由(プロジェクト未開始・終了済み・範囲なし、`move` は `count.piston` が無効)と次の操作を出します。
- **巻き戻しログ**: 誰が・いつ・どこで・何を置いた/壊したかを、SQLite に非同期で記録します。範囲・人・期間で検索でき、確認のうえで巻き戻せます(管理者のみ、1 回の件数に上限あり)。
- **全員向けサイドバー**: 管理者が 1 つのランキングを全員のサイドバーに出せます。あとから入った人にも出ます(`/tsmp sidebar all`)。個人の設定は書き換えず、終わると元に戻ります。
- **個人向けの表示**: ブロック種別ごとのセッション集計、自分だけのサイドバー、手持ちブロックの個数と範囲内の残りを出すボスバー・アクションバー。どれもプレイヤーごとにオン・オフできます。
- **複数項目の表示**: サイドバー・ボード・HUD に、複数の項目を同時に出せます(`level,mined,block.STONE`)。ラベル(`iron=block.IRON_ORE`)と、`project.<name>.break.IRON_ORE` のようなブロック指定も使えます。作り直さずに `edit` でその場で変えられます。
- **ランキングボード**: ワールドに `TextDisplay` のボードを置けます。見出し・行数・並べ方・更新間隔・大きさ・背景をボードごとに変えられます。更新はチャンクが読み込まれているときだけです。
- **チャットの画面**: 使い方のエラーには、使えるサブコマンドを 1 行ずつクリックできる形で、今ある名前を使った例つきで出します。`/tsmp help` はグループ分けとページ送りがあり、権限のないものは隠します。一覧は名前をクリックできる表で、危険な操作には `[確認する]` `[やめる]` のボタンが出ます。色と文面は `lang.yml` で変えられ、コンソールには色なしの文字で出します。
- **PlaceholderAPI**: `%tsmp_...%` を提供します(任意の依存)。
- **タブ補完**: 入力位置に合わせて、既存のプロジェクト・レンジ・ゾーン・ボード・項目・プレイヤー名を出します。`block.`・`placed.`・`project|zone.<name>.break|place.` の後ろでは、記録のないブロックも含め、置けるブロックすべてを候補にします。`edit remove|move|label` には項目の番号が出ます。権限は位置ごとに確かめ、前方一致を先に、そのあと部分一致で並べます。キャッシュはしません。
- **わかりやすいエラー**: 存在しないプロジェクトやゾーンを指した項目には、そう伝えて作り方を示します。種類が違うときは使える種類を並べ、例には今ある項目を使います。
- **CSV 出力**: ランキングを CSV に書き出します。
- **不正集計の対策**: 同じブロックを短時間で「置いてすぐ壊す」「壊してすぐ置く」と、数から取り消します。ピストン・TNT・クリエイティブ・`/fill` は、それぞれ数えるかを設定で選べます。
- **棒のプレビュー**: 棒を持っている間、選択範囲を本人にだけ見えるパーティクルで囲みます。棒は範囲選択専用で、捨てると消え、クラフトの素材、チェストなどへの収納、額縁への設置はできません。
- **サーバーへの負荷が小さい**: メインスレッドでは DB に触りません。集計はメモリでまとめて書き込み、ゾーン判定はチャンク単位の AABB 索引で行います。

## 導入

Paper 26.3 と Java 25 が必要です。PlaceholderAPI は任意で、プレースホルダーを使うときだけ要ります。

1. [Releases](https://github.com/Lapius7/TSMP-Scoreboard-plugin/releases) から `tsmp-scoreboard-0.9.0.jar` を取り、`plugins/` に入れます。
2. サーバーを再起動します。`plugins/TSMP-Scoreboard/` に `config.yml`・`lang.yml`・`tsmp.db` ができます。
3. プロジェクトを作ります: `/tsmp project create <name>`
4. 範囲を足します。`/tsmp wand` で棒を受け取り、左クリックで 1 点目、右クリックで反対側の角を選んで `/tsmp project area <name> add` を実行します。座標でも指定できます: `/tsmp project area <name> add <world|all> x1 y1 z1 x2 y2 z2`
5. 数え始めます: `/tsmp project start <name>`。`start` は、作成済みで範囲のあるプロジェクトにだけ使えます(`--all` なら全域)。
6. 表示します: `/tsmp board create <id> project.<name>.place,project.<name>.break`。自分だけなら `/tsmp sidebar project.<name>.place` です。

0.7.0 からの更新: DB は自動で移行します(スキーマ 5。`/tsmp import` の記録用の表が増えます)。移行した DB は 0.7.0 では開けないので、戻す可能性があれば先に `tsmp.db` を写しておいてください。`lang.yml` は新しい既定値に置き換わり、元のファイルは `lang.yml.old` に残ります。編集していた内容は手で戻してください。`time` の表示は `12h 34m` の形に変わります。

0.4.0 からの更新は何もいりません。スキーマの変更はなく、ボードの `table` は描き方が変わるだけです。プロジェクト・ゾーンの範囲内でのブロック別の数(`project.<name>.break.IRON_ORE`)は 0.4.0 から記録しています。0.4.0 より前の分は、これらの項目では 0 から数えます。

0.4.x からの更新: DB の変更はありません。`lang.yml` は 0.5.0 の既定値(`vars` の文言が増えます)に置き換わり、元のファイルは `lang.yml.old` に残ります。編集していた内容は手で戻してください。

0.3.0 からの更新: DB は自動で移行します(スキーマ 4。ボードに見出し・並べ方・更新間隔・大きさ・背景の列が増えるだけで、既存のボードとプロジェクトはそのまま動き、実行中のプロジェクトも数え続けます)。`project start <name>` は、無いプロジェクトを作らなくなりました。先に `project create` を使ってください。`lang.yml` は 0.4.0 の既定値に置き換わり、元のファイルは `lang.yml.old` に残ります。

0.1.0 からの更新は自動です。0.3.0 から、`area` コマンドと `area.<name>.<kind>` の項目指定は `zone` に、`log` の `a:` と `sidebar all` の `area:` は `z:` と `zone:` に変わり、旧名は使えません(権限 `tsmp.area` と設定キー `area-types` は変わりません)。古い `lang.yml` は `lang.yml.old` に改名され、新しい既定値で作り直されます。編集していた内容は手で戻してください。ゾーンに結び付けていたプロジェクトはそのゾーンを範囲として引き継ぎ、全域を数えていたプロジェクトは全域のままです。戻せるように、先に `tsmp.db` をコピーしておくと安心です。

> [!NOTE]
> テストは、Paper 26.3 のテスト鯖で、擬似プレイヤーから本物のブロックイベントを発火して行いました([テスト](#テスト)を参照)。0.9.0 のサイドバーと項目の補完は、26.3 の公式クライアントでも確かめました。HUD は組み立てた文字列だけを確かめています。

## コマンド

`/tsmp`(別名 `/tsmpscore`)。`/tsmp help [page]` で、使えるコマンドだけが出ます。`/tsmp help <command>` で個別の詳細が見られ、引数が足りない・違うときは、使えるサブコマンドを 1 行ずつクリックできる形で出します。危険な操作には `confirm` が必要です(チャットには `[確認する]` `[やめる]` のボタンが出ます)。`<>` は必須、`[]` は省略できます。

| コマンド | 権限 | 内容 |
|---|---|---|
| `/tsmp me [player]` | `tsmp.use`(全員) | 自分(または指定した人)の統計 |
| `/tsmp top <metric> [page]` | `tsmp.use` | 項目別ランキング(`mined`、`placed`、`level`、`move`、`time`、`playtime`、`ping`、`kills`、`deaths`、`health`、`block.STONE`、`placed.STONE`、`zone.<name>.<kind>`、`project.<name>.<kind>`) |
| `/tsmp block <block>` | `tsmp.use` | 1 種類のブロックのランキング |
| `/tsmp session [reset]` | `tsmp.use` | 今回の作業をブロック別に集計(自分だけに表示) |
| `/tsmp sidebar [off\|session\|<metric,metric...>]` | `tsmp.use` | 自分だけのサイドバーを切り替え。項目はコンマ区切り(`level,mined`、`playtime,ping`) |
| `/tsmp sidebar edit <action> [value]` | `tsmp.use` | 自分のサイドバーをその場で変える: `items`・`add`・`remove`・`move`・`label`・`title`・`rows`・`mode`(`self` = 項目ごとに自分の値と順位、`rank` = 項目ごとの上位表) |
| `/tsmp sidebar all <metric,metric...> [title] [world:<name>] [zone:<name>] [rows:<count>] [mode:<mode>]` / `sidebar all edit <action>` / `sidebar all off` | `tsmp.sidebar.all`(OP) | ランキングを全員のサイドバーに出す、その場で変える、止める |
| `/tsmp hud [off\|actionbar\|bossbar]` | `tsmp.use` | 手持ちの個数と、ゾーンの残りを表示 |
| `/tsmp hud edit <action>` / `hud edit reset` | `tsmp.use` | HUD に複数の項目を出す(`items`・`add`・`remove`・`move`・`label`) |
| `/tsmp zone list\|types\|info\|progress\|stats\|top\|inside <name>` | `tsmp.use` | ゾーンの閲覧 |
| `/tsmp zone create\|redefine\|type\|tp\|reset\|delete <name>` | `tsmp.area`(OP) | ゾーンの管理(選択は `pos1` / `pos2` / `wand`) |
| `/tsmp project list\|info\|top\|report [name]` | `tsmp.use` | プロジェクトの閲覧 |
| `/tsmp project create <name>` | `tsmp.project`(OP) | プロジェクトを作る。まだ数えません |
| `/tsmp project start <name> [zone\|--all]` | `tsmp.project`(OP) | 作成済みで範囲のあるプロジェクトの集計を始める(終了済みなら再開)。無いプロジェクトはヒントつきのエラー。`ゾーン` で既存のゾーンを紐づけ、`--all` で全域を数える |
| `/tsmp project area <name> list\|add\|link\|remove\|all` | `tsmp.project`(OP) | プロジェクトの範囲の管理。`add` で直方体を足す(棒または座標)、`link` で既存ゾーンを紐づけ、`remove <range> confirm`、`all on\|off` |
| `/tsmp project end\|reset\|delete <name>` | `tsmp.project`(OP) | 終了・リセット・削除(`reset`・`delete` は `confirm` が必要) |
| `/tsmp log lookup [p:<name>] [z:<zone>] [t:<1h>] [r:<radius>]` | `tsmp.log`(OP) | ブロックログの検索 |
| `/tsmp log rollback <same filters>` のあと `/tsmp log confirm` | `tsmp.rollback`(OP) | 巻き戻し(確認は 30 秒以内。中止は `/tsmp log cancel`) |
| `/tsmp board list\|info <name>` | `tsmp.use` | ボードの一覧、または 1 つの設定の表示 |
| `/tsmp board create <name> <metric,metric...> [rows]` | `tsmp.board`(OP) | いまの位置にボードを作る |
| `/tsmp board edit <name> <action> [value]` | `tsmp.board`(OP) | ボードをその場で変える: `items`・`add`・`remove`・`move`・`label`・`title`・`rows`・`mode`(`rank` / `table`)・`interval`・`scale`・`bg`・`here` |
| `/tsmp board clone <name> <new-name>` / `remove <name>` / `move <name>` / `refresh` | `tsmp.board`(OP) | 複製、削除(確認つき)、自分の位置へ移動、再描画 |
| `/tsmp vars [player] [filter] [page]`(別名 `placeholders`) | `tsmp.use`、他人は `tsmp.vars.others`(OP) | `%tsmp_…%` の変数を、説明と現在値つきで分類して一覧表示(基本・ブロック別・ゾーン・プロジェクト・順位・全体合計・今回の作業)。絞り込みはグループ名・名前の一部・ゾーン名・プロジェクト名・`block.*` のような `*` つきの指定で、`*` つきなら値が 0 のブロックも出ます。名前をクリックすると入力欄に入り、ホバーで使える場所が分かります。`vars <variable>` で 1 つの詳細(説明・上位3・PAPI 表記・コマンド例) |
| `/tsmp vars export [player]` | `tsmp.export`(OP) | 変数一覧を CSV で書き出し |
| `/tsmp export [metric\|all]` | `tsmp.export`(OP) | `plugins/TSMP-Scoreboard/exports/` に CSV を書き出し |
| `/tsmp import <plan\|vanilla\|confirm\|cancel\|undo\|status>` | `tsmp.import`(OP) | 過去データの取り込み(プレビュー・バックアップ・取り消し) |
| `/tsmp reload` / `/tsmp status` | `tsmp.reload`(OP) | 設定と lang の再読み込み、内部状態の表示 |

`tsmp.admin` は、上の OP 権限をすべて含む親ノードです。タブ補完には、実行者が使えるものだけが出ます。

### メニューと平易な名前

引数なしの `/tsmp` は、すべての機能へ届くクリック式のメニューを開きます(管理項目は権限のある人にだけ見えます)。`/tsmp sidebar`・`top`・`hud`・`zone`・`board`・`project` も、引数なしならエラーではなく専用のメニューか手順の案内を出します。`/tsmp admin` は管理ツールの一覧です。未知のサブコマンドには一番近いものを提案します。0.6.x までのコマンド名はすべてそのまま使えます。

項目は従来の語に加えて平易な名前でも指定できます。`掘った数`/`mined`、`置いた数`/`placed`、`整地数`/`level`、`移動距離`/`move`、`活動時間`/`time`、`ピストン`/`piston`、`プレイ時間`/`playtime`、`キル数`/`kills`、`死亡数`/`deaths`、`体力`/`health`。`sidebar 消す`・`今回` は `off`・`session` と同じです。`top <block>`(例 `top STONE`)で1種類のブロックのランキングを見られます。

### 記録の仕様

全体の記録(`mined`・`placed`・`level`・`move`・`time`・`piston`)は 0.7.0 の起動時から積み上がり、サイドバーを出しても作り直されません。プロジェクトとゾーンはそれぞれの開始から記録します。

- **`time`(活動時間)**: オンラインで活動している間、1秒ごとに1秒を加えます。活動とは、`project.idle-seconds`(既定 120 秒)以内のブロックの設置・破壊、ブロックをまたぐ移動、チャットです。立ち止まったままの放置では増えません。いるゾーンと実行中のプロジェクトにも加わります。
- **`playtime`(プレイ時間)**: オンラインでいる間の通算で、放置も含みます。`playtime:today` は今日の分、`playtime:active` は `time` と同じ、`playtime:session` は参加してからの時間です。
- **`kills`・`deaths`**: 倒した Mob とプレイヤーの数、死んだ回数です。
- **`ping`・`health`**: 今の通信の遅延と体力です。保存せず、順位はオンラインの人だけで付けます。ping は小さい順に並べ、低・普通・高を色で分けます。
- `playtime`・`kills`・`deaths` の通算は、最初の起動時にゲーム標準の統計から引き継ぎます。`playtime:today` は導入した時点から数えます。
- 新しい5項目(`playtime`・`ping`・`kills`・`deaths`・`health`)は全体の値だけで、ゾーンとプロジェクト別には出せません。
- **`move`(移動距離)**: 歩く・走る・泳ぐ・飛ぶで動いたブロック数です(1回の移動の水平・垂直距離の合計)。乗り物、テレポート、ワールド移動、クリエイティブ(`count.creative` が無効のとき)、1回で 10 ブロックを超える移動は数えません。端数は持ち越すので、ゆっくり歩いても取りこぼしません。
- **`piston`**: ピストンが動かしたブロック数で、独立した項目です(`count.piston` が必要)。以前は `move` でした。
- 値がまだ無い項目は `あなた 0 (これから記録)` と出し、「記録なし」は本当に対象が無いとき(プロジェクトが未開始・終了済み・範囲なし・削除済み)だけです。

### プロジェクトと範囲

プロジェクトが親で、数える直方体がその**範囲(レンジ)**です。範囲に名前はありません。`project area <name> list` で `1.`、`2.` … の番号と大きさを一覧し、`add` では「計 N 箇所・合計 X ブロック」を返します。`remove <number> confirm` で 1 つ消すと、後ろの番号が繰り上がります。範囲はゾーンではないので、`/tsmp zone` にも `zone.<name>.<kind>` にも現れません。プロジェクト全体の数は `project.<name>.<kind>` で見ます。`project area link <zone>` で、既存のゾーンを範囲の 1 つとして足せます。そのゾーンを削除すると、プロジェクトからも外れます。

- 同じプロジェクトの範囲どうしは重ねられません。複数の範囲に入るブロックも 1 回しか数えません。
- 終了したプロジェクトは編集できません。もう一度 `project start` すると再開します。
- `project start`・`project area`・`reset`・`delete`・範囲の削除は、引数が足りない・違うときに使い方と例を出し、プロジェクト・範囲・ゾーンの名前を補完します。
- 項目の書き方は変わりません: `project.<name>.place`、`zone.<name>.break` など。

### 複数項目と `edit`

項目はコンマで区切ります: `/tsmp board create hall level,mined,block.IRON_ORE`、`/tsmp sidebar level,mined`、`/tsmp sidebar all level,mined`。上限は `display.max-items`(既定 5、最大 8)です。ラベルは `=` の前に書きます(`iron=block.IRON_ORE`)。ブロック指定は最後にブロック名を足します(`project.<name>.break.IRON_ORE`、`zone.<name>.place.STONE`)。

- **ボード**: `rank` は項目ごとのランキングを縦に並べ、`table` は 1 人 1 行で項目を横に並べて最初の項目で順位を付けます。項目が 1 つなら従来どおりです。
- **サイドバー**: `self`(複数項目の既定)は項目ごとに自分の値と順位を出し、`rank` は項目ごとの上位表を出します。項目が 1 つなら従来どおりのランキングです。
- **HUD**: 項目ごとに自分の値を出します。
- `edit` の操作: `items <a,b>`・`add <metric>`・`remove <number|label|metric>`・`move <metric> <position>`・`label <number> <label|reset>`・`title <text|reset>`・`rows <count>`・`mode <mode>`。ボードはさらに `interval <seconds>`・`scale <count>`・`bg <0-255>`・`here` が使えます。変更はすぐ反映され、保存されます。最後の 1 項目は外せません。

### 全員向けサイドバー

`/tsmp sidebar all <metric,metric...> [title] [world:<name>] [zone:<name>] [rows:<count>] [mode:<mode>]` で、ランキングを全員のサイドバーに出します。あとから入った人にも出ます。`/tsmp sidebar all off` で終わります。もう一度 `sidebar all` を実行すると置き換わります。

- 個人の設定は書き換えません。放送中の `/tsmp sidebar off` は、その人の放送だけを隠します。放送が終わると、その人のサイドバーに戻ります。
- `sidebar.all.persist`(既定 on)で再起動後も続け、`sidebar.all.allow-personal-hide`(既定 on)で各自が隠せるかを選び、`sidebar.all.announce`(既定 on)で開始と終了を、実行者の名前つきで全員に知らせます。
- `/tsmp sidebar all edit <action>` で、放送を止めずにその場で変えられます。

### ゾーンの種別

| 種別 | 数える操作 | 進捗の基準 |
|---|---|---|
| `all`(全体) | 設置・破壊・整地・移動 | 置いた数 |
| `build`(建築) | 設置・破壊 | 置いた数 |
| `level`(整地) | 破壊・整地 | 整地した数 |
| `mine`(採掘) | 破壊 | 壊した数 |

種別は `config.yml` の `area-types`(キー名は旧称のまま)で定義します。変更や追加ができます。

### 過去データの取り込み

`/tsmp import plan|vanilla`(権限 `tsmp.import`、OP)で、TSMP を入れる前の記録を取り込みます。

| 取り込み元 | 反映先 | 内容 |
|---|---|---|
| `plan`(`plugins/Plan/database.db`) | 活動時間 | セッションの長さ − AFK 時間をプレイヤーごとに合計。`--before yyyy-MM-dd` でその日より前に終わったセッションだけ。この場合も TSMP の今の値を引くので、TSMP が数え始めた後の分だけ少なく足されます。 |
| `vanilla`(`<ワールド>/players/stats/*.json`) | 掘った数(ブロック別と合計)・整地数・移動距離 | `minecraft:mined`、歩く・走る・しゃがむ・泳ぐ・飛ぶ・エリトラの距離(m、乗り物は除く)。 |

取り込めないもの: Plan のキル・死亡、バニラのプレイ時間(放置を含むため)、置いた数・ピストン(バニラ統計にブロックを置いた数がない)。ゾーン・プロジェクトへは入りません(古いデータに座標がないため)。

1. `/tsmp import plan` でプレビュー(項目・人数・増える量)を出します。この時点では何も変わりません。
2. `/tsmp import confirm`(または [確認する] ボタン、120 秒以内)で、DB を `plugins/TSMP-Scoreboard/backups/` へ `VACUUM INTO` でバックアップしてから加算します。
3. 足すのは不足分(元の値 − TSMP がすでに数えた値)だけなので、TSMP が記録済みの期間は二重になりません。同じ元は 1 回だけ取り込めます(`imports` テーブルに記録)。
4. `/tsmp import status` で取り込み済みを確認、`/tsmp import undo plan|vanilla` でその取り込みが足した分だけ引きます。取り込み分は `imports` に別記録で、ブロックログ・巻き戻しとは別です。

### 巻き戻し

- 新しい順に戻します。ログの記録と現在の状態が一致するブロックだけを戻すので、あとから別の人が変えた場所には触りません。
- `tsmp.rollback` が必要で、30 秒以内の確認が要ります。`rollback.max-blocks`(既定 20000)を超える件数は拒否します。1 tick あたり `blocks-per-tick`(既定 500)ブロックずつ戻します。
- **ブロックエンティティの中身(チェスト、看板、旗など)は戻りません。** 戻るのはブロックの種類とブロックデータだけです。

## プレースホルダー

PlaceholderAPI が必要です。識別子は `tsmp`、`<spec>` は `/tsmp top` と同じ項目名です。

| プレースホルダー | 値 |
|---|---|
| `%tsmp_<spec>%` | プレイヤーのその項目の値(`%tsmp_mined%`、`%tsmp_block.STONE%`、`%tsmp_playtime_today%` など) |
| `%tsmp_rank_<spec>%` | プレイヤーの順位(なければ `-`) |
| `%tsmp_top_name_<n>_<spec>%` / `%tsmp_top_value_<n>_<spec>%` | `n` 位の名前と値 |
| `%tsmp_label_<spec>%` | 項目の表示名 |
| `%tsmp_progress_<zone>%` / `remaining_<zone>` | 進捗(%)、残りブロック数 |
| `%tsmp_zone%` / `%tsmp_zone_type%` / `%tsmp_project%` | いるゾーン、その種別、進行中のプロジェクト |
| `%tsmp_total_<metric>%` | 項目のサーバー全体の合計 |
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
| `ping.interval-seconds` | `3` | ping を読み直す間隔(秒) |
| `ping.good-below` / `ping.bad-from` | `80` / `180` | この値未満は緑、この値以上は赤、間は黄 |
| `log.retention-days` / `log.max-rows` | `14` / `2000000` | ブロックログを残す期間と件数 |
| `rollback.max-blocks` / `blocks-per-tick` | `20000` / `500` | 1 回の巻き戻しの上限と速さ |
| `boards.interval-seconds` | `5` | ボードの既定の更新間隔(読み込み済みチャンクのみ)。ボードごとに `edit interval` で変えられる |
| `display.max-items` | `5` | サイドバー・ボード・HUD 1 つに出せる項目の数(1〜8) |
| `hud.default` / `sidebar.default` | `off` | 新しいプレイヤーの初期状態 |

## テスト

別の Paper 26.3 サーバーに、このリポジトリに含まないテスト用プラグインを入れて確認しました。Proxy で作った擬似プレイヤーから、本物のコマンド実行とタブ補完を呼び、本物のブロックに対して `BlockPlaceEvent` を発火して確かめます。0.5.0 では、サーバーを 4 回起動して 424 項目が通りました(396 + 15 + 6 + 7)。`/tsmp vars`(一覧・権限・絞り込み・詳細・CSV・タブ補完・PlaceholderAPI と同じ値)も含みます。範囲内のブロック別の数(範囲の内外、置く・壊す、全体の数との違い)と表の桁揃えも含みます。別に、0.3.0 の jar でボード・保存された全員向けサイドバー・個人のサイドバーと HUD を作ってから 0.4.0 に差し替える確認も行い、14 項目中 13 項目が通りました(残る 1 項目は期待する文言の誤りで、更新自体は成功しています)。内容は次のとおりです。

- プロジェクトの作成と開始の分離、複数項目のボード・サイドバー・HUD と `edit`、ブロック指定、すべてのコマンドの使い方・ヘルプ画面(権限のない人に見える範囲を含む)、編集したボードの再起動後の保持
- 0.1.0 の DB からの更新(ゾーンに紐づいたプロジェクト、全域を数えるもの、終了済みのものを含む)
- プロジェクトと範囲の流れ(確認、エラー文、範囲の内側と外側の集計)
- 管理者・一般・権限なしの各位置でのタブ補完
- すべての項目指定コマンドで同じになる、項目エラーの文面
- 全員向けサイドバー(参加時の自動表示、個人設定との両立と隠す操作、置き換え、終了、world・zone の絞り込み、再起動後の継続、`persist` と `allow-personal-hide` の切り替え)
- 0.1.0 の `lang.yml` をそのまま引き継いだ場合(廃止した残り時間の文面は既定値に戻る)

0.1.0 で行った 93 項目(集計、水増し対策、ゾーン、ログと巻き戻し、ボード、HUD の文字列)は、このリリースでは再実行していません。

0.6.0 の変更は、同じテスト鯖で手作業で確かめました(0.5.0 の自動テストは再実行していません)。確かめたのは、全ブロックの補完(50 件が約 4ms、`project.<name>.break.D` で DIRT が出る)、`edit` の新しい補完、破壊的コマンドの確認、進捗の修正(0.5.0 で再現し、0.6.0 で直り、再起動後も正しい値)です。

**未検証のもの**:

- 棒のパーティクル表示と棒の制限(捨てる・収納・クラフト)。擬似プレイヤーにはパーティクルが見えず、アイテムも動かせないため、実装しただけで動かしていません。
- 実クライアントでのボスバー・アクションバー・ボードの表示と、チャットや棒のクリック。プラグインが組み立てる文字列だけを確かめました。サイドバーと項目の補完は、0.9.0 で 26.3 の公式クライアントを使って確かめています。
- ボードの項目を横に並べる表(`table`)の桁は、`TextDisplay` が等幅フォントでないため厳密には揃いません。既定フォントの文字幅から空白の数を決め、名前を左、値を右に寄せて数ピクセル以内に近づけています。変わった文字を含む名前や、フォントを変えるリソースパックでは、ずれることがあります。項目ごとに 1 行で自分の値を見るには、サイドバー(`self`)を使います。
- ピストンの計上。
- 開始・終了のお知らせ(`sidebar.all.announce`)。擬似プレイヤーはサーバーのオンライン一覧に載らないため、テストでは誰にも届きませんでした。
- 多数の実プレイヤーが同時に遊ぶときの動作。

## 注意点

- 集計は、このプラグイン自身の記録です。ゲーム標準の統計は、`playtime`・`kills`・`deaths` の最初の値と `/tsmp import` にだけ使います。
- Geyser で参加した統合版の人の ping は、Geyser の `forward-player-ping` が `false` だと実際より小さく出ることがあります。
- 数え始めるのは、導入してからです。それより前の分は `/tsmp import` で取り込めます。
- ブロックログは大きくなります。ディスクに合わせて `log.retention-days` と `log.max-rows` を決めてください。
