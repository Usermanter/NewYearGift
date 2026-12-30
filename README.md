# NewYearGift —— 跨年礼包（7 天签到 + 箱子菜单）插件 · Paper 1.21.11

玩家输入 `/跨年礼包`，会弹出一个**箱子界面**：里面把 7 天的奖励各摆成一格，看得见每天能领什么、当前什么状态；
点一下**当天那一格**（上面写着 `▶ 点击领取`），就领走今天的奖励，领完自动解锁下一天。
一共 **7 天**，奖励价值逐天递增，重锤、鞘翅这类稀有物品放在最后几天，第 7 天是压轴大奖。

| 天 | 奖励 | 菜单图标 |
| --- | --- | --- |
| 第 1 天 | 钻石 ×5 + 金币 100 | 钻石 |
| 第 2 天 | 钻石 ×10 + 金币 200 | 钻石 |
| 第 3 天 | 钻石 ×16 + 金币 300 | 钻石 |
| 第 4 天 | 钻石 ×24 + 金币 400 | 钻石 |
| 第 5 天 | 钻石 ×32 + 金币 600 | 钻石 |
| 第 6 天 | 钻石 ×40 + 鞘翅 ×1 + 金币 800 | 鞘翅 |
| 第 7 天 🎁 | **重锤 ×1 + 鞘翅 ×1 + 钻石 ×50 + 金币 999** | 重锤 |

（金币走 Vault 经济插件；表里的数字和图标都在 `config.yml` 里改。）

## 一、箱子菜单长什么样

```
┌───────────────────────────────┐  27 格箱子（3 行）
│   ░   ░  [进度纸]  ░   ░      │  第 1 行：4 号格是“签到进度”，显示 X/7 天 + 刷新时间
│   ░  [1] [2] [3] [4] [5] [6] [7]  ░ │  第 2 行：10~16 号格 = 第 1~7 天
│   ░   ░   ░  [怎么领？]  ░   ░      │  第 3 行：22 号格是操作提示
└───────────────────────────────┘
```

每一格（按天）的说明文字里有：

- 当天能拿到的全部奖励：`钻石 x5`、`金币 x100` …
- 状态：`✔ 已领取` / `▶ 点击领取`（只有当天解锁且还没领时出现）/ `明天可领` / `未解锁`

只有**当天那一格**能领；点已领过的会提示“已经领过啦”，点没解锁的会提示“还没解锁，先把前面几天的领完吧”。
不能往菜单里塞物品、也不能把菜单里的图标拿走（点击、拖拽都被拦掉）。

领到奖励时：
- 播放**经验球吸取**的音效（第 7 天换成**末影龙被击败**的音效，并补一次经验球吸取）；
- 本人收到一句 **新年快乐！！！** 和本次获得的奖励清单，菜单自动刷新到最新进度；
- **只有本人能看到 / 听到，没有任何全服播报**。

## 二、签到规则

- 每天只能领 **1 次**，按 `config.yml` 里的时区 + 刷新时间判断“今天”（默认 `Asia/Shanghai`，凌晨 4 点刷新）。
- 领完当天就解锁下一天：第 1 天 → 第 2 天 → … → 第 7 天，不能跳着领。
- 7 天全部领完就结束，再打开菜单 7 格都显示 `✔ 已领取`。
- 隔天没领默认**不清零进度**（只是当天没领）；想“断签清零”就把 `checkin.reset-on-miss` 改成 `true`。
- 进度按玩家 UUID 存在 `plugins/NewYearGift/data.yml`，重启服务器不丢。
- 旧版本（一次性领取）的 `data.yml` 会自动迁移：老玩家视为已签满 7 天。

## 三、安装

1. 服务器需要 **Paper 1.21.11**，Java 21 或更高。
2. 需要金币功能的话，先装好 **Vault** 和实现 Vault 经济接口的经济插件（EssentialsX Economy、CMI、CraftConomy 等）。
   没装 Vault 也能用，只是金币发不出去，玩家会收到提示，物品与音效照常。
3. 把 `NewYearGift-1.2.0.jar` 放进服务端 `plugins/` 目录，重启服务器。
4. 日志看到 `跨年礼包（7 天签到）插件已启用。经济服务: xxx` 即成功。

## 四、命令与权限

| 命令 | 说明 | 权限 |
| --- | --- | --- |
| `/跨年礼包` | **打开签到箱子菜单**（主命令 `/newyeargift`，别名 `跨年礼包` `新年礼包` `xygift`） | `newyeargift.use`（默认所有人） |
| `/跨年礼包 menu` | 同上，打开菜单 | `newyeargift.use` |
| `/跨年礼包 claim` | 不开菜单，直接领今天的奖励（给命令方块/快捷栏用） | `newyeargift.use` |
| `/跨年礼包 status` | 聊天栏查看进度与下次可领的奖励 | `newyeargift.use` |
| `/跨年礼包 reset <玩家>` | 清空某玩家签到进度（可重新从第 1 天开始） | `newyeargift.admin`（默认 OP） |
| `/跨年礼包 reload` | 重读 `config.yml` | `newyeargift.admin` |

Bukkit 的 `plugin.yml` 主命令名只能英文，所以中文名「跨年礼包」做了**别名 + `PlayerCommandPreprocessEvent` 兜底**，
聊天栏打 `/跨年礼包` 一定能触发。子命令支持 Tab 补全。

## 五、配置（`plugins/NewYearGift/config.yml`）

```yaml
checkin:
  days: 7                       # 签到总天数
  timezone: Asia/Shanghai       # 用哪个时区判断“今天”
  reset-hour: 4                 # 每天几点算新的一天（0-23）
  reset-on-miss: false          # 断签是否清零进度

menu:
  title: '&6&l跨年礼包 · 7 天签到'
  icons:                        # 每天用哪件物品做图标，不写就自动挑当天最贵重的
    1: DIAMOND
    ...
    6: ELYTRA
    7: MACE

rewards:
  1:
    coins: 100
    items:
      DIAMOND: 5
  # ... 一直到 7
  7:
    coins: 999
    items:
      DIAMOND: 50
      ELYTRA: 1
      MACE: 1

sounds:
  enabled: true
  daily: 'entity.experience_orb.pickup'   # 平时的签到音效
  final: 'entity.ender_dragon.death'      # 第 7 天的音效
  bonus: 'entity.experience_orb.pickup'   # 第 7 天额外再播一次，留空不放
  volume: 1.0
  pitch: 1.0

messages:
  prefix: '&6&l[跨年礼包] &r'
  claimed: '&a新年快乐！！！&7 第 &e%day%&7/&e%total%&7 天签到成功，获得：%rewards%'
  ...
```

- `items` 下写 `物品ID: 数量`（`MACE`、`ELYTRA`、`DIAMOND`、`NETHERITE_INGOT`…），`coins` 是金币。
- 音效名写原版音效 ID，代码用 `Registry.SOUNDS.get(NamespacedKey.minecraft(id))` 解析，写错会在控制台提示“未知音效 ID”。
- 改完用 `/跨年礼包 reload` 生效，不用重启（菜单标题/图标也会跟着变）。

## 六、行为细节

- 背包放不下时，多余物品掉在玩家脚下，不会消失。
- 提示与音效**只发给领取者本人**，其它玩家收不到消息也听不到声音（代码里没有任何广播逻辑）。
- 金币调用 `economy.depositPlayer(player, 当天金币)` 并检查 `transactionSuccess()`，失败会提示错误信息。
- 今天已经领过：点菜单会提示“今天已经签到过啦”（点当天格子会提示“还没解锁”——因为要等明天）。
- 控制台执行 `/跨年礼包` 会提示“这条命令只能由玩家执行。”

## 七、编译

```bash
mvn -B package
# 产物：target/NewYearGift-1.2.0.jar
```

依赖：`io.papermc.paper:paper-api:1.21.11-R0.1-SNAPSHOT`（provided）与 `com.github.MilkBowl:VaultAPI:1.7`（provided）。

## 八、已做过的验证

在真实 **Paper 1.21.11 build 133** 服务端上实测（1.2.0）：

- 插件加载、启用成功，无异常堆栈；`plugins` 列表出现 `NewYearGift 1.2.0`。
- 启动日志：`跨年礼包（7 天签到）插件已启用。经济服务: 未找到 Vault 经济服务（金币将无法发放）`。
- 控制台派发 `跨年礼包` / `跨年礼包 menu`：均命中本插件命令（回“这条命令只能由玩家执行。”）。
- `newyeargift reload` 输出“配置已重新加载。”。
- 首次启动自动生成 `plugins/NewYearGift/config.yml`（含 `checkin:` / `menu:` / `rewards:` 7 天 / `sounds:` 段）与 `data.yml`。

未做的部分：沙箱里没有真实客户端登录，所以“打开箱子菜单、点击当天格子领奖、第 7 天发重锤+鞘翅并放末影龙音效”
这段没有在真人玩家身上跑过闭环；相关代码走的是标准 Bukkit/Paper API 调用（`Bukkit.createInventory`、
`InventoryClickEvent`、`ItemMeta#displayName/lore`、`player.playSound`、`economy.depositPlayer`），逻辑可审阅。
