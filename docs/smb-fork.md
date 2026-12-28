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
- `电影.srt` 和 `电影.任意内容.srt` 都算 `电影.mkv` 的字幕，完全同名的排最前，带 `forced` 的排最后（它只翻译少量对白），默认选中第一条。
- 有 `Show.E01.mkv` 时，`Show.E01.srt` 只归它，不会同时挂到 `Show.mkv` 上。
- `forced` 字幕不标语言，否则设置了首选字幕语言时，它会排到完整字幕前面。
- 从文件名识别语言，如 `chs`、`cht`、`zh-CN`、`eng`、`简体`；会跳过后面的 `sdh`、`default` 等说明。

### 字幕颜色

- 6 个预设：白（默认）、浅灰、黄、青、绿、橙，定义在 `SubtitleColor.kt`。都是浅色，因为文字带黑色阴影；没有做调色盘，免得选出看不清的颜色。
- 播放时的字幕面板可以直接选，立即生效；设置页也能选，并带深浅两种背景的预览。
- 字幕文件自带颜色时以文件为准，ASS 通常都带。想统一颜色，要关闭“嵌入样式”。
- 打开“系统字幕样式”后，颜色跟随手机系统，这个选项停用。
- 字号、粗体、背景也能在播放时的字幕面板里改，立即生效并保存，和设置页共用同一份设置。打开“系统字幕样式”后同样不显示。
- 拖动过字幕位置后，可以在同一个面板里点“重置字幕位置”；没拖动过时按钮是灰的。
- ASS 通常自带字号，开着“嵌入样式”时拖字号滑块可能没有反应，面板里有提示。
- 切到小窗时，播放器里打开的面板都会自动关闭，免得挡住画面。原来只关“播放信息”。
- SRT 可以用 `<font color="#FFFF00">` 指定颜色；ASS 的 `{\c&H…&}` 写在 SRT 里无效。

### SMB 客户端修复

原版的 SMB 客户端在播放时滑动快进会报 “无法播放视频 Source error”。涉及 `SmbClient.kt`、`NetworkSessions.kt`：

| 问题 | 后果 | 处理 |
|---|---|---|
| 关闭任一文件时，连整个共享的连接一起关掉 | 滑动快进时，新的读取被旧的牵连而失败 | 只关文件，断开服务器时才关共享 |
| 35 秒没有数据就断开，断开过程中仍报告“已连接” | 暂停一会儿再滑动，重试也一直失败 | 去掉闲置超时；单个请求仍限 30 秒 |
| 连接失效后不会自动恢复 | 网络波动后要退出重进 | 识别出连接失效后重新登录，并重试一次 |
| 读取失败抛的不是 `IOException` | 播放器不重试，直接报错 | 转成 `IOException` |
| 登录中途被取消，连接无人关闭 | 每次泄漏一条连接和一个线程 | 登录在后台做完，结果留给下次使用 |
| 线程被中断后，关闭文件的请求可能发不出去 | NAS 上的文件一直被占用 | 关闭前暂存中断标记，且不等应答 |
| 打开文件时不允许别人写入、改名、删除 | 播放时 NAS 上动不了该文件，也播不了正在下载的文件 | 改为全部允许 |
| 每次打开都先读 2 MB | 慢速网络下快进后等待变长 | 从 256 KB 起步，逐次加倍到 2 MB |

字幕也一并改了：读不出来时换成空字幕，视频照常播放；查找字幕最多等 8 秒；日志不再写入完整地址，以免带出密码。

### 播放性能与耗电（smb9）

- **每次打开文件少一次往返。** `NetworkClient.openSizedStream` 一次返回流和文件大小，SMB 在同一个句柄上完成，
  不再为了查大小多开一次文件。其他协议不变。
- **解码状态没变就不广播。** Media3 每次给 `sessionExtras` 赋值都会通知所有控制器和系统，内容相同也一样。
- **网络成段缓冲（实验，默认关闭）。** 设置 → 播放器里的开关，代码在 `BurstLoadControl.kt`。
  Media3 默认一直把网络缓冲补到 50 秒，Wi-Fi 难以休息；打开后缓冲到 90 秒才停，降到 35 秒再读。
  - 35 秒要大于 SMB 的 30 秒请求超时，否则撑不过一次断线重连。
  - 按约 144 MB 的缓冲上限计算，1 倍速超过约 33 Mbps，或倍速超过约 2.6 倍时没有收益。
  - 省电效果还没有实测，测过再决定是否默认开启。

### 默认值与打包

- `PlayerPreferences.kt`：长按手势默认开启，倍速由 2.0 改为 3.0。松手恢复原速是原有逻辑，没有改。
- `PlayerGestures.kt`、`PointerInputScope.kt`：按住加速时忽略手指移动，不再误触快进、音量和亮度。
- `app/build.gradle.kts`：`release-with-debug-signing` 的版本名加 `-smbN`，每次发布递增。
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
| MP4、MKV 连续滑动 12 次 | 通过（smb3；smb2 播 MP4 会报错） |
| 暂停 42 秒后再滑动 | 通过（smb3） |
| 字幕存在但读不出来 | 视频照常播放（smb3） |

单元测试 616 个，失败 6 个。原版 `v0.22.0` 在同一台 Windows 上失败的也是这 6 个，与改动无关：

- `GetFolderTreeMediaUseCaseTest`：4 个 `folderNewVideosCount_*`
- `M3UParserTest.readsAbsoluteFileUri`
- `PlaylistDetailViewModelTest.fileRefreshReplacesItemsAndPreservesSavedName`

推测是测试里的路径写法不兼容 Windows，没有深入查。`ktlintCheck` 通过。

**没有验证的：** 真实 NAS、超大目录、默认倍速 1.5 与长按 3 倍的组合、其他手机。

## 五、已知限制

- 只认用 `.` 分隔的后缀，`电影_zh.srt`、`电影-zh.srt` 不会匹配；也不找 `Subs/` 之类的子目录。
- 视频内嵌字幕如果也标了“默认”，可能优先于外挂字幕，需要手动切换。
- 开始播放前多一次连接和列目录，服务器慢时会多等一会儿，最多 8 秒；超时则不加载外挂字幕。
- 字幕超过 32 MB 或读取失败时不显示，也没有提示，只写日志。
- 服务器完全不应答时（如 Wi-Fi 中断），要等 30 秒超时才会重连。
- 每进入一层文件夹会新建一条 SMB 连接，返回后关闭。这是原有设计，没有改。
- 播放时没有申请 Wi-Fi 锁，熄屏后台播放网络视频可能中断，没有测过。CPU 唤醒锁由 Media3 默认申请。
- 后台播放时视频仍在解码，只是不显示，比较费电。
- 用 HW+ 播放时，读取出错不会自动重试，会直接报错。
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

### SMB 客户端

13. **smbj 对同一共享只有一个 `DiskShare` 对象，** 每次 `connectShare` 拿到的都是它，所以不能用完就 `close()`。
14. **`Connection.isConnected` 不可靠。** 断开过程要等服务器应答，这段时间它仍返回 true，共享却已经关闭。
15. **smbj 被中断时，不一定保留 `InterruptedException`。** 判断是否断线前，要同时看线程的中断标记，否则快进会被误当成断线。
16. **先用旧版重现，再换新版对比。** 只测新版通过，说明不了问题已经修好。
17. **检查结果为 0 时，先确认检查本身有效。** 有一次统计报错数得到 0，其实是读日志的命令写错了。
18. **测试服务器的限制会冒充性能问题。** impacket 默认每次最多读 64 KB，测出的 2 MB/s 与真实 NAS 无关。

临时用过的真实连接测试存放在 `F:\git-dev\android-toolchain\smbtest\livetests`，需要时复制到 `clients` 测试目录再运行。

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
