# Sony BRAVIA 解码兼容性记录

## 目标与已知背景

目标设备为 Sony BRAVIA K-85XR70（BRAVIA 4K AE2），Android 14 / API 34，只有 `armeabi-v7a` 32 位运行环境，使用 Mali-G57，面板为 4K。

已观察到 Steam Link 1.4.9 在该电视上播放 H.264 和 HEVC 时黑屏但鼠标可见，logcat 记录了 `c2.mtk.avc.decoder` / `c2.mtk.hevc.decoder`、low-latency 启用以及解码器反复重建。MiracastReceiver 也有输入队列满和丢帧现象。MX Player 使用普通文件播放可正常出画，说明本实验重点是流式解码配置与参数集时序。

本修复检验一个具体假设：MTK 解码器在 Moonlight 现有配置和运行期 CSD 提交方式下没有正常出画，而 UXPlay 的 configure-time CSD 方式能改善兼容性。2026-12-22 用户确认，使用本分支构建的 APK 已在目标电视上成功连接 PC 并显示串流画面，不再黑屏。下文记录源码对照、修改、构建与设备验证过程。

## 参考项目

参考 [gzhanlei/uxplay-android v1.2.1](https://github.com/gzhanlei/uxplay-android/tree/v1.2.1) 中的 [`VideoSink.java`](https://github.com/gzhanlei/uxplay-android/blob/v1.2.1/app/src/main/java/com/codelphi/airplay/VideoSink.java)。该版本先用普通 `MediaFormat.createVideoFormat()` 创建 decoder，在提取到完整参数集后重建 codec，并在 `configure()` 前传入 CSD。H.264 将 SPS/PPS 分别放入 `csd-0`/`csd-1`，HEVC 将 VPS/SPS/PPS 按顺序合并放入 `csd-0`。其解码配置没有添加 Moonlight 当前使用的低延迟和厂商参数。

## 源码差异

- `Game.java` 创建 `MediaCodecDecoderRenderer`，并将它注册到 `MoonBridge`。流启动时 `MoonBridge` 先调用 renderer 的 `setup()` / `start()`，收到网络视频数据后再调用 `submitDecodeUnit()`。
- `MediaCodecDecoderRenderer.initializeDecoder()` 在参数集到达前创建并启动 decoder。它通过 `createBaseMediaFormat()` 设置流分辨率、颜色和适配播放选项，然后 configure。
- Moonlight 原有路径在 `submitDecodeUnit()` 缓存 VPS/SPS/PPS，并在 IDR 的普通视频 NAL 前将参数集作为带 `BUFFER_FLAG_CODEC_CONFIG` 的输入缓冲提交。H.264 SPS 会先经过 Moonlight 现有的兼容性修补。
- `MediaCodecHelper.setDecoderLowLatencyOptions()` 逐步尝试 Android `low-latency`、MTK `vdec-lowlatency`、优先级/运行速率，以及 Qualcomm、HiSilicon、Exynos、Amlogic 的厂商扩展。此调用在新兼容模式下整体跳过，因此不会发送上述提示。
- UXPlay 收齐参数集后 stop/release 并重建 codec，将 CSD 放进 MediaFormat 后再 configure。Moonlight 保留自己的 SPS 修补、帧提交、渲染、分辨率和输入控制路径，只借用 configure-time CSD 的配置时序。

## 修改清单

- Gradle 构建开关默认允许兼容模式。运行时仅在设备 manufacturer 为 Sony 且实际选用的 codec 名称包含 `mtk` 时启用。`-PsonyBraviaDecoderCompat=false` 可构建关闭版本进行 A/B，其余设备继续保留 Moonlight 原有行为。
- 兼容模式不会调用 `setDecoderLowLatencyOptions()`，因此目标 Sony/MTK decoder 不会收到 Android/MTK low-latency key、优先级、运行速率或 vendor hints。关闭模式和未匹配设备继续沿用原逻辑。
- 参数集到齐后的首个视频 NAL 到达时，复用 renderer 现有线程静默屏障，等待所有 MediaCodec 使用线程停稳后释放并重建 decoder。
- H.264 configure 传入 Annex-B SPS/PPS，分别写入 `csd-0` 和 `csd-1`。HEVC 将 Annex-B VPS/SPS/PPS 按顺序合并写入 `csd-0`。使用当前流尺寸，不固定为 UXPlay 的 1920×1080。
- codec 已在 configure 收到 CSD 时跳过运行期重复的 codec-config 提交。参数集后续发生变化时，会再次安全重配置。
- 日志记录选择的 codec、兼容模式、低延迟参数发送状态、configure 是否携带 CSD、CSD 大小及重配置事件。
- 新增 `.github/workflows/sony-bravia-uxplay-compat.yml`。GitHub 托管 Ubuntu runner 使用 Java 17、Android SDK 37 和 NDK `30.0.16248370` 构建 `assembleNonRootDebug`，只打包 `armeabi-v7a`。APK 不发布到商店，不需要私有签名密钥，并作为 30 天 artifact 上传。

## 构建结果

工作流在 push 到实验分支、针对 `master` 发起 PR 或手动触发时运行。runner 直接使用 `/usr/local/lib/android/sdk` 中预装的 command-line tools，并安装 `platforms;android-37.0`、`build-tools;37.0.0` 和 `ndk;30.0.16248370`。构建步骤会解析 APK 的 package metadata、验证 APK 签名，并检查 APK 中的 native library 目录只有 `armeabi-v7a`。

原实验分支的成功构建 Run [50854371291](https://github.com/zeroooi/moonlight-android/actions/runs/50854371291) 对应代码提交 `a2dea8a3ee2e8b4adc60ba1e1d1a4229b7c836ba`，结论为 `success`。Artifact [sony-bravia-uxplay-nonroot-debug-armv7a](https://github.com/zeroooi/moonlight-android/actions/runs/50854371291/artifacts/17460777437)（ID `17460777437`）的 ZIP 为 6,395,070 bytes，内含 `app-nonRoot-debug.apk`，大小 6,836,436 bytes，SHA-256 为 `c57666afbf380aa0be844430cf6153d074bb7721f260670322b286a3d91c95f3`。`aapt` 和 `apksigner` 验证结果为 package `com.limelight.debug`、versionName `12.2`、versionCode `315`、minSdk `21`、targetSdk `36`、compileSdk `37`，native-code 只有 `armeabi-v7a`，APK `lib/` 目录也只有 `lib/armeabi-v7a`。v1/v2 调试签名均通过验证，证书 DN 为 `CN=Android Debug`。针对上游最新 `master` 适配后的分支会由同一工作流再次构建。

针对上游最新 `master` 适配后的构建也已成功。Run [52335734532](https://github.com/zeroooi/moonlight-android-braviafix/actions/runs/52335734532) 对应代码提交 `5e2e354c75696fb76313f8860dce5fface65c965`。Artifact [sony-bravia-uxplay-nonroot-debug-armv7a](https://github.com/zeroooi/moonlight-android-braviafix/actions/runs/52335734532/artifacts/18066118235)（ID `18066118235`）的 ZIP 为 5,884,678 bytes，内含 APK 6,321,553 bytes，SHA-256 为 `00b5c3c424dddc6642c3c807bc215a86536fb4dd2ead0cec1fddb0d7b46c64de`。已确认 package `com.limelight.debug`、versionCode `315`、versionName `12.2`、compileSdk `37`、native-code 和 `lib/` 目录均只有 `armeabi-v7a`，v1/v2 APK 签名验证通过。此为上游代码适配版的构建验证，尚未在电视重新安装验收。

本地等价构建命令如下：

```sh
./gradlew --no-daemon assembleNonRootDebug \
  -PtargetAbi=armeabi-v7a \
  -PsonyBraviaDecoderCompat=true
```

默认 APK 路径为 `app/build/outputs/apk/nonRoot/debug/app-nonRoot-debug.apk`，应用 ID 为 `com.limelight.debug`。

## ADB 安装与设备验收

从 GitHub Actions artifact 解压取得 APK 后：

```sh
adb devices
adb install -r app-nonRoot-debug.apk
adb shell pm path com.limelight.debug
```

如果已安装过同包名的实验版但签名不匹配，先卸载旧实验包再安装。此 APK 使用调试签名，包名为 `com.limelight.debug`，与商店版不是同一个应用包。

建议在电视和 Moonlight 主机都打开日志记录，分别尝试 H.264、HEVC，并覆盖常用的 1080p 与 4K 流配置。观察是否持续出画、画面冻结/黑屏、帧率、丢帧、解码器重启和输入延迟。抓取日志示例：

```sh
adb logcat -c
adb logcat -v time | grep -E 'Sony/MTK compatibility|Decoder configuration|Decoder configure CSD|Using codec|CodecException|Decoder recovery'
```

预期日志应说明实际 decoder 名称、兼容模式启用、低延迟 MediaFormat 参数关闭、首次 configure 未携带 CSD，以及收到完整参数集后以 CSD 重建并 configure。HEVC 应显示单个 `csd-0`，H.264 应显示 `csd-0` 和 `csd-1`。测试结束请保留完整日志和 Moonlight stream 设置，方便与关闭兼容模式的构建对照。

## 设备实测结果

2026-12-22，已将本构建（`com.limelight.debug`，`armeabi-v7a`）安装到目标电视，并成功连接 PC 显示串流画面，黑屏问题消失。实测设备为 Sony BRAVIA K-85XR70（国行 BRAVIA 4K AE2），Android 14（API 34），仅 32 位 `armeabi-v7a`。

这是用户确认的设备端验证结果。该次设备实测使用的是上述原实验分支构建。上游最新 `master` 适配版已重新成功构建，设备复测仍待进行。H.264 与 HEVC、不同分辨率/码率的组合、音频、输入延迟及长时间稳定性尚未逐项系统测量。

## 已知限制

- 仅在一台目标型号（Sony BRAVIA K-85XR70）上实测成功；其他索尼型号、固件或厂商设备尚未验证。
- 当前 build workflow 只构建 `armeabi-v7a` debug APK。它适合手动侧载，不是商店发布包，也没有为 Play Store 签名。
- configure-time CSD 的数据来自 Moonlight 当前流的 IDR 参数集。编码格式、主机端编码设置或具体 MTK 固件差异仍可能影响结果。
- 该实验不会修改视频传输协议、游戏手柄/USB 输入、Surface 渲染目标或网络设置。
