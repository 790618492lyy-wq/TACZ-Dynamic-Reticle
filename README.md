# TACZ Dynamic Reticle

**给 TACZ 枪械模组加上《使命召唤：现代战争 2019》风格的动态准星与命中反馈。**

Minecraft 1.20.1 · Forge 47.4.20 · 纯客户端 · [MIT License](LICENSE)

---

TACZ Dynamic Reticle（TDR）是 [TACZ — Timeless and Classics Zero](https://github.com/MCModderAnchor/TACZ)
的一个纯客户端附加模组。它把 TACZ 已有的枪械散射数据实时换算成会「呼吸」的准星间距，
再把开火、命中、爆头、击杀变成看得见、听得到的即时反馈。

它不替换 TACZ 的枪械渲染，也不修改 TACZ 的任何游戏数据——只读取散射与后坐状态，
因此可以随时装卸，装上去就能用。

## 下载

- **GitHub Releases** → [最新版本](https://github.com/790618492lyy-wq/TACZ-Dynamic-Reticle/releases/latest)
- **CurseForge** → [TACZ Dynamic Reticle](https://www.curseforge.com/minecraft/mc-mods/tacz-dynamic-reticle)

装上就能用，只需把 jar 丢进 `mods/`：

| 需要 | 版本 |
|---|---|
| Minecraft | 1.20.1 |
| Forge | 47.4.20+ |
| **TACZ** | **1.1.5+（必需）** |

## 效果展示

### 击杀反馈

两个预设、腰射与瞄准各一段（GIF，1280×720 / 30fps，保持原始参数）：

| BF6 贴图 · 腰射 | BF6 贴图 · 瞄准 |
|---|---|
| <img src="docs/media/13-kill-bf6-hip.gif" width="420" alt="BF6 preset, hip fire"> | <img src="docs/media/12-kill-bf6-ads.gif" width="420" alt="BF6 preset, ADS"> |
| **矢量 · 腰射** | **矢量 · 瞄准** |
| <img src="docs/media/11-kill-vector-hip.gif" width="420" alt="Vector preset, hip fire"> | <img src="docs/media/10-kill-vector-ads.gif" width="420" alt="Vector preset, ADS"> |

### 命中反馈

| 爆头 · 腰射 | 非爆头 · 腰射 |
|---|---|
| <img src="docs/media/15-hit-headshot-hip.gif" width="420" alt="Headshot hit, hip fire"> | <img src="docs/media/17-hit-bodyshot-hip.gif" width="420" alt="Body hit, hip fire"> |
| **爆头 · 瞄准** | **非爆头 · 瞄准** |
| <img src="docs/media/14-hit-headshot-ads.gif" width="420" alt="Headshot hit, ADS"> | <img src="docs/media/16-hit-bodyshot-ads.gif" width="420" alt="Body hit, ADS"> |

### 各枪械的准星

准星间距随枪械类型的基底值、移动、散射与连发实时变化。同一套参数下，不同类型武器的静态间距并不相同。

| 手枪 | 步枪 | 机枪 | 霰弹枪 |
|---|---|---|---|
| <img src="docs/media/01-pistol.png" width="200" alt="Pistol crosshair"> | <img src="docs/media/03-rifle.png" width="200" alt="Rifle crosshair"> | <img src="docs/media/04-lmg.png" width="200" alt="LMG crosshair"> | <img src="docs/media/05-shotgun.png" width="200" alt="Shotgun crosshair"> |
| **狙击枪** | **精准步枪** | **重型武器** | **手枪（另一型号）** |
| <img src="docs/media/06-sniper.png" width="200" alt="Sniper crosshair"> | <img src="docs/media/07-marksman.png" width="200" alt="Marksman crosshair"> | <img src="docs/media/08-launcher.png" width="200" alt="Heavy weapon crosshair"> | <img src="docs/media/02-pistol-alt.png" width="200" alt="Alt pistol crosshair"> |

## 特性

### 动态准星

- 准星间距 = 枪械类型固定间距 + 移动增益 + 散射增益 + 开火脉冲弹簧
  - 直接读 TACZ 的 `InaccuracyType`（站立 / 潜行 / 移动 / 空中等）与配件的
    `InaccuracyModifier` 缓存，配件改了什么，准星立刻跟着变
  - 开火时叠加一个会回弹的脉冲弹簧，连发节奏看得出来
- 尺寸按**物理像素**计算，与 GUI 缩放无关，不同分辨率下大小一致
- 防重叠的几何下限：准星收缩到线宽、描边、中心点挤在一起时自动止步
- 姿态下限：站立与潜行各有各的最小间距，重武器静态圆环不套用
- 换枪、主手槽位变化、开火时立即清除检视状态，按住检视键不会让新枪继续隐藏
- 弹簧过渡，不是数值直跳

### 枪管跟随

准星间距会跟着枪口指向走。为了兼容不同版本的 TACZ 与武器动作模组，实现了两条路径：

| 路径 | 来源 | 说明 |
|---|---|---|
| `MuzzleRay` | 反射 Project Pneuma 的 `Scp5kWeaponMotion` | 物理瞄准模组在场时优先使用 |
| `MuzzlePose` | TACZ 的 `muzzleFlashPosPath` 链 | 默认路径，走模型骨骼 |

`FollowTracker` 按当前状态对两条路径的结果做归因加权，避免切换武器或动作时准星跳动。

### 命中反馈（两套并存，可随时切换）

在配置项 `[hitmarker] mode` 里切换：

**`VECTOR`** —— 自绘矢量实现
X 形命中、双杠爆头、红色击杀，参数全在 `[hitmarker]` 段。

**`BF6`** —— 贴图实现
- 每张贴图是 128×128 画布内的一段 45° 斜杠（爆头是双斜杠），
  渲染时靠 **4 象限 UV 镜像**把它拼成一个 X
- 动画按 InQuad（剩余）分两段：约 65ms 弹满 → 长保持 → 在 61% 处淡没；
  击杀用 InBack 大爆发
- 命中用普通 alpha 混合；击杀用**滤色（screen）**叠加，另存了预乘 alpha 副本
  `hm_kill_pma.png` / `hm_killhead_pma.png`——软边像素如果直接滤色会糊成整块
- 四个音效槽：命中（两个变体随机）、爆头、击杀、爆头击杀；55ms 待播槽，
  击杀会覆盖掉同一时间窗口内的命中音

### 游戏内设置界面

不用改配置文件也能调：主页 + 高级页，中英双语（`zh_cn` / `en_us`）。
主页固定底栏，高级页可恢复本页默认值。

## 环境要求

| 项目 | 版本 |
|---|---|
| Minecraft | 1.20.1 |
| Forge | 47.4.20+ |
| **TACZ** | **1.1.5+（必需，运行时依赖）** |
| Project Pneuma | 可选，装了会启用枪管跟随的 `MuzzleRay` 路径 |

纯客户端模组，服务端不需要安装（`displayTest="IGNORE_SERVER_VERSION"`）。

## 编译

TACZ 的 API 是编译期依赖，但**不随仓库分发**，需要自己准备一次：

```bash
# 1. 下载与游戏版本一致的 TACZ jar，放进 libs/
#    本项目开发时使用的是 TACZ Forge 1.20.1 1.2.0
mkdir libs
#    把 tacz-forge-1.20.1-<版本>.jar 放到 libs/ 下

# 2. 编译（Windows 用 gradlew.bat）
./gradlew build

# 产物：build/libs/tacz_dynamic_reticle-1.0.40.jar

# 3. 想直接在开发环境里跑
./gradlew runClient
```

`libs/` 已经在 `.gitignore` 里，编译依赖不会被提交。

## 配置

配置文件在 `config/tacz_dynamic_reticle-client.toml`，主要分组：

| 分组 | 作用 |
|---|---|
| `[reticle]` | 准星尺寸、线宽、描边、中心点、颜色、防重叠下限 |
| `[spread]` | 散射换算增益、开火脉冲弹簧、姿态下限 |
| `[follow]` | 枪管跟随开关与归因权重 |
| `[hitmarker]` | 矢量命中反馈（模式、时长、颜色、几何） |
| `[hitmarker_bf6]` | 贴图命中反馈（时长、缩放、透明度、连击窗口、音效开关） |

## 关于本项目的开发方式

**本项目的全部源码由 AI（大语言模型）辅助开发完成。**

- Java 源码（`src/main/java`，约 3700 行）由 AI 在人工指导下编写、迭代和调试
- 贴图与音效由 `tools/generate_assets.py` 程序化生成，不包含任何外部素材文件
  （脚本本身也在仓库里，素材可复现）
- 人类作者负责方向、需求、测试与最终取舍

把这一点写在这里，是为了让使用者和后续维护者清楚代码的来源与质量边界：
代码经过了完整的编译与游戏内验证，但没有传统意义上的第三方人工代码审查。
欢迎 issue 和 PR。

## 素材

仓库内的贴图（`textures/gui/bf6/*.png`）与音效（`sounds/bf6/*.ogg`）**全部由
`tools/generate_assets.py` 生成**——几何形状用距离场绘制，音效用正弦分音加滤波噪声合成。
想改风格就直接改脚本里的参数表然后重跑：

```bash
python tools/generate_assets.py
```

依赖 `numpy`、`Pillow` 和 `ffmpeg`（Minecraft 只认 Ogg Vorbis，脚本会自动转码）。

改贴图时注意：渲染层按内容包围盒裁 UV（见 `Bf6HitMarkers` 里的 `PIECE_*`），
脚本会把新图的内容 bbox 归一化到原来那几组尺寸，所以改形状不会让 X 的比例跑掉。
击杀贴图的预乘副本 `_pma` 必须和直通版同 bbox——脚本会自动一起重烘焙。

## 兼容性说明

为了在不引入 Mixin 的前提下拿到 TACZ 的内部状态，下面这些类是通过反射访问的。
TACZ 大版本更新时它们最可能先失效：

```
com.tacz.guns.client.event.RenderCrosshairEvent      # 抑制内建命中反馈
com.tacz.guns.client.gui.overlay.KillAmountOverlay   # 同上
com.tacz.guns.client.renderer.item.GunItemRendererWrapper
com.tacz.guns.client.renderer.item.ItemWrapper
com.tacz.guns.api.client.other.KeepingItemRenderer
com.tacz.guns.api.item.IGun
com.locknar.scp5ktacz.client.Scp5kWeaponMotion       # Project Pneuma（可选）
```

反射失败时都会静默降级，不会崩游戏——最差情况是内建命中反馈没被抑制，
出现两套反馈叠在一起。

## 许可

[MIT](LICENSE) —— 源码可以自由使用、修改、分发和商用，保留版权声明即可。
