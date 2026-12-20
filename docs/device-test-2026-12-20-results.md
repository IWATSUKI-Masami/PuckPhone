# 実機テストの結果（2026-12-20、AURA、ワイヤレス adb）

手順は [device-test-2026-12-20.md](device-test-2026-12-20.md)。録画と校正値は PC の `ProjectAura/AuraCalib-device/files/`、
ログは `ProjectAura/device-log-20261220.txt`（どちらも git の外）。

## まとめ

| 項目 | 結果 |
|---|---|
| パネルを空間に出す・毎フレーム動かす | ○（全空間を **managed** にして解決。下の「モード」） |
| グラスでボタンを押す | ○（同上） |
| 対応アプリの埋め込み・切り替え（SurfaceControlViewHost） | ○ 5 本とも bind・表示 |
| 重力センサー | ○ `android.sensor.gravity`。傾けると値が変わる |
| 手帳型の 2 画面と Fold | ○ フタの向きと表示の切り替え、前へ / 次へ（クリック・ドラッグ・2 本指） |
| パッドの生の信号 | ○ IQS9150、絶対座標 1440 × 2880（約 58 × 131 mm）、7 本指まで、2 本指を確認、x は端まで・y は 353〜2640 |
| パッドの入力をキャプチャで受け取る | × pointer capture は有効になるが、アプリに MotionEvent が 1 件も来ない（unmanaged・managed とも） |
| **パッドでパックの画面を操作する** | **○** キャプチャをやめ、空間ポインタのクリック・ドラッグと 2 本指のスクロールをタッチにした（下の「パッドの入力」）。手帳型・迷路・キーボード・動画で確認 |
| フィルムの追跡 | ArUco 15 mm が本命（動かして 96 %）。21 mm は視野内で途切れないが見えるマーカーが少ない。テラゾーは近くで正面のみ（38 %）、星空は誤検出のみ |
| レンズ校正 | ○ PC で rms 0.26 px、fx 870 / fy 873、画角 72.7 × 44.8°（3 回の録画、1155 枚）。端末の位置合わせは窓が頭に付いてこず不可 |
| 目の位置合わせ | ○ 頭の追跡が動く。カメラは頭の中心から右 −0.7・上 +2.2・前 2.3 cm（2 回目）、ばらつき 6.0 mm・0.83°（1 回目 8.5 mm） |
| 歪み補正を切れるか | 切れない（AuraCalib のログ） |

## モード：全空間は managed にする

`XR_ACTIVITY_START_MODE_FULL_SPACE_UNMANAGED` では、AURA は `SPATIAL_AUDIO` しか許さず、
子の PanelEntity は表示されず、メインの窓のボタンも押せなかった。`..._FULL_SPACE_MANAGED` にすると
`SpatialUI, 3DContent, PassthroughControl, AppEnvironment, SpatialAudio, SpatialActivityEmbedding` が許され、すべて動いた。
managed ではメインの窓が 1.76 倍で、activity space の原点にある（パネルはその周りに置く。うしろに置くと隠れる）。
パネルを `dimensions`（m）で作ると画素が足りずに切れるので、`pixelDimensions` で作る。

## パッドの入力：空間ポインタをタッチにする（午後に解決）

パックの画面（PanelEntity の View）には、AURA の空間ポインタがマウスとして届く（`src=0x2002`、`tool=3`）。

| パッドの操作 | 届くもの | アプリへ |
|---|---|---|
| 1 本指で滑らせる | HOVER_ENTER / MOVE / EXIT（ポインタが動く） | 黄色い輪を表示するだけ |
| クリック（押したまま動かす） | ACTION_DOWN / MOVE / UP（主ボタン） | その位置の指 1 本のタッチ。ドラッグもそのまま |
| 2 本指で滑らせる | ACTION_SCROLL（h・v は 1 前後、離したあとも慣性で減りながら続く。ポインタは動かない） | 指 1 本のドラッグに変換（1 単位 40 px、最後のスクロールから 120 ms で離す） |

- 2 本指のスワイプで動いた分は、パックの画面のカーソル（黄色い丸）のずれとして残す。クリックはカーソルの位置に届き、
  ポインタが画面の外に出るかアプリを切り替えると元に戻す（指を離すたびに空間ポインタへ戻ると「引っ張られる」と感じたため）。
- 手帳型のスワイプは、使ってみた感覚に合わせて **右へはらうと次へ** にした。
- パックの画面は揺らさず、つかんで動かせないようにした（クリックがパネルの移動に取られるため）。メインの窓の左に離して置く。
- 実装は `PhoneScreenView`（f133ed4、0685632、2c594a7）。

## パッドの入力がキャプチャでは届かない件

- `Capture (main)`：`requestPointerCapture` → `onPointerCaptureChanged(true)`、`dumpsys input` も `Pointer captured: true`
- 同時に `getevent` では `/dev/input/event5`（IQS9150）に 30 秒で座標 3280 件
- しかし `setOnCapturedPointerListener` にも `onTrackpad` にも何も来ない。白い丸（AURA の表示）は指に付いてくる
- `Capture (phone)` は PanelEntity の View にフォーカスがなく、要求が届かない
- 見立て：captured な入力の行き先（ポインタの画面の、フォーカスのある窓）が XR の合成の中で見つからない。
  次はキャプチャ以外（パックの画面の上のポインタの位置とクリックをタッチにする、XREAL や Android XR の入力 API）を試し、XREAL に問い合わせる

## 次にすること

1. ~~パッドの入力をアプリで受け取る~~ → 空間ポインタで解決。キャプチャ（指の絶対位置・複数の指）は XREAL に問い合わせる
2. AuraCalib を目線で使えるように作り直す（ガイドと確認を実物の上に重ねる。今日の camera_to_head を使う）
3. 柄のフィルムの照合を見直す
4. ~~今日のホストの修正を kotlin-reviewer にかける~~ 済み（指摘は f133ed4・2c594a7 で修正）
