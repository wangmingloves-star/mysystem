<h1 align="center">
  <img src="docs/app-icon.svg" width="42" height="42" align="absmiddle" alt=""> 我的系统
</h1>

<p align="center">
  <strong>一款能离线使用的 Android 成长手帐</strong><br>
  给学习计时，用照片和声音写手记，给自己安排一次小冒险。<br>
  每次记录，都有机会点亮地图上的新地标，或给小屋添一件收藏。
</p>

<p align="center">
  <a href="https://github.com/wangmingloves-star/mysystem/releases/download/v0.4.1/mysystem-0.4.1.apk"><img src="docs/download.svg" width="244" height="48" alt="直接下载 Android 安装包 v0.4.1"></a><br>
  Android 7.0 及以上 · 24.1 MiB · 无需注册<br>
  <a href="#下载与安装">安装说明</a>　·　<a href="https://github.com/wangmingloves-star/mysystem/releases/latest">最新版本</a>　·　<a href="docs/guide.md">使用指南</a>
</p>

<p align="center">
  <img src="docs/screenshots/today.png" width="28.4%" alt="今天，松山晨雾主题下的今日冒险、两分钟专注和随手记">
  &nbsp;
  <img src="docs/screenshots/map.png" width="30%" alt="山野地图，沿着河流查看学习点亮的灯塔和冒险解锁的营地">
  &nbsp;
  <img src="docs/screenshots/cabin.png" width="30%" alt="星空主题下的小屋，书架、窗台、墙面和书桌上摆着收藏">
  <br>
  <sub>今天 · 山野地图 · 我的小屋<br>Android 模拟器截图，地图和小屋使用了 92 个记录日的示例数据。</sub>
</p>

## 下载与安装

1. 在安卓手机上点 **[下载最新版 APK](https://github.com/wangmingloves-star/mysystem/releases/download/v0.4.1/mysystem-0.4.1.apk)**。也可以打开 [Releases](https://github.com/wangmingloves-star/mysystem/releases/latest)，在 **Assets** 下选择以 `.apk` 结尾的文件。
2. 打开下载好的 `mysystem-0.4.1.apk`，按系统提示安装。若系统询问安装来源，请先确认文件来自本仓库。
3. 打开「今天」，点「先做两分钟」开始专注，或在「随手记」里选几张照片，点「保存」。

**从旧版升级**　先到「设置与备份 → 导出完整备份」。v0.4.1 与 v0.4.0 签名一致，可以直接更新。遇到签名冲突时请保留原应用，避免卸载后丢失本机记录。

<details>
<summary>查看 v0.4.1 安装包校验值</summary>

本仓库提供的是本地调试签名的 Android 安装包，应用 ID 为 `com.mysystem.app`。

| 文件 | 大小 |
| --- | ---: |
| `mysystem-0.4.1.apk` | 25,251,802 字节 |

SHA-256

```text
b8548f3c92e692ecb26712f4a3cd69922ab531393681e2b38e7fc28f3c741432
```

</details>

## 从一件小事开始

- **学习**　把计划拆到每天，先专注两分钟。结束时给下次留一句话，回来就知道从哪儿继续。
- **冒险**　从 88 张本地灵感卡里抽一张，或把手记里想尝试的事变成一次冒险。完成后盖章，留下当时的发现。
- **随手记**　一次选多张原图，也可以只录一段声音。没力气写长文时，点一下心情或精力也算记录了一天。
- **足迹**　翻日历找回某一天，用关键词搜文字或录音转写，再按日期、照片、学习、冒险等条件筛选。

<p align="center">
  <img src="docs/screenshots/adventure.png" width="30%" alt="今日冒险，同一个问题可以选择三种不同的体验方式">
  &nbsp;
  <img src="docs/screenshots/focus.png" width="30%" alt="深色大字下的阅读计划和先做两分钟按钮">
  &nbsp;
  <img src="docs/screenshots/journal.png" width="30%" alt="同一条随手记保存三张照片，显示在当天的时间线中">
  <br>
  <sub>今日冒险 · 深色模式下的学习计划 · 多图手记</sub>
</p>

## 记录会怎样改变你的世界？

第一篇手记会点亮地图上的**繁花坡**，还会解锁一盆能摆在窗台上的花。第一次保存学习记录，河边的**引路灯塔**就亮了，书架上也有了藏书。点开地标，还能翻回当时的记录。

- **一天走一步。** 同一天做几件事都只前进一步。中断几天，已点亮的地标和收藏仍会保留。
- **收集和布置。** 点首页风景下方的「冒险地图 · 小屋收藏」，在地图和小屋之间切换。12 种收藏可以自动摆放，也可以自己更换或收起。
- **换一幅风景。** 右上角的调色盘里有 17 套主题。可以固定喜欢的风景，或每天自动换一幅，成长进度不变。

## 数据留在哪里？

日常记录默认保存在手机上。学习计时、手记、足迹和本地冒险都能离线用。

- **换手机前**，请导出完整备份并妥善保管。恢复前可以对比两边的记录数量，也可以先备份当前手机。恢复会替换本机资料。
- **连接 Windows** 需要另行准备配套客户端。配对后，App 会在前台定期尝试局域网同步。排期、心情、好奇清单和小屋布置等手机专属内容需要通过完整备份迁移。
- **AI 功能可选**，需自行配置 DeepSeek API Key。主动请求拆解计划、学习反馈或定制冒险时，相关内容会发送给模型服务。定制冒险时默认不附带最近的手记。
- **录音转写** 使用设备上的中文识别引擎，需要 Android 13 或更高版本及可用的本机识别服务。没有转写也能保存原声。

---

[使用指南](docs/guide.md) · [与 Windows 配对](docs/guide.md#与-windows-配对) · [本机开发与测试](docs/guide.md#本机开发) · [全部版本](https://github.com/wangmingloves-star/mysystem/releases)
