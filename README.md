# Kizuna Meridian Qinggong（轻功附属）

基础轻功：身上有「轻功」状态效果（`meridian_qinggong:qinggong`）时，按设置的键位贴墙攀爬、松开挂墙、挂墙时按跳跃蹬墙一跳。只耗体力，走 Framework 的可信做功；体力不够就做不出来，不扣 HP。落地照原版算摔伤。

硬依赖：Framework、Human（`meridian_human_host`）、Players Animation。命名空间 `meridian_qinggong`。效果的来源是酿药附属的「轻身散」；也可用原版命令 `/effect give @s meridian_qinggong:qinggong 600`（可 Tab 补全）。

## 键位

默认 **Z**，在「控制 → 轻功」里可改。选 Z 的原因：扫过工作区全部模组的键位登记后，已被占用的有 R、0、V、G、I、左 Alt、B 及 G/H 组合；Z 没有任何模组用，原版也不占（原版没有绑定 Z）。没有轻功效果时按键什么也不做，也不提示。

## 工作方式

- 客户端发起：按住键且旁边有墙，本机立刻贴墙攀爬；松开发 RELEASE；贴墙时按跳跃发 KICK。
- 服务端核对：有没有效果、体力够不够、旁边是不是墙、蹬墙间隔。客户端的话只当请求。
- 服务端让原版认为实体「在可攀爬物上」（Mixin 于 `LivingEntity.onClimbable`），所以摔落距离清零、反作弊不把贴墙当飞行，PA 也据此向所有旁观者播攀爬动作；蹬墙另播 PA 的 `qinggong_wall_kick`。
- 体力按比例结算：起手、攀爬、挂墙、蹬墙各一档，数值见 `QinggongRules`。

## 身体素质

爬速、挂墙时长、蹬墙距离随腿/臂肌肉的爆发、力量、耐力变化（读 `TissueCapabilities.available`，已含训练成长、疲劳与伤势），比值夹在配置的 `min_scale`–`max_scale` 之间。配置文件 `config/meridian-qinggong.toml`。

## 非玩家实体入口

`QinggongServer.climb(entity, body)`、`hang(entity)`、`kick(entity, body, gameTime)`：`body` 是 `QinggongBody`（付体力与读素质）。要求实体有轻功效果、旁边有墙、体力够。服务端每 tick 给非玩家实体攀爬位移。暂无 AI 接线。

## 测试

`kz test` 跑 `gametest`（服务端规则）与 `clienttest`（真实客户端连拍：玩家视角、旁人视角）。
