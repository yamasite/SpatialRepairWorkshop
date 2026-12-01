# 空间整理工坊：核心玩法重新调研与立项规格

更新时间：2026-11-30

## 结论

首发玩法定为「调频复活」：玩家接到一台有故障的旧收音机订单，在桌面上完成“诊断 → 整理零件 → 安装 → 调频 → 测试”五步维修。核心乐趣不是点击完成，而是看到、听到并亲手造成设备从故障到恢复工作的变化。

首发只做一个收音机订单，但这个订单必须有完整的可重复流程。后续订单只替换故障组合和目标参数，不先扩展成台灯、闹钟等没有对应场景的虚假内容。

## 为什么之前的两次点击不成立

当前“点击松散旋钮 → 点击插槽”有三个根本问题：

1. 点击没有表达维修动作。玩家没有拿起、对齐、插入、旋转或测试，空间输入只是一个隐藏的状态开关。
2. 结果没有改变设备功能。旋钮移动后没有调频、声音、仪表或其他可观察结果，“修复完成”只有面板文字。
3. 关卡没有判断。只要命中目标就成功，没有错误零件、错误方向、错误频率或测试失败，因此不存在决策和熟练度。

它可以作为碰撞 API 的技术探针，不能作为产品玩法。

## 研究得到的可复用规律

### 年度作品与休闲作品

- Google Play 2024 的 **Eggy Party** 获得 Best Pick Up & Play：短局、单一易懂动作和即时障碍反馈支持快速进入游戏。
- Google Play 2025 的 **Candy Crush Solitaire** 获得 Best Pick Up & Play：玩家持续选择下一张可接牌，连锁本身就是反馈和风险，不是点击一个完成按钮。
- Google Play 2025 与 Apple 2025 年度榜单中的 **Pokémon TCG Pocket**：开包、查看、收集、构筑和短局对战形成连续回流，而不是单次动画奖励。
- **Unpacking** 的核心是把物件放进符合语境的位置，同时用摆放结果讲故事；**A Little to the Left** 把分类、堆叠和对齐做成可重复的满足感。
- **Assemble with Care** 把修复拆成观察故障、拆下旧件、放入新件和恢复物件，而不是直接给“完成”结果。
- **PowerWash Simulator** 的满足感来自连续操作、污渍逐步消失、声音反馈和前后状态对比。

这些作品的共同点是：玩家做的动作就是目标的一部分；反馈在动作过程中持续发生；完成前后的物件状态有明显差异。

### MR 作品与平台交互

- Apple 2024 的 **Blackbox for Vision** 证明空间、方向、声音和身体动作可以成为谜题规则，而不是背景。
- Apple 2025 的 **Gears & Goo** 强调直接伸手拿起微缩对象，并观察对象对手部动作的反应。
- PICO Spatial SDK 的公开交互模型使用 `CollisionComponent + InteractableComponent` 配合 `detectSpatialDragGesture` 实现拖动；`HoverEffectComponent` 可提供远程交互的预反馈。
- Meta 的手部设计建议让玩家保持中立姿势、手肘靠近身体并减少过远伸手。首发应固定在身前桌面区域，不要求走动或快速挥臂。

因此，首发玩法选择“近身桌面维修”而不是房间寻物、跑动或密集网格：它能利用 MR 的拿取、旋转、吸附和空间音频，同时把眩晕、误触和追踪丢失控制在较小范围。

## 推荐玩法：调频复活

### 一局的真实流程

| 步骤 | 玩家动作 | 设备变化 | 错误反馈 |
| --- | --- | --- | --- |
| 1. 诊断 | 按下测试键，观察面板并听收音机噪声 | 红色噪声波形、断续静电声 | 未诊断前不能安装，提示“先听听故障” |
| 2. 整理零件 | 从桌面零件盘中拿起正确旋钮 | 正确零件高亮，错误零件保持原位 | 错误零件轻弹回盘中并显示“尺寸不匹配” |
| 3. 安装 | 拖到轴心，旋转对齐缺口后松手 | 接近插槽时出现吸附环；正确时咔嗒吸附 | 方向错误不吸附，零件回到手边 |
| 4. 调频 | 捏住旋钮左右旋转，寻找清晰信号峰 | 噪声随频率变化；指针、波形和音量连续变化 | 偏离目标时噪声增强；接近目标时变清晰 |
| 5. 测试 | 按下测试键并保持约一秒 | 静电切换成短广播片段，指示灯亮绿，订单盖章 | 未到目标频率时显示“信号仍不稳定”，不完成订单 |

玩家第一次进入时，前 10 秒只演示一条流程：测试键发出噪声 → 正确旋钮出现高亮 → 幽灵手把旋钮拖到轴心 → 旋转后波形变清晰。之后隐藏教学，不用一页页说明文字。

### 核心数值

- 单局目标时长：60–120 秒；首次教学不超过 30 秒。
- 初始关卡：1 个故障、3 个候选零件、1 个宽频率目标。
- 调频目标：玩家需要把信号保持在目标区间 0.8 秒，而不是点击一次即完成。
- 错误处理：错误零件和错误频率不重置整局，只增加一次错误记录并给即时反馈。
- 评分：完成速度、错误次数、调频稳定度；评分只影响订单报酬和装饰解锁，不阻断流程。

### 后续关卡参数

1. 目标频段变窄。
2. 增加一个相似外形但尺寸不同的旋钮。
3. 增加“先诊断再安装”的顺序要求。
4. 加入两个旋钮：一个找频道，一个调音量。
5. 加入短暂干扰峰，玩家要观察波形而不是只追求最大音量。

这些变化都能由“零件数据 + 插槽变换 + 目标频率 + 噪声曲线”驱动，不需要每关重新制作完整模型。

## MR 交互合同

- 收音机、零件盘和零件始终位于玩家身前的安全桌面区域；不要求走动。
- 零件盘应放在收音机旁边，不能把可操作零件放到画面边缘或玩家身后。
- 旋钮使用“抓取并拖动”，安装后使用“抓取并旋转”；两者都必须有 hover、吸附预览、释放结果和音效反馈。
- 命中体略大于可见零件，但不能覆盖相邻零件；禁止使用全局 `TargetEntity.any()` 作为完成条件。
- 面板只显示订单、当前步骤、提示和结果；不能替代 3D 维修动作。
- 控制器/无障碍入口可以执行当前步骤的等价操作，但不能直接跳到“维修完成”。
- 不使用自由行走、快速镜头、需要大幅挥臂的动作或密集二维网格。

## 对现有工程的影响

现有 Stage Mixed、胸口高度 AttachmentPanel 和自制 primitive 场景可以保留，但当前代码和资产不足以支撑这个玩法：

- `RepairInteractionPhase` 不能只表示 `ReadyToPick / HoldingKnob / Installed`，需要诊断、整理、安装、调频、测试五个可恢复阶段。
- `RepairOrderState` 不能只保存 `completed`，还要保存当前阶段、目标频率、调频值、错误次数和测试结果。
- 场景需要增加零件盘、至少两个候选旋钮、测试键、刻度/信号指示和可见的“故障/正常”状态。
- 旋钮和插槽都必须具备可验证的交互组件；拖动、旋转和吸附要分别做运行时验收。
- 当前“完成维修”按钮只能改成“执行当前步骤”或“查看提示”，不能继续绕过维修流程。

## 可接受的首发验收标准

1. 初始截图能看出收音机缺旋钮，正确零件在桌面零件盘中，而不是已经装在收音机上或漂浮在远处。
2. 实际抓取错误零件不会完成订单；正确零件拖到错误位置也不会完成订单。
3. 正确安装后，旋钮固定在轴心且面板只推进到“待调频”。
4. 旋转旋钮时噪声、波形、指针或音量连续变化；没有调到目标频率时测试失败。
5. 稳定调到目标频率并按测试键后，收音机出现可观察、可听见的正常状态，面板显示完成。
6. 重新开始后所有零件、波形、频率和错误计数回到初始状态。
7. 同一 APK 在 PICO Emulator 和至少一台目标 PICO 设备上分别完成一次完整流程；每一步都保存操作前后查询、运行日志和截图证据。

## 来源

- Google Play Best of 2024：<https://blog.google/products/google-play/google-play-best-apps-games-2024/>
- Google Play Best of 2025：<https://blog.google/products-and-platforms/products/google-play/best-apps-games-2025/>
- Apple App Store Awards 2024：<https://www.apple.com/newsroom/2024/12/apple-honors-2024-app-store-award-winners/>
- Apple App Store Awards 2025：<https://developer.apple.com/app-store/app-store-awards-2025/>
- Apple Design Awards 2024 / Blackbox：<https://developer.apple.com/news/?id=gvesi4wr>
- Apple Design Awards 2025 / Gears & Goo：<https://developer.apple.com/news/?id=dbunm29q>
- Unpacking：<https://www.unpackinggame.com/>
- Assemble with Care：<https://www.assemblegame.com/>
- A Little to the Left：<https://www.maxinferno.com/press>
- PowerWash Simulator：<https://www.futurlab.co.uk/games/powerwash-simulator>
- PICO Spatial gestures：<https://developer.picoxr.com/document/spatial-sdk/spatial-gestures/>
- PICO 3D object interactions：<https://developer.picoxr.com/document/spatial-sdk/basic-interactions-among-3d-entities/>
- Meta hand design guidance：<https://developers.meta.com/vr/design/hands/>
