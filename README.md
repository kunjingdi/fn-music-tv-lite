# 咔一下子音乐 · 轻装版（Android 4.0+）

给**老电视 / 老盒子**用的极简版。原生 Java 控件，一行网页都没有。

> 和 [咔一下子音乐 TV](../飞牛音乐TV) 是两个独立的 App：
> TV 版界面在 WebView 里，依赖 CSS 变量和 `async/await`，**7.0 以下跑不动**；
> 这个版本 `minSdk 14`，Android 4.0 起就能装。
> 包名 `com.junze.fntv.lite`，可以和 TV 版**并存安装**，互不覆盖。

---

## 为什么另起一个，而不是把 TV 版降门槛

TV 版整套界面是网页，实测有这些硬依赖：

| 依赖 | 用量 | 最低版本 |
|---|---|---|
| CSS 变量 `var(--x)` | 148 处 | Chrome 49（WebView 49） |
| `async/await` | 36 处 | Chrome 55 |
| flexbox | 42 处 | Android 4.4 才有 Chromium 内核 |

Android 4.0–4.3 的系统 WebView 是 2012 年的 WebKit 534，上面三条一条都不满足，
页面会直接塌成白底黑字。硬要兼容等于用老语法重画一遍界面 ——
所以这里干脆不用网页，改系统控件，顺带把老盒子扛不动的毛玻璃、动画、律动条全砍了。

---

## 有什么

- 连接飞牛 NAS（局域网 http，填地址/账号/密码，记住后自动登录）
- 曲库列表，**自动分页拉全**（飞牛单页上限 1000，实测 1379 首要两页）
- 搜索（歌名 / 歌手）
- 播放 / 暂停 / 上一首 / 下一首，放完自动下一首
- 进度条 + 时间
- 遥控器：`↑↓` 选歌，`OK` 播放，`←→` 切歌，`菜单` 跳到搜索框，`返回` 退回列表

**没有**：皮肤、歌词滚动、律动条、专辑墙、封面墙、歌词。这些是 TV 版的活，
老盒子上的闪退一大半也来自这些地方。

---

## 系统要求

- **Android 4.0（API 14）及以上**，横屏
- 只走局域网，不经过任何第三方服务器

---

## 编译

复用 TV 版的 JDK17 + Android SDK（`../飞牛音乐TV/tools`），不用另装：

```bash
export KS_PASS=你的签名密码
bash build_apk.sh
```

产物：`咔一下子音乐TV-轻装版-x.y.z.apk`（约 190 KB）。

产物里有 `sdkVersion:'14'`、`versionName` 直接读 `AndroidManifest.xml`，
不要手改脚本里的版本号。

### 签名

首次打包会生成 `fnmusic-lite.keystore`。
**这个文件务必单独备份** —— 丢了就再也签不出和已装版本一致的包，只能让用户卸载重装。

密码走环境变量，本机记在 `keystore.env`（已 gitignore，不进仓库）。

---

## 接口

和 TV 版共用一份 `FnApi.java`（authx 签名 / password-login / music-token），
只是这边不再需要本地 HTTP 代理，直接打 NAS：

```
POST {base}/music/api/v1/user/password-login   {username, password: sha256(密码), deviceId}
GET  {base}/music/api/v1/track/list?page=&size=
GET  {base}/music/api/v1/search/track?q=
GET  {base}/music/api/v1/track/stream?guid=      Range 请求，边下边播
```

全部要带 `authx` 请求头，登录后还要带 `Cookie: music-token=...`。

签名常量优先级：`assets/fn_config.json`（本机自用） → 空则运行时从 NAS 的 `/music/` 前端页面自动取。

### 已知限制

- **走 https 会放不出声**：`HttpURLConnection` 那边信任自签证书，但 `MediaPlayer` 的 https
  栈不认飞牛的自签证书。局域网内请用 `http://IP:5666`。
- **尚未在真机 4.0 上验证**：代码按 API 14 编译、接口链路用脚本跑通过了，
  但手边没有 4.0 的盒子，第一次装请留意登录和起播两步。

---

## 目录

```
android/
  AndroidManifest.xml          minSdk 14 / targetSdk 28
  java/com/junze/fntv/lite/
    MainActivity.java          全部界面 + 播放（单 Activity）
    FnApi.java                 签名 / 登录 / 从 NAS 取签名常量（和 TV 版同一份）
  res/                         图标 + TV banner
build_apk.sh                   aapt2 → javac → d8 → zipalign → apksigner
_verify_api.cjs                接口自测脚本（登录 / 列表 / 搜索 / 音频流）
```

---

## License

MIT，与 Windows 端、TV 端一致。
