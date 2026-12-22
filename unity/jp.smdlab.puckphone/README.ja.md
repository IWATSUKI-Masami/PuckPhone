# PuckPhone SDK for Unity

[English](README.md) | **日本語**

XREAL AURA のパックの上に画面を出すアプリ（PuckPhone の対応アプリ）を、Unity で作るためのパッケージです。
Unity のカメラの絵を、PuckPhone（ホスト）がパックの表面・空間・手帳型ケースのフタに表示し、タッチと傾きを届けます。
XR 用のパッケージは要りません（XR はホストが受け持ちます）。

- 確認済み：Unity 6000.6.11f1、URP、IL2CPP / ARM64、Vulkan
- AURA 実機で確かめたのは、パック・空間・フタの画面、タッチ、傾き、フタの角度、`PopOut`、空間への 3D モデルの表示です。`Hover` と、パックの上に置く 3D モデルは実機では未確認です。
- 必要なもの：Android Build Support、AURA に入れた PuckPhone（`host`）0.2 以上
- Kotlin 版の SDK もあり、機能と呼び名をそろえています。

## 始め方

1. **Window > Package Manager > ＋ > Install package from git URL** に
   `https://github.com/IWATSUKI-Masami/PuckPhone.git?path=/unity/jp.smdlab.puckphone` を入れる
   （配布ファイル `jp.smdlab.puckphone-<版>.tgz` があれば **Install package from tarball** でもよい）。
2. **File > Build Profiles** で Android に切り替える。
3. **Edit > Project Settings > PuckPhone** で「Fix All」を押す。アプリの名前と画面の大きさもここで決める。
4. 自分のシーンを Build Profiles の Scene List に入れてビルドする。
5. APK を AURA に入れ、アイコンを押す。裏で PuckPhone が起動し、このアプリだけがパックに出る。PuckPhone の帯の「Close」で終わる。

マニフェストへの登録（サービスとアイコン）は、ビルドのときに自動で行われます。PuckPhone が入っていなければ、アイコンを押したときに案内が出ます。
設定の **Open On Puck** を切ると、アイコンで Unity のふつうの画面が開きます（権限を取るときなど）。

**サンプル**：Package Manager の **Samples** から「Ball Tray」を入れると、主な機能の例を見られます（URP と Input System が必要）。
`BallTray` シーンを Scene List の先頭に入れてビルドしてください。フタの画面も試すなら、設定の Cover Screen を
600 x 1300 にします。`PutModel` / `MoveModel` と `Hover` はサンプルでは使っていません。

## 画面

カメラ（または Canvas）の **Target Display** で、出す場所を選びます。

| Target Display | 場所 | 大きさ |
|---|---|---|
| Display 1 | パックの画面 | 幅 540 px の縦長（ホストが決める） |
| Display 2 | 空間の大きな画面 | 設定の Space Screen。0 なら出ない |
| Display 3 | 手帳型ケースのフタ | 設定の Cover Screen（例 600 x 1300）。0 なら出ない |

出ていない画面のカメラは、`IsSpaceShown` / `IsCoverShown` を見て止めておくと無駄がありません。

## スクリプトから使う

```csharp
using PuckPhone;

void Update()
{
    // パックを傾けた向きに物が転がる（カメラが +z を向いている場合）
    if (PuckPhoneApp.Gravity != Vector3.zero) Physics.gravity = PuckPhoneApp.Gravity;
}
```

| 名前 | 内容 |
|---|---|
| `Gravity` | パックの画面から見た重力（m/s²）。x は右、y は画面の上、z は画面の奥が正 |
| `IsSpaceShown` / `IsCoverShown` | 空間・フタの画面が出ているか |
| `CoverOpeningDeg` | フタの開き角度（180 = 平ら、0 = 閉じた状態）。届くまでは `null` |
| `Hover` | 触れずにかざした指の位置。設定の Pointer を App にしたときだけ届く |
| `PopOut()` | 空間の画面をパックから飛び出させる |
| `ShowModel()` / `HideModel()` | 3D モデル（glb、200,000 バイトまで、0.01〜3 m）をパックの上か空間に出す／すべて消す |
| `PutModel()` / `MoveModel()` | 3D モデルを画面上の位置に置く／動かす。同時に 8 個、名前は 1〜64 文字、位置は ±8192 px まで |
| `Close()` | アプリと PuckPhone を終える。`Application.Quit()` の代わりに使う。保存は先に済ませる |

タッチはふつうのタッチスクリーンとして届くので、Input System や uGUI のボタンがそのまま使えます。
Editor や、ふつうの画面で開いたときは、値は届かず、呼び出しは何もしません。

`ShowModel` の `glb` は、`.glb` ファイルを `名前.glb.bytes` に変えて `TextAsset` として入れると `bytes` で渡せます。

## 注意

- **Resolution Scaling は Disabled（既定）のままにし、`Screen.SetResolution` も使わないでください。** `PutModel` と `Hover` の
  位置がずれます。
- **眠っている Rigidbody は、重力の向きが変わっても動き出しません。** 傾きで転がす物は `sleepThreshold = 0` にしてください。
- フタのカメラには、ほかの画面の Canvas が写らないようにしてください（離れた場所に置くか、レイヤーを分ける）。
- 透過型のグラスなので、黒や暗い色は透けて見えます。明るい背景を使ってください。
- Unity は `Activity` のないサービスとして動きます。ソフトキーボード、権限の確認、`Activity` を前提にしたプラグイン
  （広告、ログインなど）は使えません。権限は、一度 Open On Puck を切ってビルドし、開いて許可しておきます（上書きで入れ直しても残ります）。
- アプリを閉じるか、別のアプリに切り替えると、Unity のプロセスごと終わります。残したいデータはこまめに保存してください。
  戻ると最初から起動し直します（約 3 秒）。
- Android XR などの XR プラグインは、このアプリでは有効にしないでください。
- SDK は、画面を頼んできた相手が本当に PuckPhone 本体かどうかを、まだ確かめていません。AURA に悪意のあるアプリが入っていると、PuckPhone のふりをして、アプリの画面を表示させたり、操作したりできてしまいます。パスワードや個人的なメモなどを扱うアプリは、この確認が入るまで作らないことをお勧めします。
