# Hands-On Kaleidoscope Cookery

在 Minecraft 1.21.1 里，用鼠标直接操作 Kaleidoscope Cookery 的厨具。把刀刃对准食材、用锅铲挑起一片肉翻面，或者拎起茶壶对着桌上的一只杯子斟茶。厨具的近景、手中物品和世界里的模型由 Diegesis 驱动，做菜使用游戏中已加载的配方和背包物品。

![铲起食材翻面，再握住锅柄颠锅](docs/showcase/wok.gif)

## 安装

1. 启动 Minecraft Java 版 **1.21.1** 的 NeoForge 实例。模组声明的 NeoForge 版本范围为 **21.1.253 至 21.1.x**，本项目在 **21.1.268** 上实测。
2. 下载 NeoForge 1.21.1 版的 [Diegesis 1.0.0-beta.21](https://www.curseforge.com/minecraft/mc-mods/diegesis/files/all) 和 [Kaleidoscope Cookery 1.7.0](https://modrinth.com/mod/kaleidoscope-cookery/version/1.7.0-neoforge%2Bmc1.21.1)。
3. 在发布页下载 `kitchenhands-neoforge-1.21.1-1.0.10.jar`，与两个依赖一起放进同一个实例的 `mods` 目录，移走旧版 KitchenHands，再启动游戏。[下载本模组 1.0.10](https://github.com/wangpeng19990310/hands-on-kaleidoscope-cookery/releases/tag/v1.0.10)

多人游戏中，在服务端也安装本项目可启用炉上分茶和逐杯斟茶的服务端同步。

## 操作

| 厨具 | 操作 |
| --- | --- |
| 砧板 | 放上食材后持刀瞄准虚线，左键下刀。按 **B** 切换摆料模式，左键逐层放料，右键收取成品。 |
| 炒锅 | 热锅后倒油、投料。持铲右键点击一片食材翻面，划半圈翻炒，提锅柄颠锅。 |
| 汤锅 | 加水或汤底，依配方投料，持锅盖合盖。做熟后揭盖，用配方指定的容器盛取。 |
| 茶壶 | 空手点壶盖，持水桶或茶料点壶口。茶煮好后可以在炉上分杯，也可以拿起壶，对准桌上的目标茶杯倒茶。 |
| 烤肉塔、石磨 | 点击烤肉塔对应层放肉或取肉。点击石磨投料，由牵引的动物驱动磨盘。 |
| 蒸笼、竹匾 | 在蒸笼放料、合盖、取食，或把食材放进竹匾上的一个空位，按原配方蒸制或晾晒。 |

右键厨具进入近景，潜行右键沿用厨具的普通交互。**F8** 可切换近景开关。两项按键均可在游戏的按键设置中修改。

## 实机动图

七段 GIF 均为 25 帧/秒，可单独打开。茶壶、汤锅和烤肉塔片段缩短了等待熟成的时间。

- [锅铲翻面与颠锅](docs/showcase/wok.gif) · [油壶倒油](docs/showcase/oil-pour.gif) · [汤锅注水、下米与装碗](docs/showcase/stockpot.gif)
- [茶壶注水、投茶与倒杯](docs/showcase/kettle.gif)
- [烤肉塔投料与取肉](docs/showcase/shawarma-spit.gif) · [石磨磨粉](docs/showcase/millstone.gif) · [砧板合成西瓜拼盘](docs/showcase/assembly.gif)

## 从源码构建

准备 Python **3.11 或更新版本**、包含 `javac` 的 **JDK 21 或更新版本**，以及已安装并启动过一次的 Minecraft 1.21.1 NeoForge 客户端。构建脚本从该实例读取启动器版本描述和已安装的映射库，以 Java 21 为目标编译。Python 仅使用标准库。

下面的 PowerShell 示例在项目根目录运行。把 `$gameRoot` 设为包含 `versions`、`libraries` 的目录，`$profile` 设为 `versions` 下实际版本文件夹名，`$deps` 设为保存两个依赖 JAR 的目录。

```powershell
$gameRoot = Join-Path $env:APPDATA ".minecraft"
$profile = "1.21.1-NeoForge"
$deps = Join-Path $gameRoot "mods"

python build.py --minecraft $gameRoot --profile $profile `
  --diegesis (Join-Path $deps "diegesis-neoforge-1.21.1-1.0.0-beta.21.jar") `
  --cookery (Join-Path $deps "kaleidoscopecookery-1.7.0-neoforge+mc1.21.1.jar") `
  --output-dir build
```

脚本默认从 `PATH` 查找 `javac`，也可用 `--javac` 指定其完整路径。生成的 `build/kitchenhands-neoforge-1.21.1-<版本>.jar` 可直接装入对应实例。版本号取自 [NeoForge 模组声明](src/main/resources/META-INF/neoforge.mods.toml)。

## 鸣谢与许可

原创程序代码、构建脚本和文档采用 MIT 许可证。交互、镜头、部分贴图和音效改编自 Pocky 的 Hands-On Delight 与 Hands-On Let's Do。森罗物语的厨具、物品及宣传片中出现的游戏素材适用各自的许可。[项目许可证](LICENSE) · [素材来源与宣传动图许可](THIRD_PARTY.md)
