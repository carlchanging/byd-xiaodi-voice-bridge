# VoiceBridge — 比亚迪小迪语音桥接腾讯车机地图

一个免 root、不改车机系统、不改地图 App 的独立 Android 桥接应用：伪装成「百度地图手机版」（`com.baidu.BaiduMap`），让比亚迪小迪把导航指令发到本应用，再由本应用转发给腾讯地图车机版（或其他选定地图），实现「对小迪说导航，实际用腾讯地图」，且腾讯地图日后升级无需改动本应用。

## 背景

比亚迪 DiLink 车机的小迪语音在导航时，会按百度地图协议发出如下链接（由 `com.byd.autovoice` 的 `BaiduMapApiImpl` 显式发往包名 `com.baidu.BaiduMap`）：

```
baidumap://map/direction?destination=name:天宝(地铁站)|latlng:23.053513,113.785148&coord_type=bd09ll&mode=driving&src=com.byd.autovoice
```

本应用占用 `com.baidu.BaiduMap` 包名后，小迪就会把这类导航链接交给它；应用解析出目的地名称与坐标，转换成腾讯车机版深链：

```
qqmap://wecarmap/routeplan?to=天宝(地铁站)&tocoord=23.047320,113.778679
```

其中 `coord_type=bd09ll`（百度 BD09 坐标）会先转换为 GCJ02 再交给腾讯。

> 前提：车机未安装真正的「百度地图手机版」`com.baidu.BaiduMap`（可与百度车机版 `com.baidu.naviauto` 共存）。比亚迪不校验第三方包签名，因此伪装包名可行。

## 功能

| 小迪指令 / 入口 | 桥接行为 |
|---|---|
| 「打开地图」/ 点桌面主图标 | 直接打开已选中的目标地图（默认腾讯车机版） |
| 「导航去 XXX」 | 解析 `baidumap://map/direction` 的 `destination=name:...\|latlng:lat,lng`，转腾讯 `routeplan` 深链（BD09→GCJ02） |
| 兼容 `bydautomap://`、`geo:`、`amapuri://` | 同样解析并转发 |
| 回家 / 去公司 | 走腾讯广播协议 `WECARNAVIAUTO_STANDARD_BROADCAST_RECV`，`KEY_TYPE=1004`（需在腾讯内已设置家/公司地址） |
| 只有名称无坐标 | 尝试 `routeplan?to=名称`，失败退回关键字搜索广播 `KEY_TYPE=3000` |
| 「语音桥设置」桌面图标 | 选择转发目标地图、查看「最近一次收到的语音指令」诊断信息 |

支持转发目标：腾讯智驾地图（车机版）、腾讯地图（手机版）、高德地图、百度车机版/手机版、BYD 定制高德（DiLink 4.0 / 5.0）。

## 安装与使用

1. 下载安装包，安装到车机（`adb install -r` 或车机文件管理器）：
   - **推荐**：从 [Releases](https://github.com/carlchanging/byd-xiaodi-voice-bridge/releases) 下载对应版本的 APK 附件（如 [v1.0](https://github.com/carlchanging/byd-xiaodi-voice-bridge/releases/download/v1.0/VoiceBridge-v1.0-debug.apk)）；
   - 也可使用仓库内 `apk/VoiceBridge-v1.0-debug.apk`。
2. 桌面会出现两个图标：
   - **百度地图手机版**：主图标，小迪「打开地图」及导航都用这个入口；
   - **语音桥设置**：点它选择实际转发目标地图、查看语音指令诊断。
3. 在小迪里把默认地图选为「百度地图手机版」（若已设为默认则无需再设）。
4. 对小迪说「导航去 XX」测试。

### 诊断

若导航异常，点「语音桥设置」查看「最近一次收到的语音指令」栏，会显示小迪发出的原始 `action / data / extras`。也可抓日志：

```bash
adb logcat -s VoiceBridge:V
```

## 版本规则

- `versionName`：对外版本号，从 `1.0` 开始；
- `versionCode`：整数，每次发版 +1，用于同签名覆盖安装；
- 产物命名：`VoiceBridge-v<versionName>-<debug|release>.apk`。

当前 APK 为 **debug 签名**，仅自用/测试。若对外正式分发，建议改用自有 release keystore 签名；注意换签名后无法覆盖安装，需先卸载旧版。

## 构建

需要 Android SDK（在 `local.properties` 配置 `sdk.dir`，该文件已加入 `.gitignore`）与 Gradle 8.4 / AGP 8.1.0：

```bash
gradle assembleDebug
```

产物：`app/build/outputs/apk/debug/VoiceBridge-v<version>-debug.apk`。

## 实现说明

- `BridgeActivity`：透明转发入口（同时是主 LAUNCHER），接住 `MAIN` 与各类导航 URI，解析后交给 `Router`；所有收到的 Intent 记录到 SharedPreferences 供诊断。
- `Router`：按所选目标地图分包构造转发 Intent / 广播，含 BD09↔GCJ02 坐标换算。
- `SettingsActivity`：独立 LAUNCHER 图标「语音桥设置」，选目标 + 诊断。

## 许可

MIT License（可按需修改）。
