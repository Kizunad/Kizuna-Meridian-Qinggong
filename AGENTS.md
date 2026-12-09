# 给 AI 助手的说明

- 构建测试只用 `nice -n 10 ~/Code/Kizuna-remote-session/scripts/kz`，不要直接 gradle。
- 数值进 `QinggongRules` 或配置，不写魔法数；函数内部写中文意图注释；布尔参数带名字注释。
- 服务端状态在 `QinggongServer`，客户端状态在 `QinggongClimb`；两边不要互读。
- 玩家可见文字只留语言键，叙述由 Gemini 起草。
