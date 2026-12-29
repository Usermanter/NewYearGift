# NewYearGift —— 跨年礼包插件（Paper 1.21.11）

玩家在游戏里输入 `/跨年礼包`，立刻获得：

| 物品 | 数量 |
| --- | --- |
| 重锤（Mace） | 1 |
| 鞘翅（Elytra） | 1 |
| 钻石（Diamond） | 50 |
| 金币（Vault 经济） | 999 |

同时：
- 播放**末影龙被击败**的音效 + **经验球吸取**的音效（只放给领取者本人听）；
- 本人收到祝福语 **新年快乐！！！**（只有本人能看到，**不做任何全服播报**）。

## 一、安装

1. 服务器需要 **Paper 1.21.11**，Java 21 或更高。
2. 需要金币功能的话，先装好 **Vault** 和实现 Vault 经济接口的经济插件（如 EssentialsX Economy、CMI、CraftConomy 等）。
   没装 Vault 也能用，只是 999 金币发不出去，玩家会收到提示，物品与音效照常。
3. 把编译好的 `NewYearGift-1.0.0.jar` 放进服务端 `plugins/` 目录。
4. 重启服务器。
5. 日志看到 `跨年礼包插件已启用。经济服务: xxx` 即成功。

## 二、命令与权限

| 命令 | 说明 | 权限 |
| --- | --- | --- |
| `/跨年礼包` | 领取礼包（主命令 `/newyeargift`，`跨年礼包` `新年礼包` `xygift` 为别名） | `newyeargift.use`（默认所有人） |
| `/跨年礼包 reset <玩家>` | 清除某玩家领取记录 | `newyeargift.admin`（默认 OP） |
| `/跨年礼包 reload` | 重读 `config.yml` | `newyeargift.admin` |

Bukkit 的 `plugin.yml` 主命令名只能英文，所以中文名「跨年礼包」做了**别名 + `PlayerCommandPreprocessEvent` 兜底**，
聊天栏打 `/跨年礼包` 一定能触发。

## 三、配置（`plugins/NewYearGift/config.yml`）

```yaml
one-time: true          # 每名玩家只能领一次；false 可重复领取
cooldown-seconds: 0     # 重复领取冷却秒数（仅 one-time: false 时生效）
gift:
  mace-amount: 1        # 重锤
  elytra-amount: 1      # 鞘翅
  diamond-amount: 50    # 钻石
  coins: 999            # 金币（Vault），0 = 不发
sounds:
  enabled: true                 # 音效总开关
  ender-dragon-death: true      # 末影龙被击败的声音
  experience-pickup: true       # 经验球吸取的声音
  volume: 1.0
  pitch: 1.0
messages:
  prefix: '&6&l[跨年礼包] &r'
  claimed: '&a新年快乐！！！&7 恭喜 &e%player%&7 领取了跨年礼包：&b重锤 x%mace% &7+ &b鞘翅 x%elytra% &7+ &b钻石 x%diamond% &7+ &e金币 x%coins%'
  ...
```

领取记录（UUID + 时间戳）存于 `plugins/NewYearGift/data.yml`，重启不丢。

## 四、行为细节

- 背包放不下时，多余物品掉在玩家脚下，不会消失。
- 提示与音效**只发给领取者本人**，其它玩家收不到消息也听不到声音（代码里已无广播逻辑）。
- 音效：`Sound.ENTITY_ENDER_DRAGON_DEATH`（末影龙被击败）+ `Sound.ENTITY_EXPERIENCE_ORB_PICKUP`（经验球吸取），
  用 `player.playSound(...)` 只对该玩家播放；可在 `config.yml` 分别关闭或调音量/音调。
- 已领过（`one-time: true`）：提示“已领取”，不重复发放、不播音效。
- 金币调用 `economy.depositPlayer(player, 999)` 并检查 `transactionSuccess()`，失败会提示错误信息。
- 控制台执行 `/跨年礼包` 会提示“这条命令只能由玩家执行。”

## 五、编译

```bash
mvn -B package
# 产物：target/NewYearGift-1.0.0.jar
```

依赖：`io.papermc.paper:paper-api:1.21.11-R0.1-SNAPSHOT`（provided）与 `com.github.MilkBowl:VaultAPI:1.7`（provided）。

## 六、已做过的验证

在真实 **Paper 1.21.11 build 133** 服务端上实测：

- 插件加载、启用成功，无异常堆栈；`plugins` 列表出现 `NewYearGift 1.0.0`。
- 控制台派发 `跨年礼包` 与 `newyeargift` 均命中本插件命令（回“这条命令只能由玩家执行。”）。
- `newyeargift reload` 输出“配置已重新加载。”。
- 启动时自动生成 `plugins/NewYearGift/config.yml`（含 `sounds:` 段）与 `data.yml`。

未做的部分：沙箱里没有真实客户端登录，所以没有在真人玩家身上“听到”音效、看到背包入库；
这两部分走的是标准 Bukkit/Vault 调用（`player.playSound`、`getInventory().addItem`、`economy.depositPlayer`），代码可审阅。
