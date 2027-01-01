# COD Pattern Zombies

COD Pattern 的僵尸模式附属模组，独立维护、构建和发布。主模组作为独立的二进制依赖加载；构建本仓库不需要主模组源码，也不需要同级的 `codPattern` 目录。

## 版本与依赖

| 项目 | 当前配置 |
| --- | --- |
| Minecraft | 1.20.1 |
| Forge | 构建使用 47.4.0 |
| Java | JDK 17 |
| 附属模组 | 0.4.0b，模组 ID 为 `codpattern_zombies` |
| COD Pattern | 1.0.1，主协议 26，部署 V2，握手 2 |
| TaCZ | 1.1.6 或以上；构建使用已固定的 Curse Maven 文件 |
| LR Tactical | 可选；编译兼容依赖为 0.3.0 |

所有 Gradle 命令都要用 `-PcodpatternJar` 指定配套的 COD Pattern 1.0.1 完整分发包。也可将 `codpatternJar=/absolute/path/to/codpattern-1.0.1.jar` 写入本机用户级 Gradle 属性，方便直接使用下文列出的任务。构建脚本检查 Manifest、公开部署类型、JarJar 元数据及 [gradle.properties](gradle.properties) 固定的 SHA-256 和 SHA-512，再按含摘要的本地 Ivy 坐标重映射。运行时最低版本为 1.0.1。更换主包时需重新核验接口、协议和摘要。

## 独立构建

安装 JDK 17 后，在本仓库根目录执行。首次构建需要联网下载 Gradle、Forge、映射和模组依赖。

Linux / macOS / WSL：

```sh
./gradlew -PcodpatternJar=/absolute/path/to/codpattern-1.0.1.jar clean build
```

Windows PowerShell：

```powershell
.\gradlew.bat "-PcodpatternJar=C:/mods/codpattern-1.0.1.jar" clean build
```

正式构建产物位于 `build/libs/codpattern-zombies-0.4.0b.jar`。同一构建参数加上 `buildSnapshot` 可额外生成带本地日期的 `-SNAPSHOT-yyyyMMdd.jar`，快照文件名不会改变模组内部版本。

附属模组 JAR 只包含本仓库的代码和资源，不会内嵌 COD Pattern、TaCZ 或其他前置模组。发布附属模组时需另外声明运行依赖。

## 安装与开发运行

在 Minecraft 1.20.1 的 Forge 实例中，将以下文件分别放入 `mods` 目录：

1. 配套的 COD Pattern 1.0.1。
2. TaCZ 1.1.6 或以上的兼容版本。
3. 本仓库构建的 `codpattern-zombies-0.4.0b.jar`。

客户端与服务器都必须安装附属模组，且附属模组版本必须完全一致。LR Tactical 属于可选扩展，使用对应内容时需另行安装。不要同时放入正式版和快照版附属模组，否则会出现重复模组 ID。

开发客户端可执行 `./gradlew -PcodpatternJar=/absolute/path/to/codpattern-1.0.1.jar runClient`，开发专用服务器可执行 `./gradlew -PcodpatternJar=/absolute/path/to/codpattern-1.0.1.jar runServer`。Gradle 会自动提供主模组和 TaCZ 依赖；使用 `-PwithClientExtras` 可给开发客户端额外加载 Physics Mod 和 TaCZ addon。各运行任务默认使用 `build/isolated` 下的独立目录，可用 `-PzombiesRunDirectory` 指定。GameTest 使用单独的 `-PgameTestRunDirectory`，每轮换新目录。首次启动专用服务器需要阅读并接受 Minecraft EULA。

仅构建通过不代表所有游戏行为均已验证。修改主模组版本时，至少验证客户端启动、专用服务器启动、客户端连接以及僵尸房间创建和开局流程。

## 地图管理和部署

管理员需要服务器 2 级权限。按“打开地图部署”键，或主手、副手使用 `codpattern:map_deployment_tool`，在统一三维工作台选择“僵尸”。地图管理键和 `codpattern:map_management_tool` 负责详情、结束传送与默认值、改名、强制结束和删除。两个入口的授权独立。

### 0.4.0b 升级须知

移除专用物品 `codpattern:zombies_deploy_tool`、旧绑定、面板、快捷键、消息及旧主包兼容入口。背包、箱子和掉落物中的旧物品可能在读取时丢失，保留的 NBT 不会迁移成管理员部署仪。升级前请先停服保存原始现场，在旧配套版本处理未决事务并重启确认。同步备份旧模组、完整世界、地图目录、附属文件、日志与配置后，先在隔离副本中验证。客户端和服务器同步升级。僵尸主线与 67 分支使用相同模组 ID，每套实例只能选择其中一份。详见[部署手册](doc/zombies-map-deployment.md#123-旧数据迁移)。

- 幸存者和僵尸的生成点分别保留分组、朝向和权重。幸存者以原生对象为准，队伍出生点只是投影。没有持久 ID 的幸存者点以当前地图修订和原始索引关联扩展信息。
- 屏障依次选取两角和交互位置，分组与规则条目绑定到独立的 `barrier_groups.json`。规则、波次和武器配置仍留在服务端。隐藏窗口参与范围检查，不进入客户端编辑列表。
- 七类设施先选择设施位置，再选择交互位置。可以选同一位置。方向可在属性中设置，也可用专用旋转控件顺时针切换。设备的方块归属由主模组登记，禁止接管别处已有方块或带方块实体的位置。缺失的设施可显式修复，原有实体方块没有归属证明时请先备份并人工核实。
- 草稿按账号、服务器、世界、维度及目标隔离。换栈、换手、权限失效、离线或跨维度会使对应物品授权失效。等待成功回执后再视为保存完成。遇到旧基线或外部文件变化时重新读取并人工核对，不会自动套用旧工具 NBT。
- 空闲地图改名保留设施 ID、位置、朝向和未知字段，在新目录更新地图归属，世界中的方块保持原状。删除先核对磁盘、运行态、归属清单和实际方块，归档提交后才清除相符设施，区块写回成功后才完成。旧图没有归属清单时不会自动清除世界方块。
- 设施目标格应为空气。放置、移动和删除前请加载设施及相邻区块，排除容器、红石、流体和会掉落的邻块。每次提交最多变更 256 格和 16 个文件。归档恢复等待区块时请保留保护锁，勿手改清单或切换主包。
- 在工作台之外拆换设施或改变朝向会撤销原方块归属。放回同材质、同朝向的开关也不会恢复供电同步。请先由物主清空现场，再在工作台显式修复并保存。
- 批量保存会核对外部修改，未变化的定义保留磁盘原文。发现冲突时先备份、核实修改并重新加载。

### 离线验证

先准备完整主包和 Gradle 缓存。在仓库根目录执行以下 PowerShell 命令。每轮 GameTest 使用独立的空目录。联合验收时保留同目录的主包、`codpattern.json` 与 `codpattern.properties`，并使用主仓 `tools/addon-host.gradle` 核验协议、扩展能力与接口签名。

```powershell
$bundle = 'C:/mods'
$hostArgs = @('--offline', '--console=plain', '--max-workers=2', "-PcodpatternJar=$bundle/codpattern-1.0.1.jar")
# 联合验收时启用下一行，独立构建无需主仓源码
# $hostArgs += @('-I', '../codPattern/tools/addon-host.gradle', "-PcdpBundle=$bundle")
.\gradlew.bat @hostArgs runZombiesDeployCompatSuite runZombiesAddonPublicApiBoundaryCompat runModeSplitPhase7BoundaryCompat runZombiesStorageMigrationCompat build
if ($LASTEXITCODE -ne 0) { throw "Build failed" }
foreach ($group in @('default','forceEndGameTests','barrierGroupRulesGameTests','backpackGameTests')) {
    $dir = 'build/deployment-qa/' + [guid]::NewGuid().ToString('N')
    $options = @("-PgameTestRunDirectory=$dir")
    if ($group -ne 'default') { $options += "-P$group" }
    .\gradlew.bat @hostArgs runGameTestServer @options
    if ($LASTEXITCODE -ne 0) { throw "GameTest failed for $group" }
}
```

默认组验证统一工作台请求与存档，强退组验证并发、设施改名与归档、事务恢复、结束点及强制结束。屏障组和背包组分别覆盖原玩法。强退组还检查原点角省略的旧图、无主屏障保护及区块写入延迟时的编辑、改名和删除拦截。

设施删除的重启检查单独运行。此组先在空目录中建立远程地图和一张含外部替换设施的地图，再准备两条已经提交的删除记录。未决恢复可能临时阻止同一模式建图。一条保留原设施，另一条在提交后遭到外部拆换，确认石头和原样放回都被拒绝，再由物主清空现场。复用该目录独立启动两次。两次日志都应包含两条原始操作号的 `ZOMBIES_ARCHIVE_RESUMED`，并核对归档、世界方块和管理保护锁。另检查未删除地图的同材质重放在两次重启后仍返回 `unowned`。远程地图在两次重启都应记录 `ZOMBIES_REMOTE_START`，确认详情、打开工作台和入房均不加载远端区块，开局时才读取并核对已有的出生点与设施。

```powershell
$archive = 'build/deployment-qa/' + [guid]::NewGuid().ToString('N')
foreach ($stage in @('stage', 'resume', 'resume')) {
    .\gradlew.bat @hostArgs runGameTestServer "-ParchiveGameTestStage=$stage" "-PgameTestRunDirectory=$archive"
    if ($LASTEXITCODE -ne 0) { throw "Archive test failed in $stage" }
}
```

## 房间界面

HUD 只使用当前已加入的僵尸房间快照。服务端在开局倒计时、波次进行和间歇期间，通过已有码流向同维度的本房幸存者附加地图范围。小地图复用主模组的会话与地形缓存，退出、跨维度、结算和离线时撤销本附属的显示请求，不添加实体标记。排行榜为地图与队友栏留出空间。投掷物栏和战斗标记使用主模组公开绘制接口。

静态布局与房间切换检查可执行 `./gradlew -PcodpatternJar=/absolute/path/to/codpattern-1.0.1.jar runZombiesMvp123CompatSuite runZombiesWeaponHudCompat runZombiesSodaHudCompat`。另需在 1920×1080、GUI 缩放 2 和 3 的联机环境检查切换房间、旁观、重连、结算与退出，分别携带空手、枪械及投掷物确认布局。

## 地面寻路

[僵尸地面寻路](doc/zombies-navigation.md) 说明跨层追击、拥堵与回收判定、分房间计算预算及 Forge 回归测试。 其中 `-PnavigationLongRange` 覆盖水平 175 格、垂直 100 格、远端楼梯折返、空中连廊和 64 只同波追击。

## 依赖边界验证

`./gradlew -PcodpatternJar=/absolute/path/to/codpattern-1.0.1.jar runZombiesAddonPublicApiBoundaryCompat runModeSplitPhase7BoundaryCompat` 会检查附属只引用主模组公开类型、两个产物没有重复生产类，并验证三个游戏模式组合注册。常规兼容测试和 GameTest 使用本仓库的测试输入，不需要主仓库。

少量检查上游实现细节的历史源码断言单独保留在 `runMainSourceIntegrationCompat`。仅在联合维护主模组时显式运行 `./gradlew -PcodpatternJar=/absolute/path/to/codpattern-1.0.1.jar runMainSourceIntegrationCompat -PmainSourceRoot=/path/to/codPattern`；没有指定路径时该任务会报错。它不属于独立构建要求，也不会将主模组源码加入编译。

## 0.2.6b / 0.2.7b 本体备弹更新

0.2.6b 将起始装备、墙枪、抽箱和补弹箱统一接入附属自己的本体弹药服务。枪械身份和标准弹匣容量来自根 `GunId` 对应的 TaCZ 资源，备弹直接使用根 `DummyAmmo` / `MaxDummyAmmo`。普通扩容及枪械专用扩容按 TaCZ 标准数据计算，专用数据优先。配置格式、补弹价格和最低 CDP 依赖仍保持不变。

补弹只增加本体备弹；激活 Arcana 副挂时也遵守同一规则。副挂的弹匣、备弹和当前模式由枪械机制管理。升级只更新管理标签，死亡快照保存完整物品，恢复时从实际根字段重建弹药镜像，不再把旧缓存写回武器。缺失或非法备弹数据会拒绝补弹，明确的 `0/0` 则表示没有备弹容量；这些失败及满弹均不扣费。

0.2.7b 将客户端补弹提示改为读取同一套本体数据，并补齐简体中文、繁体中文、英文、日文反馈。射击面板继续显示当前模式的一整组弹匣、备弹、图标和射击模式，副挂激活时不会混入本体备弹。重连后按房间、装备槽和实际物品身份刷新运行时弹药镜像，不改写持久化物品；同一槽存在冲突物品时不猜测选择。

本轮支持标准 TaCZ 本体弹匣与扩容机制。Arcana 特殊弹种、内置附件等额外动态容量修正未作保证；历史上已经误写到副挂的备弹不自动清理。

### 本体备弹回归

纯逻辑和 HUD 检查：

```sh
./gradlew -PcodpatternJar=/absolute/path/to/codpattern-1.0.1.jar runZombiesBaseAmmoTransactionCompat runZombiesBackpackCompatSuite runZombiesUltimateMachineHeldWeaponCompatTest runZombiesWeaponHudCompat check
```

带真实 TaCZ 资源的开发服务器检查：

```sh
./gradlew -PcodpatternJar=/absolute/path/to/codpattern-1.0.1.jar runGameTestServer -PbackpackGameTests "-PgameTestRunDirectory=build/deployment-qa/base-ammo-$(date +%s)"
```

测试覆盖三个发枪入口、三个装备槽、扩容、非法数据的只读处理、物品替换、精确扣费、提交回滚及快照恢复。Arcana 回归另设显式开关 `-PbaseAmmoArcanaGameTests`，需要先在隔离测试环境提供实际 Arcana 1.1.4 loader-hybrid 及官方 Vanguard Armament v1.0.1 hotfix4 枪包（`tacz:ak47` + `ts:weapon_gp25`）。该测试调用原生安装和模式切换入口；没有对应运行依赖时应失败，不会跳过后声称兼容。测试使用的 Arcana 反射仅存在于 `src/test`，不会进入发布 JAR。

### 0.2.7b 发布 JAR 验证记录

使用同一个发布 JAR（SHA-256 `85dc547faa046046c65bbfd16ec158cc471dcd15b110ec6a0c916e9cf158b3af`），在 Minecraft 1.20.1 / Forge 47.4.0 / TaCZ 1.1.8-hotfix2 的生产映射运行环境执行 Forge GameTestServer 回归。Arcana 组使用 1.1.4 loader-hybrid、Kotlin for Forge 4.12.0 和上述 Vanguard 枪包。

| CDP | 无 Arcana | 有 Arcana |
| --- | --- | --- |
| 0.8.14b | 22 / 22 通过 | 23 / 23 通过 |
| 0.8.18b | 22 / 22 通过 | 23 / 23 通过 |
| 最低依赖 0.8.8b | 22 / 22 通过 | 未列入本轮矩阵 |

覆盖本体缺弹而副挂满弹、本体满弹而副挂缺弹、副挂激活期间的初始化／补弹／升级／快照恢复，以及拒绝后的扣费和物品完整性。重连回归经过实际玩家 NBT 序列化、登录恢复入口和房间重挂；它不模拟网络断线或玩家文件磁盘传输。原生换弹验证使用 TaCZ 实际备弹提取路径及 Arcana 原生模式切换，不将其表述为换弹按键或动画测试。

客户端用相同 JAR 验证了 CDP 0.8.14b 无 Arcana，以及 0.8.14b / 0.8.18b 有 Arcana 三组环境，均通过。实际集成服务器同步后的本体备弹与补弹提示为 `106/120`；普通枪射击面板为 `030 / 0106`、自动模式，激活 GP25 时为 `001 / 0000`、半自动模式。检查包括六种补弹提示状态、扣费服务流程、完整副挂数据同步及生产面板渲染截图。渲染使用临时房间上下文，不代表完整人工僵尸对局或客户端实体补弹箱点击测试。

Vanguard 的 GP25 原生配置复用了 AK47 HUD 图标，验证以当前模式返回的实际纹理为准。Arcana 服务端持枪 tick 会在缺失时补入 `Extras.Gun_UUID`；同步校验仅允许这项已核实的原生初始化，其他初始字段保持不变，并要求稳定后的服务端与客户端完整 `Extras` 相等。

详细运行清单、JAR 校验值和截图索引保留在本地 `build/verification/base-ammo/final-027-server-matrix.json` 与 `final-027-client-matrix.json`。

上述结果只针对本体备弹改造，不代表对 CDP 改枪界面或其他附属功能的全面兼容认证。原有副挂污染诊断和本轮隔离运行日志保留在本地验证目录，未用新的通过结果覆盖旧证据。
