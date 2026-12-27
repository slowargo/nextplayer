# Next Player SMB：改动记录与经验教训

基于 Next Player `v0.22.0`（`5197261f2`），分支 `smb-subtitles`，日期 2026-12-27。

## 一、为什么改

目标是找一个能替代 MX Player 的开源播放器：直连 SMB、可排序、外挂字幕、多倍速、按住加速松手恢复。
Next Player 0.22.0 已基本满足，差两点：

1. SMB 视频不会自动加载同目录字幕（原代码对网络视频直接返回空列表）。
2. 长按加速功能有，但默认关闭。

其他候选没选的原因：mpvEx 的 SMB 列表固定按名称排序；mpvRx 功能最全，但按住时滑动会改倍速、上滑会锁定倍速，
不是单纯的“按住加速”。如果以后很看重 ASS 特效字幕，可以再考虑 mpvRx。

## 二、改了什么

### SMB 同名字幕

| 文件 | 作用 |
|---|---|
| `core/media/.../network/SmbSubtitles.kt` | 列目录、匹配字幕；用 URI 的 `#subtitle` 片段标记字幕 |
| `core/media/.../datasource/NetworkSubtitleDataSource.kt` | 播放到该视频时才读字幕，并转成 UTF-8 |
| `core/media/.../datasource/NextDataSourceFactory.kt` | 把带标记的 URI 分派给上面的数据源 |
| `core/media/.../network/NetworkUri.kt` | 新增 `isSmbUri` |
| `core/common/.../extensions/SubtitleText.kt` | 编码识别与解码 |
| `feature/player/.../extensions/NetworkSubtitle.kt` | 生成字幕轨道：格式、语言、名称、是否默认选中 |
| `feature/player/.../service/PlayerService.kt` | 接入点，`updatedMediaItemsWithMetadata` |

匹配规则：

- 支持 `srt`、`ssa`、`ass`、`vtt`、`ttml`，不区分大小写。
- `电影.srt` 和 `电影.任意内容.srt` 都算 `电影.mkv` 的字幕，完全同名的排最前，并默认选中第一条。
- 有 `Show.E01.mkv` 时，`Show.E01.srt` 只归它，不会同时挂到 `Show.mkv` 上。
- 从文件名识别语言，如 `chs`、`cht`、`zh-CN`、`eng`。

### 默认值与打包

- `PlayerPreferences.kt`：长按手势默认开启，倍速由 2.0 改为 3.0。松手恢复原速是原有逻辑，没有改。
- `app/build.gradle.kts`：`release-with-debug-signing` 的版本名加 `-smb1`。
- `app/src/release-with-debug-signing/`：应用名改为 “Next Player SMB”。
- 包名是 `dev.anilbeesetti.nextplayer.release`，可与官方版共存。

## 三、关键设计决定

- **不提前下载字幕。** 点开一个 SMB 视频，整个文件夹都会进播放列表。所以每个目录只列一次，字幕等播放到时再读。
- **查找字幕用独立的短连接。** `NetworkSessions` 只保留一个客户端，切换服务器会断开旧连接，共用会中断正在播放的视频。
- **只做 SMB。** `FtpClient` 列目录和查大小共用一条控制连接，播放时并发列目录有风险；其他协议也没有测试条件。
- **用 URI 片段传递“这是字幕”和指定编码。** 片段不会发给服务器，也不影响以原始 URI 作为字幕 ID。

## 四、验证结果

真机为华为 CET-AL00（Android 12），服务端是临时搭的 SMB 服务：

| 项目 | 结果 |
|---|---|
| SMB 浏览、播放、切到下一集 | 通过 |
| GBK 编码 SRT | 自动加载，无乱码 |
| ASS | 自动加载，颜色样式正确 |
| 没有字幕的视频 | 正常播放 |
| 长按 | 按住 3.0，松手回到 1.0 |

单元测试 591 个，失败 6 个。原版 `v0.22.0` 在同一台 Windows 上失败的也是这 6 个，与改动无关：

- `GetFolderTreeMediaUseCaseTest`：4 个 `folderNewVideosCount_*`
- `M3UParserTest.readsAbsoluteFileUri`
- `PlaylistDetailViewModelTest.fileRefreshReplacesItemsAndPreservesSavedName`

推测是测试里的路径写法不兼容 Windows，没有深入查。`ktlintCheck` 通过。

**没有验证的：** 真实 NAS、超大目录、默认倍速 1.5 与长按 3 倍的组合、其他手机。

## 五、已知限制

- 只认用 `.` 分隔的后缀，`电影_zh.srt`、`电影-zh.srt` 不会匹配；也不找 `Subs/` 之类的子目录。
- 视频内嵌字幕如果也标了“默认”，可能优先于外挂字幕，需要手动切换。
- 开始播放前多一次连接和列目录，服务器慢时会多等一会儿。
- 字幕超过 32 MB 会报错；字幕读取失败时是否影响视频播放，没有测过。
- 极短的 GBK 文本仍可能识别错，可在字幕设置里手动指定编码。
- 签名用的是仓库自带的公开调试密钥，只适合自用，不要拿去分发。分发还需遵守 GPLv3，提供源码。

## 六、经验教训

### 需求与判断

1. **功能存在不等于默认开启。** 看源码有长按加速就说“现成符合”，真机一测倍速没变，才发现默认是关的。
   以后确认功能时要连默认值一起查。
2. **单元测试代替不了真机。** 上面这个问题，591 个单元测试一个都没报。
3. **失败的测试要和原版对比，不要猜。** 拿未改动的版本跑同样的测试，24 秒就能确认是不是自己造成的。

### 字幕编码

4. **测试失败时先怀疑代码，再怀疑测试。** “你好”两个字识别失败时，差点当成极端用例放过；
   换成正常的双语短字幕仍然失败，才确认是真缺陷：短 GBK 会被识别成泰文。
5. **编码识别的顺序：** 先严格按 UTF-8 解，失败再用识别库；如果识别成单字节编码，再检查是否几乎全是常用汉字。
   改完要用俄、法、泰、韩、日文反向验证，避免误伤。

### Windows 构建

6. **`sdkmanager.bat` 的包名带 `;`，会被 `cmd` 拆成多个参数。** 报错是 `Package platforms not found`。
   把包名写进文件，用 `--package_file` 传入。
7. **命令接了管道后，退出码是最后一个命令的。** `gradlew ... | tail` 失败也会返回 0。先写日志文件，再单独看退出码。
8. **后台编译时不要改代码。** 编译会混入改到一半的文件，结果作废。基线对比要用单独的目录。

### 真机与 SMB 测试

9. **先验证测试工具本身。** 播放一直缓冲时，用没有字幕的视频做对照，再用另一个客户端读文件，
   很快确认是测试用的 SMB 服务有问题，而不是播放器。
10. **impacket 的 `smbserver` 在 Windows 上要打补丁：** 文件要强制以二进制方式打开，否则提前读到文件尾；
    读到文件尾时要返回标准的 `SMB2Error`，否则 smbj 报 `Unable to deserialize SMB2 Packet Data`。
11. **用 `adb reverse` 把端口经 USB 转给手机，** 服务只监听 `127.0.0.1`，不用开放局域网，也不需要管理员权限。
12. **操作别人的手机前先约好时间。** 自动点击和读取界面时，前台可能已经切到其他应用。
    每次操作前检查焦点窗口，读取界面时只保留目标应用的内容。

## 七、怎么重新构建

工具链在 `F:\git-dev\android-toolchain`，没有修改系统环境变量。在 Git Bash 里：

```bash
source /f/git-dev/android-toolchain/env.sh
cd /f/git-dev/nextplayer
./gradlew ":app:assembleRelease-with-debug-signing"
./gradlew testDebugUnitTest ktlintCheck --continue
adb install -r app/build/outputs/apk/release-with-debug-signing/app-arm64-v8a-release-with-debug-signing.apk
```

`-r` 覆盖安装会保留已保存的连接和设置。

## 八、合并上游时注意

- **长按行为会变。** 0.23 测试版加入了“按住时左右滑动调速”。如果仍然只要按住加速，合并后需要去掉或关闭它
  （`TapGestureState.updateLongPressSpeed`）。
- **默认值会冲突。** 上游主分支已默认开启长按，倍速为 2.0，`PlayerPreferencesSerializerTest` 也按 2.0 断言，要保留 3.0 就得一起改。
- `PlayerService.updatedMediaItemsWithMetadata` 是最可能冲突的地方。
- 先看上游是否已支持网络字幕，如果支持了，优先用上游的实现，减少维护量。
