# SharedBag · 共享背包

> 一个 NeoForge 1.21.1 服务端模组：让同一存档里的**所有玩家共用一份背包**——主背包、护甲、副手、末影箱和快捷栏选中槽全部共享，全维度通用，带总开关，默认关闭。

[English README](README_EN.md) · [更新日志](CHANGELOG.md) · [MIT License](LICENSE)

---

## 这是什么

原版 MC 里每个玩家都有自己的背包。这个模组把「背包」变成了**世界的一份公共财产**：

- 谁都能拿、谁都能放，看到的是同一批格子；
- 换维度也不会切换背包（下界、末地、主世界共用一份）；
- 数据随存档持久化，重启服务器不会丢；
- 默认**关闭**，用一个开关决定是否生效（关闭时行为与原版完全一致）。

适合「合作生存共用一个仓库」「生存挑战里只有一套装备」这类玩法。

## 功能一览

| 项目 | 行为 |
| --- | --- |
| 主背包 36 格 | 所有玩家共享 |
| 护甲 4 格 | 所有玩家共享（穿上一件，所有人都穿上） |
| 副手 1 格 | 所有玩家共享 |
| 末影箱 27 格 | 所有玩家共享 |
| 快捷栏选中槽 | 所有玩家同步（一个人切到第 3 格，其他人也切到第 3 格） |
| 维度 | 全维度共用同一份数据 |
| 死亡 | 默认按原版**全部掉落**（可配置为不掉落） |
| 持久化 | 存在存档里，随世界保存 |
| 总开关 | 默认关闭；配置文件或 `/compass on\|off` 打开 |
| 假玩家 | 自动排除（不接入自动化模组的 FakePlayer） |

## 环境要求

| 依赖 | 版本 |
| --- | --- |
| Minecraft | 1.21.1 |
| NeoForge | 21.1.x（用 21.1.268 构建并测试） |
| Java | 21+ |

客户端可以选择**不装**：模组逻辑全部在服务端，槽位内容由服务端同步给客户端。NeoForge 自 1.20.2 起不再校验客户端/服务端模组列表，本模组也不注册自己的网络包，所以没装模组的客户端照样能进服（`mods.toml` 里不需要 `displayTest` 之类的开关——那个键在 1.21.1 的加载器里已经不存在了）。想让单机存档也共享，就装到客户端即可（单人游戏里服务端和客户端是同一个进程）。

## 安装

1. 把 jar 放进 `mods` 目录；
2. 启动一次游戏/服务器，会自动生成 `config/sharedbag.properties`；
3. 打开配置里的 `enabled=true`（或在游戏里执行 `/compass on`）；
4. **退出到标题界面再进入世界**（或重启服务器），共享才会生效。

> 第一次开启前请先备份存档。虽然已经按「不复制物品」设计，但多人存档的背包语义变化很大，备份永远是对的。

## 配置

文件：`config/sharedbag.properties`

```properties
enabled=true            # 总开关：是否启用共享背包
protect_on_death=false  # true=死亡不掉落共享内容；false=按原版全部掉落
```

| 键 | 默认 | 说明 |
| --- | --- | --- |
| `enabled` | `false` | 关闭时模组完全不介入，玩家各用各的背包 |
| `protect_on_death` | `false` | `false` 时死亡会像原版一样把共享背包里的东西全掉出来（包括护甲、副手）；`true` 时死亡不掉落任何共享内容 |

改动配置后需要**重新进入世界**才生效，不支持运行时热切换（原因见[设计说明](#为什么不支持运行时热切换)）。

## 命令

游戏内命令需要权限等级 2（单人作弊开启 / 服务器 OP）。

| 命令 | 作用 |
| --- | --- |
| `/compass` 或 `/compass status` | 查看当前开关状态、同步状态、存档文件情况 |
| `/compass on` | 把配置改成开启（下次进入世界生效） |
| `/compass off` | 把配置改成关闭（下次进入世界生效） |

命令名是 `/compass`（罗盘），因为 `/sharedbag` 容易和别的模组撞名。

## 数据存放

- 共享背包数据：`<存档目录>/data/sharedbag_inventory.dat`（主世界的数据存储，所有维度共用这一份）。
- 记录内容包括：主背包 36 格、护甲 4 格、副手 1 格、末影箱 27 格、选中槽位、是否已初始化、已经并入过旧背包的玩家列表。

**关于玩家个人存档里的背包**：共享开启期间，玩家自己 NBT 里的 `Inventory` / `EnderItems` 会被写成空列表。这是刻意的——否则关掉开关的一瞬间，每个人都会从旧副本里读回一整套东西，等于复制物品。开启之前的旧背包不会丢：开启后第一次登录时，模组会把每个玩家**开启前的个人背包**并入共享背包一次（同一个 UUID 只并入一次，塞不下的会掉在脚下）。

## 工作原理（给好奇的人）

只用 Mixin，不改原版逻辑的实现方式，全部注入点都在服务端生效：

| 注入点 | 做了什么 |
| --- | --- |
| `Inventory.<init>` 末尾 | 服务端把 `items` / `armor` / `offhand` 三个列表换成全局共享列表，并重建内部的 `compartments`；把 `selected` 设成共享的选中槽 |
| `Inventory.load` 开头 | 共享开启时取消原版读取，避免玩家自己的 NBT 覆盖共享背包 |
| `Inventory.save` 结尾 | 共享开启时返回空列表，不把共享内容写进玩家 NBT |
| `Inventory.dropAll` 开头 | `protect_on_death=true` 时取消掉落 |
| `Player.<init>` 末尾 | 把 `enderChestInventory` 换成共享的末影箱容器 |
| `PlayerEnderChestContainer.fromTag` 开头 | 共享开启时忽略玩家 NBT 里的末影箱内容 |
| `PlayerEnderChestContainer.createTag` 结尾 | 共享开启时返回空列表，不写玩家 NBT |
| `PlayerEnderChestContainer.stillValid` | 恒为 `true`，避免两个人开不同末影箱时界面被误关 |

槽位同步是原版机制：服务端每个 tick 的 `AbstractContainerMenu.broadcastChanges()` 会把变化的槽位推给所有打开着菜单的玩家；选中槽用原版的 `ClientboundSetCarriedItemPacket` 广播。所以模组不需要自定义网络包。

## 已知限制与注意事项

1. **死亡是共享的**：默认 `protect_on_death=false`，一个人死了会把共享背包（含护甲、副手）全部掉落出来；想避免就把该项设为 `true`。
2. **物品 tick 会按在线人数重复**：原版的 `inventoryTick` 对每个在线玩家的背包各跑一次，共享背包就是「每个玩家各 tick 一遍这个格子」。原版物品没有副作用，但某些模组物品可能被加速（比如计时类物品）。当前未做去重（会改变原版行为，先保留可预测性）。
3. **末影箱走远不会自动关**：为了让两个人在不同位置开末影箱时界面不闪关，`stillValid` 被改成恒真——代价是走很远之后界面也不会自动关闭。
4. **没有队伍/维度隔离**：所有玩家共用一份，没有"红队背包/蓝队背包"。
5. **关闭开关后再开启不会合并**：关闭期间各人可能各自捡了东西；再次开启时，共享背包会以存档里保存的那份为准（除非共享背包是空的且还没初始化过），不会把关闭期间的个人背包并进来。
6. **不要多人同时用"整理"类功能**：像 R 键整理这种一次性移动很多格子的操作，多人同时点会互相打架（两边都发出移动指令，服务端按顺序执行，结果割裂）。
7. **只支持 1.21.1 + NeoForge 21.1.x**：Mixin 直接对着 `Inventory` / `Player` 的字段和方法，别的版本几乎必然崩。

### 为什么不支持运行时热切换

开关切到另一半时，场上会同时存在「已经挂到共享列表的玩家」和「还没挂上的新玩家」，而原版 `ServerPlayer` 在重生、跨维度、重连时都会重新构造 `Inventory`——结果就是半共享：有人看到共享背包，有人看到自己的。所以切换只在「进入世界」这一个时刻做：先读配置，再按配置挂载。

## 常见问题

**关掉开关之后，我的背包怎么空了？**
因为共享期间你的个人 NBT 背包被清空了（防止关开关后每人读回一份 = 复制物品）。你开启共享之前的背包已经被并入共享背包了，去共享背包里找（如果当时共享背包满了，会掉在你脚下）。

**想从共享模式退回各自背包怎么办？**
先把共享背包里的东西整理到一个箱子里（或者按需分配），再关闭开关。关闭后所有人都是空背包起步——这是设计上唯一不会复制物品的做法。

**多人联机时客户端必须装吗？**
不必须。模组只改服务端，客户端不装也能正常看到共享后的背包和选中槽。装了的客户端也不会报版本不匹配。

**存档坏了 / 想回滚？**
共享背包数据在 `data/sharedbag_inventory.dat`；删掉它 + 关闭 `enabled` 就回到原版各自背包（但共享背包里的东西会丢，先备份）。

**为什么日志里有一条「读取共享背包存档失败」？**
数据文件损坏或解析失败时，模组会打印错误并**自动退回原版行为**（各人独立背包），不会留下"背包已经共享但数据没载入"的半共享状态。

## 从源码构建

仓库里**没有 Gradle 工程**，只有一个直接调用 `javac` / `jar` 的 PowerShell 脚本——不需要联网下载任何依赖。

要求：

- JDK 21 或更高（要有 `javac.exe`）；
- 本机装好的 Minecraft 1.21.1 + NeoForge 21.1.x（构建时借用它 `libraries` 里现成的 jar 当 classpath）。

```powershell
# 默认从 %APPDATA%\.minecraft 读取库、自动找 JDK
.\build.ps1

# 指定游戏目录 / JDK / NeoForge 版本 / 启动器配置
.\build.ps1 -McRoot 'D:\Minecraft\.minecraft' -JavaHome 'C:\Program Files\Java\jdk-21' `
            -NeoForgeVersion 21.1.268 -Profile 'NeoForge 1.21.1'
```

产物：`build\libs\sharedbag-1.21.1-<版本>.jar`。

脚本做的事：从启动器配置 `versions\<id>\<id>.json` 里读出该配置实际使用的库版本（这样多版本共存的 `.minecraft` 不会选错），拼出 classpath，编译 `src\main\java`，再把 `src\main\resources` 和 class 打成一个 jar。

> 非 Windows 环境：把脚本里的 classpath 拼成 `:` 分隔，按仓库里的 jar 列表手工执行 `javac --release 21 -encoding UTF-8 -proc:none -d out -cp ... $(find src -name '*.java')`，再 `jar --create --file sharedbag.jar -C out .` 即可。

## 目录结构

```
src/main/java/com/sharedbag/
    SharedBagMod.java      入口：注册事件与 /compass 命令
    SharedBagConfig.java   config/sharedbag.properties 的读写
    SharedBagState.java    共享列表、开关状态、选中槽同步、旧背包并入
    SharedBagData.java     存档持久化（SavedData）
    mixin/
        InventoryMixin.java                  背包/护甲/副手
        PlayerMixin.java                     末影箱容器替换
        PlayerEnderChestContainerMixin.java  末影箱存取与有效性
src/main/resources/
    META-INF/neoforge.mods.toml
    sharedbag.mixins.json
build.ps1                  无 Gradle 的构建脚本
```

## 许可证

[MIT](LICENSE)。随便用、随便改，出问题别找我。**动存档之前请先备份。**