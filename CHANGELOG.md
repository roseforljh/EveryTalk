# Changelog

## [1.35.0](https://github.com/roseforljh/EveryTalk/compare/v1.34.1...v1.35.0) (2026-12-24)


### Features

* **web:** 对话、设置与安卓端对齐并精简首屏 ([99da2cd](https://github.com/roseforljh/EveryTalk/commit/99da2cddf0bc5e789c07fed63c15f716b4931973))

## [1.34.1](https://github.com/roseforljh/EveryTalk/compare/v1.34.0...v1.34.1) (2026-12-14)


### Bug Fixes

* **android:** 修复网页预览裁切和卡片高度逐帧增长 ([d71a0d2](https://github.com/roseforljh/EveryTalk/commit/d71a0d239b6fe5d884c84cfcbd4e02eda087c0e4))
* **android:** 将侧栏最近会话上限调整为五条 ([2251a90](https://github.com/roseforljh/EveryTalk/commit/2251a90e8fa613e22a9e45f50c6b1baeba3d8558))

## [1.34.0](https://github.com/roseforljh/EveryTalk/compare/v1.33.0...v1.34.0) (2026-12-12)


### Features

* **android:** 左侧栏分组上方新增可折叠最近十条会话区域 ([21271c4](https://github.com/roseforljh/EveryTalk/commit/21271c4be9a35dbcc71578058ccd0a681a3d97a3))


### Bug Fixes

* **android:** 优化云同步、连接复用、凭据与附件恢复及启动加载性能 ([d5f83e2](https://github.com/roseforljh/EveryTalk/commit/d5f83e283c055aecb66b35c3bb105a0939278905))
* **android:** 修复冷启动状态栏闪回、开屏硬切与误弹骨架屏 ([4e622d5](https://github.com/roseforljh/EveryTalk/commit/4e622d553a5b8601499110a1d62a60ce92dc71e3))

## [1.33.0](https://github.com/roseforljh/EveryTalk/compare/v1.32.1...v1.33.0) (2026-11-30)


### Features

* **web:** MCP 状态可见并对齐模型与执行时间线 ([a2cd8a9](https://github.com/roseforljh/EveryTalk/commit/a2cd8a9957ba1f99f9ea80088a4ab620065ce275))
* **web:** 对齐安卓端消息区与输入区细节 ([ac83c97](https://github.com/roseforljh/EveryTalk/commit/ac83c97aad9c3b0ab12b1019e7235a112e80c56d))
* **web:** 补齐与安卓端的工具链、同步和登录页对齐 ([56abb50](https://github.com/roseforljh/EveryTalk/commit/56abb50730de956839bc320ec7f2c4bad8cd4653))


### Bug Fixes

* **web:** MCP 发现不再阻塞模型请求 ([ffeebeb](https://github.com/roseforljh/EveryTalk/commit/ffeebeba88883aa8a8140fd24cd86aefc9db0ef2))
* **web:** Skill 文件按版本缓存并并行下载，消除每次发送前一分钟等待 ([c858b44](https://github.com/roseforljh/EveryTalk/commit/c858b44c86cae59ee0e1d7fee8b0c338956a9cc1))
* **web:** 对齐消息发送后的置顶滚动 ([bacf171](https://github.com/roseforljh/EveryTalk/commit/bacf171794807d4a740f1ffc51fc948d9951669f))
* 已登录启动不再等联网校验，Agent 缺少电脑时提示，记忆写入不再要求固定句式 ([00ac687](https://github.com/roseforljh/EveryTalk/commit/00ac687bd69c805008e0dbe26d521cfc6872b87c))


### Performance Improvements

* **web:** 同步空轮不再全表重读、快照结构共享；发送新会话不再闪现其他会话；去掉暂停云端任务按钮 ([709838c](https://github.com/roseforljh/EveryTalk/commit/709838c7d9f20bce5922fd08dd73b8b5cfd4fc70))

## [1.32.1](https://github.com/roseforljh/EveryTalk/compare/v1.32.0...v1.32.1) (2026-11-23)


### Bug Fixes

* 优化登录页布局交互并整合本地设置改动 ([4f578fe](https://github.com/roseforljh/EveryTalk/commit/4f578fe18a1c6380d03b7ba68d2bb9c3a0d0cd26))
* 整合 Android 与 Web 同步、流式性能及邮件服务修复 ([59e0ba7](https://github.com/roseforljh/EveryTalk/commit/59e0ba7aa3c1a9398546b10d0fa6874090f7d650))

## [1.32.0](https://github.com/roseforljh/EveryTalk/compare/v1.31.0...v1.32.0) (2026-11-18)


### Features

* **chat:** 显示服务端比对出的真实文件改动 ([799df35](https://github.com/roseforljh/EveryTalk/commit/799df3512167ba71b0f5c1e0b1a9786e6b0136d4))


### Bug Fixes

* **agent:** 同一 Run 内按实测刷新校准，Responses 不再把思考原文计入压缩预算 ([b8692b1](https://github.com/roseforljh/EveryTalk/commit/b8692b1dda24a09faa68ff7354563dcecca91ab3))
* **android:** acknowledge manual queue dispatch immediately ([30a2105](https://github.com/roseforljh/EveryTalk/commit/30a21053a6ad422e50565dd56d7a7d459be0fcce))
* **android:** allow plain-text steering in cloud runs ([672d6b6](https://github.com/roseforljh/EveryTalk/commit/672d6b6b5eb150c970fe7c070b35f6c91d943c2c))
* **android:** clear stale cloud run status after completion or rejection ([8772c94](https://github.com/roseforljh/EveryTalk/commit/8772c94419c4c0ad9d4ea4f4a8e9803091178359))
* **android:** download linked chat files directly and preview draft images ([f351966](https://github.com/roseforljh/EveryTalk/commit/f3519662db7808e1a2dcd86120b3a937af00dc63))
* **android:** resolve attachment clicks against the original agent reply ([06ca094](https://github.com/roseforljh/EveryTalk/commit/06ca094fdf734815e7ab5486a0c23913930804f2))
* **android:** restore and open synced cloud attachments ([e962e6f](https://github.com/roseforljh/EveryTalk/commit/e962e6fcf85111c29647feefe1d6dff574ad2789))
* **android:** route segmented Agent reply attachment clicks to the source message ([d35f409](https://github.com/roseforljh/EveryTalk/commit/d35f4096c86600797ab304d71b4fccf76f8c1959))
* **android:** show dotted attachment links and send queued images to cloud runs ([5a93296](https://github.com/roseforljh/EveryTalk/commit/5a932969070f53dcd79a4618f32f659b50147c8e))
* **android:** 修复云端附件恢复与打开 ([091b707](https://github.com/roseforljh/EveryTalk/commit/091b707252262d826d378497339e21fb975b1d29))
* **chat:** 同步本轮用户气泡与置顶，收紧执行段间距 ([c28392d](https://github.com/roseforljh/EveryTalk/commit/c28392dfadb05c0a04a593bd63d25b6efd05fdcd))
* **chat:** 回复中下滑不再收回置顶底部空间，切换会话后保留底部空间 ([aea8090](https://github.com/roseforljh/EveryTalk/commit/aea8090978bb4c0189adc4bf382a6025b311dde3))
* **chat:** 回复中下滑不再收回置顶空间，切换会话保留底部空间 ([f0ad00c](https://github.com/roseforljh/EveryTalk/commit/f0ad00c3eb38f725d2e1e6bfa122deffe089fe87))
* **sync:** 从服务器下载到本机的文件不再上传云端 ([f656331](https://github.com/roseforljh/EveryTalk/commit/f656331ac9380ba536f027404f09f484cfa5c4e1))

## [1.31.0](https://github.com/roseforljh/EveryTalk/compare/v1.30.0...v1.31.0) (2026-11-18)


### Features

* **agent:** 支持把 Agent 任务交给后端执行并恢复快照 ([9e9fdd3](https://github.com/roseforljh/EveryTalk/commit/9e9fdd3359b1b61ba14536b040910baffa5b6a1c))
* **agent:** 登录后云端独立执行全部工具，凭据、记忆与预览不再依赖手机 ([eef997a](https://github.com/roseforljh/EveryTalk/commit/eef997a1b03572311947c429953b32862cc9bb4e))
* **agent:** 登录用户的整轮任务交给云端执行，本机可随时接管控制 ([9bc4148](https://github.com/roseforljh/EveryTalk/commit/9bc4148504d36400b275ce8b70e9317ab145f6d7))
* **db:** agent_runs 增加云端执行归属与续接游标 ([4ecfe44](https://github.com/roseforljh/EveryTalk/commit/4ecfe446ca331ae791d1efd59b215315bdefed31))
* **sync:** 多设备实时快照保留变更卡片、来源与用量 ([39f521f](https://github.com/roseforljh/EveryTalk/commit/39f521fe285850267dfd33d49a3a0c79bf1eda65))


### Bug Fixes

* **agent:** 压缩与主请求的有界重试，首事件超时按可重试处理 ([8f2e0f5](https://github.com/roseforljh/EveryTalk/commit/8f2e0f549e57c9c2e9d27c32aac6d2b29c9c9823))
* **agent:** 完善云端任务与同步交互，升级技术栈并修复 Release 打包 ([918245a](https://github.com/roseforljh/EveryTalk/commit/918245a4c6ff3b2e4b19961b1f245d2edcdb1dbd))
* **agent:** 真实展示执行操作并修复过程与任务抽屉云同步 ([dae8215](https://github.com/roseforljh/EveryTalk/commit/dae8215f07902943939a9a5013e2560489d0f836))
* **agent:** 超窗时不再本地裁剪历史，交给服务商报错 ([0d46417](https://github.com/roseforljh/EveryTalk/commit/0d46417192f19cadea601ecfac7b1fc59d4b34a9))
* **agent:** 超窗自动压缩、长历史分段滚动摘要、压缩请求不写缓存 ([2dddc82](https://github.com/roseforljh/EveryTalk/commit/2dddc82c8e046989143698332a97f633e2b4ea93))
* **attachment:** 本地读不出文字的附件按原文件发给上游 ([aec5e89](https://github.com/roseforljh/EveryTalk/commit/aec5e89db5ed80361a44d97733d4fab61c307af2))
* **chat:** 云端任务流式输出恢复自动滚动，登录后续期与私有预览交给服务器 ([48f3c36](https://github.com/roseforljh/EveryTalk/commit/48f3c36bc5544b06eaf40e9eb28e4a250b2c32f6))
* **chat:** 云端回复完整历史恢复前不闪错乱版式，展开耗时不再拽回底部 ([da494e9](https://github.com/roseforljh/EveryTalk/commit/da494e98205d999aea60c9b2c223700f27e01c31))
* **chat:** 云端回复完整历史恢复前不闪错乱版式，展开耗时不再拽回底部 ([0823f69](https://github.com/roseforljh/EveryTalk/commit/0823f6978b5750e1314a0c9c6bc9ec851c432909))
* **chat:** 修复云端回复完成后连续发送导致 Debug 闪退 ([ce0eda1](https://github.com/roseforljh/EveryTalk/commit/ce0eda14a27bdc6a22516ca0f357133fd2821b1d))
* **chat:** 根治长会话卡顿、误触发压缩与骨架屏卡住，会话和侧栏分页加载 ([cbf8838](https://github.com/roseforljh/EveryTalk/commit/cbf8838a2a59cf856322009aa72febe0889b8678))
* **chat:** 重答不再重复旧消息，编辑队列清空后按钮回到运行态 ([36d2f56](https://github.com/roseforljh/EveryTalk/commit/36d2f564cad35d142926018d5af374d0df14f2e4))
* **computer:** 手机文件只在用户明确要求时保存 ([9bf48aa](https://github.com/roseforljh/EveryTalk/commit/9bf48aa3b1a7bb650f41d25625cf9f1ae4341502))
* **drawer:** 侧栏按会话 ID 而不是列表下标标识当前会话 ([6320960](https://github.com/roseforljh/EveryTalk/commit/632096067ca09678850ec17749659fe9c82809d0))
* **selection:** 询问 EveryTalk 前先释放选区焦点 ([0b055b7](https://github.com/roseforljh/EveryTalk/commit/0b055b716a93ea586bdb32f04cdddef430395c9f))


### Performance Improvements

* **models:** 获取商家模型列表不再逐个请求详情，补参数三路并发 ([55f8c92](https://github.com/roseforljh/EveryTalk/commit/55f8c9252f6d6c1227ce524cf6f2629c753f2a20))

## [1.30.0](https://github.com/roseforljh/EveryTalk/compare/v1.29.0...v1.30.0) (2026-11-13)


### Features

* add local mode and unified commercial login gate ([8ba1447](https://github.com/roseforljh/EveryTalk/commit/8ba144713928aabc81b1d4d9de8d63c678f2f922))
* **agent:** codemode 工具、工具结果归档回读与流式耗时统计 ([7861112](https://github.com/roseforljh/EveryTalk/commit/78611123c9526cbeeaad01ddeb91d6294e8e1d5b))
* **agent:** enhance intervention lifecycle, steering and dialog interaction ([91fbcee](https://github.com/roseforljh/EveryTalk/commit/91fbcee32ab6ed25de0ba972eeede41ec71f81cd))
* **agent:** 完善 MCP 工具发现与账号接入，统一分段系统提示词 ([746ee40](https://github.com/roseforljh/EveryTalk/commit/746ee40601f73e4be8a35e7542d532dc1f8a9824))
* **agent:** 支持多服务器任务面板并完善上下文与执行状态恢复 ([57b03c7](https://github.com/roseforljh/EveryTalk/commit/57b03c79b1db03e6938d7cf8c607aca4bde18402))
* **android:** 为记忆工具增加历史会话检索与上下文续读 ([6c31823](https://github.com/roseforljh/EveryTalk/commit/6c318237525ef034efc6a6af77ec05288e6ec054))
* **android:** 使用 TextMate 语法和主题增强代码高亮 ([dcb9415](https://github.com/roseforljh/EveryTalk/commit/dcb94150a1cbae370126216aa141654d29ed99d5))
* **android:** 增加消息附件与外部浏览器网页预览 ([5f3f60b](https://github.com/roseforljh/EveryTalk/commit/5f3f60b19ec9d717ba4cefba48b02a6f9415b451))
* **android:** 完善执行流程、记忆管理与图片会话同步 ([aa84c25](https://github.com/roseforljh/EveryTalk/commit/aa84c250667d0888091ac284b12c76305fa778f0))
* **android:** 登录用户模型请求走后端可续接任务，生图保活前台服务 ([491f083](https://github.com/roseforljh/EveryTalk/commit/491f083619c5f7bd79abcc447005b5d9b19e2354))
* **android:** 统一内置网站图标与链接输入展示 ([8b4e05e](https://github.com/roseforljh/EveryTalk/commit/8b4e05ede528a68e15e94632020d571a3a9334f7))
* **android:** 统一模型会话配置并更新聊天与语音界面 ([4ae1bdd](https://github.com/roseforljh/EveryTalk/commit/4ae1bdd9f967432cc5139a4dc59e4d4b73370fc5))
* **appinfo:** 个人信息页按 ChatGPT 设置页重做，设置/侧栏/管理页字体对齐 ([344c378](https://github.com/roseforljh/EveryTalk/commit/344c3780a5d685ac67593defb9f50d9caf790253))
* **chat:** 输入框重构，用户气泡收起渐隐，Agent 任务入口改为边缘竖条 ([c435c7b](https://github.com/roseforljh/EveryTalk/commit/c435c7b8e14f4d643e87390ed96767aab7ed5d70))
* **database:** upgrade Room to schema 44 with sync attachments and conversation settings ([df6e344](https://github.com/roseforljh/EveryTalk/commit/df6e3447fb9c2cb65e9474a2923d55c63bd3871a))
* implement immutable message persistence and streaming draft recovery ([14f22d4](https://github.com/roseforljh/EveryTalk/commit/14f22d4edb90902e57a7156314fa6f5e5f651280))
* **mcp:** 重做 MCP 设置页与服务器表单 ([9d482be](https://github.com/roseforljh/EveryTalk/commit/9d482be843170516920435e29ea68efdca460ffc))
* **memory:** 引入分层会话记忆、全文索引与跨设备同步 ([b6fa9d6](https://github.com/roseforljh/EveryTalk/commit/b6fa9d632512e625659b0bf5c7d8652191037928))
* **sync:** complete stage 2 data migration ([dfc9c14](https://github.com/roseforljh/EveryTalk/commit/dfc9c14c1d9f3dbe3c399d86d2901444e40e8b0c))
* **sync:** implement cloud sync engine ([6029bc9](https://github.com/roseforljh/EveryTalk/commit/6029bc9c6d2411c34e2f8eab6a40e5e9a1930382))
* **sync:** implement end-to-end cloud sync with sanitization, crypto and worker recovery ([66b97f7](https://github.com/roseforljh/EveryTalk/commit/66b97f767cea90a8184c44b4c4030455e3d4a3d7))
* **sync:** 多设备实时同步运行状态与远程停止 ([ace97b0](https://github.com/roseforljh/EveryTalk/commit/ace97b09359fd3fa3780a87403c81ff7ee37b5e0))
* **theme:** 字体与文字颜色对齐 ChatGPT，强调色改变用户气泡底色 ([402af3d](https://github.com/roseforljh/EveryTalk/commit/402af3d295d25a4b9eb1a2813701785db7569fb8))
* **ui:** 悬浮卡片统一 ChatGPT 投影，Material 下拉菜单改为统一菜单 ([431316e](https://github.com/roseforljh/EveryTalk/commit/431316e4e30d928f2457abd60749af1c78ec7965))
* **web:** 以安卓端为准对齐模型参数、生图合同、内建工具和内容安全 ([3a424a2](https://github.com/roseforljh/EveryTalk/commit/3a424a27e00f1349b2fbb8db36ed9ccac2842567))
* **web:** 在官网提供登录与进入对话入口 ([b432955](https://github.com/roseforljh/EveryTalk/commit/b43295584385a1704ff1a8686f480d7685fd0e2e))
* **web:** 完善模型能力、会话记忆检索和附件预览 ([3da8901](https://github.com/roseforljh/EveryTalk/commit/3da8901526870c7eae907cad38e14e62ca1b73f9))
* **web:** 新增官网与登录同步聊天工作区 ([f739690](https://github.com/roseforljh/EveryTalk/commit/f7396909dd4169e371a89534c760aac28cf1fe6f))
* **web:** 网页改为纯前端，服务端接口迁至独立后端，新增监控面板 ([807d628](https://github.com/roseforljh/EveryTalk/commit/807d628c255e254276d7980e233e7775aa8a42c6))
* **web:** 网页改版与免登录预览；修复删除配置卡片先消失后重现 ([17544cf](https://github.com/roseforljh/EveryTalk/commit/17544cf52fa8ede45dcc0fb4daeb5c19c2706406))
* 增加应用管理与订阅方案页面 ([882b456](https://github.com/roseforljh/EveryTalk/commit/882b456c02e275fb9216e2c7c92d79489e95d6b0))
* 完善账号登录与管理界面 ([03f5f38](https://github.com/roseforljh/EveryTalk/commit/03f5f38ec06e8cefe4d6e46c2c71038035865568))
* 接入账号登录认证体系与账户管理页面 ([bf36cd2](https://github.com/roseforljh/EveryTalk/commit/bf36cd270a4fc7d07ea8b25c24df4dc6c93c35c0))
* 搜索与引用跳转正文闪亮高亮，并合入记忆、同步、Computer 等界面改进 ([324175f](https://github.com/roseforljh/EveryTalk/commit/324175f799fdced192f77cdf1d522f1aaf7bc07a))


### Bug Fixes

* **agent:** preserve compacted context and calibrate request usage ([5b51724](https://github.com/roseforljh/EveryTalk/commit/5b51724145fe474021e409a6d52242840119171c))
* **agent:** recover legacy protected server secrets ([d0395da](https://github.com/roseforljh/EveryTalk/commit/d0395dab5aef4ff496a92f82496a93f151e64cec))
* **agent:** 移除任务 50 轮硬上限 ([725c6c8](https://github.com/roseforljh/EveryTalk/commit/725c6c8e7f0c8ec3b2bec326ecd1aa7bc53383c9))
* **android:** 云同步完整同步敏感配置与会话内容，支持多会话并行生成 ([140b1a8](https://github.com/roseforljh/EveryTalk/commit/140b1a8ad3961b485af2694e637abcdc14c38d44))
* **android:** 保持底部弹层吸附动画期间的连续拖动 ([d4ac0cb](https://github.com/roseforljh/EveryTalk/commit/d4ac0cb5bafa13a57cc3df0ff2c57635a53c9b30))
* **android:** 保留 Agent 失败原因并修复审批与执行区展示 ([379b49f](https://github.com/roseforljh/EveryTalk/commit/379b49f55cede5f5a045123966baa143f00fb1bb))
* **android:** 修复原始附件发送与 SFTP 上传兼容性 ([450650a](https://github.com/roseforljh/EveryTalk/commit/450650a7e339a72739ac4b10ec1d008006880e4f))
* **android:** 修复增量构建遗漏 Room 实现导致的启动闪退 ([763dab3](https://github.com/roseforljh/EveryTalk/commit/763dab31b9bf475c68f0c62cfb9afe136b33bbe6))
* **android:** 切换会话时保留侧栏列表滚动位置 ([ae90345](https://github.com/roseforljh/EveryTalk/commit/ae9034551d971b2778f60ef8a7371bbcdb1a1d65))
* **android:** 恢复服务器自动重连并保留手动断开状态 ([07b332b](https://github.com/roseforljh/EveryTalk/commit/07b332b95769bd1b650412cd8ee21d892fc37266))
* **android:** 统一模型图片编码并分块保存 Agent 附件快照 ([ea1fc18](https://github.com/roseforljh/EveryTalk/commit/ea1fc18cff40023812bd7d1cae25d2f0a40be5b4))
* **chat:** 中断或报错后保留执行过程，会话标题即时刷新，合并重复模型配置 ([863db2b](https://github.com/roseforljh/EveryTalk/commit/863db2b6d91ad9404dbe627fa8f1f83efa9e28c9))
* **mcp:** 停止重复刷新失效授权并正确提示重新登录 ([a36ef31](https://github.com/roseforljh/EveryTalk/commit/a36ef3143d8ac78d46a4fd06121e487a1ca3f000))
* **navigation:** 统一设置页层级动画与预测式返回交互 ([ef7c858](https://github.com/roseforljh/EveryTalk/commit/ef7c8587744e4439bea9b013f821985d28e1800b))
* **sync:** prevent stale resources and computer resurrection ([62351cb](https://github.com/roseforljh/EveryTalk/commit/62351cb824bd5e9201852d4c9883c67b218ab97a))
* **sync:** restore account credentials, resources and conversation state ([6fa26b0](https://github.com/roseforljh/EveryTalk/commit/6fa26b0c8a5928bd71ae63e8ab95339687526cdf))
* **sync:** sanitize endpoints, canonicalize keys and optimize setting projection ([8f4c6d0](https://github.com/roseforljh/EveryTalk/commit/8f4c6d061395fe88bb7f2268bded473de2b0a63f))
* **sync:** 修复配置同步冲突、附件墓碑与内置模型重复 ([cce947c](https://github.com/roseforljh/EveryTalk/commit/cce947c5761bef4641ad5330048c83c3514c4ac7))
* **sync:** 恢复归档不挤占同步额度，删除会话不再等 SSH，修正已同步消息误判改写 ([0ce596e](https://github.com/roseforljh/EveryTalk/commit/0ce596e853833400515dc47d38c3e420047eb96e))
* **theme:** 强调色选择立即刷新并提升暗色代码块对比度 ([2b03544](https://github.com/roseforljh/EveryTalk/commit/2b0354493bdf7f9d013aa368a8e0272374b2bb37))
* **ui:** keep the conversation top bar transparent ([502fcf6](https://github.com/roseforljh/EveryTalk/commit/502fcf6327e4b2508dcd7a2e11fe74165f0887d1))
* **ui:** refine top bar fade gradient and implement stepped back navigation for bottom sheet ([5d24065](https://github.com/roseforljh/EveryTalk/commit/5d240658e111e97e84eecdf16ad945793c05ea72))
* **ui:** 代码块滚动、文件操作文案国际化与背景粒子静止 ([f49dd00](https://github.com/roseforljh/EveryTalk/commit/f49dd007fa782b7a5b3c843897f997a1968ec2b4))
* **ui:** 优化工具执行时间线与底部面板拖拽交互 ([562a042](https://github.com/roseforljh/EveryTalk/commit/562a04256d1bd1440985f20a6047608b9582008f))
* **ui:** 完善图片附件预览、长图缩略图与网站图标加载 ([5467a6b](https://github.com/roseforljh/EveryTalk/commit/5467a6b765f7361246e8e637335ce8590363431e))
* **ui:** 背景星空恢复持续动画并每次随机分布 ([3c78dc9](https://github.com/roseforljh/EveryTalk/commit/3c78dc99c485c70c542bd7b9ee634ad863d7c5a2))
* **web:** Responses 协议经后端模型代理时按 openai 鉴权转发 ([8a9002b](https://github.com/roseforljh/EveryTalk/commit/8a9002bbd8c9a9de14a94e640a2e53039fde18b2))
* **web:** 同步客户端调用 fetch 时保持 window 上下文，修复 Illegal invocation ([7181373](https://github.com/roseforljh/EveryTalk/commit/71813735d9f90c80b15fe63425c9895b46e5d187))
* **web:** 支持 Docker 自托管并修正反代后的同源校验 ([8223edc](https://github.com/roseforljh/EveryTalk/commit/8223edc60f8ad38adc92fdc7450b8d7dc2999d45))
* **web:** 无选中会话时不再读取空的生成状态导致页面崩溃 ([789100a](https://github.com/roseforljh/EveryTalk/commit/789100af416b816963c1111300427bd56ed952f8))
* **web:** 监控面板迁回私有后端，移除网页 /admin ([e5472ec](https://github.com/roseforljh/EveryTalk/commit/e5472ec07e529342bfcfdaae32679d039cb5f883))
* **web:** 配置按服务端合同同步，补全工具多轮正文与长消息显示 ([73cef09](https://github.com/roseforljh/EveryTalk/commit/73cef095ec84cf1910b7402199eb73fe38e8924c))
* 修复安卓和网页长文本输入的末尾光标跟随 ([9caac17](https://github.com/roseforljh/EveryTalk/commit/9caac17816c25938e7af35459887546f203af14a))
* 同步资源引用确认、Agent 工具限制与若干稳定性修复 ([3525e89](https://github.com/roseforljh/EveryTalk/commit/3525e8918ab0ade3a7e2844e8fced025313f59ed))
* 完善多语言国际化文案适配与本地化提示解析机制 ([b58af3c](https://github.com/roseforljh/EveryTalk/commit/b58af3cea612c4f9433828d6d36cfece0e70047c))


### Performance Improvements

* **code-block:** 代码卡片只排版和高亮可见窗口 ([084722b](https://github.com/roseforljh/EveryTalk/commit/084722b7396b78343702ef8e9a61341208b4690e))
* **drawer:** 侧栏常驻组合并在打开时把当前会话滚到中部 ([36b67a2](https://github.com/roseforljh/EveryTalk/commit/36b67a20aae52c4ef54a67747539cf3394d6536a))
* **startup:** 添加应用代码与 Markdown 渲染的 Baseline Profile ([10f52ad](https://github.com/roseforljh/EveryTalk/commit/10f52ad98e669016fa4b2209335b3248f1a56692))
* **streaming:** 思考分片批量提交并把流式 Markdown 解析移出主线程 ([43486f8](https://github.com/roseforljh/EveryTalk/commit/43486f818b12e67be06db57312def43c29942777))

## [1.29.0](https://github.com/roseforljh/EveryTalk/compare/v1.28.1...v1.29.0) (2026-10-04)


### Features

* Cloudflare 支持 MANUAL/SMART/FULL 三档权限模式 ([39650d4](https://github.com/roseforljh/EveryTalk/commit/39650d4dcc9f10ddad83bcfcc94b7a78dc34cb04))
* MCP 未开启时模型可申请启用并经审批恢复执行 ([c70ae02](https://github.com/roseforljh/EveryTalk/commit/c70ae02cb7eeaea1659d350dd0eace3aee7ab5a5))
* OAuth服务接入Gmail与微软邮箱支持并补充邮件网关 ([98894b6](https://github.com/roseforljh/EveryTalk/commit/98894b64fc13bea99d17a5b7e3055d949ec9a852))
* ViewModel与ComputerManager集成Cloudflare管理与接力调度 ([eaaf7cf](https://github.com/roseforljh/EveryTalk/commit/eaaf7cf3d45784927fd71d087289bf41418287e7))
* 优化模型目录拉取缓存与 DirectClient 客户端生命周期管理 ([f9d8dae](https://github.com/roseforljh/EveryTalk/commit/f9d8daec32b7a975b568d7fdde57b690c2f965d9))
* 优化计算机连接池生命周期管理、主机密钥恢复与工作区文件桥接 ([2d60568](https://github.com/roseforljh/EveryTalk/commit/2d60568da46dca112006acff0c8568d6a146a13c))
* 升级数据库Schema至v41并支持Cloudflare与临时Worker存储 ([131b2dd](https://github.com/roseforljh/EveryTalk/commit/131b2ddb8545e9f8571e689edbff09313511ca98))
* 合并联网搜索进 MCP 页并支持内置 OAuth 服务登录卡片 ([b76847f](https://github.com/roseforljh/EveryTalk/commit/b76847fcd9c4d439e3ef78c2076fde9fcb4a84fa))
* 完善AgentLoop对接Cloudflare重新授权与资源选择接力流程 ([5f63aef](https://github.com/roseforljh/EveryTalk/commit/5f63aeff9911e99e51960958be385caaa68feded))
* 完善Cloudflare Computer界面交互与Agent接力弹窗 ([b7b5326](https://github.com/roseforljh/EveryTalk/commit/b7b5326cf7921b8590fdcda118b0d8781afbd839))
* 完善分类存储管理界面、图片生成预览与UI交互体验 ([8e21ac7](https://github.com/roseforljh/EveryTalk/commit/8e21ac7a011ec4cfe16f508b50982d9c027f95b4))
* 完善受保护Secret交互弹窗适配与系统提示词安全规范 ([3538169](https://github.com/roseforljh/EveryTalk/commit/3538169b8de8d356b7ea547ba1df214e44fd789f))
* 完善后台Computer与Agent连接服务恢复机制及前台通知能力 ([02f9d64](https://github.com/roseforljh/EveryTalk/commit/02f9d64680b72abf500cd91239b0b57106953d6e))
* 完善输入区域待发消息交互UI与文档说明 ([4d1a2b4](https://github.com/roseforljh/EveryTalk/commit/4d1a2b493f7ffbbc59163022c97b0a2f0cc6a7fc))
* 实现Agent运行网关、干预恢复与能力授权治理架构 ([5d5ee9a](https://github.com/roseforljh/EveryTalk/commit/5d5ee9ad0cd60b1e5b0ecdd1e07f9e17546e1911))
* 实现Cloudflare Computer Provider与just-bash离线沙箱执行核心 ([0d5370b](https://github.com/roseforljh/EveryTalk/commit/0d5370bc6bdca2858f7ab10c90a3b4e71b36d1c7))
* 实现人类接力与待发消息状态管理控制流 ([d34381d](https://github.com/roseforljh/EveryTalk/commit/d34381d52280f157d9619419ba87ea740029b592))
* 手动立即压缩上下文，并修正接力履行与 Secret 写入的失败语义 ([1aee0b1](https://github.com/roseforljh/EveryTalk/commit/1aee0b1c01b81508b8b617a6b8ab8066c5ecc033))
* 接入 GitHub 与 Cloudflare MCP OAuth 登录并补齐工具分页 ([6cd1033](https://github.com/roseforljh/EveryTalk/commit/6cd103321ad9b13d4f3d4c9aa8a46c3815568a09))
* 支持 OAuth 回调协议动态切换与 Base64url 格式解码兼容 ([678ff10](https://github.com/roseforljh/EveryTalk/commit/678ff10777c5bbec540a376e3e64c9f3771affe9))
* 支持 WebFetch 图片提取分流与代码块网页内联预览动态自适应高度 ([d7efe3b](https://github.com/roseforljh/EveryTalk/commit/d7efe3baa879de552cb2014c198378c143e816cf))
* 支持Computer Provider扩展与加密写入服务器环境变量 ([4d6db4f](https://github.com/roseforljh/EveryTalk/commit/4d6db4fe86551c57e621fd5badc93325cf750dbd))
* 支持HTTPS域名格式的Cloudflare OAuth重定向回调 ([f06ec2d](https://github.com/roseforljh/EveryTalk/commit/f06ec2da64cbd3972ceb668515bb189cf1864967))
* 支持request_protected_secret受保护密钥申请与普通文本索要拦截 ([a0c470c](https://github.com/roseforljh/EveryTalk/commit/a0c470cb0f3437dedec8a86af5da96d2e5f6f4c9))
* 支持基于构建变体的 OAuth 回调 Scheme 隔离配置 ([8f42503](https://github.com/roseforljh/EveryTalk/commit/8f425038e8b24d5e42e13ada56515b5e3a67c75f))
* 支持多协议消息适配转换与Agent工具调用运行增强 ([49acfcd](https://github.com/roseforljh/EveryTalk/commit/49acfcd477e0805d13c53c42c3ca563d7a1f6be1))
* 支持邮箱与Notion等MCP服务接入及客户端连接超时优化 ([532008a](https://github.com/roseforljh/EveryTalk/commit/532008ac8da0e0ef58fb7fab3bdaecc54fc1d339))
* 新增 OAuth 回调 Worker 承接 MCP 浏览器登录跳转 ([ee202e0](https://github.com/roseforljh/EveryTalk/commit/ee202e06d4946bba5c18827ce32805236171a562))
* 新增Agent安全暂停控制器与运行状态协同机制 ([086465c](https://github.com/roseforljh/EveryTalk/commit/086465c5bba28706578c9134f56a20aa067d1970))
* 新增存储与数据管理页面及应用缓存数据清理能力 ([b6b3f37](https://github.com/roseforljh/EveryTalk/commit/b6b3f372600b78fde03e2baa302ee2646709f46e))
* 配置javascriptengine依赖、OAuth回调Activity与Workspace文件路径 ([8bfc252](https://github.com/roseforljh/EveryTalk/commit/8bfc2521ccecf707229dc8afb69fd38e9fd2a93f))
* 集成just-bash离线沙箱构建工具链与运行时Assets ([cae7b07](https://github.com/roseforljh/EveryTalk/commit/cae7b0784f43cceaa0b8643eee2f9f7d7c68cb63))


### Bug Fixes

* Agent 审批决定的异常在边界收口 ([db226ca](https://github.com/roseforljh/EveryTalk/commit/db226ca21a643ca47a500bbcf79c4634b5f269a2))
* CI 构建缺少 bun 导致失败 ([db52808](https://github.com/roseforljh/EveryTalk/commit/db5280849559c2e5e4bbb8666725bebe4673c553))
* Cloudflare access token 到期自动续期 ([c454708](https://github.com/roseforljh/EveryTalk/commit/c4547081636ce7a5e89f6f047dc94877786bdbd2))
* Cloudflare Computer 详情页排版与专用图标 ([f947d72](https://github.com/roseforljh/EveryTalk/commit/f947d72a16ee3a69edfbdf4eb2d5d789f2a56e36))
* Cloudflare OAuth 回调改用 oauth.everytalk.cc，并补 refresh_token 续期接口 ([63121e8](https://github.com/roseforljh/EveryTalk/commit/63121e8f0a2210ebf8d7a78ae01b50c34032ffbd))
* Cloudflare scope 名对齐实际返回值，资源索引过期自动重列 ([5f9ff91](https://github.com/roseforljh/EveryTalk/commit/5f9ff9153807cf98e550a068b79c094e002d5805))
* Cloudflare 工具名去掉点号，符合 OpenAI 函数名约束 ([079c5c1](https://github.com/roseforljh/EveryTalk/commit/079c5c11e9718c3d43238309c61ff3cb7e8f57ef))
* Cloudflare 授权过期改走续期，写门与资源未命中处理修正 ([a5afc7b](https://github.com/roseforljh/EveryTalk/commit/a5afc7b3473a319973a1a6391c703c172b0889e8))
* Cloudflare 请求失败透出 API 错误详情，新建 Worker 先建脚本 ([2bebd4f](https://github.com/roseforljh/EveryTalk/commit/2bebd4f24956df56ce7551ddab4866bfc49c918d))
* Cloudflare 重新授权弹窗按钮显示加载态 ([d576add](https://github.com/roseforljh/EveryTalk/commit/d576addc9ac12062f510e40ecc49c7e72aeb939d))
* Release Please 改用工作流内置令牌避免 PAT 过期 ([9095355](https://github.com/roseforljh/EveryTalk/commit/90953557430081665af7dc2fa3ccdce6e940aa19))
* WebFetch 改走 Defuddle Server 解析接口 ([a844925](https://github.com/roseforljh/EveryTalk/commit/a844925dab074676128578e28598d0b2bfc6c93b))
* 优化Computer模块数据持久化与配置卡片表单交互 ([ea27313](https://github.com/roseforljh/EveryTalk/commit/ea2731330ae8b9cfeb773b5ee3c051457e52fd3d))
* 优化Gemini与Anthropic多模型客户端载荷构建及流式重试处理 ([992c9b5](https://github.com/roseforljh/EveryTalk/commit/992c9b58ec68c30a1c77da5ead5db72a1178df33))
* 优化Gemini客户端工具调用历史规范化与流式事件解析 ([a6d8bcf](https://github.com/roseforljh/EveryTalk/commit/a6d8bcf3585112edd92fe27c488e1752859a56f1))
* 优化Markdown链接样式与自定义注解文本渲染 ([c72a8ba](https://github.com/roseforljh/EveryTalk/commit/c72a8ba5a964982ab69fcb0e7b3fe69fdac35be6))
* 优化OpenAIResponsesClient请求载荷与消息附件降级处理 ([8fd0413](https://github.com/roseforljh/EveryTalk/commit/8fd04133fc4a4d75451cf34cb1b0600c98b19d6d))
* 优化UI交互流程与ViewModel审批状态管理 ([08f901c](https://github.com/roseforljh/EveryTalk/commit/08f901c43d232864c23f5547722f684ef31e146e))
* 优化UI交互组件、设置页过渡动画与国际化文案 ([2f08bc4](https://github.com/roseforljh/EveryTalk/commit/2f08bc4bf250dd1adccbb0df2050edb8d1b3ce62))
* 优化UI渲染交互、Markdown展示及主题颜色 ([911163c](https://github.com/roseforljh/EveryTalk/commit/911163c9ac9bffc95b0937ef9b007859c8526937))
* 优化侧边栏分组收起动效与分组区域展开状态持久化记忆 ([adf451c](https://github.com/roseforljh/EveryTalk/commit/adf451c0fde44c570501dd91e87ef27ef013b674))
* 优化历史记录加载与消息状态同步机制 ([cbdf7cf](https://github.com/roseforljh/EveryTalk/commit/cbdf7cfa1d47592b52648087072e537c181df33d))
* 优化多模态附件Payload构建与Gemini直连请求工具适配 ([d9c94e0](https://github.com/roseforljh/EveryTalk/commit/d9c94e0d1a01265c4a9f122348f88540fbe04913))
* 优化服务器选择面板网格布局与阴影层次 ([b59c0fc](https://github.com/roseforljh/EveryTalk/commit/b59c0fc1445e5fbd4f932dea7d797120c4704be4))
* 优化模型目录解析与直接客户端协议请求适配 ([7d7c507](https://github.com/roseforljh/EveryTalk/commit/7d7c507d27651152da964a9216242587cacef54a))
* 优化流式事件处理、上下文压缩与待发消息调度控制 ([bfe38a3](https://github.com/roseforljh/EveryTalk/commit/bfe38a3df60078db42bdf2405bc6fc77e5f78c2e))
* 优化用户气泡内边距与 Markdown 渲染首尾空白 ([2b62960](https://github.com/roseforljh/EveryTalk/commit/2b629609c371380b2948a21069345634fc74e393))
* 优化聊天交互、思考过程展示与UI组件适配 ([54bd56b](https://github.com/roseforljh/EveryTalk/commit/54bd56b76a269b95cb8c704a3027d45e9c7b0148))
* 优化聊天输入区主操作按钮动作推断、远程取消重试与 AI 消息页脚附件展示 ([ba27112](https://github.com/roseforljh/EveryTalk/commit/ba27112ad404979f700e7311d0eba1b9b186f8a5))
* 侧边栏会话删除改为由数据驱动避免动画闪回 ([16c35f0](https://github.com/roseforljh/EveryTalk/commit/16c35f08923dd58d416274d4e167ada590a403e4))
* 修复 Agent 恢复快照反序列化兼容性与审批并发状态落库 ([97bac06](https://github.com/roseforljh/EveryTalk/commit/97bac06175ef11460ab6b5f8da9bbbfce4cb167e))
* 修复 MathJax 行内公式自动折行被拆分及空值处理异常 ([f018f81](https://github.com/roseforljh/EveryTalk/commit/f018f813c940c8a160dd21765fb87d8992b83a9d))
* 修正受保护 Secret 写入的结果判定与目标路径 ([963877d](https://github.com/roseforljh/EveryTalk/commit/963877d020571b7e3490fc45b4bd5e5b2e8e94c7))
* 修正手动压缩的窗口预算、附件指纹与用量展示 ([f6faf88](https://github.com/roseforljh/EveryTalk/commit/f6faf88c46bf64ff6c500017cfaf1be0a27eff29))
* 停止任务时一并收尾后台受管任务，接力事件不再误判为完成 ([75b00fa](https://github.com/roseforljh/EveryTalk/commit/75b00faf068965dd6ef13a8527848ab55dd94415))
* 删除会话时容忍 Workspace 清理异常避免锁定历史记录 ([33b16f9](https://github.com/roseforljh/EveryTalk/commit/33b16f9bd8946e548f00b021f4769227ff26a75d))
* 升级Computer容器Helper版本与运行时取消处理机制 ([9ef3d0e](https://github.com/roseforljh/EveryTalk/commit/9ef3d0ef854bbf4c3e856f938d52cd9d8cb2580f))
* 升级Room数据库版本并优化会话历史分批读写与迁移逻辑 ([41aa95e](https://github.com/roseforljh/EveryTalk/commit/41aa95e97fc93f67a75918a523dfb96a61bb0dae))
* 升级Room数据库至版本28并优化历史与Agent状态数据迁移 ([ab31d94](https://github.com/roseforljh/EveryTalk/commit/ab31d9426e3e8a8a28b57946ac3343fb48b34a46))
* 升级数据库Schema至版本33并支持Agent与Computer状态持久化 ([a79483a](https://github.com/roseforljh/EveryTalk/commit/a79483adce1bd4c5752a6497c4d1bc2cd7fbc7e3))
* 升级数据库架构并支持待发消息与Agent运行实体持久化 ([aea0b65](https://github.com/roseforljh/EveryTalk/commit/aea0b65723ea4a670c920893f969abe1d42318aa))
* 升级数据库至版本31并增加Agent干预与授权状态表 ([0e7b589](https://github.com/roseforljh/EveryTalk/commit/0e7b5898b689c033af4dcf038424f808863d3b23))
* 增强 MCP 客户端断线自动重连与不可用连接隔离恢复机制 ([a8dce01](https://github.com/roseforljh/EveryTalk/commit/a8dce0119181bcef5b29cb46a33160f4bcc0ded2))
* 增强数据库损坏数据容错并增加下载附件与工作区运行模式事务支持 ([9b8fe98](https://github.com/roseforljh/EveryTalk/commit/9b8fe98ab34aa6a5ca4edae4547a3eb4eaf85763))
* 完善 Agent 审批流恢复状态同步与 MCP 未授权引导提示 ([ef43d73](https://github.com/roseforljh/EveryTalk/commit/ef43d7393a1cff2b18dae86fdd2bc6801adadb12))
* 完善 Agent 运行状态快照落库与失败转录重放隔离 ([994ab40](https://github.com/roseforljh/EveryTalk/commit/994ab400445e63e29c2df3be527d2eea112e6b90))
* 完善Agent上下文压缩恢复与循环状态持久化 ([5473cf2](https://github.com/roseforljh/EveryTalk/commit/5473cf22fdc240424ad1365c98bf5a31938ee612))
* 完善Agent上下文管理压缩恢复与循环执行逻辑 ([960f3e8](https://github.com/roseforljh/EveryTalk/commit/960f3e8d5214001e515964a4750d3c1f05e662f6))
* 完善Agent上下文管理压缩恢复与模型配置控制器 ([ea31a5b](https://github.com/roseforljh/EveryTalk/commit/ea31a5be4019df5c749cbee478fbcc330ba86d43))
* 完善Agent运行状态存储恢复与并发工具执行机制 ([5fdc115](https://github.com/roseforljh/EveryTalk/commit/5fdc1156e60e3c37d56b0bfa857c68515ac0abe1))
* 完善Agent运行续传与UI弹窗交互样式 ([505e247](https://github.com/roseforljh/EveryTalk/commit/505e247b1bdcd52c20e000c74c31daa3efb8ce95))
* 完善Computer与Agent工具互斥池及多模态网络传输逻辑 ([1740f55](https://github.com/roseforljh/EveryTalk/commit/1740f550b59e7e876f8a8c9eb41280eb2bb0fbe1))
* 完善Computer容器初始化脚本与环境准备配置 ([2ff2e4e](https://github.com/roseforljh/EveryTalk/commit/2ff2e4e19ba9bee1c8d5439d5c8ed43a93caa1ef))
* 完善Computer容器控制与运行时取消重试机制 ([a60bcd3](https://github.com/roseforljh/EveryTalk/commit/a60bcd3688dd2ee8cd22f42bad974a6d92b2595a))
* 完善Computer工具多模态附件解析与桥接 ([dc4c402](https://github.com/roseforljh/EveryTalk/commit/dc4c402a114e16cb96e6242a13e958cb334915bd))
* 完善Computer工具安全信封、终端管理与敏感凭据管控 ([380d85c](https://github.com/roseforljh/EveryTalk/commit/380d85c7d3175fa7d5ea54a3090513e86f2f27b3))
* 完善Markdown链接图文排版与聊天列表滚动定位交互 ([1f35164](https://github.com/roseforljh/EveryTalk/commit/1f351641c2c39a478d1b84548d443d8bcff977f0))
* 完善Markdown链接样式解析与节点渲染适配 ([aaa761f](https://github.com/roseforljh/EveryTalk/commit/aaa761f800beed9d01945e4baaba6e09555da987))
* 完善会话状态控制、消息编辑与数据持久化逻辑 ([2e41222](https://github.com/roseforljh/EveryTalk/commit/2e41222ad50478619c942ebe763972386efab757))
* 完善消息发送流程、附件回退处理与会话管理 ([c07d815](https://github.com/roseforljh/EveryTalk/commit/c07d8151e93c4813cad35cd6471d3c55f29291f5))
* 完善消息发送生命周期管理、远程停止重试与 ApiHandler 协程任务清理 ([33974ee](https://github.com/roseforljh/EveryTalk/commit/33974ee4cefddcb3b083dbda58a5cd9fcb4a17c2))
* 完善消息流式处理与状态控制器交互链路 ([e50006d](https://github.com/roseforljh/EveryTalk/commit/e50006d41835fbbade376e3dd70b5f25453f0f85))
* 强化Agent干预恢复、权限管理与循环生命周期机制 ([e24a12a](https://github.com/roseforljh/EveryTalk/commit/e24a12a1e8c106176974136dc29a3e0e629f4334))
* 忽略app1下的临时gradle缓存目录 ([61778a8](https://github.com/roseforljh/EveryTalk/commit/61778a8a462870aef04e4aa16a8ab931ef3d6efb))
* 忽略app1目录下的node_modules依赖缓存 ([bd84863](https://github.com/roseforljh/EveryTalk/commit/bd84863036ec9838f113ec74ba3a41b5b635281c))
* 恢复扫描不再把等待接力的调用伪造成 App 退出 ([e4ce8ee](https://github.com/roseforljh/EveryTalk/commit/e4ce8ee2ddf3bb8e6b642a958c6b7ea6bc76d7e5))
* 搜索服务商卡片对齐 MCP 列表样式并补充品牌图标 ([bdc4233](https://github.com/roseforljh/EveryTalk/commit/bdc4233676158971173119eba277ee21134a3d23))
* 支持 Anthropic 网页搜索引用提取并补充流式处理状态指示 ([5c5bae0](https://github.com/roseforljh/EveryTalk/commit/5c5bae04b6f2c6f1e7822d5a1b6e378dbf745265))
* 支持模型管理多页签变更批量应用与配置冲突防护 ([0d2f986](https://github.com/roseforljh/EveryTalk/commit/0d2f986cd52be9fa2805e880a5e39e6f60b2596a))
* 支持清理已下架模型配置 ([dd59710](https://github.com/roseforljh/EveryTalk/commit/dd597107fc217d2c44be34f54bea0ad4832eb8d7))
* 支持音频等多媒体附件的序列化保存与持久化清理 ([9643d16](https://github.com/roseforljh/EveryTalk/commit/9643d1650f0f065c7a647a3a8e12bb3ef35abc85))
* 更新Markdown渲染引擎与链接样式测试用例 ([ac348bd](https://github.com/roseforljh/EveryTalk/commit/ac348bd59aa868827e8ac119fd46f457d95fba53))
* 更新Markdown链接样式与富文本测试用例 ([8d85584](https://github.com/roseforljh/EveryTalk/commit/8d85584474deff420a4744fd19fcaee9c1d246de))
* 更新Room数据库版本34的schema文件 ([4bc783d](https://github.com/roseforljh/EveryTalk/commit/4bc783dcafc078c3cdbecedcf39f43f8337e7d3a))
* 更新会话历史与滚动状态相关单元测试 ([40bce95](https://github.com/roseforljh/EveryTalk/commit/40bce955279eec6b24c9715d0ecc6ec177021aec))
* 更新单元测试用例以匹配控制器与UI状态变动 ([520d200](https://github.com/roseforljh/EveryTalk/commit/520d2001330a3b159f47ade412f41a80dbeb3425))
* 流式 Markdown 重基时越界闪退 ([e8b43f2](https://github.com/roseforljh/EveryTalk/commit/e8b43f27e99891efdf3b3f0a8df78edd2caa8afb))
* 深色与浅色主题补齐容器层级 ([fa1d54e](https://github.com/roseforljh/EveryTalk/commit/fa1d54e209107b30d1ba6c4b8a3e4ea022fbf323))
* 界面细节修正 ([b592421](https://github.com/roseforljh/EveryTalk/commit/b5924218c64011b36c94357c959b881fe0a4e72b))
* 移除 Secret 关键词兜底，改由模型调用安全输入工具 ([f125612](https://github.com/roseforljh/EveryTalk/commit/f125612b255fc9a501e1e99d021dd0d72942150a))
* 移除用户气泡文本视觉偏移并优化气泡布局约束 ([cc161a6](https://github.com/roseforljh/EveryTalk/commit/cc161a655e1a6c0f2799589b243c1dc00ade0334))
* 补充与优化GPT风格矢量图标资源及国际化文本 ([409e96d](https://github.com/roseforljh/EveryTalk/commit/409e96deed3810b9d4bd03409b8f4901ee3c78ca))
* 解耦模型推理思考等级选项与远程规格目录 ([640f000](https://github.com/roseforljh/EveryTalk/commit/640f000e68fd10544cb332e1a72264949391331c))
* 适配深色主题启动闪屏背景与反色滤镜 ([e09318f](https://github.com/roseforljh/EveryTalk/commit/e09318f8bef8fd6af491b55ea0c1de834f1f197e))
* 部署失败可用同一份包安全重试 ([261c86f](https://github.com/roseforljh/EveryTalk/commit/261c86f4627f3c1262473672d961e9e70efb86af))
* 重构WebFetch服务并移除废弃的JinaSearch配置 ([fa388a0](https://github.com/roseforljh/EveryTalk/commit/fa388a0661644c2eb8fc2aeaa535a8f52e786b1d))

## [1.28.1](https://github.com/roseforljh/EveryTalk/compare/v1.28.0...v1.28.1) (2026-08-16)


### Bug Fixes

* 版本号更新 ([3f5c228](https://github.com/roseforljh/EveryTalk/commit/3f5c2288fa49b2597a15d957d0bb0a30b613ff2b))

## [1.28.0](https://github.com/roseforljh/EveryTalk/compare/v1.27.0...v1.28.0) (2026-08-16)


### Features

* Agent 后台持续执行与通知恢复实施 ([9ebcc49](https://github.com/roseforljh/EveryTalk/commit/9ebcc49237445def7f0bf4b8738bad73d677ca81))
* **core:** 支持 Skill 能力系统、Agent 控制工具、数据库升级 v22 及上下文优化 ([df9d2f7](https://github.com/roseforljh/EveryTalk/commit/df9d2f7e19573fd66454588c242f4a214ac47e56))
* **services:** 新增 skills-proxy 代理服务工程 ([9597e56](https://github.com/roseforljh/EveryTalk/commit/9597e5652609b29d0d7d686114ff0d9fedf25ffe))
* **ui:** 新增 Skill 市场与详情界面、支持斜杠命令面板与UI联动 ([dcb27a0](https://github.com/roseforljh/EveryTalk/commit/dcb27a07734b9c86e6fff01d26efb7e48b10304f))
* VPS Agent 有状态执行协议与断线对账恢复 ([8184ead](https://github.com/roseforljh/EveryTalk/commit/8184ead08ac0a704c79c67f6790b0fe8ab7a856a))
* 优化 Thinking 过程时间线展示与审批交互界面 ([990d85f](https://github.com/roseforljh/EveryTalk/commit/990d85f9de0d179ecc9e97836a893b3175fb200b))
* 优化技能系统与聊天输入区UI交互及视觉样式对齐 ([2b92fd6](https://github.com/roseforljh/EveryTalk/commit/2b92fd6c46bea93a567393b282951d74b8696062))
* 升级数据库Schema至v24并增强Skill与ToolLoop核心数据链路 ([9fd9567](https://github.com/roseforljh/EveryTalk/commit/9fd9567133eeedb03408b442514a45005410feb4))
* 升级数据库Schema至v25并完善Agent运行连续性与Skill工具运行时 ([a01f5b0](https://github.com/roseforljh/EveryTalk/commit/a01f5b0036659aec8f69b82ae65a306365597cb0))
* 增强Computer文本编辑工具与Agent协调调度链路 ([1a342a0](https://github.com/roseforljh/EveryTalk/commit/1a342a0c1b5f5c71d0845fcb65a9d551b777c91b))
* 完善 Agent 运行状态持久化、远程协议解析与会话删除联动 ([75bff30](https://github.com/roseforljh/EveryTalk/commit/75bff301170e4c86ba0e22bc3368851a00a325c9))
* 支持 Agent 人工审批挂起恢复与数据库 Schema v21 升级 ([64a813e](https://github.com/roseforljh/EveryTalk/commit/64a813edd969c5ca654b36d640455ca7daa55a9b))
* 支持Agent并行工具执行与通知管理优化 ([80c8155](https://github.com/roseforljh/EveryTalk/commit/80c8155d1b8e410d0d8c8415013fba8d606b75b0))


### Bug Fixes

* Markdown 链接规范化与思考时间线状态优化 ([c16a616](https://github.com/roseforljh/EveryTalk/commit/c16a6167b91ea2fb2018da2445e0ff3b8ce37275))
* 优化LLM网络客户端载荷构建与模型参数传递 ([0a4fd1e](https://github.com/roseforljh/EveryTalk/commit/0a4fd1ed27a8ae721a644e1af73a864731a39001))
* 优化Markdown渲染与聊天UI组件交互 ([0092fb7](https://github.com/roseforljh/EveryTalk/commit/0092fb7f09cbee5eecded24af54932b804b8ddf7))
* 优化Skill加载数据处理与流式消息状态控制 ([7c18569](https://github.com/roseforljh/EveryTalk/commit/7c18569cf3f0b15dd1d8e0a4db5668249f6fc4c1))
* 优化UI渲染层、思考状态展示与输入滚动交互 ([b2828a2](https://github.com/roseforljh/EveryTalk/commit/b2828a2219e0579847b006dee9f0254a2fa1c6eb))
* 优化上下文Token用量弹窗展示与思考过程UI ([20676eb](https://github.com/roseforljh/EveryTalk/commit/20676eb92c293c997551c75b68c613e93d696a5d))
* 优化模型参数接口协议展示与Token消耗弹窗布局 ([d6c8096](https://github.com/roseforljh/EveryTalk/commit/d6c8096d60b5ffdc9448ae18b8cd92ab79e194fb))
* 优化流式消息状态管理与Agent运行协调逻辑 ([5965631](https://github.com/roseforljh/EveryTalk/commit/596563137ff06795d106f4081e855d0150e8f684))
* 修复Zip解压目录路径校验与下载按钮加载状态样式 ([d99441f](https://github.com/roseforljh/EveryTalk/commit/d99441f1b3977f00d793dbe836276ad500372b78))
* 完善 Agent 后台持续执行、重连重试与状态恢复逻辑 ([921dcd8](https://github.com/roseforljh/EveryTalk/commit/921dcd8b886c9ca9527ed729ee9a32c62c6e2e4f))
* 完善Agent审批持久化与Computer会话状态管理 ([4078b9b](https://github.com/roseforljh/EveryTalk/commit/4078b9b064ba0dce69dfbd6ba74735a9dabaf3eb))
* 完善Agent运行状态控制与消息流式处理逻辑 ([079a58b](https://github.com/roseforljh/EveryTalk/commit/079a58b58cfce5fc58d32b80719c008c5546164d))
* 完善LLM客户端响应流生命周期与消息解析处理 ([ec2945e](https://github.com/roseforljh/EveryTalk/commit/ec2945e5589b4746da997dd300cd3758f58254a8))
* 抽离统一可展开搜索栏组件并接入模型选择弹窗与Skill下载页 ([37830d9](https://github.com/roseforljh/EveryTalk/commit/37830d9fd11bfa82839627f02ecc3c9d93dad875))
* 更新 Agent 后台持续执行验收测试文档 ([39dc50d](https://github.com/roseforljh/EveryTalk/commit/39dc50dc52b0d97c8b7df9869dd103670d4d30a9))
* 统一弹窗UI风格、固定Skill下载对话框尺寸并优化标签间距 ([f88ec71](https://github.com/roseforljh/EveryTalk/commit/f88ec71d193825d90e9a6bc59b94d7a0d7ef16d5))
* 补充和更新 Agent 后台执行与连接恢复单元测试用例 ([51e47c2](https://github.com/roseforljh/EveryTalk/commit/51e47c2a4bc78ec1c5a121f48dccb1fb65830874))
* 调整OpenAI Responses工具定义允许可选参数 ([00e5b33](https://github.com/roseforljh/EveryTalk/commit/00e5b33c189799f77bb96b7c9c546f122e84fce4))
* 调整斜杠菜单交互保持、同心圆角与AI气泡展开箭头朝向 ([ef63ada](https://github.com/roseforljh/EveryTalk/commit/ef63adafd9de11ee4109df5442d3f5c0d848149c))
* 配置 gitattributes 行尾换行规则 ([10a5380](https://github.com/roseforljh/EveryTalk/commit/10a5380748c2ef1063a3dead202aac22931ae164))

## [1.27.0](https://github.com/roseforljh/EveryTalk/compare/v1.26.0...v1.27.0) (2026-08-14)


### Features

* Pi Agent 审批跨进程恢复与工具结果归档 ([24bde32](https://github.com/roseforljh/EveryTalk/commit/24bde32f5a839c1730d2ac2e2851b59e304dca11))
* VPS Agent 主机命令审批、权限模式与运行态增强 ([1a13820](https://github.com/roseforljh/EveryTalk/commit/1a138209900ea2bb63a27e0d43c4651d9053734f))
* 三种协议续写保留中立 reasoning 内容 ([2d07798](https://github.com/roseforljh/EveryTalk/commit/2d07798dbfac88d670f886883a06ca58d43f680f))
* 完善 Agent 执行链与过程展示 ([f859e58](https://github.com/roseforljh/EveryTalk/commit/f859e589b903d3b3c2908b2fb7f4a0bfd6037055))
* 完善 VPS Agent 交互与服务器管理 ([dc6d3d8](https://github.com/roseforljh/EveryTalk/commit/dc6d3d85dd4280c2828c456d7bf3a00c5d0457f6))
* 完善 VPS Agent 服务器详情与工作区管理 ([ba52093](https://github.com/roseforljh/EveryTalk/commit/ba5209357183b25b98a2083b2143707b73d2d442))
* 实现 Android 本地直连 VPS Agent 核心能力 ([a2715cb](https://github.com/roseforljh/EveryTalk/commit/a2715cb2f94a2e7ea2d7b4754707da27d21bc158))
* 服务器详情展示会话容器数量 ([738b95a](https://github.com/roseforljh/EveryTalk/commit/738b95a8f04e95f87b87005a4eebd9ba05faf70c))


### Bug Fixes

* MCP 连接取消与开关对话框主题统一 ([29928c9](https://github.com/roseforljh/EveryTalk/commit/29928c966c6ce96f948b5f80b98eefee2d5a93cc))
* Release 保留 BC 动态算法并关闭 KSP 增量 ([d136b4d](https://github.com/roseforljh/EveryTalk/commit/d136b4d9f8e6d7fddea8260912538416d84a6df8))
* 主机命令确认卡退场期间屏蔽回到底部按钮 ([283ef57](https://github.com/roseforljh/EveryTalk/commit/283ef57d5dbf4987684e7e8a9156f00f53beb75d))
* 发送流程服务器准备错误不取消发送协程 ([d620760](https://github.com/roseforljh/EveryTalk/commit/d620760d9a8dca8d7908ced441af50e198126b66))
* 启动屏移除系统 Splash 依赖并增加两秒超时兜底 ([5d6f7a4](https://github.com/roseforljh/EveryTalk/commit/5d6f7a4bf0946b10abbd1ff5104706403a2967eb))
* 恢复 Agent 最终回答流式输出 ([f64257d](https://github.com/roseforljh/EveryTalk/commit/f64257df05b18ddf2867534d9a6c6befa3887b06))
* 提升 VPS Agent 连接与任务可靠性 ([32833ba](https://github.com/roseforljh/EveryTalk/commit/32833badf7e034414e440251361d404279c492f6))
* 空白 Agent 占位不阻塞首页定位 ([a141fcc](https://github.com/roseforljh/EveryTalk/commit/a141fcc9924c6f0b6fe58a2447c0163140c8dded))
* 统一服务器异步按钮加载状态 ([6bf894c](https://github.com/roseforljh/EveryTalk/commit/6bf894cefcaed87f90c4c5b50b5f6f7d839beb06))
* 统一服务器管理界面与诊断反馈 ([17b266b](https://github.com/roseforljh/EveryTalk/commit/17b266b75745c4a2590dacad071e11546eb44db7))
* 调整 Agent 权限卡悬浮交互 ([0f8fe59](https://github.com/roseforljh/EveryTalk/commit/0f8fe59127546de6312770853841805c072b7270))

## [1.26.0](https://github.com/roseforljh/EveryTalk/compare/v1.25.0...v1.26.0) (2026-08-09)


### Features

* 启动屏与系统启动屏交接优化 ([5c678c5](https://github.com/roseforljh/EveryTalk/commit/5c678c5dc0baf8e7b0ed49a81c653daf091ea1ff))
* 应用内主题切换 ([0e68ba2](https://github.com/roseforljh/EveryTalk/commit/0e68ba2de0ff153da0ae980d85721cd45aec1a0f))


### Bug Fixes

* 更新举报范围说明为最多 4,000 字符 ([5278a8a](https://github.com/roseforljh/EveryTalk/commit/5278a8ab7c1cd25b654fd02119697bc300b0b909))

## [1.25.0](https://github.com/roseforljh/EveryTalk/compare/v1.24.0...v1.25.0) (2026-08-09)


### Features

* AI 内容安全拦截与举报系统 ([7a0dd51](https://github.com/roseforljh/EveryTalk/commit/7a0dd515fd7c5d23e47a1422fe7b1550bbb35057))
* Markdown 列表标记改层级几何图形并统一标题字重 ([e5c9337](https://github.com/roseforljh/EveryTalk/commit/e5c933714069372521021ce6d3ffab0166a1dfe9))
* 上下文用量圆环使用实时上下文窗口上限 ([eabb8c3](https://github.com/roseforljh/EveryTalk/commit/eabb8c3b7eac27df3acf17a967ef37b850c98811))
* 上下文用量圆环跟随当前会话模型 ([f04ec06](https://github.com/roseforljh/EveryTalk/commit/f04ec06c8724d0062f1d8f9ed6747c0eda246c68))
* 举报入口菜单化并优化举报对话框 ([3c8e70b](https://github.com/roseforljh/EveryTalk/commit/3c8e70bbcad161165925ca777690b7ab1991a3a0))
* 会话搜索改为独立页面并精简抽屉 ([0189c00](https://github.com/roseforljh/EveryTalk/commit/0189c00ccc988fb2c79d3788e1ae0ce00d86dd8e))
* 像素企鹅品牌启动屏与桌面图标 ([e9ae3d1](https://github.com/roseforljh/EveryTalk/commit/e9ae3d1ee5c0d65bfb2c578d4965697a760f3863))
* 全量界面文案迁移到字符串资源并新增 UiMessageLocalizer ([d219649](https://github.com/roseforljh/EveryTalk/commit/d219649a6cb34cec3a9c18464224f8a7d7c3ffc1))
* 原生搜索引用提取网页来源事件 ([864fbdd](https://github.com/roseforljh/EveryTalk/commit/864fbdd37242e2ba6fefee19caeb5dd76fe49a6a))
* 启动屏首帧衔接与系统启动动画 ([7227097](https://github.com/roseforljh/EveryTalk/commit/7227097508521d7ee2e258dc6e3588d7bb873702))
* 应用内语言切换与中文本地化 ([755cf50](https://github.com/roseforljh/EveryTalk/commit/755cf50b15450b7fa100aedce4185a806655e1fb))
* 新增应用信息与隐私政策页面，移除应用内版本更新检查 ([940f424](https://github.com/roseforljh/EveryTalk/commit/940f4240e3a9f7213f8c0cdf4ebc916ef961a333))
* 设置页底部边缘渐隐浮层 ([4a63265](https://github.com/roseforljh/EveryTalk/commit/4a63265ef4e30ba75e11669b82265fc462caf09c))


### Bug Fixes

* Jina 搜索无结果时以查询词作为来源标题 ([f51b6e0](https://github.com/roseforljh/EveryTalk/commit/f51b6e0782aef28618a7f7c91fe281dc1c0a024e))
* 优化 Markdown 列表输出规则 ([8c2e25d](https://github.com/roseforljh/EveryTalk/commit/8c2e25d4b70f299bb410bd8bfab96eebbf457e84))
* 修复仅图片消息无法发送 ([275ea12](https://github.com/roseforljh/EveryTalk/commit/275ea12701c8ab406c87312487dba88991c9f222))
* 修复粘连有序列表解析 ([9f08300](https://github.com/roseforljh/EveryTalk/commit/9f0830076c5805f98ee5b345d2df5184e1c56efa))
* 历史加载预处理收敛到单快照原子提交 ([a65ca20](https://github.com/roseforljh/EveryTalk/commit/a65ca20c12c620726124161202ebcc3d2eaa619f))
* 流式文本过滤保留 Markdown 结构换行 ([159bd95](https://github.com/roseforljh/EveryTalk/commit/159bd95ec75c81d3ee1294cb5fcb22e554d3ef30))
* 移除冗余的媒体读取权限声明 ([471fef8](https://github.com/roseforljh/EveryTalk/commit/471fef8c3ad58a00647ed5509290f675ca461ec8))
* 统一图片处理并保留用户图片原始字节 ([1060216](https://github.com/roseforljh/EveryTalk/commit/10602163b32d307b759d6f8b411e0399fdde6e6d))

## [1.24.0](https://github.com/roseforljh/EveryTalk/compare/v1.23.0...v1.24.0) (2026-08-05)


### Features

* 工具输出硬预算截断与时间线调用计数 ([9d72ed8](https://github.com/roseforljh/EveryTalk/commit/9d72ed850081906e3721a93aa992755b6d1adee1))
* 附件读取工具与文档分页提取 ([2a8c720](https://github.com/roseforljh/EveryTalk/commit/2a8c720416ac3eed8a52117ac1ead258abec6241))


### Bug Fixes

* 粘连代码围栏边界恢复且不吞并后续内容 ([ec5795a](https://github.com/roseforljh/EveryTalk/commit/ec5795a9748f4d7078254da316cc91887e530b91))
* 自动获取模型对话框按钮不再触发取消 ([9e51b7d](https://github.com/roseforljh/EveryTalk/commit/9e51b7d199872dae7517bceefc1a6786a412aea4))

## [1.23.0](https://github.com/roseforljh/EveryTalk/compare/v1.22.0...v1.23.0) (2026-08-02)


### Features

* Anthropic Messages 原生压缩支持 ([b6cdb1a](https://github.com/roseforljh/EveryTalk/commit/b6cdb1aa87dc06db248fd1e60cfc88d918a4b8c8))
* 上下文用量弹窗与自动压缩设置 UI ([1196623](https://github.com/roseforljh/EveryTalk/commit/119662363e774c476c9d458ba7945adcc766f32d))
* 上下文窗口裁剪与 Token 用量追踪 ([966c280](https://github.com/roseforljh/EveryTalk/commit/966c2806d782137e5b73c6afc6070467a6792d1b))
* 发送前自动压缩与 ApiHandler 预创建消息集成 ([dda363d](https://github.com/roseforljh/EveryTalk/commit/dda363d8ddd0a1793abafda992cf4d3f492a98de))
* 各渠道工具循环上下文压缩与原生压缩事件 ([51f30e6](https://github.com/roseforljh/EveryTalk/commit/51f30e69ea24dde422941b1dfc6ea5fe0927d07c))
* 执行步骤时间线与通用底部弹窗组件 ([5f2b958](https://github.com/roseforljh/EveryTalk/commit/5f2b95872dd6756bdb0ce3ff6cf7f6ead5639b70))
* 接入 Anthropic 原生 Messages API 与端点规则 ([bd78ce9](https://github.com/roseforljh/EveryTalk/commit/bd78ce92cac9509df81195c082e756f90050cd28))
* 数据库迁移 v8-v10 支持模型参数与 token 用量 ([5b887fe](https://github.com/roseforljh/EveryTalk/commit/5b887fe283b03294997a0417134d087fba8406d1))
* 模型参数对话框自动加载与用户工具徽标内联 ([612e4b6](https://github.com/roseforljh/EveryTalk/commit/612e4b660f0709bbe7d5a8348e73c4ea76981775))
* 模型目录协议与服务接入 ([a2c5863](https://github.com/roseforljh/EveryTalk/commit/a2c5863dadbe8b506939587add525cad40f835f0))
* 模型能力目录与参数配置体系 ([647ea19](https://github.com/roseforljh/EveryTalk/commit/647ea196971fe4b6f7d49bea705f2522f4f8736d))
* 模型选择下拉打开时定位选中模型居中 ([28e1246](https://github.com/roseforljh/EveryTalk/commit/28e1246e88b5caa73e6c0646e81b0b4f16f00e78))
* 能力解析支持 maxInputTokens 与家族兜底 ([956a7f2](https://github.com/roseforljh/EveryTalk/commit/956a7f23767e484f3bf2f44bb5a7064edbc3a6d8))
* 自动上下文压缩核心与检查点持久化 ([5c04e43](https://github.com/roseforljh/EveryTalk/commit/5c04e43532159b4a33812a9337102ca64345ec8c))
* 连接阶段按配置提前展示 Gemini 推理状态 ([6e75570](https://github.com/roseforljh/EveryTalk/commit/6e75570145ec31d18c1f76ead806ea4df9536b8c))


### Bug Fixes

* Gemini 工具图片嵌套在对应 functionResponse 中 ([d20a66a](https://github.com/roseforljh/EveryTalk/commit/d20a66a84d586a2ffd464854f46172c9f13d05c7))
* 执行抽屉视口测量改用内容高度计算 ([1861daf](https://github.com/roseforljh/EveryTalk/commit/1861daf02e571b059de15731b21d8cb414d7337b))
* 正文冒号粘连无序列表时拆分独立列表 ([a86b61b](https://github.com/roseforljh/EveryTalk/commit/a86b61be718b1b799e6f70938d4d0b52947a855d))
* 独占加粗小标题段落边界修复与间距优化 ([e1bf19e](https://github.com/roseforljh/EveryTalk/commit/e1bf19eed5b6108488428ab091abf6c2914bccfe))
* 行内公式占位框上下保留安全区并扩展段落行高 ([9661c1f](https://github.com/roseforljh/EveryTalk/commit/9661c1ff628b82a2bdb20700a6bb4b9f47e8843a))
* 金额与数字开头公式按完整定界符对消解歧义 ([d637359](https://github.com/roseforljh/EveryTalk/commit/d63735965864301509e6fa9fcb2cc67efbf4c9ec))

## [1.22.0](https://github.com/roseforljh/EveryTalk/compare/v1.21.0...v1.22.0) (2026-07-24)


### Features

* LLM客户端新增 PromptCachePolicy 能力指纹日志 ([86cb576](https://github.com/roseforljh/EveryTalk/commit/86cb576a575ce1a2410462d9f61a43102d116ba6))
* loading/连接状态统一添加实时耗时显示 ([bdea675](https://github.com/roseforljh/EveryTalk/commit/bdea67588d2d9ffc74d128d4b9f8a546b458d473))
* Markdown 链接 Logo — 链接旁显示 favicon，自定义链接颜色去下划线 ([f1a55da](https://github.com/roseforljh/EveryTalk/commit/f1a55da43d2f1e3cf2243930e61ce540d4548574))
* 完成态AI消息惰性展开为Markdown节点项 ([9dfd420](https://github.com/roseforljh/EveryTalk/commit/9dfd420b0fbc59e48f54894de091dada24eeb2e4))


### Bug Fixes

* Markdown表格单元格设置maxLines=Int.MAX_VALUE防止文本被截断 ([de08aa5](https://github.com/roseforljh/EveryTalk/commit/de08aa5b1b558cf351d8334c9384b34cdab548db))
* TopAnchor 哈希纳入 item 顺序/锚点丢失后按索引重新捕获 ([de8b5ae](https://github.com/roseforljh/EveryTalk/commit/de8b5ae2cf88c4f936c3d866fa922eba4fce6148))
* TopAnchor引擎重答阶段与用户操控阶段鲁棒性增强 ([2705e4d](https://github.com/roseforljh/EveryTalk/commit/2705e4df28009b127f0cfe082b8f8cddb8dccff4))
* 代码块初始异步高亮期间抑制resize动画 ([b6db15e](https://github.com/roseforljh/EveryTalk/commit/b6db15e4d5d57c6fc915571c352ab17ba9829600))
* 初始加载滚动拆分为两阶段初始化 ([02f6eb7](https://github.com/roseforljh/EveryTalk/commit/02f6eb78906fb4275e5997ee5e5b3a0f00ad567b))
* 功能面板弹入动画优化/PageSourcesButton解耦 ([2e0f16c](https://github.com/roseforljh/EveryTalk/commit/2e0f16cfa24a55513c3f764da1880232e4842680))
* 底部守护根据 canScrollForward 修正零剩余距离误判 ([a37d02d](https://github.com/roseforljh/EveryTalk/commit/a37d02d9e347a1f02f5929211e9e9fe507684bbd))
* 流式Markdown渲染优化 - rebase触发改进与非流式结束原子校准 ([7285e95](https://github.com/roseforljh/EveryTalk/commit/7285e95b4e1daa4ef021149e9fb9026ad2454d56))
* 清理模型误输出到正文的能力选择卡 ([70e5a16](https://github.com/roseforljh/EveryTalk/commit/70e5a161075ea8af52c3a8433a06aa0c037176b9))
* 重新生成时原地替换用户消息防止LazyColumn key中断 ([bcf67cb](https://github.com/roseforljh/EveryTalk/commit/bcf67cbc5c6264eb1658f152f0173cf1d77b5767))


### Performance Improvements

* 数学公式首帧同步恢复cache/水平滚动惰性绑定 ([5158075](https://github.com/roseforljh/EveryTalk/commit/5158075dfd8677a1bf07242491b470d3c3c7cd9d))

## [1.21.0](https://github.com/roseforljh/EveryTalk/compare/v1.20.3...v1.21.0) (2026-07-20)


### Features

* ApiHandler 图片流处理与 ClipboardController 优化 ([f435f8c](https://github.com/roseforljh/EveryTalk/commit/f435f8ced3c77dcbd84f582b93c5a1b0390be41a))
* ChatMessagesList UI 与测试补充 ([1c25a4b](https://github.com/roseforljh/EveryTalk/commit/1c25a4b6c3172c71a7dedc6c923836ff2f4f6b7a))
* MikePenzMarkdownRenderer 与 MessageProcessor 优化 ([52c3da3](https://github.com/roseforljh/EveryTalk/commit/52c3da3af93da775490ed5346fe959f841f8a488))
* MikePenzMarkdownRenderer 渲染增强 ([eeec7ff](https://github.com/roseforljh/EveryTalk/commit/eeec7ff31a71af30f6094c76b4baec6391c5846c))
* TopAnchorReserveEngine 增强与测试扩展 ([1baebda](https://github.com/roseforljh/EveryTalk/commit/1baebda8c8bdc8eb76af77c5d781cc8f3f48bdd5))
* 优化 BubbleContentTypes 气泡内容与 ChatScrollStateManager 滚动状态 ([2ab56c3](https://github.com/roseforljh/EveryTalk/commit/2ab56c3bbb56b7e26e2ecebe9f8d96281434c1c8))
* 优化 ChatScreen UI 与滚动交互 ([d3a3c14](https://github.com/roseforljh/EveryTalk/commit/d3a3c143c784d35c6c57cd49c43e55c64a5713dd))
* 优化 ChatScreen 与 BubbleContentTypes 渲染 ([d26fcc8](https://github.com/roseforljh/EveryTalk/commit/d26fcc8c35c1f11bee5bbdc8f8d9f83d5c182c71))
* 优化 ChatScreen 与 ChatMessagesList UI ([c632cf0](https://github.com/roseforljh/EveryTalk/commit/c632cf0427e4fabdf157fba52b7455543107202a))
* 升级全部技术栈并统一渲染链路 ([97c3bfd](https://github.com/roseforljh/EveryTalk/commit/97c3bfd989e1d9f0a228f0ec9d32eeeb0dc12f92))
* 增强 Markdown 渲染器图片与表格支持 ([13fa768](https://github.com/roseforljh/EveryTalk/commit/13fa768efa490d5c4e928a210ed44a243104233b))
* 增强 Markdown 渲染核心与流式解析能力 ([9124e2e](https://github.com/roseforljh/EveryTalk/commit/9124e2ebeaf3290909ec694509b3c45761324ee1))
* 增强 Markdown/Math/Streaming 渲染层 ([608095f](https://github.com/roseforljh/EveryTalk/commit/608095fe5a31e3ebcf17ccc6f11e7cabe731ac42))
* 实现 Streaming 流式暂停机制与状态管理重构 ([9e7ea2e](https://github.com/roseforljh/EveryTalk/commit/9e7ea2e08ae39fa3a9c2343d75f6ae901bdfe970))
* 新增 EveryTalkLoadingIndicator 并优化渲染配置 ([4d08e31](https://github.com/roseforljh/EveryTalk/commit/4d08e31b82863eb40dc219c4fd564d5685a8a0e1))
* 新增图片消息模型与 ImagePreviewSelection 组件 ([be0bf25](https://github.com/roseforljh/EveryTalk/commit/be0bf251967dc48d8e133ffdf835f7c29293cb41))
* 统一 Markdown 与 MathJax 渲染链路 ([5a9b7de](https://github.com/roseforljh/EveryTalk/commit/5a9b7de00e1be14098a7c91c326361c769cedf6d))
* 统一 Markdown 渲染为 MikePenz 与 KaTeX ([c54057e](https://github.com/roseforljh/EveryTalk/commit/c54057ea47431ff99591e32a16596030dc0a8640))
* 迁移当前改动到 like-gpt 分支 ([59497fe](https://github.com/roseforljh/EveryTalk/commit/59497feb54f6aa3f325c6b9f0693720053570092))


### Bug Fixes

* ChatScrollStateManager 未暂存修改 ([ca275fe](https://github.com/roseforljh/EveryTalk/commit/ca275fe1b2571f0f82a83be98dea2457edab9eef))
* HistoryManager 避免无变更时的重复保存 ([6dca7a5](https://github.com/roseforljh/EveryTalk/commit/6dca7a5916dd316621f4c54d8aeb433127500ee3))
* MathJax 资产校验增加换行符归一化处理 ([269997a](https://github.com/roseforljh/EveryTalk/commit/269997abee106caf848379bef91fd931c39b4662))
* MikePenzMarkdownRenderer 与 MathRenderer 渲染优化 ([051cc9f](https://github.com/roseforljh/EveryTalk/commit/051cc9f5185ff52bbf85fbb38c4f8769934fae14))
* TopAnchorReserveEngineComposeTest 增加等待避免断言竞争 ([d4be8b4](https://github.com/roseforljh/EveryTalk/commit/d4be8b4dd551030821db259e6805d72602b501a0))

## [1.20.3](https://github.com/roseforljh/EveryTalk/compare/v1.20.2...v1.20.3) (2026-06-16)


### Bug Fixes

* improve web preview error handling ([6aac2df](https://github.com/roseforljh/EveryTalk/commit/6aac2dfe7d8775fc8c182331debdc97f0f2167cd))
* 修复代码预览长按复制崩溃 ([2673d57](https://github.com/roseforljh/EveryTalk/commit/2673d57c7bd5905c0991ee131545a76f80dbb9f8))
* 对齐图像模式加载指示器样式 ([1f48876](https://github.com/roseforljh/EveryTalk/commit/1f488763dd623f5d2f700d2c842fa19471750748))
* 对齐图像模式加载指示器样式，公开 LoadingStageIndicator 可见性 ([6e5c798](https://github.com/roseforljh/EveryTalk/commit/6e5c7980514c10da5fcd1578a79aa9d9187f7522))
* 对齐图像模式输入框亮色主题样式与动画 ([c8cc51a](https://github.com/roseforljh/EveryTalk/commit/c8cc51ab4491ac405cbf3bfdb19ceb38242b7780))

## [1.20.2](https://github.com/roseforljh/EveryTalk/compare/v1.20.1...v1.20.2) (2026-06-10)


### Bug Fixes

* harden app runtime, protocol, and build reliability ([9ec4200](https://github.com/roseforljh/EveryTalk/commit/9ec420013826e7e3f06948b0aa67aeb5eb567acf))
* keep light input plus button borderless ([fe3fc56](https://github.com/roseforljh/EveryTalk/commit/fe3fc56731fa7ca3b62c2a1d1ffe3846bb803ab7))
* merge remote release update before push ([44f581c](https://github.com/roseforljh/EveryTalk/commit/44f581cf3a850e380fe022bd0c69cab743989828))
* stabilize chat progress and sanitize stream text ([f44aaef](https://github.com/roseforljh/EveryTalk/commit/f44aaefc79347ed8769977338d0aaf8919a03a55))

## [1.20.1](https://github.com/roseforljh/EveryTalk/compare/v1.20.0...v1.20.1) (2026-06-07)


### Bug Fixes

* adjust web sources dialog spacing ([8d42b9d](https://github.com/roseforljh/EveryTalk/commit/8d42b9d10a194961521984a83b0b40accf1b74a7))
* refine scroll button behavior ([cdb3704](https://github.com/roseforljh/EveryTalk/commit/cdb37045ea020b3217dc62b219cfbfe0bb4e96ef))
* reset code block scroll after streaming ([80b1c75](https://github.com/roseforljh/EveryTalk/commit/80b1c75fd2543d402a6d155d197c1ac32a1ea47e))
* 优化MCP/搜索标签胶囊样式、会话参数及系统提示对话框UI与IME滚动 ([5c1530b](https://github.com/roseforljh/EveryTalk/commit/5c1530bbcec22f352a914da998096a8694ed7625))
* 优化代码块底部渐变逻辑 ([e35a989](https://github.com/roseforljh/EveryTalk/commit/e35a98993c11634c40e152fa8407bdc3e9c14e6d))
* 优化代码块流式滚动 ([f85f2ed](https://github.com/roseforljh/EveryTalk/commit/f85f2ed663b8dd09b07e1f5b8f9ee1b347a2f4a5))
* 优化代码预览退出动画 ([c59a425](https://github.com/roseforljh/EveryTalk/commit/c59a4252ab1aca443f38dbe2d97595d979c277c2))
* 优化回到底部按钮显示 ([74e5430](https://github.com/roseforljh/EveryTalk/commit/74e54304b399e553ef58402afe9d9c55e3e248a9))
* 优化用户气泡和历史排序 ([e2ab31c](https://github.com/roseforljh/EveryTalk/commit/e2ab31c7f879835aed48b2c73981315c35997c31))
* 修复暗色预览表格点击态对比度 ([e74955a](https://github.com/roseforljh/EveryTalk/commit/e74955aacf55fa8d5fe12609ca2da63e552388bd))
* 修复用户气泡滚动锚点 ([5890e18](https://github.com/roseforljh/EveryTalk/commit/5890e1893c5b225e11232eef5e6f27769cd4e467))

## [1.20.0](https://github.com/roseforljh/EveryTalk/compare/v1.19.7...v1.20.0) (2026-06-07)


### Features

* add swipeable code preview transitions ([38dac4d](https://github.com/roseforljh/EveryTalk/commit/38dac4d0e4ad6f09d433f20ff0de565c7fa92885))
* refine ChatGPT style code block UI and fullscreen preview ([8c7d2e7](https://github.com/roseforljh/EveryTalk/commit/8c7d2e762ada6d9e6ea0076d9f755c03e371bbd6))


### Bug Fixes

* optimize image mode interactions ([10e42dc](https://github.com/roseforljh/EveryTalk/commit/10e42dca5724c103ff3203f95f8a445995334a6e))
* pass current preview mode state to FullScreenCodeViewerDialog ([39f478c](https://github.com/roseforljh/EveryTalk/commit/39f478c78ed0dd8a7a66064ae19fdbc7db040a73))
* polish code preview tab interactions ([c37f5e2](https://github.com/roseforljh/EveryTalk/commit/c37f5e29c97780027a7026b322748555fd2ac03c))
* refine code preview theming and transitions ([0187fdb](https://github.com/roseforljh/EveryTalk/commit/0187fdb618595e9ccc6458fc9d71689f9b94a8a7))
* resize splash logo ([5de1baf](https://github.com/roseforljh/EveryTalk/commit/5de1baf4bf29a6573a5429799e7e6c90421c5364))
* use system splash logo ([5e173ac](https://github.com/roseforljh/EveryTalk/commit/5e173ac1da6fb23c2aeaed7e4ec3fa1ea77ea286))

## [1.19.7](https://github.com/roseforljh/EveryTalk/compare/v1.19.6...v1.19.7) (2026-06-06)


### Bug Fixes

* adjust markdown spacing for nested lists and headings ([0c4d419](https://github.com/roseforljh/EveryTalk/commit/0c4d4197bffcc064ac2c2c68ec17f5bde484a2e9))
* align chat text edges with justified break strategy ([c3d4f2c](https://github.com/roseforljh/EveryTalk/commit/c3d4f2cfa1368274092cf3ea67f456289b76e2d5))
* apply text metrics via descent/ascent to restore proper body line height ([606815f](https://github.com/roseforljh/EveryTalk/commit/606815f210e59df2b078b0555c6deecf79fa5b65))
* customize diffuse shadows for ChatInputArea and plus button in light theme ([2288e37](https://github.com/roseforljh/EveryTalk/commit/2288e379e145a940850c5b3e3b3b6eebf36da6a9))
* optimize chat markdown rendering ([8a8da0c](https://github.com/roseforljh/EveryTalk/commit/8a8da0c2d2bfe77087f7fd0a1f1fb298ae39e0c7))
* polish chat rendering and launcher icon ([ef906f3](https://github.com/roseforljh/EveryTalk/commit/ef906f3eaa76444ad5adf0084954806cc7751b31))
* polish chat rendering and top controls ([4f30c10](https://github.com/roseforljh/EveryTalk/commit/4f30c10500fede0bfd30cdb89373ca2a7e85b035))
* polish chat sources and launcher resources ([05b9e80](https://github.com/roseforljh/EveryTalk/commit/05b9e80d48325aebc7f56954d9b5a2fb91d5aae3))
* refine vector launcher and splash logo ([6275dba](https://github.com/roseforljh/EveryTalk/commit/6275dbaa44484be489923890d1e54d576bed96b9))
* refine web sources dialog ([73ab3d7](https://github.com/roseforljh/EveryTalk/commit/73ab3d7aa217b2a938326d482f53eb1c16b85f88))
* restore input borders and splash resources ([5b04eb4](https://github.com/roseforljh/EveryTalk/commit/5b04eb49aebb3332c26972e47379431c2f36d0ce))
* tighten nested markdown list spacing ([53493f5](https://github.com/roseforljh/EveryTalk/commit/53493f5166cfede4c815a9a30b72bd1ac282a79f))
* update launcher and splash icon ([71703cc](https://github.com/roseforljh/EveryTalk/commit/71703cca628a2e7262bddfdf10d46981d3289862))
* 避免重复点击历史项卡住加载态 ([324fae7](https://github.com/roseforljh/EveryTalk/commit/324fae73306dccc5b699763d08913511c95e7ada))

## [1.19.6](https://github.com/roseforljh/EveryTalk/compare/v1.19.5...v1.19.6) (2026-06-04)


### Bug Fixes

* optimize chat markdown rendering ([cc8575d](https://github.com/roseforljh/EveryTalk/commit/cc8575df3a352e6adbccc48cb3f5be3f932253ac))
* refresh markdown layout on stream completion ([3b74248](https://github.com/roseforljh/EveryTalk/commit/3b742482156c187e7703fea24281d544278ee2cb))
* stabilize markdown link touch handling ([9eac34a](https://github.com/roseforljh/EveryTalk/commit/9eac34a9b647bc08151e5fda4cbd565c80cb3000))
* 修复重答定位与日志脱敏 ([81c7481](https://github.com/roseforljh/EveryTalk/commit/81c7481de079c038e384131e0531f1328d91b6da))

## [1.19.5](https://github.com/roseforljh/EveryTalk/compare/v1.19.4...v1.19.5) (2026-05-30)


### Bug Fixes

* append regenerated turns and constrain image preview ([c9d235e](https://github.com/roseforljh/EveryTalk/commit/c9d235e4c2ca9de8d40e322c9f64b648613597b7))
* optimize dialog and image preview controls ([ae88b9d](https://github.com/roseforljh/EveryTalk/commit/ae88b9d2f221cb98e8129a7d90814a83a3baee26))
* preserve follow-up turns on regenerate ([e2bb3ab](https://github.com/roseforljh/EveryTalk/commit/e2bb3aba453423b9979e393c872fd7de3ec82516))
* refine markdown tables and model styling ([25bcbf0](https://github.com/roseforljh/EveryTalk/commit/25bcbf09095fff08b92542da0adee0dfb65f7007))
* 修复价格表格流式渲染 ([93ae4e6](https://github.com/roseforljh/EveryTalk/commit/93ae4e6a3c51d92d179da8be1bc2f743f0f64cf6))

## [1.19.4](https://github.com/roseforljh/EveryTalk/compare/v1.19.3...v1.19.4) (2026-05-29)


### Bug Fixes

* add history loading skeleton bubbles ([f8f5e8c](https://github.com/roseforljh/EveryTalk/commit/f8f5e8c7c2eb98061d5ff7e3797d0424e433845e))
* align drawer history reset with gpt logic ([f2ec70c](https://github.com/roseforljh/EveryTalk/commit/f2ec70cf4b30d84d5be9b75ce15827234459830f))
* align enter-conversation scroll behavior with GPT ([0a30def](https://github.com/roseforljh/EveryTalk/commit/0a30def4434650bc44cd1c10c9099d55d36c1537))
* improve chat markdown rendering fidelity ([1718ca6](https://github.com/roseforljh/EveryTalk/commit/1718ca6a4c458499e1d94939faf1a73bbcbef435))
* optimize HTML code block preview layout and responsiveness ([44456b4](https://github.com/roseforljh/EveryTalk/commit/44456b498154c33595a6bd54364c369268212ed3))
* P2 streaming render optimizations - plain text Compose rendering and incremental parsing ([02bbb03](https://github.com/roseforljh/EveryTalk/commit/02bbb034c9de2e1203c87e52f3da257f6fcb1480))
* P3 streaming optimizations - delta callback and Compose-native inline markdown rendering ([c9874f1](https://github.com/roseforljh/EveryTalk/commit/c9874f18d5f288d9cb4762f9ff265c67e2c46903))
* refactor empty chat PillCard styles to have thinner borders and transparent background ([703da0d](https://github.com/roseforljh/EveryTalk/commit/703da0d7491cfc293b221dba39e8d3fd6a9ea102))
* replace history loading spinner with skeleton pulse animation ([29ec540](https://github.com/roseforljh/EveryTalk/commit/29ec540ce71336eb8cddda24f8a01ce599b9d523))
* restore ai bubble text selection ([bcc6a58](https://github.com/roseforljh/EveryTalk/commit/bcc6a58fd35e41ce48bda78c0e1db134bad88690))
* 修复流式表格渲染路由 ([7e79081](https://github.com/roseforljh/EveryTalk/commit/7e790816ff0ccd891ae870131bcf0e13ee796fa6))
* 统一对话框样式与复制图标 ([f88577d](https://github.com/roseforljh/EveryTalk/commit/f88577d3c4801b911a0adbc1d50a59818a89c7fb))

## [1.19.3](https://github.com/roseforljh/EveryTalk/compare/v1.19.2...v1.19.3) (2026-05-28)


### Bug Fixes

* align release-please manifest config ([997fddf](https://github.com/roseforljh/EveryTalk/commit/997fddff80e578b429457782125783bda7aa7cbd))
* reduce streaming completion re-rendering ([bd339b8](https://github.com/roseforljh/EveryTalk/commit/bd339b8af4c704e4574bcd58172303a700a347f4))
* restore AI message text selection ([4de3bb0](https://github.com/roseforljh/EveryTalk/commit/4de3bb0c8cc2fe197f08be477e6d7233bc8236b6))
* use release-please simple mode ([bc738b1](https://github.com/roseforljh/EveryTalk/commit/bc738b1f18bebc7083dcc4a95c7eb9ea28abdc4d))

## [1.19.2](https://github.com/roseforljh/EveryTalk/compare/v1.19.1...v1.19.2) (2026-05-21)


### Bug Fixes

* redesign empty chat view with compact pill cards and updated title ([49d7047](https://github.com/roseforljh/EveryTalk/commit/49d704796671975b2079af4b14ea1b988ed3d850))

## [1.19.1](https://github.com/roseforljh/EveryTalk/compare/v1.19.0...v1.19.1) (2026-05-21)


### Bug Fixes

* remove default config card from text mode settings page ([81f7528](https://github.com/roseforljh/EveryTalk/commit/81f75281e64284a85f288ed7d55f70aba0335d4a))

## [1.19.0](https://github.com/roseforljh/EveryTalk/compare/v1.18.2...v1.19.0) (2026-05-21)


### Features

* add glass-morphic quick action cards to empty chat home screen with keyboard animation ([5eb726e](https://github.com/roseforljh/EveryTalk/commit/5eb726eac45c96ce079460bb691a96944aee9604))


### Bug Fixes

* ConfigSwitchPopup model selection dismiss flash ([e286a06](https://github.com/roseforljh/EveryTalk/commit/e286a06134e135d72e5d95e1ff288d3c69c0c420))
* optimize voice selection scroll view area and overlays ([032c394](https://github.com/roseforljh/EveryTalk/commit/032c3944ea7dd1769e99bbb3017254120dee2e48))
* preserve regenerate conversation identity ([940e980](https://github.com/roseforljh/EveryTalk/commit/940e9807d6412b0a6c87d9c3683baab421fdb229))
* unify voice dialog styling ([aac436a](https://github.com/roseforljh/EveryTalk/commit/aac436aceae09e763c76c99ab8c7ea33a512abf0))

## [1.18.2](https://github.com/roseforljh/EveryTalk/compare/v1.18.1...v1.18.2) (2026-05-20)


### Bug Fixes

* 修复内联围栏代码块导致 TableAwareText 无限递归 OOM ([05752d1](https://github.com/roseforljh/EveryTalk/commit/05752d114de7070d8e1446868bd8afd6eccb7171))

## [1.18.1](https://github.com/roseforljh/EveryTalk/compare/v1.18.0...v1.18.1) (2026-05-18)


### Bug Fixes

* claude是世界上最垃圾、最司马的模型 ([615656b](https://github.com/roseforljh/EveryTalk/commit/615656b019cab3020530e7f134724f62720fd4e3))
* 优化编辑配置对话框遮罩效果 ([e3718cf](https://github.com/roseforljh/EveryTalk/commit/e3718cf09240a668b9d7c1511bd38ae9e123b08d))
* 修复历史切换后 AI 回复丢失 ([62184c7](https://github.com/roseforljh/EveryTalk/commit/62184c70934edfddb8f33ce686d0eb334321ee83))
* 切换回话消除底部空白 ([f17f875](https://github.com/roseforljh/EveryTalk/commit/f17f875294b56c8df308de67717ac7f22b587374))
* 完美 ([4bf2d31](https://github.com/roseforljh/EveryTalk/commit/4bf2d3155c0c98abeeefe191882b88c120cb772e))
* 完美置顶 ([9dbf85a](https://github.com/roseforljh/EveryTalk/commit/9dbf85a213d993a7b7494d0042b5ef4061245aad))
* 对齐图像模式置顶滚动 ([cf24b6a](https://github.com/roseforljh/EveryTalk/commit/cf24b6a1bc30e7ea6b54628100a535771fe52f9c))
* 新增codex渠道 ([ce50d2f](https://github.com/roseforljh/EveryTalk/commit/ce50d2f10378a891ecced55f53e59ba016350e72))
* 无敌的寂寞 ([2020c86](https://github.com/roseforljh/EveryTalk/commit/2020c863706d80157fd26f0a393c82fecc796f54))
* 移除气泡置顶上滑强制消费 ([8558c35](https://github.com/roseforljh/EveryTalk/commit/8558c3501e64c0f6f68716c2d8f16c3c8bbfbb5c))
* 编辑配置对话框键盘弹出时按钮不再溢出框外 ([15fb3d5](https://github.com/roseforljh/EveryTalk/commit/15fb3d5600b4bcda894fdc06bff8941a584ca1bd))
* 顶栏按钮圆形按压效果及模型选择卡片样式统一 ([94036b6](https://github.com/roseforljh/EveryTalk/commit/94036b63586760a1985ee680e493f8e79e85562b))
* 顶级前端设计 ([e2a9150](https://github.com/roseforljh/EveryTalk/commit/e2a9150f106a1769d65d2c8dc76b6d962873e49c))

## [1.18.0](https://github.com/roseforljh/EveryTalk/compare/v1.17.1...v1.18.0) (2026-05-18)


### Features

* UI improvements - custom icons, function panel positioning, system prompt border, input animation ([e78c063](https://github.com/roseforljh/EveryTalk/commit/e78c06331e08a242eda11a9228712e85f940ae10))
* 前端大升级 ([b4cc58c](https://github.com/roseforljh/EveryTalk/commit/b4cc58cf29db7d9ebf1b469384c60eb390c35a14))


### Bug Fixes

* 上学的时候抄学霸作业，工作了抄大厂代码01 ([fb01b10](https://github.com/roseforljh/EveryTalk/commit/fb01b10ec5added8d19757c1f0169ae60850cd45))
* 上学的时候抄学霸作业，工作了抄大厂代码02 ([ea86df8](https://github.com/roseforljh/EveryTalk/commit/ea86df87680f4c2c671eebf0a5a202ec355e5adb))
* 上学的时候抄学霸作业，工作了抄大厂代码03 ([8307270](https://github.com/roseforljh/EveryTalk/commit/83072702b483f36188823b541334885a54f70acf))
* 上学的时候抄学霸作业，工作了抄大厂代码04 ([c4ace9c](https://github.com/roseforljh/EveryTalk/commit/c4ace9c2751a68b73c6f25a3db5b5521ab2b5026))
* 修复 Gemini 思考内容回收 ([fdff339](https://github.com/roseforljh/EveryTalk/commit/fdff339bf4b5278463e7204c85b91535463646ff))

## [1.17.1](https://github.com/roseforljh/EveryTalk/compare/v1.17.0...v1.17.1) (2026-05-15)


### Bug Fixes

* gpt-image-2图像编辑 ([9461dd2](https://github.com/roseforljh/EveryTalk/commit/9461dd29659fb092fed338c79cd6366de6334352))
* 优化图像模式输入框区域 ([8b7ced5](https://github.com/roseforljh/EveryTalk/commit/8b7ced57a9d2b353cb70a3c1600ab3f3c4d0bb97))
* 优化图像配置模型获取流程 ([db48ff2](https://github.com/roseforljh/EveryTalk/commit/db48ff275fec3ee75404dc5a7ca76c8d401fa619))
* 修复 Gemini 兼容流结束误报 ([92b9c61](https://github.com/roseforljh/EveryTalk/commit/92b9c61faa4ffd7c36d8f032e2143d41a53656bb))
* 删除所有默认免费模型 ([b735983](https://github.com/roseforljh/EveryTalk/commit/b735983797771b187c71ae4b42c19b6980cb6929))
* 参数补充 ([cffebcd](https://github.com/roseforljh/EveryTalk/commit/cffebcd70de0a5a76603489a88234816ad702c38))
* 图片预览多图滑动+缩放+动画；文本模式图片预览对齐；图像模式加载动画文本滚动 ([a8bcc6f](https://github.com/roseforljh/EveryTalk/commit/a8bcc6f5c003e0ff9d44a48a4332fc3b82862faa))
* 图片预览支持全会话滑动、双指缩放、边界约束、丝滑动画；GPT-IMAGE编辑auto不传size ([25b4635](https://github.com/roseforljh/EveryTalk/commit/25b463547cb083ab23b0ad59d96c31a50fd11d59))
* 文本模式图片操作优化、图像模式置顶逻辑优化 ([91400e0](https://github.com/roseforljh/EveryTalk/commit/91400e06bad609f5255b163ce40d23dab662351b))
* 适配了gpt-iamge-2模型 ([9ed3664](https://github.com/roseforljh/EveryTalk/commit/9ed36644dc89d39165a11c9056b1a3af73cb306d))

## [1.17.0](https://github.com/roseforljh/EveryTalk/compare/v1.16.1...v1.17.0) (2026-05-12)


### Features

* webfetch自动提取网页图片并传递给LLM进行多模态分析 ([518b52f](https://github.com/roseforljh/EveryTalk/commit/518b52fd35eec5c8a8eb18aa1ca89ea2575b279a))
* WebFetch自部署支持 + Jina Search联网搜索兜底 + 错误信息脱敏 ([7d10f73](https://github.com/roseforljh/EveryTalk/commit/7d10f7393326710afaab1fc9cf4039cb17260f6b))


### Bug Fixes

* frame loop 统一控制 pinned 模式下的 drift 修正和 spacer 缩减 ([76f349c](https://github.com/roseforljh/EveryTalk/commit/76f349cacac575b1e13b6511e568b17c82400866))
* pinned 期间禁止用户手动滚动 ([dd0dccc](https://github.com/roseforljh/EveryTalk/commit/dd0dccce2d6182d9364462a51c13fa7879cb81a5))
* spacer 缩减改为 gap 计算，消除底部多余空白 ([c316ae2](https://github.com/roseforljh/EveryTalk/commit/c316ae239cb5e33fadbceb062160d0f0c5655657))
* 优化 pinned scroll 帧循环功耗和 API 结束动画 ([e8b08e0](https://github.com/roseforljh/EveryTalk/commit/e8b08e0b997a2a32fd4d865ffe9c619bc5a8d365))
* 修复AI气泡流式输出时滑动导致高度坍塌 & MCP候选选择器逻辑 ([35ace6b](https://github.com/roseforljh/EveryTalk/commit/35ace6b5cfd7a1f5d6cab0bcb1dc44ae362f42a7))
* 修复AI气泡流式输出时高度坍塌与内容跳转bug ([00ce7b6](https://github.com/roseforljh/EveryTalk/commit/00ce7b67318f787d547b3f505ce953579a7c04bc))
* 修复切换会话底部空白 + AI气泡内容消失 + 流式结束重组 ([f72e13e](https://github.com/roseforljh/EveryTalk/commit/f72e13ebd0f5264984198fbbd0370340fa2680a7))
* 修复思考框收起时用户置顶气泡下落问题 ([5648376](https://github.com/roseforljh/EveryTalk/commit/5648376de5a7c4d4e49ef461207d6f7895fdc6ea))
* 工具调用多项修复 - MCP schema序列化/链接点击/气泡高度/表格解析 ([5875e4f](https://github.com/roseforljh/EveryTalk/commit/5875e4fe526e74fa709d5391a5c49f46aadf5dae))
* 移除 LaunchedEffect(scrollSessionKey) 中的滚动恢复逻辑 ([10ad713](https://github.com/roseforljh/EveryTalk/commit/10ad7139c4adfc4f1722cea3c1d87cc9f193b97c))

## [1.16.1](https://github.com/roseforljh/EveryTalk/compare/v1.16.0...v1.16.1) (2026-05-11)


### Bug Fixes

* 根治流式结束时AI气泡高度坍塌 ([36d73b7](https://github.com/roseforljh/EveryTalk/commit/36d73b7aabe0d2184610d9b80120e90266b0fef2))

## [1.16.0](https://github.com/roseforljh/EveryTalk/compare/v1.15.6...v1.16.0) (2026-05-10)


### Features

* 用户图片附件靠右显示+边缘渐变+桌面图标跟随深色模式实时切换 ([25ecc94](https://github.com/roseforljh/EveryTalk/commit/25ecc9472bff66afd1b19d359eacb1c5941704b5))
* 重构webfetch工具链路，接入Jina Reader API + MCP fallback ([17dc57e](https://github.com/roseforljh/EveryTalk/commit/17dc57ee53da386f98a3bb317614096a829101a2))


### Bug Fixes

* MCP工具调用不积极，优化dispatch策略和系统提示词 ([44ac6c0](https://github.com/roseforljh/EveryTalk/commit/44ac6c0887318cd0c3106b2799b2a71e7152ec54))
* 优化置顶逻辑 ([75519cb](https://github.com/roseforljh/EveryTalk/commit/75519cb24842088a2e3b9cefd7782f2859cfa66f))
* 会话位置记忆 ([db0adde](https://github.com/roseforljh/EveryTalk/commit/db0adde5c956cf38fbc11680b2d95a114a1c6edd))
* 修复置顶滚动session竞态及底部空白问题 ([d07642c](https://github.com/roseforljh/EveryTalk/commit/d07642cb1ac64bd4aaac15ebe08da3737eb69d06))
* 修复重新回答置顶逻辑 ([da2a35e](https://github.com/roseforljh/EveryTalk/commit/da2a35e0ba04554edadf0f5306dcfa4f51c3439f))
* 用户气泡置顶 ([afb9868](https://github.com/roseforljh/EveryTalk/commit/afb9868e783b66f12802ec68d54c25dda83e29cf))

## [1.15.6](https://github.com/roseforljh/EveryTalk/compare/v1.15.5...v1.15.6) (2026-04-26)


### Bug Fixes

* 一些输出上的优化？ ([8bbbb42](https://github.com/roseforljh/EveryTalk/commit/8bbbb421171baf02d9e867bf45ed5095b7147d58))
* 优化数学公式和美金的逻辑冲突 ([9c960a7](https://github.com/roseforljh/EveryTalk/commit/9c960a7617638e5cb1a9d85634fee2a26925ebbe))

## [1.15.5](https://github.com/roseforljh/EveryTalk/compare/v1.15.4...v1.15.5) (2026-04-14)


### Bug Fixes

* bug修复和结构图 ([6a81f29](https://github.com/roseforljh/EveryTalk/commit/6a81f292047a99180623ceee96bab80529d0febc))

## [1.15.4](https://github.com/roseforljh/EveryTalk/compare/v1.15.3...v1.15.4) (2026-04-11)


### Bug Fixes

* 修复工作流 ([4bc991c](https://github.com/roseforljh/EveryTalk/commit/4bc991c1a06bea595625124723ccd7d71954b202))

## [1.15.3](https://github.com/roseforljh/EveryTalk/compare/v1.15.2...v1.15.3) (2026-04-11)


### Bug Fixes

* 优化mcp架构 ([c7fa421](https://github.com/roseforljh/EveryTalk/commit/c7fa4215d43cc84ad312d68987ccd9453a3185b6))
* 优化文本模式加载态动画表现 ([332a7ea](https://github.com/roseforljh/EveryTalk/commit/332a7eaf49ee223809a98b750d8428fd9d9e65c9))
* 优化输出结构 ([3155cf6](https://github.com/roseforljh/EveryTalk/commit/3155cf669deb10d906e43df1c044c967d222c88d))
* 修复潜在和显式bug ([ff24a25](https://github.com/roseforljh/EveryTalk/commit/ff24a25c495d07f655d7e41933c6c5bd9f418e7a))
* 页面跳动 ([33e59f2](https://github.com/roseforljh/EveryTalk/commit/33e59f21651c1ac8c1c7b7d2683e5b4ef06a65d2))

## [1.15.2](https://github.com/roseforljh/EveryTalk/compare/v1.15.1...v1.15.2) (2026-04-04)


### Bug Fixes

* 优化加载时机 ([df1215a](https://github.com/roseforljh/EveryTalk/commit/df1215a38a76c9d8a31b1d4a9f1617709b0586e4))
* 优化流式输出 ([fb183ef](https://github.com/roseforljh/EveryTalk/commit/fb183efa1ab588a482dd518488ab819120cc507b))
* 优化输出格式、修复了一些bug ([32af1ac](https://github.com/roseforljh/EveryTalk/commit/32af1acbf564e2f7e115c8645b2df97ffa5cc8da))
* 修复ai输出卡死 ([c7b6fc2](https://github.com/roseforljh/EveryTalk/commit/c7b6fc2c82a5d9840e6ddd32efa65559b27705e9))
* 修复一些问题 ([57bcedd](https://github.com/roseforljh/EveryTalk/commit/57bceddff2beeddacd0f36045d0f1d52b8104e7f))

## [1.15.1](https://github.com/roseforljh/EveryTalk/compare/v1.15.0...v1.15.1) (2026-04-04)


### Bug Fixes

* 紧急bug修复 ([9a5c3c5](https://github.com/roseforljh/EveryTalk/commit/9a5c3c5a0c3ce03fa582dcae390bb9872c0ae251))

## [1.15.0](https://github.com/roseforljh/EveryTalk/compare/v1.14.0...v1.15.0) (2026-04-04)


### Features

* animate settings tab indicator with swipe and change color to onSurface ([305f429](https://github.com/roseforljh/EveryTalk/commit/305f4298d38ecb48d562643a72d0b2de5a70432a))
* implement swipeable tabs in settings screen and update tab text colors ([fd75d9f](https://github.com/roseforljh/EveryTalk/commit/fd75d9fd77b686b001441adad65098f0d8f8c59a))
* refactor settings screen to three tabs and change chat MCP options to toggle ([fd1fcc3](https://github.com/roseforljh/EveryTalk/commit/fd1fcc33f6c8cee806cbd64b82500d4a57668824))


### Bug Fixes

* 修复双模式bug ([14deb86](https://github.com/roseforljh/EveryTalk/commit/14deb86364c035313038263b754104f3d615c7c8))
* 可以调用工具解析https链接 ([8688850](https://github.com/roseforljh/EveryTalk/commit/86888501c107897e2956afc388534129a20fd243))
* 实现mcp调用能力 ([cc486cf](https://github.com/roseforljh/EveryTalk/commit/cc486cf5b3c44c0592d0171529c03af0ac780e69))
* 适配三方联网搜索 ([ccc484b](https://github.com/roseforljh/EveryTalk/commit/ccc484b36b6efbf0a689567eabcc0b499b08b4f6))

## [1.14.0](https://github.com/roseforljh/EveryTalk/compare/v1.13.2...v1.14.0) (2026-03-29)


### Features

* webfetch按链接注入内建工具 ([b14af72](https://github.com/roseforljh/EveryTalk/commit/b14af7215c1e0ab3b59cdff063e2ecf725f45d85))
* webfetch新增原生抓取服务 ([04ae2b3](https://github.com/roseforljh/EveryTalk/commit/04ae2b3e04edb2bc9e84cc7049202930e3c58505))


### Bug Fixes

* webfetch修复工具状态与连接卡死问题 ([833953b](https://github.com/roseforljh/EveryTalk/commit/833953bb174243d32cc861608f38dadf3f846aae))
* 修复自定义提示词误显示到对话界面 ([1e19af5](https://github.com/roseforljh/EveryTalk/commit/1e19af556ac74547e2295f40ea2b138ba1c6f75e))

## [1.13.2](https://github.com/roseforljh/EveryTalk/compare/v1.13.1...v1.13.2) (2026-03-29)


### Bug Fixes

* 修复复杂数学公式渲染链路 ([8c6efb2](https://github.com/roseforljh/EveryTalk/commit/8c6efb2dd1e1f66ab8ce4e83230099048c7d32e5))
* 修复数据库导致app崩溃和表格渲染 ([8c4bd0d](https://github.com/roseforljh/EveryTalk/commit/8c4bd0d75318b62b5519a25ae38ab1ed20ea26cc))

## [1.13.1](https://github.com/roseforljh/EveryTalk/compare/v1.13.0...v1.13.1) (2026-03-24)


### Bug Fixes

* "/model、/models" ([31d9fe3](https://github.com/roseforljh/EveryTalk/commit/31d9fe3c424ef0acbfb1ee1bef515c3eb7cc59cb))
* 修复openai兼容渠道 ([db45344](https://github.com/roseforljh/EveryTalk/commit/db45344c540307f36e393af63e705c97ff95517e))
* 修复乱码 ([73042ab](https://github.com/roseforljh/EveryTalk/commit/73042abbc6939c3f52069bca0b40b3fbb4502a0e))
* 删除垃圾日志 ([56d1b84](https://github.com/roseforljh/EveryTalk/commit/56d1b841e0fb0aeda70ddcc54936d9744af38291))
* 输出优化 ([02221d9](https://github.com/roseforljh/EveryTalk/commit/02221d94e694e0e3ced38aa2c48c09e0b6143145))

## [1.13.0](https://github.com/roseforljh/EveryTalk/compare/v1.12.9...v1.13.0) (2026-03-15)


### Features

## [1.12.9](https://github.com/roseforljh/EveryTalk/compare/v1.12.8...v1.12.9) (2026-03-06)


### Bug Fixes

* add BreakableLatexRenderer component for markdown UI. ([d843bc0](https://github.com/roseforljh/EveryTalk/commit/d843bc0748175fb2408b04ad387cc4b3c95da19a))
* add TableAwareText component for rich text rendering with Markdown, LaTeX, and table support, including streaming and caching. ([41f1b43](https://github.com/roseforljh/EveryTalk/commit/41f1b435aecddd6bdd7fb2a5d59e69481ef5f24f))
* Implement a comprehensive Markdown rendering and content parsing system with JLatexMath support, streaming policies, and Markwon caching. ([9ddb236](https://github.com/roseforljh/EveryTalk/commit/9ddb2366ff4e735f5bca6249757a5bc3ebce3b54))
* Implement Gemini-like streaming architecture for AI chat responses, including new state management, parsing, and UI rendering components. ([ac9da3e](https://github.com/roseforljh/EveryTalk/commit/ac9da3eee5def3a4f4f1b8c989e4e9f303a4de6d))
* Introduce `TableAwareText` and `BreakableLatexRenderer` for enhanced content rendering with incremental parsing and caching. ([a7ea493](https://github.com/roseforljh/EveryTalk/commit/a7ea493c9e9d1847ae92ceb4ffc94846cb71bb13))
* introduce Markdown content parsing into structured components for rendering and add system prompt injection. ([5dbd80f](https://github.com/roseforljh/EveryTalk/commit/5dbd80ff83c7e12108423a0eeec8392f3159b9d0))
* Introduce streaming chat message processing with enhanced UI components for markdown, math, and tables. ([5ca838f](https://github.com/roseforljh/EveryTalk/commit/5ca838f86b0f965878a1047ac1f7da6e35c43c29))

## [1.12.8](https://github.com/roseforljh/EveryTalk/compare/v1.12.7...v1.12.8) (2026-03-04)


### Bug Fixes

* Introduce Markdown rendering with preprocessing, system prompt injection, and prompt leak guard utilities. ([43e29f5](https://github.com/roseforljh/EveryTalk/commit/43e29f54089dfa0517fc921d6ab220998140cb7c))

## [1.12.7](https://github.com/roseforljh/EveryTalk/compare/v1.12.6...v1.12.7) (2026-03-04)


### Bug Fixes

* Add Markdown rendering with enhanced preprocessing for math, bolding, and text formatting. ([8901d56](https://github.com/roseforljh/EveryTalk/commit/8901d567d0dfcf0ef62e8545b13f5664343d88e2))
* Add Markwon caching and custom rendering with markdown preprocessing utilities. ([430740c](https://github.com/roseforljh/EveryTalk/commit/430740c374e4fe48ae66f7cd8e802c307d88ec8c))
* Implement a new chat screen featuring markdown rendering, typewriter effect, and robust data persistence for messages and media. ([3ebc5d4](https://github.com/roseforljh/EveryTalk/commit/3ebc5d4e0141b5fe7a93e59980e94c37c79d9c33))
* Implement new UI components for table and Markdown rendering, add infographic parsing, and introduce system prompt injection. ([a6e6eef](https://github.com/roseforljh/EveryTalk/commit/a6e6eeff3d770a1389b55ae8378db16990a6b22f))

## [1.12.6](https://github.com/roseforljh/EveryTalk/compare/v1.12.5...v1.12.6) (2026-02-02)


### Bug Fixes

* **chat:** improve fall animation performance by using Spacer item instead of contentPadding ([8b847db](https://github.com/roseforljh/EveryTalk/commit/8b847db68db4a82e0eed736e9457cafb217638eb))
* 历史名称重命名 ([11cda4d](https://github.com/roseforljh/EveryTalk/commit/11cda4dfb608bea5c9ecb6e9403d28f34c979723))

## [1.12.5](https://github.com/roseforljh/EveryTalk/compare/v1.12.4...v1.12.5) (2026-01-29)


### Bug Fixes

* 自动识别最新环境变量 ([ee03270](https://github.com/roseforljh/EveryTalk/commit/ee03270e3777d842ba1ed54b9fda57d67620abff))

## [1.12.4](https://github.com/roseforljh/EveryTalk/compare/v1.12.3...v1.12.4) (2026-01-29)


### Bug Fixes

* bug fix ([f2fcb04](https://github.com/roseforljh/EveryTalk/commit/f2fcb04439b8c131849e551a3fa2b74dca551f86))

## [1.12.3](https://github.com/roseforljh/EveryTalk/compare/v1.12.2...v1.12.3) (2026-01-21)


### Bug Fixes

* **ui:** 修复表格数学公式渲染和代码块吸顶问题 ([6b2532c](https://github.com/roseforljh/EveryTalk/commit/6b2532c4a7f391793187999c870b5c048fc8fbb8))
* **ui:** 输入框多行时动态切换为圆角矩形 ([87f61d6](https://github.com/roseforljh/EveryTalk/commit/87f61d63cdaa6bb1bf25569621331b35d7383a7e))

## [1.12.2](https://github.com/roseforljh/EveryTalk/compare/v1.12.1...v1.12.2) (2026-01-21)


### Bug Fixes

* **ui:** adapt input area colors for light theme ([8e8c344](https://github.com/roseforljh/EveryTalk/commit/8e8c344be8a432ea7dbef0042d458f49220b75d6))
* 优化输出 ([531c4c4](https://github.com/roseforljh/EveryTalk/commit/531c4c488969cca6f1fc5154fdf478e5316bd13e))

## [1.12.1](https://github.com/roseforljh/EveryTalk/compare/v1.12.0...v1.12.1) (2026-01-20)


### Bug Fixes

* optimize chat scroll position and prevent user bubble jump ([e30df7b](https://github.com/roseforljh/EveryTalk/commit/e30df7bab71058d238b88860ece20ff095e486e9))
* **ui:** 修复输入区域弹出面板位置错误 ([3c86d87](https://github.com/roseforljh/EveryTalk/commit/3c86d87c1c179c652dd6bf15347826c751e0738d))

## [1.12.0](https://github.com/roseforljh/EveryTalk/compare/v1.11.3...v1.12.0) (2026-01-18)


### Features

* **infographic:** 重构时间轴布局 + 优化 MDI 图标居中 ([842bf08](https://github.com/roseforljh/EveryTalk/commit/842bf089afba43da9da45f125af02d7529928e75))


### Bug Fixes

* **infographic:** 支持完整 MDI 图标库 + 修复 HTML 内容丢失 ([2319081](https://github.com/roseforljh/EveryTalk/commit/23190816719bce42d997ae4a83a9efc0880c5e38))
* **markdown:** 修复标题中内联数学公式不渲染的问题 ([fb7c9b3](https://github.com/roseforljh/EveryTalk/commit/fb7c9b36e6e3df3cd449514044264eefec5a8db2))
* **ui:** 修复 Markdown 渲染问题 + 优化表格和代码块样式 ([ef31e15](https://github.com/roseforljh/EveryTalk/commit/ef31e157d03007fcadae7b45620b879e44adb55b))

## [1.11.3](https://github.com/roseforljh/EveryTalk/compare/v1.11.2...v1.11.3) (2026-01-18)


### Bug Fixes

* 删除垃圾 ([96076d0](https://github.com/roseforljh/EveryTalk/commit/96076d09ed38c3c66a28fdee2594067b06add00e))

## [1.11.2](https://github.com/roseforljh/EveryTalk/compare/v1.11.1...v1.11.2) (2026-01-18)


### Bug Fixes

* revert to PAT to allow triggering build workflow ([283cd40](https://github.com/roseforljh/EveryTalk/commit/283cd402af98a06e38b9aa06af1a7da93d085d4a))

## [1.11.1](https://github.com/roseforljh/EveryTalk/compare/v1.11.0...v1.11.1) (2026-01-18)


### Bug Fixes

* keep long LaTeX blocks readable with horizontal scroll ([a539a69](https://github.com/roseforljh/EveryTalk/commit/a539a69e60b31eda90ad93a700b6f8f5c2d522ef))
* math formula rendering and click preview ([0b61a4f](https://github.com/roseforljh/EveryTalk/commit/0b61a4f6cb97dded004c861e58264dd932e4282a))
* use github token for release-please workflow ([0b70845](https://github.com/roseforljh/EveryTalk/commit/0b70845dffbe5032db29eb9e0dcc98d4d75510cd))

## [1.11.0](https://github.com/roseforljh/EveryTalk/compare/v1.10.2...v1.11.0) (2026-01-12)


### Features

* **mcp-dialog:** 优化MCP对话框UI样式和颜色区分 ([10252a1](https://github.com/roseforljh/EveryTalk/commit/10252a11f65c6b2a7458fd7779901ac0c3c0f926))
* **mcp:** 为OpenAI兼容渠道适配MCP工具调用功能 ([533c679](https://github.com/roseforljh/EveryTalk/commit/533c679e1481107329deb45d87034c9b4fdbf7be))
* **mcp:** 重构MCP传输层并添加Gemini工具调用支持 ([5809344](https://github.com/roseforljh/EveryTalk/commit/5809344a0b2950b5abbf7b79bf6867b9dd338e03))


### Bug Fixes

* **code-block:** restore EOL tokens in fenced code parsing to preserve line breaks ([7f88431](https://github.com/roseforljh/EveryTalk/commit/7f884310bad9876e4c70107923d0e48e15197641))
* **core:** 流式渲染架构优化与Provider抽象重构 ([e0949d8](https://github.com/roseforljh/EveryTalk/commit/e0949d8c5011f8982efa741ffce7c69bcade6e92))
* **image-dialog:** 优化图像比例选择对话框样式 ([20b5a0a](https://github.com/roseforljh/EveryTalk/commit/20b5a0a6f9ed170e51797255d3b76242e22db628))
* **image-gen:** 完善图像模式置顶逻辑并新增图片滑动切换功能 ([73f0f7d](https://github.com/roseforljh/EveryTalk/commit/73f0f7d4029b39878adf28b0c83003c5fc909961))
* **mcp:** 添加MCP协议支持并修复Gemini PDF上传问题 ([d09bb97](https://github.com/roseforljh/EveryTalk/commit/d09bb97f60e5fde658bccd6d1328b4be34aa615f))
* **regenerate:** 重新回答置顶改为事件驱动，消除竞态条件 ([2b10838](https://github.com/roseforljh/EveryTalk/commit/2b1083847742508ceec5310300b8b23de0a7ec68))
* **scroll:** 统一滚动动画曲线，解决从中间位置发送消息时无加速度的问题 ([e044b1f](https://github.com/roseforljh/EveryTalk/commit/e044b1f99dbab724b0f399d12a31774d82de430b))
* **share:** 新增历史会话分享功能，支持导出为Markdown格式 ([7931104](https://github.com/roseforljh/EveryTalk/commit/79311042f818ba701a0839765cef73964e3db152))
* **sticky-header:** 修复代码块吸顶失效问题 ([f191d3b](https://github.com/roseforljh/EveryTalk/commit/f191d3b039a2512de49c8281e7b9e2e543c739d1))
* **streaming:** 修复流式渲染代码块/表格闪烁问题 ([44a9336](https://github.com/roseforljh/EveryTalk/commit/44a9336aea3771f66154c9830e11533b73c70228))
* **streaming:** 修复流式渲染闪烁和表格Markdown格式丢失问题 ([b9be5cd](https://github.com/roseforljh/EveryTalk/commit/b9be5cd19336c00f00b3625520a6f659c54db096))
* 更新默认模型 ([26eec51](https://github.com/roseforljh/EveryTalk/commit/26eec51a04a3809a7a98758ecf6af8fcc1a30283))
* 表格转换 ([e338705](https://github.com/roseforljh/EveryTalk/commit/e3387054c76cba0b2c236c36c419afdea67cc1d4))

## [1.10.2](https://github.com/roseforljh/EveryTalk/compare/v1.10.1...v1.10.2) (2025-12-25)


### Bug Fixes

* 代码块重组 ([0d4a730](https://github.com/roseforljh/EveryTalk/commit/0d4a730ce54cbbfc07d35deb233f2e6406abb8c2))
* 代码长按 ([9c3addc](https://github.com/roseforljh/EveryTalk/commit/9c3addcbc5315503bb7555325608cea6c45ff9af))

## [1.10.1](https://github.com/roseforljh/EveryTalk/compare/v1.10.0...v1.10.1) (2025-12-24)


### Bug Fixes

* 优化编辑功能 ([859e4b9](https://github.com/roseforljh/EveryTalk/commit/859e4b91f20584671f6e3f386affb35fec62251c))
* 修复css样式不生效的bug ([b75f340](https://github.com/roseforljh/EveryTalk/commit/b75f340049881acf2e45db75e447ad5c49188f02))
* 修复了流式结束瞬间因重新解析导致的 UI 重组跳动 ([c68e8d1](https://github.com/roseforljh/EveryTalk/commit/c68e8d12c9fa1ac4bf6f4cebb35ad7a87d9a3c51))
* 显示bug修复 ([bd8baea](https://github.com/roseforljh/EveryTalk/commit/bd8baea82dbc8fa2b338154576efbe61e48a1cb9))
* 滚动优化 ([8608a89](https://github.com/roseforljh/EveryTalk/commit/8608a8922c9eefa115244a33ef5abf02d49aa715))
* 适配语言高亮 ([0b6538e](https://github.com/roseforljh/EveryTalk/commit/0b6538e099fa8d1cce8a71a15db76f6f12e18003))

## [1.10.0](https://github.com/roseforljh/EveryTalk/compare/v1.9.4...v1.10.0) (2025-12-24)


### Features

* 2api适配 ([0baeaa4](https://github.com/roseforljh/EveryTalk/commit/0baeaa46356a8281d304d2fb098fe8f1c39362c3))
* modified:   app1/app/proguard-rules.pro ([0c3f378](https://github.com/roseforljh/EveryTalk/commit/0c3f37830a453cc6843e3e0890bbe295f9b774f2))
* stt-&gt;llm-&gt;tts ([a58d423](https://github.com/roseforljh/EveryTalk/commit/a58d423add201c0aa497f5d95555a46c43626bd0))
* update telegram notification style to send apk with details ([55bbf38](https://github.com/roseforljh/EveryTalk/commit/55bbf3868fcb37cbf8d1c10c750cbabd31b6bd21))
* upgrade telegram notification to send apk file with details ([246f164](https://github.com/roseforljh/EveryTalk/commit/246f1648703d77df48f370f43228b984755a6159))
* 优化VoiceInputScreen.kt文件，从670行大幅精简到209行（减少69%代码量） ([8c078a4](https://github.com/roseforljh/EveryTalk/commit/8c078a4ee298d9e95d02ec081395f07e4dfd1305))
* 全局直连！ ([5b24313](https://github.com/roseforljh/EveryTalk/commit/5b24313845a9dc2721900aabb048338fafd7b7a5))
* 前端ui输出优美的效果 ([12f8445](https://github.com/roseforljh/EveryTalk/commit/12f8445a9077c21644821905cbca87bcc878322a))
* 压缩语音文件 ([bd005ba](https://github.com/roseforljh/EveryTalk/commit/bd005ba40088c726a4c77f7acc0be7f8a0c43d68))
* 增强语音模式中断按钮功能 ([1c2f484](https://github.com/roseforljh/EveryTalk/commit/1c2f48455e817016c458280ae9dcb5ce5be2cd92))
* 完善语音模式 ([071f35c](https://github.com/roseforljh/EveryTalk/commit/071f35c88061419bc0ed1ddf1d4891a0628b029a))
* 移除了监听 isApiCalling 变化的 LaunchedEffect 代码块。 ([1811625](https://github.com/roseforljh/EveryTalk/commit/18116252604c205a58f49f2327d9ccccba8ebae4))
* 网络握手性能优化 ([1b3995b](https://github.com/roseforljh/EveryTalk/commit/1b3995baaebafa0af5d7781e45326a67ea4e56b7))
* 语音模式添加过渡动画 ([202e7f0](https://github.com/roseforljh/EveryTalk/commit/202e7f0a06d88414a61f7df6aa9d3cb38ea1638e))
* 语音流式输出 ([1940752](https://github.com/roseforljh/EveryTalk/commit/1940752953ca194ef67820f1707f0d1964a635cd))
* 过渡动画 ([5c9430c](https://github.com/roseforljh/EveryTalk/commit/5c9430cac026b1271e7d01a70ecd9d67e37dd76c))
* 适配了几个免费的tts ([3aea999](https://github.com/roseforljh/EveryTalk/commit/3aea999167989cbb9d86850bc53ac817b2ed75be))
* 重构对话输出ui显示逻辑 ([c2e2814](https://github.com/roseforljh/EveryTalk/commit/c2e2814b8be4a3daf1d8e4d47ee2730fc0189151))
* 预缓冲阈值改为从 VOICE_STREAM_PREBUFFER_MS 读取，在 StreamAudioPlayer 初始化和 Underrun 重新缓冲处都统一使用： ([4dc3057](https://github.com/roseforljh/EveryTalk/commit/4dc30573d926adebe1ce0d83db331fc15c2a6618))


### Bug Fixes

* ai气泡刷新 ([b655918](https://github.com/roseforljh/EveryTalk/commit/b655918db2a9b2d3f71389c1c1d1af691b6bd6f8))
* ai气泡动画 ([d1cb2a8](https://github.com/roseforljh/EveryTalk/commit/d1cb2a88218cd6bfcce2ba90cba856167e8bbe90))
* bug ([e5626ab](https://github.com/roseforljh/EveryTalk/commit/e5626ab8882170bdd6c063b4981468fefd7b1046))
* bug fix ([ec078af](https://github.com/roseforljh/EveryTalk/commit/ec078af4bf03eade225feeaf26720ef42cb6b2dd))
* bug fix ([ff9e802](https://github.com/roseforljh/EveryTalk/commit/ff9e8024532c2dc737e74f3995115ee9214d35e4))
* bug修复 ([528c1fd](https://github.com/roseforljh/EveryTalk/commit/528c1fdd7a870ee281a34b81af01da6831946cf1))
* bug修复 ([4c0abfb](https://github.com/roseforljh/EveryTalk/commit/4c0abfbe9e58592cf6b9209500053a9b1fc205dd))
* bug修复 ([1c6acf9](https://github.com/roseforljh/EveryTalk/commit/1c6acf932dc8806401364323412947c26107939e))
* correct python script path in build workflow ([5acdfa5](https://github.com/roseforljh/EveryTalk/commit/5acdfa5144c38bfa486e2d59114d07b383a81dd7))
* enable artifact build on PRs and sync version ([0eacfae](https://github.com/roseforljh/EveryTalk/commit/0eacfae9deff27b73f9e2c9d5356bbf0ef7111c1))
* fix something not goog code ([f8d5428](https://github.com/roseforljh/EveryTalk/commit/f8d5428bb19a85ce59ebf4f3cb5ec96e35ad45ed))
* force add github workflows and replace telegram action with curl ([a7af25f](https://github.com/roseforljh/EveryTalk/commit/a7af25fb6796108de2d04ddade7691837c96c7de))
* good ([eea96b2](https://github.com/roseforljh/EveryTalk/commit/eea96b2ae54b952174b86c9d83a646a0d2340ea5))
* Google工具调用 ([de7d0ea](https://github.com/roseforljh/EveryTalk/commit/de7d0ea317db18bd4b5196b1de197826fc969290))
* html ([b1eeef5](https://github.com/roseforljh/EveryTalk/commit/b1eeef5255c36a8ebec0aa466302d04ae6bff888))
* imagemode index mode bug ([db4a940](https://github.com/roseforljh/EveryTalk/commit/db4a940cb9ddd48d03b59357731e08f07ac062c8))
* katex优化 ([3c5537c](https://github.com/roseforljh/EveryTalk/commit/3c5537c8a897328acef3e0620528bdae4dfb696f))
* md格式优化 ([e83c783](https://github.com/roseforljh/EveryTalk/commit/e83c78372b8e15fceba51eca7d015a4ed6c4e3e8))
* md格式自修复增强、针对一些破垃圾狗屎模型 ([3bf8e37](https://github.com/roseforljh/EveryTalk/commit/3bf8e37ea325f03b4ab795d70992450eff661465))
* qwen-long原生识别文档 ([1e87d02](https://github.com/roseforljh/EveryTalk/commit/1e87d029899b1a61fcf55b48f8eff3a46cf3dc03))
* release编译修复、删除废弃代码 ([5f02f1f](https://github.com/roseforljh/EveryTalk/commit/5f02f1ff6fe74a2e8f27f95f71a491b913210a46))
* room ([8764c07](https://github.com/roseforljh/EveryTalk/commit/8764c079da9ef6bf896011f83301acad2f2ba5a2))
* StreamingControls.kt：恢复时同步 StreamingMessageStateManager 累积内容到 messages 列表 ([1c3ac81](https://github.com/roseforljh/EveryTalk/commit/1c3ac8160741581141a0af550872b021ab4a3016))
* STT/TTS 直连客户端，以优化延迟 ([46d458f](https://github.com/roseforljh/EveryTalk/commit/46d458f6118e653cba0fbfc268dacf92903c52f2))
* **ui:** optimize imports in EnhancedMarkdownText ([a371936](https://github.com/roseforljh/EveryTalk/commit/a371936128ec9e930ece0dc2d35c81111e91dd24))
* **ui:** update debug logging ([1d1304e](https://github.com/roseforljh/EveryTalk/commit/1d1304ef0a3080ecd47a66544bdcbf4f5908bff8))
* **ui:** update debug logging ([585ffd8](https://github.com/roseforljh/EveryTalk/commit/585ffd8da73c9b849f23d37557950981949ed9ed))
* **ui:** update debug logging in EnhancedMarkdownText ([da9b93b](https://github.com/roseforljh/EveryTalk/commit/da9b93b8a86aba64497209f7a789d2b21cd03ac8))
* voice mode bug 麦克风按钮逻辑修复与完善 ([7e16006](https://github.com/roseforljh/EveryTalk/commit/7e160065503674f0b2e233eecfc2d36cebe385a3))
* 优化prompt ([dcd709e](https://github.com/roseforljh/EveryTalk/commit/dcd709e85679b59eb1470ca92607ef84238abd55))
* 优化ui ([fd21316](https://github.com/roseforljh/EveryTalk/commit/fd2131687a2c275e52b25b44e94dfda64935ca01))
* 优化代码结构 ([eb747e5](https://github.com/roseforljh/EveryTalk/commit/eb747e55097c5f0d4447ce22b5382013dfecfefe))
* 优化多项潜在问题 ([4152872](https://github.com/roseforljh/EveryTalk/commit/41528722f38b501accb98b86062bf02dd602b93b))
* 优化数学公式布局空间 ([958a1b2](https://github.com/roseforljh/EveryTalk/commit/958a1b2c94e8d74fd818e93810d95ab92344266f))
* 优化滚动效果 ([919528e](https://github.com/roseforljh/EveryTalk/commit/919528ee0978b45dff31c25fcfa46c5a89cb76da))
* 优化滚动逻辑 ([474f47c](https://github.com/roseforljh/EveryTalk/commit/474f47c2c2a636d3d509db808b7967e254969462))
* 优化目录 ([07a93a4](https://github.com/roseforljh/EveryTalk/commit/07a93a43c0e67f679b8905c0740e04f1ec98a7f5))
* 优化目录 ([3e227d2](https://github.com/roseforljh/EveryTalk/commit/3e227d22279e46c302b9519b64c5f6438bd86d0a))
* 优化细节处理 ([dc90c25](https://github.com/roseforljh/EveryTalk/commit/dc90c250ec4570faea817147dad1629805ffdd5c))
* 优化网络 ([b3d20f8](https://github.com/roseforljh/EveryTalk/commit/b3d20f80ff48b64138161cf9ad33e075add61a53))
* 优化输出框UI ([9f807e4](https://github.com/roseforljh/EveryTalk/commit/9f807e48b7f2922a6f5df50c2daf2e0c553befbb))
* 修复 StreamingBuffer.kt：恢复了节流逻辑。现在它会严格遵守 120ms 或 30 个字符的阈值进行刷新，不再对每个字符都立即刷新。这确保了数据以稳定的节奏流向 UI。 ([81852fa](https://github.com/roseforljh/EveryTalk/commit/81852fa51dacd675253448d79ea15d956ec49d9d))
* 修复ai输出结束，总是会跳动的bug ([1200551](https://github.com/roseforljh/EveryTalk/commit/12005513afb736dc4d48e68a339e2ef7b3de7f6f))
* 修复xxx ([d34787f](https://github.com/roseforljh/EveryTalk/commit/d34787ffdc0b27fd64befa6b070f9271f0f9f364))
* 修复两个转换问题，把"和**换个位置 **"文本"** 变成" **文本**"；另一个则是$$ ([d6679fd](https://github.com/roseforljh/EveryTalk/commit/d6679fd65e73ade1180c18a33f3155e8a78efff0))
* 修复了“文件大小检查”误判/漏判的问题、修复了图片缩放判断的逻辑优先级 bug、让“发送附件”真正走统一的文件链路 ([bde3d25](https://github.com/roseforljh/EveryTalk/commit/bde3d251c8f0d295b5f479363790888264e92801))
* 修复了聊天列表滚动的 bug ([ebc68ae](https://github.com/roseforljh/EveryTalk/commit/ebc68aeb0259baf0803253979935c29d6f4db6db))
* 修复代码执行bug ([224fd3b](https://github.com/roseforljh/EveryTalk/commit/224fd3bca3eb2c678e0e2976db9cc3f254b3f616))
* 修复即梦等模型的图像编辑能力 ([fc3eaee](https://github.com/roseforljh/EveryTalk/commit/fc3eaee3eb73b2e22e032a338fb54f3f079e0e23))
* 修复已知bug ([c2e2814](https://github.com/roseforljh/EveryTalk/commit/c2e2814b8be4a3daf1d8e4d47ee2730fc0189151))
* 修复模式切换bug ([b01b18d](https://github.com/roseforljh/EveryTalk/commit/b01b18d7daccb81acdd2c3eccea1021880e515e2))
* 修复潜在bug ([3ad9f92](https://github.com/roseforljh/EveryTalk/commit/3ad9f9274e817258e61c1a11c8d49ed705adb54d))
* 修复潜在问题 ([51cd368](https://github.com/roseforljh/EveryTalk/commit/51cd36808948c9e412c4099b3e614d80e19382a1))
* 修复用户气泡过长造成的对话体验变差的bug ([599e6a0](https://github.com/roseforljh/EveryTalk/commit/599e6a08b8bdc52562efdc317014a9e9bf0a6d92))
* 修复缺失的环境变量 ([9a88dcc](https://github.com/roseforljh/EveryTalk/commit/9a88dccb5146edd4cbe4d6af6ed127bea6c30c02))
* 修复设置按钮按钮的导航逻辑 ([0359433](https://github.com/roseforljh/EveryTalk/commit/03594335bbc21945af01d4d774041551cc1d1354))
* 修复阿里云stt实时流式的bug ([c167e33](https://github.com/roseforljh/EveryTalk/commit/c167e33d9b1b5605f1acf46a8a4277b8beed60b8))
* 修复页面抖动 ([cfef9ea](https://github.com/roseforljh/EveryTalk/commit/cfef9eadbf96c076234e01742824b9cb360f7a43))
* 修改了 DataPersistenceManager.kt，移除了跳过清理的逻辑 ([3fe10ed](https://github.com/roseforljh/EveryTalk/commit/3fe10ed73ee2a13909c4a6473af3951ba8df90a0))
* 减小体积 ([6166c02](https://github.com/roseforljh/EveryTalk/commit/6166c025f1da8ca6c3d11e3159ab12cea9090f17))
* 删除废弃代码 ([beade2e](https://github.com/roseforljh/EveryTalk/commit/beade2e53364f095bc7af9e37cc368b2e2afeacf))
* 加大步数 ([7d91417](https://github.com/roseforljh/EveryTalk/commit/7d914170f32601fe90b5af69390b71ff6544e599))
* 加快tts输出 ([37b6ed4](https://github.com/roseforljh/EveryTalk/commit/37b6ed4f8afaf62f94e3736cc135f0166af98e6c))
* 加快阿里云tts输出首字的速度 ([9ed2f47](https://github.com/roseforljh/EveryTalk/commit/9ed2f470eaa74d0cee5464dd06e190a2a2519b48))
* 动态版本号 ([ae40f9f](https://github.com/roseforljh/EveryTalk/commit/ae40f9f6566619e828f952b518e7ce59f789d663))
* 升级数据库结构 ([acb0b8d](https://github.com/roseforljh/EveryTalk/commit/acb0b8dc64891aa4dce23747bd87092d610d71a7))
* 可能修复了持久化问题 ([fb4fbfe](https://github.com/roseforljh/EveryTalk/commit/fb4fbfe77cd567d3d213a0db1bfbd1a6897770be))
* 合并了 CancellationException 的处理逻辑，将原来的单独 catch (java.util.concurrent.CancellationException) 与通用 catch (Exception) 合并，改为统一在 catch (Exception) 内判断 ([7b05e0e](https://github.com/roseforljh/EveryTalk/commit/7b05e0e4b251a3d3ce6e19cda19ea52445a15380))
* 图像模式bug ([c98110c](https://github.com/roseforljh/EveryTalk/commit/c98110c71554f7f710dd1bd44eac070be016d68c))
* 图像模式两个默认模型的持久化问题修复 ([d5a1ab1](https://github.com/roseforljh/EveryTalk/commit/d5a1ab1828f3cd380428bbea889ef9bbe8306f97))
* 图像模式滚动优化 ([a7a649e](https://github.com/roseforljh/EveryTalk/commit/a7a649e534cece8b942f997bfb89295feb9d0288))
* 图像模式默认模型新增z-image ([af6504e](https://github.com/roseforljh/EveryTalk/commit/af6504eed674bead393c639b9869bc1af48d1134))
* 图像模式默认配置bug ([0336248](https://github.com/roseforljh/EveryTalk/commit/03362487ef9e9103312be5c9294bae66304a5ebb))
* 图像模式默认配置bug修复 ([913a817](https://github.com/roseforljh/EveryTalk/commit/913a817a2269649b63b96ac6390c7b1fa476b6fe))
* 图片持久化的问题 ([c7f6111](https://github.com/roseforljh/EveryTalk/commit/c7f6111659c6574857a67fc1fa8c123de00bb7a3))
* 图片水平 ([02711ec](https://github.com/roseforljh/EveryTalk/commit/02711ecb9aef3010991218c6e5dcc7424554ea91))
* 增加图像模式超时时间限制 ([5d00aae](https://github.com/roseforljh/EveryTalk/commit/5d00aae8b62eebdae3ebe381955a6124798f3add))
* 处理 URL 中的反斜杠转义 ([9fd734f](https://github.com/roseforljh/EveryTalk/commit/9fd734f84104758faef2b83d3af476b86cbd3eec))
* 安装包版本号有问题 ([c4f09b8](https://github.com/roseforljh/EveryTalk/commit/c4f09b8997f0beb0f3956651b0324e9b9155965f))
* 实现系统分享功能 ([ee1987d](https://github.com/roseforljh/EveryTalk/commit/ee1987d9c2ead7b484853f26439afe398ca3bc51))
* 实现行内数学公式转换 ([aeb2f83](https://github.com/roseforljh/EveryTalk/commit/aeb2f833306203761bf6e57ddcd6631931b8afbe))
* 对“表格渲染链路”补上流式结束必然触发最终解析的修复 ([4bf577b](https://github.com/roseforljh/EveryTalk/commit/4bf577b80bdc83bdaa480a2ecb8fa2ea826afb6d))
* 导入导出bug修复、语音模式模型名称bug修复 ([00f1827](https://github.com/roseforljh/EveryTalk/commit/00f18274312dd973af03fac6e8a4f3ec4a81b1d3))
* 当 AI 输出结束时，界面应该会保持稳定，不会再发生跳动 ([95e0b4a](https://github.com/roseforljh/EveryTalk/commit/95e0b4aa08bcb514e296a5d96cc52ed5d555532d))
* 当用户气泡和文本一起发送时布局不正确 ([6486066](https://github.com/roseforljh/EveryTalk/commit/6486066217dd1f8b2d21ab5500adea47fc58e757))
* 思考框小白条bug修复 ([ad39874](https://github.com/roseforljh/EveryTalk/commit/ad398747d0640087849823406747a19a964c7929))
* 我他妈真服了 ([2b70899](https://github.com/roseforljh/EveryTalk/commit/2b70899333cc49fbf2a63face896b6f7d94caaad))
* 按钮UI美化 ([5374b0c](https://github.com/roseforljh/EveryTalk/commit/5374b0c937e2c36f57c339044f4c97b26f228a9d))
* 提示优化 ([ac6214d](https://github.com/roseforljh/EveryTalk/commit/ac6214d00285215811539bd1db29de8f45758ef3))
* 改善卡片交互 ([4e8f415](https://github.com/roseforljh/EveryTalk/commit/4e8f415110bdb5dd82ec95b04e1ba71d3405704d))
* 改善语音模式llm的prompt ([cd0b2c1](https://github.com/roseforljh/EveryTalk/commit/cd0b2c1813ae2e02bb53a6b5d0b5c8883a690cf3))
* 改进交互 ([d6f0453](https://github.com/roseforljh/EveryTalk/commit/d6f0453d3967dc6463bd8b7561f42b85c0e4678b))
* 数学公式转换prompt修复 ([0495123](https://github.com/roseforljh/EveryTalk/commit/0495123869833bdaedab62718ae0b550ae7f79b8))
* 数据库优化 ([d4c49af](https://github.com/roseforljh/EveryTalk/commit/d4c49af99f767da899b948d6baf74ed367b5fb62))
* 文本样式优化 ([ed9b0d5](https://github.com/roseforljh/EveryTalk/commit/ed9b0d571c71a426f321c686d1acd847766821e5))
* 新代码块样式 ([f553712](https://github.com/roseforljh/EveryTalk/commit/f55371242c961ea1a43dbe2d394e20a542d9af8c))
* 更新reamde ([fde034b](https://github.com/roseforljh/EveryTalk/commit/fde034b12f0b059a0998853ef121360f61067929))
* 查看文本bug修复 ([4699daf](https://github.com/roseforljh/EveryTalk/commit/4699dafb2f373d898c652a50f1ff24cc61526391))
* 标记程序化滚动：当代码自动执行置顶滚动时，设置一个“正在自动滚动”的标志位。 ([e7bd663](https://github.com/roseforljh/EveryTalk/commit/e7bd6634890323552dd1edbc9834ad3caa548596))
* 没座！！！ ([e0cf574](https://github.com/roseforljh/EveryTalk/commit/e0cf574d435a273114535cc3d65c0541c2461af4))
* 流式音频播放器成功完成了播放（日志显示"Playback wait timed out"），但等待超时时间过长（15秒） ([4b0f496](https://github.com/roseforljh/EveryTalk/commit/4b0f496ef42b5ef94b06d68631bc1b802e06065e))
* 测试 ([39226a8](https://github.com/roseforljh/EveryTalk/commit/39226a82ccf65b8910a873e935ff0b15676a7cf6))
* 测试 ([ae1dc4e](https://github.com/roseforljh/EveryTalk/commit/ae1dc4e933119155c201ef8d8d9716e5f271bb35))
* 添加了 Telegram 通知功能 ([c1c9b86](https://github.com/roseforljh/EveryTalk/commit/c1c9b864cf0c96acc85aa82a1a4f1bb7b10ca030))
* 渲染结构始终一致 ([01e99b2](https://github.com/roseforljh/EveryTalk/commit/01e99b242df9e12544b758802c99ea269ff7f587))
* 滚动效果优化 ([ef42bf3](https://github.com/roseforljh/EveryTalk/commit/ef42bf359188449a2a8f8d7dce09bceb427cd972))
* 用户气泡不转换md格式、优化用户气泡逻辑 ([0f705fa](https://github.com/roseforljh/EveryTalk/commit/0f705fa24267abf8991daaf1be568ef1d1191f23))
* 直连编译默认配置常量 ([511080a](https://github.com/roseforljh/EveryTalk/commit/511080a8c8ac64b7bdaf642a2747d22c9b6e1536))
* 硅基流动tts爆音 ([6909525](https://github.com/roseforljh/EveryTalk/commit/69095253ac36c47531649a70f41f8582c2ac07fa))
* 移除孤儿文件清理机制 ([609b736](https://github.com/roseforljh/EveryTalk/commit/609b7366054432edc8f67d63d0b2bb855ccc8f9a))
* 移除废弃代码 ([484ca3e](https://github.com/roseforljh/EveryTalk/commit/484ca3e2fb204334613bb8b4783aaccedeabfdb8))
* 统一导入导出逻辑 ([eb24503](https://github.com/roseforljh/EveryTalk/commit/eb24503ba515ee8281f5dd4095562305142a13fe))
* 编译 ([29b06c8](https://github.com/roseforljh/EveryTalk/commit/29b06c8188b48ed425037bcf5b2287bb61ab6308))
* 美化UI ([0dc4953](https://github.com/roseforljh/EveryTalk/commit/0dc495333220f063094570adecaca24a021e55e5))
* 自定义z-image步数 ([93e60ba](https://github.com/roseforljh/EveryTalk/commit/93e60baf24fa427ca86e723a817ac0a38e7754ca))
* 自适应节流 (StreamingBuffer) - 初期快速响应（16ms），后期根据流速自动调整（8-100ms），避免高速流时过度重组导致 UI 卡顿，同时保证首屏体验 ([3ae8f0b](https://github.com/roseforljh/EveryTalk/commit/3ae8f0b025b1499f9f8408363ec681489eef31b0))
* 触发提交 ([54aca5f](https://github.com/roseforljh/EveryTalk/commit/54aca5f5f97310f06afd58ad4db0c6b2d7b4d89d))
* 识别逻辑严格限制为仅对 qwen-long 模型生效 ([0dd4da2](https://github.com/roseforljh/EveryTalk/commit/0dd4da2ef4e63c5785212d6bf1975460ee0d9c86))
* 语音模式bug修复 ([ffc80e5](https://github.com/roseforljh/EveryTalk/commit/ffc80e5ef6749e1c06dc307fd990ac584c08f475))
* 语音模式minimmax终极优化 ([d89f99e](https://github.com/roseforljh/EveryTalk/commit/d89f99e97e152772e479224792316650218e6f2e))
* 语音模式tts设置页面bug修复 ([69f4c49](https://github.com/roseforljh/EveryTalk/commit/69f4c49b3695154a477b9f2a2e538d23b92a3c4f))
* 语音模式修复回调 ([129450b](https://github.com/roseforljh/EveryTalk/commit/129450bcd7e846dae17c7ec9718a2e9a8d3083ad))
* 语音模式流式输出 ([29ceff0](https://github.com/roseforljh/EveryTalk/commit/29ceff0de1c15141ab7dbb9b431d45e870f1f8a6))
* 语音模式的prompt改为英文 ([6023522](https://github.com/roseforljh/EveryTalk/commit/602352227668c0b01b5d41d65e233ea648d06247))
* 语音模式的左滑返回没有像设置左滑返回那样的实时预览返回过渡动画效果 ([f95abcc](https://github.com/roseforljh/EveryTalk/commit/f95abcc0d3455cce2a5e591d70863de694091c1e))
* 适配fun-asr ([f2ce72f](https://github.com/roseforljh/EveryTalk/commit/f2ce72f212be2b1b2cfcdcd60a8611db08d234d3))
* 适配Gemini3 ([811fa92](https://github.com/roseforljh/EveryTalk/commit/811fa92ab2b89050f31d01d6b850beda7d40f73d))
* 适配统一原生联网搜索 ([ae2afe3](https://github.com/roseforljh/EveryTalk/commit/ae2afe3d16060380e344612cec688943a2ebf21a))
* 适配阿里云tts ([d982757](https://github.com/roseforljh/EveryTalk/commit/d982757493d6e37bc4671fd3dcd230f0dcab9a48))
* 重新回答bug ([e39d16a](https://github.com/roseforljh/EveryTalk/commit/e39d16a4213765e4e43d75e368c7effcd6a6c015))
* 重新回答动画优化 ([c6d46e2](https://github.com/roseforljh/EveryTalk/commit/c6d46e2bec6714312ed35850ce6c5fa9e3049c0c))
* 长按bug修复 ([53c0fff](https://github.com/roseforljh/EveryTalk/commit/53c0fffdebe359ab72e4bae523cf2d781d0a6831))
* 阿里云stt实时输出 ([8171fff](https://github.com/roseforljh/EveryTalk/commit/8171fffb75e6003d746723b4bcde8d5aa2b0ed28))
* 阿里系超低延迟 ([3fbed3c](https://github.com/roseforljh/EveryTalk/commit/3fbed3cbf9bc0530a55b1df413dca1120dcc3e2d))
* 限制用户气泡最大高度、优化行内代码样式 ([674717a](https://github.com/roseforljh/EveryTalk/commit/674717abea6e1bae994afc1bf133a01a299da1aa))

## [1.9.4](https://github.com/roseforljh/EveryTalk/compare/v1.9.3...v1.9.4) (2025-12-14)


### Bug Fixes

* 对“表格渲染链路”补上流式结束必然触发最终解析的修复 ([79c3098](https://github.com/roseforljh/EveryTalk/commit/79c30985cfad0a6c4f7287cbdbc24780302168bb))
## [1.9.3](https://github.com/roseforljh/EveryTalk/compare/v1.9.2...v1.9.3) (2025-12-12)


### Bug Fixes

* good ([bb63390](https://github.com/roseforljh/EveryTalk/commit/bb633903136f0d7e22bc742bd0bece57a1791dd1))
* 优化prompt ([dcd709e](https://github.com/roseforljh/EveryTalk/commit/dcd709e85679b59eb1470ca92607ef84238abd55))
* 修复了“文件大小检查”误判/漏判的问题、修复了图片缩放判断的逻辑优先级 bug、让“发送附件”真正走统一的文件链路 ([3d3243e](https://github.com/roseforljh/EveryTalk/commit/3d3243e881ec94516dd39a3590e5f7936b7cf5af))
* 修复模式切换bug ([5ed3ca3](https://github.com/roseforljh/EveryTalk/commit/5ed3ca36fdc80d053b1decad5462ba786ada3c8e))
* 数学公式转换prompt修复 ([bd99077](https://github.com/roseforljh/EveryTalk/commit/bd9907798075a99c5980cc08ffbe7b2abad8465c))
* 渲染结构始终一致 ([dd6dcde](https://github.com/roseforljh/EveryTalk/commit/dd6dcde6d8874305e314ef84278de9585f65f5d4))

## [1.9.2](https://github.com/roseforljh/EveryTalk/compare/v1.9.1...v1.9.2) (2025-12-11)


### Bug Fixes

* ai气泡动画 ([d1cb2a8](https://github.com/roseforljh/EveryTalk/commit/d1cb2a88218cd6bfcce2ba90cba856167e8bbe90))
* StreamingControls.kt：恢复时同步 StreamingMessageStateManager 累积内容到 messages 列表 ([1c3ac81](https://github.com/roseforljh/EveryTalk/commit/1c3ac8160741581141a0af550872b021ab4a3016))
* 优化多项潜在问题 ([4152872](https://github.com/roseforljh/EveryTalk/commit/41528722f38b501accb98b86062bf02dd602b93b))
* 修复潜在bug ([3ad9f92](https://github.com/roseforljh/EveryTalk/commit/3ad9f9274e817258e61c1a11c8d49ed705adb54d))
* 修复潜在问题 ([51cd368](https://github.com/roseforljh/EveryTalk/commit/51cd36808948c9e412c4099b3e614d80e19382a1))
* 图像模式滚动优化 ([a7a649e](https://github.com/roseforljh/EveryTalk/commit/a7a649e534cece8b942f997bfb89295feb9d0288))
* 图像模式默认配置bug修复 ([913a817](https://github.com/roseforljh/EveryTalk/commit/913a817a2269649b63b96ac6390c7b1fa476b6fe))
* 导入导出bug修复、语音模式模型名称bug修复 ([00f1827](https://github.com/roseforljh/EveryTalk/commit/00f18274312dd973af03fac6e8a4f3ec4a81b1d3))
* 改善卡片交互 ([4e8f415](https://github.com/roseforljh/EveryTalk/commit/4e8f415110bdb5dd82ec95b04e1ba71d3405704d))
* 数据库优化 ([d4c49af](https://github.com/roseforljh/EveryTalk/commit/d4c49af99f767da899b948d6baf74ed367b5fb62))
* 滚动效果优化 ([ef42bf3](https://github.com/roseforljh/EveryTalk/commit/ef42bf359188449a2a8f8d7dce09bceb427cd972))
* 自适应节流 (StreamingBuffer) - 初期快速响应（16ms），后期根据流速自动调整（8-100ms），避免高速流时过度重组导致 UI 卡顿，同时保证首屏体验 ([3ae8f0b](https://github.com/roseforljh/EveryTalk/commit/3ae8f0b025b1499f9f8408363ec681489eef31b0))
* 语音模式bug修复 ([ffc80e5](https://github.com/roseforljh/EveryTalk/commit/ffc80e5ef6749e1c06dc307fd990ac584c08f475))
* 重新回答动画优化 ([c6d46e2](https://github.com/roseforljh/EveryTalk/commit/c6d46e2bec6714312ed35850ce6c5fa9e3049c0c))

## [1.9.1](https://github.com/roseforljh/EveryTalk/compare/v1.9.0...v1.9.1) (2025-12-10)


### Bug Fixes

* correct python script path in build workflow ([5acdfa5](https://github.com/roseforljh/EveryTalk/commit/5acdfa5144c38bfa486e2d59114d07b383a81dd7))

## [1.9.0](https://github.com/roseforljh/EveryTalk/compare/v1.8.4...v1.9.0) (2025-12-10)


### Features

* update telegram notification style to send apk with details ([55bbf38](https://github.com/roseforljh/EveryTalk/commit/55bbf3868fcb37cbf8d1c10c750cbabd31b6bd21))
* upgrade telegram notification to send apk file with details ([246f164](https://github.com/roseforljh/EveryTalk/commit/246f1648703d77df48f370f43228b984755a6159))


### Bug Fixes

* force add github workflows and replace telegram action with curl ([a7af25f](https://github.com/roseforljh/EveryTalk/commit/a7af25fb6796108de2d04ddade7691837c96c7de))
* 修复页面抖动 ([cfef9ea](https://github.com/roseforljh/EveryTalk/commit/cfef9eadbf96c076234e01742824b9cb360f7a43))
* 减小体积 ([6166c02](https://github.com/roseforljh/EveryTalk/commit/6166c025f1da8ca6c3d11e3159ab12cea9090f17))

## [1.8.4](https://github.com/roseforljh/EveryTalk/compare/v1.8.3...v1.8.4) (2025-12-10)


### Bug Fixes

* fix something not goog code ([f8d5428](https://github.com/roseforljh/EveryTalk/commit/f8d5428bb19a85ce59ebf4f3cb5ec96e35ad45ed))
* Google工具调用 ([de7d0ea](https://github.com/roseforljh/EveryTalk/commit/de7d0ea317db18bd4b5196b1de197826fc969290))
* qwen-long原生识别文档 ([1e87d02](https://github.com/roseforljh/EveryTalk/commit/1e87d029899b1a61fcf55b48f8eff3a46cf3dc03))
* 修复代码执行bug ([224fd3b](https://github.com/roseforljh/EveryTalk/commit/224fd3bca3eb2c678e0e2976db9cc3f254b3f616))
* 更新reamde ([fde034b](https://github.com/roseforljh/EveryTalk/commit/fde034b12f0b059a0998853ef121360f61067929))
* 添加了 Telegram 通知功能 ([c1c9b86](https://github.com/roseforljh/EveryTalk/commit/c1c9b864cf0c96acc85aa82a1a4f1bb7b10ca030))
* 用户气泡不转换md格式、优化用户气泡逻辑 ([0f705fa](https://github.com/roseforljh/EveryTalk/commit/0f705fa24267abf8991daaf1be568ef1d1191f23))
* 识别逻辑严格限制为仅对 qwen-long 模型生效 ([0dd4da2](https://github.com/roseforljh/EveryTalk/commit/0dd4da2ef4e63c5785212d6bf1975460ee0d9c86))
* 适配统一原生联网搜索 ([ae2afe3](https://github.com/roseforljh/EveryTalk/commit/ae2afe3d16060380e344612cec688943a2ebf21a))
* 重新回答bug ([e39d16a](https://github.com/roseforljh/EveryTalk/commit/e39d16a4213765e4e43d75e368c7effcd6a6c015))
* 长按bug修复 ([53c0fff](https://github.com/roseforljh/EveryTalk/commit/53c0fffdebe359ab72e4bae523cf2d781d0a6831))

## [1.8.3](https://github.com/roseforljh/EveryTalk/compare/v1.8.2...v1.8.3) (2025-12-09)


### Bug Fixes

* md格式自修复增强、针对一些破垃圾狗屎模型 ([3bf8e37](https://github.com/roseforljh/EveryTalk/commit/3bf8e37ea325f03b4ab795d70992450eff661465))
* 优化代码结构 ([eb747e5](https://github.com/roseforljh/EveryTalk/commit/eb747e55097c5f0d4447ce22b5382013dfecfefe))
* 优化目录 ([07a93a4](https://github.com/roseforljh/EveryTalk/commit/07a93a43c0e67f679b8905c0740e04f1ec98a7f5))
* 优化目录 ([3e227d2](https://github.com/roseforljh/EveryTalk/commit/3e227d22279e46c302b9519b64c5f6438bd86d0a))
* 修复阿里云stt实时流式的bug ([c167e33](https://github.com/roseforljh/EveryTalk/commit/c167e33d9b1b5605f1acf46a8a4277b8beed60b8))
* 删除废弃代码 ([beade2e](https://github.com/roseforljh/EveryTalk/commit/beade2e53364f095bc7af9e37cc368b2e2afeacf))
* 加快tts输出 ([37b6ed4](https://github.com/roseforljh/EveryTalk/commit/37b6ed4f8afaf62f94e3736cc135f0166af98e6c))
* 处理 URL 中的反斜杠转义 ([9fd734f](https://github.com/roseforljh/EveryTalk/commit/9fd734f84104758faef2b83d3af476b86cbd3eec))
* 改进交互 ([d6f0453](https://github.com/roseforljh/EveryTalk/commit/d6f0453d3967dc6463bd8b7561f42b85c0e4678b))
* 文本样式优化 ([ed9b0d5](https://github.com/roseforljh/EveryTalk/commit/ed9b0d571c71a426f321c686d1acd847766821e5))
* 新代码块样式 ([f553712](https://github.com/roseforljh/EveryTalk/commit/f55371242c961ea1a43dbe2d394e20a542d9af8c))
* 没座！！！ ([e0cf574](https://github.com/roseforljh/EveryTalk/commit/e0cf574d435a273114535cc3d65c0541c2461af4))
* 直连编译默认配置常量 ([511080a](https://github.com/roseforljh/EveryTalk/commit/511080a8c8ac64b7bdaf642a2747d22c9b6e1536))
* 移除废弃代码 ([484ca3e](https://github.com/roseforljh/EveryTalk/commit/484ca3e2fb204334613bb8b4783aaccedeabfdb8))
* 语音模式修复回调 ([129450b](https://github.com/roseforljh/EveryTalk/commit/129450bcd7e846dae17c7ec9718a2e9a8d3083ad))
* 语音模式的prompt改为英文 ([6023522](https://github.com/roseforljh/EveryTalk/commit/602352227668c0b01b5d41d65e233ea648d06247))

## [1.8.2](https://github.com/roseforljh/EveryTalk/compare/v1.8.1...v1.8.2) (2025-12-09)


### Bug Fixes

* 修复缺失的环境变量 ([9a88dcc](https://github.com/roseforljh/EveryTalk/commit/9a88dccb5146edd4cbe4d6af6ed127bea6c30c02))

## [1.8.1](https://github.com/roseforljh/EveryTalk/compare/v1.8.0...v1.8.1) (2025-12-08)


### Bug Fixes

* bug fix ([ec078af](https://github.com/roseforljh/EveryTalk/commit/ec078af4bf03eade225feeaf26720ef42cb6b2dd))
* 修复即梦等模型的图像编辑能力 ([fc3eaee](https://github.com/roseforljh/EveryTalk/commit/fc3eaee3eb73b2e22e032a338fb54f3f079e0e23))
* 适配Gemini3 ([811fa92](https://github.com/roseforljh/EveryTalk/commit/811fa92ab2b89050f31d01d6b850beda7d40f73d))

## [1.8.0](https://github.com/roseforljh/EveryTalk/compare/v1.7.20...v1.8.0) (2025-12-08)


### Features

* 全局直连！ ([5b24313](https://github.com/roseforljh/EveryTalk/commit/5b24313845a9dc2721900aabb048338fafd7b7a5))


### Bug Fixes

* release编译修复、删除废弃代码 ([5f02f1f](https://github.com/roseforljh/EveryTalk/commit/5f02f1ff6fe74a2e8f27f95f71a491b913210a46))
* 编译 ([29b06c8](https://github.com/roseforljh/EveryTalk/commit/29b06c8188b48ed425037bcf5b2287bb61ab6308))
* 语音模式minimmax终极优化 ([d89f99e](https://github.com/roseforljh/EveryTalk/commit/d89f99e97e152772e479224792316650218e6f2e))

## [1.7.20](https://github.com/roseforljh/EveryTalk/compare/v1.7.19...v1.7.20) (2025-12-07)


### Bug Fixes

* room ([8764c07](https://github.com/roseforljh/EveryTalk/commit/8764c079da9ef6bf896011f83301acad2f2ba5a2))
* STT/TTS 直连客户端，以优化延迟 ([46d458f](https://github.com/roseforljh/EveryTalk/commit/46d458f6118e653cba0fbfc268dacf92903c52f2))
* 修复设置按钮按钮的导航逻辑 ([0359433](https://github.com/roseforljh/EveryTalk/commit/03594335bbc21945af01d4d774041551cc1d1354))
* 升级数据库结构 ([acb0b8d](https://github.com/roseforljh/EveryTalk/commit/acb0b8dc64891aa4dce23747bd87092d610d71a7))
* 改善语音模式llm的prompt ([cd0b2c1](https://github.com/roseforljh/EveryTalk/commit/cd0b2c1813ae2e02bb53a6b5d0b5c8883a690cf3))
* 移除孤儿文件清理机制 ([609b736](https://github.com/roseforljh/EveryTalk/commit/609b7366054432edc8f67d63d0b2bb855ccc8f9a))
* 阿里系超低延迟 ([3fbed3c](https://github.com/roseforljh/EveryTalk/commit/3fbed3cbf9bc0530a55b1df413dca1120dcc3e2d))

## [1.7.19](https://github.com/roseforljh/EveryTalk/compare/v1.7.18...v1.7.19) (2025-12-07)


### Bug Fixes

* bug fix ([ff9e802](https://github.com/roseforljh/EveryTalk/commit/ff9e8024532c2dc737e74f3995115ee9214d35e4))
* 优化网络 ([b3d20f8](https://github.com/roseforljh/EveryTalk/commit/b3d20f80ff48b64138161cf9ad33e075add61a53))

## [1.7.18](https://github.com/roseforljh/EveryTalk/compare/v1.7.17...v1.7.18) (2025-12-07)


### Bug Fixes

* 加快阿里云tts输出首字的速度 ([9ed2f47](https://github.com/roseforljh/EveryTalk/commit/9ed2f470eaa74d0cee5464dd06e190a2a2519b48))
* 可能修复了持久化问题 ([fb4fbfe](https://github.com/roseforljh/EveryTalk/commit/fb4fbfe77cd567d3d213a0db1bfbd1a6897770be))
* 图像模式两个默认模型的持久化问题修复 ([d5a1ab1](https://github.com/roseforljh/EveryTalk/commit/d5a1ab1828f3cd380428bbea889ef9bbe8306f97))
* 图片持久化的问题 ([c7f6111](https://github.com/roseforljh/EveryTalk/commit/c7f6111659c6574857a67fc1fa8c123de00bb7a3))
* 适配fun-asr ([f2ce72f](https://github.com/roseforljh/EveryTalk/commit/f2ce72f212be2b1b2cfcdcd60a8611db08d234d3))
* 适配阿里云tts ([d982757](https://github.com/roseforljh/EveryTalk/commit/d982757493d6e37bc4671fd3dcd230f0dcab9a48))
* 阿里云stt实时输出 ([8171fff](https://github.com/roseforljh/EveryTalk/commit/8171fffb75e6003d746723b4bcde8d5aa2b0ed28))

## [1.7.17](https://github.com/roseforljh/EveryTalk/compare/v1.7.16...v1.7.17) (2025-12-04)


### Bug Fixes

* 优化ui ([fd21316](https://github.com/roseforljh/EveryTalk/commit/fd2131687a2c275e52b25b44e94dfda64935ca01))
* 加大步数 ([7d91417](https://github.com/roseforljh/EveryTalk/commit/7d914170f32601fe90b5af69390b71ff6544e599))
* 增加图像模式超时时间限制 ([5d00aae](https://github.com/roseforljh/EveryTalk/commit/5d00aae8b62eebdae3ebe381955a6124798f3add))

## [1.7.16](https://github.com/roseforljh/EveryTalk/compare/v1.7.15...v1.7.16) (2025-12-04)


### Bug Fixes

* 查看文本bug修复 ([4699daf](https://github.com/roseforljh/EveryTalk/commit/4699dafb2f373d898c652a50f1ff24cc61526391))
* 统一导入导出逻辑 ([eb24503](https://github.com/roseforljh/EveryTalk/commit/eb24503ba515ee8281f5dd4095562305142a13fe))
* 美化UI ([0dc4953](https://github.com/roseforljh/EveryTalk/commit/0dc495333220f063094570adecaca24a021e55e5))
* 自定义z-image步数 ([93e60ba](https://github.com/roseforljh/EveryTalk/commit/93e60baf24fa427ca86e723a817ac0a38e7754ca))

## [1.7.15](https://github.com/roseforljh/EveryTalk/compare/v1.7.14...v1.7.15) (2025-12-03)


### Bug Fixes

* bug ([e5626ab](https://github.com/roseforljh/EveryTalk/commit/e5626ab8882170bdd6c063b4981468fefd7b1046))

## [1.7.14](https://github.com/roseforljh/EveryTalk/compare/v1.7.13...v1.7.14) (2025-12-03)


### Bug Fixes

* 图像模式默认模型新增z-image ([af6504e](https://github.com/roseforljh/EveryTalk/commit/af6504eed674bead393c639b9869bc1af48d1134))

## [1.7.13](https://github.com/roseforljh/EveryTalk/compare/v1.7.12...v1.7.13) (2025-12-03)


### Bug Fixes

* md格式优化 ([e83c783](https://github.com/roseforljh/EveryTalk/commit/e83c78372b8e15fceba51eca7d015a4ed6c4e3e8))
* 修复 StreamingBuffer.kt：恢复了节流逻辑。现在它会严格遵守 120ms 或 30 个字符的阈值进行刷新，不再对每个字符都立即刷新。这确保了数据以稳定的节奏流向 UI。 ([81852fa](https://github.com/roseforljh/EveryTalk/commit/81852fa51dacd675253448d79ea15d956ec49d9d))

## [1.7.12](https://github.com/roseforljh/EveryTalk/compare/v1.7.11...v1.7.12) (2025-12-01)


### Bug Fixes

* katex优化 ([3c5537c](https://github.com/roseforljh/EveryTalk/commit/3c5537c8a897328acef3e0620528bdae4dfb696f))
* 优化数学公式布局空间 ([958a1b2](https://github.com/roseforljh/EveryTalk/commit/958a1b2c94e8d74fd818e93810d95ab92344266f))
* 修复两个转换问题，把"和**换个位置 **"文本"** 变成" **文本**"；另一个则是$$ ([d6679fd](https://github.com/roseforljh/EveryTalk/commit/d6679fd65e73ade1180c18a33f3155e8a78efff0))

## [1.7.11](https://github.com/roseforljh/EveryTalk/compare/v1.7.10...v1.7.11) (2025-11-30)


### Bug Fixes

* voice mode bug 麦克风按钮逻辑修复与完善 ([7e16006](https://github.com/roseforljh/EveryTalk/commit/7e160065503674f0b2e233eecfc2d36cebe385a3))
* 优化滚动效果 ([919528e](https://github.com/roseforljh/EveryTalk/commit/919528ee0978b45dff31c25fcfa46c5a89cb76da))
* 优化滚动逻辑 ([474f47c](https://github.com/roseforljh/EveryTalk/commit/474f47c2c2a636d3d509db808b7967e254969462))
* 图片水平 ([02711ec](https://github.com/roseforljh/EveryTalk/commit/02711ecb9aef3010991218c6e5dcc7424554ea91))
* 实现行内数学公式转换 ([aeb2f83](https://github.com/roseforljh/EveryTalk/commit/aeb2f833306203761bf6e57ddcd6631931b8afbe))
* 当 AI 输出结束时，界面应该会保持稳定，不会再发生跳动 ([95e0b4a](https://github.com/roseforljh/EveryTalk/commit/95e0b4aa08bcb514e296a5d96cc52ed5d555532d))
* 语音模式流式输出 ([29ceff0](https://github.com/roseforljh/EveryTalk/commit/29ceff0de1c15141ab7dbb9b431d45e870f1f8a6))
* 限制用户气泡最大高度、优化行内代码样式 ([674717a](https://github.com/roseforljh/EveryTalk/commit/674717abea6e1bae994afc1bf133a01a299da1aa))

## [1.7.10](https://github.com/roseforljh/EveryTalk/compare/v1.7.9...v1.7.10) (2025-11-26)


### Bug Fixes

* 按钮UI美化 ([5374b0c](https://github.com/roseforljh/EveryTalk/commit/5374b0c937e2c36f57c339044f4c97b26f228a9d))

## [1.7.9](https://github.com/roseforljh/EveryTalk/compare/v1.7.8...v1.7.9) (2025-11-26)


### Bug Fixes

* 优化输出框UI ([9f807e4](https://github.com/roseforljh/EveryTalk/commit/9f807e48b7f2922a6f5df50c2daf2e0c553befbb))

## [1.7.8](https://github.com/roseforljh/EveryTalk/compare/v1.7.7...v1.7.8) (2025-11-26)


### Bug Fixes

* bug修复 ([1c6acf9](https://github.com/roseforljh/EveryTalk/commit/1c6acf932dc8806401364323412947c26107939e))

## [1.7.7](https://github.com/roseforljh/EveryTalk/compare/v1.7.6...v1.7.7) (2025-11-26)


### Bug Fixes

* 修复用户气泡过长造成的对话体验变差的bug ([599e6a0](https://github.com/roseforljh/EveryTalk/commit/599e6a08b8bdc52562efdc317014a9e9bf0a6d92))

## [1.7.6](https://github.com/roseforljh/EveryTalk/compare/v1.7.5...v1.7.6) (2025-11-26)


### Bug Fixes

* 动态版本号 ([ae40f9f](https://github.com/roseforljh/EveryTalk/commit/ae40f9f6566619e828f952b518e7ce59f789d663))
* 安装包版本号有问题 ([c4f09b8](https://github.com/roseforljh/EveryTalk/commit/c4f09b8997f0beb0f3956651b0324e9b9155965f))

## [1.7.5](https://github.com/roseforljh/EveryTalk/compare/v1.7.4...v1.7.5) (2025-11-26)


### Bug Fixes

* **ui:** update debug logging ([1d1304e](https://github.com/roseforljh/EveryTalk/commit/1d1304ef0a3080ecd47a66544bdcbf4f5908bff8))
* **ui:** update debug logging ([585ffd8](https://github.com/roseforljh/EveryTalk/commit/585ffd8da73c9b849f23d37557950981949ed9ed))
* **ui:** update debug logging in EnhancedMarkdownText ([da9b93b](https://github.com/roseforljh/EveryTalk/commit/da9b93b8a86aba64497209f7a789d2b21cd03ac8))

## [1.7.4](https://github.com/roseforljh/EveryTalk/compare/v1.7.3...v1.7.4) (2025-11-26)


### Bug Fixes

* **ui:** optimize imports in EnhancedMarkdownText ([a371936](https://github.com/roseforljh/EveryTalk/commit/a371936128ec9e930ece0dc2d35c81111e91dd24))

## [1.10.0](https://github.com/roseforljh/EveryTalk/compare/v1.9.0...v1.10.0) (2025-11-26)


### Features

* 2api适配 ([0baeaa4](https://github.com/roseforljh/EveryTalk/commit/0baeaa46356a8281d304d2fb098fe8f1c39362c3))
* modified:   app1/app/proguard-rules.pro ([0c3f378](https://github.com/roseforljh/EveryTalk/commit/0c3f37830a453cc6843e3e0890bbe295f9b774f2))
* stt-&gt;llm-&gt;tts ([a58d423](https://github.com/roseforljh/EveryTalk/commit/a58d423add201c0aa497f5d95555a46c43626bd0))
* 优化VoiceInputScreen.kt文件，从670行大幅精简到209行（减少69%代码量） ([8c078a4](https://github.com/roseforljh/EveryTalk/commit/8c078a4ee298d9e95d02ec081395f07e4dfd1305))
* 前端ui输出优美的效果 ([12f8445](https://github.com/roseforljh/EveryTalk/commit/12f8445a9077c21644821905cbca87bcc878322a))
* 压缩语音文件 ([bd005ba](https://github.com/roseforljh/EveryTalk/commit/bd005ba40088c726a4c77f7acc0be7f8a0c43d68))
* 增强语音模式中断按钮功能 ([1c2f484](https://github.com/roseforljh/EveryTalk/commit/1c2f48455e817016c458280ae9dcb5ce5be2cd92))
* 完善语音模式 ([071f35c](https://github.com/roseforljh/EveryTalk/commit/071f35c88061419bc0ed1ddf1d4891a0628b029a))
* 移除了监听 isApiCalling 变化的 LaunchedEffect 代码块。 ([1811625](https://github.com/roseforljh/EveryTalk/commit/18116252604c205a58f49f2327d9ccccba8ebae4))
* 网络握手性能优化 ([1b3995b](https://github.com/roseforljh/EveryTalk/commit/1b3995baaebafa0af5d7781e45326a67ea4e56b7))
* 语音模式添加过渡动画 ([202e7f0](https://github.com/roseforljh/EveryTalk/commit/202e7f0a06d88414a61f7df6aa9d3cb38ea1638e))
* 语音流式输出 ([1940752](https://github.com/roseforljh/EveryTalk/commit/1940752953ca194ef67820f1707f0d1964a635cd))
* 过渡动画 ([5c9430c](https://github.com/roseforljh/EveryTalk/commit/5c9430cac026b1271e7d01a70ecd9d67e37dd76c))
* 适配了几个免费的tts ([3aea999](https://github.com/roseforljh/EveryTalk/commit/3aea999167989cbb9d86850bc53ac817b2ed75be))
* 重构对话输出ui显示逻辑 ([c2e2814](https://github.com/roseforljh/EveryTalk/commit/c2e2814b8be4a3daf1d8e4d47ee2730fc0189151))
* 预缓冲阈值改为从 VOICE_STREAM_PREBUFFER_MS 读取，在 StreamAudioPlayer 初始化和 Underrun 重新缓冲处都统一使用： ([4dc3057](https://github.com/roseforljh/EveryTalk/commit/4dc30573d926adebe1ce0d83db331fc15c2a6618))


### Bug Fixes

* ai气泡刷新 ([b655918](https://github.com/roseforljh/EveryTalk/commit/b655918db2a9b2d3f71389c1c1d1af691b6bd6f8))
* enable artifact build on PRs and sync version ([0eacfae](https://github.com/roseforljh/EveryTalk/commit/0eacfae9deff27b73f9e2c9d5356bbf0ef7111c1))
* html ([b1eeef5](https://github.com/roseforljh/EveryTalk/commit/b1eeef5255c36a8ebec0aa466302d04ae6bff888))
* imagemode index mode bug ([db4a940](https://github.com/roseforljh/EveryTalk/commit/db4a940cb9ddd48d03b59357731e08f07ac062c8))
* 优化细节处理 ([dc90c25](https://github.com/roseforljh/EveryTalk/commit/dc90c250ec4570faea817147dad1629805ffdd5c))
* 修复ai输出结束，总是会跳动的bug ([1200551](https://github.com/roseforljh/EveryTalk/commit/12005513afb736dc4d48e68a339e2ef7b3de7f6f))
* 修复xxx ([d34787f](https://github.com/roseforljh/EveryTalk/commit/d34787ffdc0b27fd64befa6b070f9271f0f9f364))
* 修复了聊天列表滚动的 bug ([ebc68ae](https://github.com/roseforljh/EveryTalk/commit/ebc68aeb0259baf0803253979935c29d6f4db6db))
* 修复已知bug ([c2e2814](https://github.com/roseforljh/EveryTalk/commit/c2e2814b8be4a3daf1d8e4d47ee2730fc0189151))
* 合并了 CancellationException 的处理逻辑，将原来的单独 catch (java.util.concurrent.CancellationException) 与通用 catch (Exception) 合并，改为统一在 catch (Exception) 内判断 ([7b05e0e](https://github.com/roseforljh/EveryTalk/commit/7b05e0e4b251a3d3ce6e19cda19ea52445a15380))
* 图像模式bug ([c98110c](https://github.com/roseforljh/EveryTalk/commit/c98110c71554f7f710dd1bd44eac070be016d68c))
* 当用户气泡和文本一起发送时布局不正确 ([6486066](https://github.com/roseforljh/EveryTalk/commit/6486066217dd1f8b2d21ab5500adea47fc58e757))
* 思考框小白条bug修复 ([ad39874](https://github.com/roseforljh/EveryTalk/commit/ad398747d0640087849823406747a19a964c7929))
* 标记程序化滚动：当代码自动执行置顶滚动时，设置一个“正在自动滚动”的标志位。 ([e7bd663](https://github.com/roseforljh/EveryTalk/commit/e7bd6634890323552dd1edbc9834ad3caa548596))
* 流式音频播放器成功完成了播放（日志显示"Playback wait timed out"），但等待超时时间过长（15秒） ([4b0f496](https://github.com/roseforljh/EveryTalk/commit/4b0f496ef42b5ef94b06d68631bc1b802e06065e))
* 测试 ([39226a8](https://github.com/roseforljh/EveryTalk/commit/39226a82ccf65b8910a873e935ff0b15676a7cf6))
* 测试 ([ae1dc4e](https://github.com/roseforljh/EveryTalk/commit/ae1dc4e933119155c201ef8d8d9716e5f271bb35))
* 硅基流动tts爆音 ([6909525](https://github.com/roseforljh/EveryTalk/commit/69095253ac36c47531649a70f41f8582c2ac07fa))
* 触发提交 ([54aca5f](https://github.com/roseforljh/EveryTalk/commit/54aca5f5f97310f06afd58ad4db0c6b2d7b4d89d))
* 语音模式tts设置页面bug修复 ([69f4c49](https://github.com/roseforljh/EveryTalk/commit/69f4c49b3695154a477b9f2a2e538d23b92a3c4f))
* 语音模式的左滑返回没有像设置左滑返回那样的实时预览返回过渡动画效果 ([f95abcc](https://github.com/roseforljh/EveryTalk/commit/f95abcc0d3455cce2a5e591d70863de694091c1e))

## [1.9.0](https://github.com/roseforljh/EveryTalk/compare/v1.8.0...v1.9.0) (2025-11-26)


### Features

* 2api适配 ([0baeaa4](https://github.com/roseforljh/EveryTalk/commit/0baeaa46356a8281d304d2fb098fe8f1c39362c3))
* modified:   app1/app/proguard-rules.pro ([0c3f378](https://github.com/roseforljh/EveryTalk/commit/0c3f37830a453cc6843e3e0890bbe295f9b774f2))
* stt-&gt;llm-&gt;tts ([a58d423](https://github.com/roseforljh/EveryTalk/commit/a58d423add201c0aa497f5d95555a46c43626bd0))
* 优化VoiceInputScreen.kt文件，从670行大幅精简到209行（减少69%代码量） ([8c078a4](https://github.com/roseforljh/EveryTalk/commit/8c078a4ee298d9e95d02ec081395f07e4dfd1305))
* 前端ui输出优美的效果 ([12f8445](https://github.com/roseforljh/EveryTalk/commit/12f8445a9077c21644821905cbca87bcc878322a))
* 压缩语音文件 ([bd005ba](https://github.com/roseforljh/EveryTalk/commit/bd005ba40088c726a4c77f7acc0be7f8a0c43d68))
* 增强语音模式中断按钮功能 ([1c2f484](https://github.com/roseforljh/EveryTalk/commit/1c2f48455e817016c458280ae9dcb5ce5be2cd92))
* 完善语音模式 ([071f35c](https://github.com/roseforljh/EveryTalk/commit/071f35c88061419bc0ed1ddf1d4891a0628b029a))
* 移除了监听 isApiCalling 变化的 LaunchedEffect 代码块。 ([1811625](https://github.com/roseforljh/EveryTalk/commit/18116252604c205a58f49f2327d9ccccba8ebae4))
* 网络握手性能优化 ([1b3995b](https://github.com/roseforljh/EveryTalk/commit/1b3995baaebafa0af5d7781e45326a67ea4e56b7))
* 语音模式添加过渡动画 ([202e7f0](https://github.com/roseforljh/EveryTalk/commit/202e7f0a06d88414a61f7df6aa9d3cb38ea1638e))
* 语音流式输出 ([1940752](https://github.com/roseforljh/EveryTalk/commit/1940752953ca194ef67820f1707f0d1964a635cd))
* 过渡动画 ([5c9430c](https://github.com/roseforljh/EveryTalk/commit/5c9430cac026b1271e7d01a70ecd9d67e37dd76c))
* 适配了几个免费的tts ([3aea999](https://github.com/roseforljh/EveryTalk/commit/3aea999167989cbb9d86850bc53ac817b2ed75be))
* 重构对话输出ui显示逻辑 ([c2e2814](https://github.com/roseforljh/EveryTalk/commit/c2e2814b8be4a3daf1d8e4d47ee2730fc0189151))
* 预缓冲阈值改为从 VOICE_STREAM_PREBUFFER_MS 读取，在 StreamAudioPlayer 初始化和 Underrun 重新缓冲处都统一使用： ([4dc3057](https://github.com/roseforljh/EveryTalk/commit/4dc30573d926adebe1ce0d83db331fc15c2a6618))


### Bug Fixes

* ai气泡刷新 ([b655918](https://github.com/roseforljh/EveryTalk/commit/b655918db2a9b2d3f71389c1c1d1af691b6bd6f8))
* enable artifact build on PRs and sync version ([0eacfae](https://github.com/roseforljh/EveryTalk/commit/0eacfae9deff27b73f9e2c9d5356bbf0ef7111c1))
* html ([b1eeef5](https://github.com/roseforljh/EveryTalk/commit/b1eeef5255c36a8ebec0aa466302d04ae6bff888))
* imagemode index mode bug ([db4a940](https://github.com/roseforljh/EveryTalk/commit/db4a940cb9ddd48d03b59357731e08f07ac062c8))
* 优化细节处理 ([dc90c25](https://github.com/roseforljh/EveryTalk/commit/dc90c250ec4570faea817147dad1629805ffdd5c))
* 修复ai输出结束，总是会跳动的bug ([1200551](https://github.com/roseforljh/EveryTalk/commit/12005513afb736dc4d48e68a339e2ef7b3de7f6f))
* 修复xxx ([d34787f](https://github.com/roseforljh/EveryTalk/commit/d34787ffdc0b27fd64befa6b070f9271f0f9f364))
* 修复了聊天列表滚动的 bug ([ebc68ae](https://github.com/roseforljh/EveryTalk/commit/ebc68aeb0259baf0803253979935c29d6f4db6db))
* 修复已知bug ([c2e2814](https://github.com/roseforljh/EveryTalk/commit/c2e2814b8be4a3daf1d8e4d47ee2730fc0189151))
* 合并了 CancellationException 的处理逻辑，将原来的单独 catch (java.util.concurrent.CancellationException) 与通用 catch (Exception) 合并，改为统一在 catch (Exception) 内判断 ([7b05e0e](https://github.com/roseforljh/EveryTalk/commit/7b05e0e4b251a3d3ce6e19cda19ea52445a15380))
* 图像模式bug ([c98110c](https://github.com/roseforljh/EveryTalk/commit/c98110c71554f7f710dd1bd44eac070be016d68c))
* 当用户气泡和文本一起发送时布局不正确 ([6486066](https://github.com/roseforljh/EveryTalk/commit/6486066217dd1f8b2d21ab5500adea47fc58e757))
* 思考框小白条bug修复 ([ad39874](https://github.com/roseforljh/EveryTalk/commit/ad398747d0640087849823406747a19a964c7929))
* 标记程序化滚动：当代码自动执行置顶滚动时，设置一个“正在自动滚动”的标志位。 ([e7bd663](https://github.com/roseforljh/EveryTalk/commit/e7bd6634890323552dd1edbc9834ad3caa548596))
* 流式音频播放器成功完成了播放（日志显示"Playback wait timed out"），但等待超时时间过长（15秒） ([4b0f496](https://github.com/roseforljh/EveryTalk/commit/4b0f496ef42b5ef94b06d68631bc1b802e06065e))
* 测试 ([39226a8](https://github.com/roseforljh/EveryTalk/commit/39226a82ccf65b8910a873e935ff0b15676a7cf6))
* 测试 ([ae1dc4e](https://github.com/roseforljh/EveryTalk/commit/ae1dc4e933119155c201ef8d8d9716e5f271bb35))
* 硅基流动tts爆音 ([6909525](https://github.com/roseforljh/EveryTalk/commit/69095253ac36c47531649a70f41f8582c2ac07fa))
* 触发提交 ([54aca5f](https://github.com/roseforljh/EveryTalk/commit/54aca5f5f97310f06afd58ad4db0c6b2d7b4d89d))
* 语音模式tts设置页面bug修复 ([69f4c49](https://github.com/roseforljh/EveryTalk/commit/69f4c49b3695154a477b9f2a2e538d23b92a3c4f))
* 语音模式的左滑返回没有像设置左滑返回那样的实时预览返回过渡动画效果 ([f95abcc](https://github.com/roseforljh/EveryTalk/commit/f95abcc0d3455cce2a5e591d70863de694091c1e))

## [1.8.0](https://github.com/roseforljh/EveryTalk/compare/v1.7.1...v1.8.0) (2025-11-24)


### Features

* 2api适配 ([0baeaa4](https://github.com/roseforljh/EveryTalk/commit/0baeaa46356a8281d304d2fb098fe8f1c39362c3))
* modified:   app1/app/proguard-rules.pro ([0c3f378](https://github.com/roseforljh/EveryTalk/commit/0c3f37830a453cc6843e3e0890bbe295f9b774f2))
* stt-&gt;llm-&gt;tts ([a58d423](https://github.com/roseforljh/EveryTalk/commit/a58d423add201c0aa497f5d95555a46c43626bd0))
* 优化VoiceInputScreen.kt文件，从670行大幅精简到209行（减少69%代码量） ([8c078a4](https://github.com/roseforljh/EveryTalk/commit/8c078a4ee298d9e95d02ec081395f07e4dfd1305))
* 压缩语音文件 ([bd005ba](https://github.com/roseforljh/EveryTalk/commit/bd005ba40088c726a4c77f7acc0be7f8a0c43d68))
* 增强语音模式中断按钮功能 ([1c2f484](https://github.com/roseforljh/EveryTalk/commit/1c2f48455e817016c458280ae9dcb5ce5be2cd92))
* 完善语音模式 ([071f35c](https://github.com/roseforljh/EveryTalk/commit/071f35c88061419bc0ed1ddf1d4891a0628b029a))
* 移除了监听 isApiCalling 变化的 LaunchedEffect 代码块。 ([1811625](https://github.com/roseforljh/EveryTalk/commit/18116252604c205a58f49f2327d9ccccba8ebae4))
* 网络握手性能优化 ([1b3995b](https://github.com/roseforljh/EveryTalk/commit/1b3995baaebafa0af5d7781e45326a67ea4e56b7))
* 语音模式添加过渡动画 ([202e7f0](https://github.com/roseforljh/EveryTalk/commit/202e7f0a06d88414a61f7df6aa9d3cb38ea1638e))
* 语音流式输出 ([1940752](https://github.com/roseforljh/EveryTalk/commit/1940752953ca194ef67820f1707f0d1964a635cd))
* 适配了几个免费的tts ([3aea999](https://github.com/roseforljh/EveryTalk/commit/3aea999167989cbb9d86850bc53ac817b2ed75be))
* 重构对话输出ui显示逻辑 ([c2e2814](https://github.com/roseforljh/EveryTalk/commit/c2e2814b8be4a3daf1d8e4d47ee2730fc0189151))
* 预缓冲阈值改为从 VOICE_STREAM_PREBUFFER_MS 读取，在 StreamAudioPlayer 初始化和 Underrun 重新缓冲处都统一使用： ([4dc3057](https://github.com/roseforljh/EveryTalk/commit/4dc30573d926adebe1ce0d83db331fc15c2a6618))


### Bug Fixes

* html ([b1eeef5](https://github.com/roseforljh/EveryTalk/commit/b1eeef5255c36a8ebec0aa466302d04ae6bff888))
* imagemode index mode bug ([db4a940](https://github.com/roseforljh/EveryTalk/commit/db4a940cb9ddd48d03b59357731e08f07ac062c8))
* 优化细节处理 ([dc90c25](https://github.com/roseforljh/EveryTalk/commit/dc90c250ec4570faea817147dad1629805ffdd5c))
* 修复ai输出结束，总是会跳动的bug ([1200551](https://github.com/roseforljh/EveryTalk/commit/12005513afb736dc4d48e68a339e2ef7b3de7f6f))
* 修复xxx ([d34787f](https://github.com/roseforljh/EveryTalk/commit/d34787ffdc0b27fd64befa6b070f9271f0f9f364))
* 修复了聊天列表滚动的 bug ([ebc68ae](https://github.com/roseforljh/EveryTalk/commit/ebc68aeb0259baf0803253979935c29d6f4db6db))
* 修复已知bug ([c2e2814](https://github.com/roseforljh/EveryTalk/commit/c2e2814b8be4a3daf1d8e4d47ee2730fc0189151))
* 合并了 CancellationException 的处理逻辑，将原来的单独 catch (java.util.concurrent.CancellationException) 与通用 catch (Exception) 合并，改为统一在 catch (Exception) 内判断 ([7b05e0e](https://github.com/roseforljh/EveryTalk/commit/7b05e0e4b251a3d3ce6e19cda19ea52445a15380))
* 流式音频播放器成功完成了播放（日志显示"Playback wait timed out"），但等待超时时间过长（15秒） ([4b0f496](https://github.com/roseforljh/EveryTalk/commit/4b0f496ef42b5ef94b06d68631bc1b802e06065e))
* 测试 ([39226a8](https://github.com/roseforljh/EveryTalk/commit/39226a82ccf65b8910a873e935ff0b15676a7cf6))
* 测试 ([ae1dc4e](https://github.com/roseforljh/EveryTalk/commit/ae1dc4e933119155c201ef8d8d9716e5f271bb35))
* 硅基流动tts爆音 ([6909525](https://github.com/roseforljh/EveryTalk/commit/69095253ac36c47531649a70f41f8582c2ac07fa))
* 触发提交 ([54aca5f](https://github.com/roseforljh/EveryTalk/commit/54aca5f5f97310f06afd58ad4db0c6b2d7b4d89d))
* 语音模式tts设置页面bug修复 ([69f4c49](https://github.com/roseforljh/EveryTalk/commit/69f4c49b3695154a477b9f2a2e538d23b92a3c4f))

## [1.7.0](https://github.com/roseforljh/EveryTalk/compare/v1.6.11...v1.7.0) (2025-11-24)


### Features

* 2api适配 ([0baeaa4](https://github.com/roseforljh/EveryTalk/commit/0baeaa46356a8281d304d2fb098fe8f1c39362c3))
* modified:   app1/app/proguard-rules.pro ([0c3f378](https://github.com/roseforljh/EveryTalk/commit/0c3f37830a453cc6843e3e0890bbe295f9b774f2))
* stt-&gt;llm-&gt;tts ([a58d423](https://github.com/roseforljh/EveryTalk/commit/a58d423add201c0aa497f5d95555a46c43626bd0))
* 完善语音模式 ([071f35c](https://github.com/roseforljh/EveryTalk/commit/071f35c88061419bc0ed1ddf1d4891a0628b029a))
* 移除了监听 isApiCalling 变化的 LaunchedEffect 代码块。 ([1811625](https://github.com/roseforljh/EveryTalk/commit/18116252604c205a58f49f2327d9ccccba8ebae4))
* 网络握手性能优化 ([1b3995b](https://github.com/roseforljh/EveryTalk/commit/1b3995baaebafa0af5d7781e45326a67ea4e56b7))
* 适配了几个免费的tts ([3aea999](https://github.com/roseforljh/EveryTalk/commit/3aea999167989cbb9d86850bc53ac817b2ed75be))
* 重构对话输出ui显示逻辑 ([c2e2814](https://github.com/roseforljh/EveryTalk/commit/c2e2814b8be4a3daf1d8e4d47ee2730fc0189151))


### Bug Fixes

* html ([b1eeef5](https://github.com/roseforljh/EveryTalk/commit/b1eeef5255c36a8ebec0aa466302d04ae6bff888))
* imagemode index mode bug ([db4a940](https://github.com/roseforljh/EveryTalk/commit/db4a940cb9ddd48d03b59357731e08f07ac062c8))
* 优化细节处理 ([dc90c25](https://github.com/roseforljh/EveryTalk/commit/dc90c250ec4570faea817147dad1629805ffdd5c))
* 修复ai输出结束，总是会跳动的bug ([1200551](https://github.com/roseforljh/EveryTalk/commit/12005513afb736dc4d48e68a339e2ef7b3de7f6f))
* 修复xxx ([d34787f](https://github.com/roseforljh/EveryTalk/commit/d34787ffdc0b27fd64befa6b070f9271f0f9f364))
* 修复了聊天列表滚动的 bug ([ebc68ae](https://github.com/roseforljh/EveryTalk/commit/ebc68aeb0259baf0803253979935c29d6f4db6db))
* 修复已知bug ([c2e2814](https://github.com/roseforljh/EveryTalk/commit/c2e2814b8be4a3daf1d8e4d47ee2730fc0189151))
* 测试 ([39226a8](https://github.com/roseforljh/EveryTalk/commit/39226a82ccf65b8910a873e935ff0b15676a7cf6))
* 测试 ([ae1dc4e](https://github.com/roseforljh/EveryTalk/commit/ae1dc4e933119155c201ef8d8d9716e5f271bb35))
* 触发提交 ([54aca5f](https://github.com/roseforljh/EveryTalk/commit/54aca5f5f97310f06afd58ad4db0c6b2d7b4d89d))
* 语音模式tts设置页面bug修复 ([69f4c49](https://github.com/roseforljh/EveryTalk/commit/69f4c49b3695154a477b9f2a2e538d23b92a3c4f))

## [1.6.11](https://github.com/roseforljh/EveryTalk/compare/v1.6.10...v1.6.11) (2025-11-22)


### Bug Fixes

* html ([b1eeef5](https://github.com/roseforljh/EveryTalk/commit/b1eeef5255c36a8ebec0aa466302d04ae6bff888))
* 修复xxx ([d34787f](https://github.com/roseforljh/EveryTalk/commit/d34787ffdc0b27fd64befa6b070f9271f0f9f364))
* 修复了聊天列表滚动的 bug ([ebc68ae](https://github.com/roseforljh/EveryTalk/commit/ebc68aeb0259baf0803253979935c29d6f4db6db))
* 测试 ([39226a8](https://github.com/roseforljh/EveryTalk/commit/39226a82ccf65b8910a873e935ff0b15676a7cf6))
* 测试 ([ae1dc4e](https://github.com/roseforljh/EveryTalk/commit/ae1dc4e933119155c201ef8d8d9716e5f271bb35))
* 触发提交 ([54aca5f](https://github.com/roseforljh/EveryTalk/commit/54aca5f5f97310f06afd58ad4db0c6b2d7b4d89d))

## [1.6.10](https://github.com/roseforljh/EveryTalk/compare/v1.6.9...v1.6.10) (2025-11-22)


### Bug Fixes

* html ([b1eeef5](https://github.com/roseforljh/EveryTalk/commit/b1eeef5255c36a8ebec0aa466302d04ae6bff888))
* 修复xxx ([d34787f](https://github.com/roseforljh/EveryTalk/commit/d34787ffdc0b27fd64befa6b070f9271f0f9f364))
* 修复了聊天列表滚动的 bug ([ebc68ae](https://github.com/roseforljh/EveryTalk/commit/ebc68aeb0259baf0803253979935c29d6f4db6db))
* 测试 ([39226a8](https://github.com/roseforljh/EveryTalk/commit/39226a82ccf65b8910a873e935ff0b15676a7cf6))
* 测试 ([ae1dc4e](https://github.com/roseforljh/EveryTalk/commit/ae1dc4e933119155c201ef8d8d9716e5f271bb35))
* 触发提交 ([54aca5f](https://github.com/roseforljh/EveryTalk/commit/54aca5f5f97310f06afd58ad4db0c6b2d7b4d89d))

## [1.6.8](https://github.com/roseforljh/EveryTalk/compare/v1.6.7...v1.6.8) (2025-11-21)


### Bug Fixes

* 测试 ([39226a8](https://github.com/roseforljh/EveryTalk/commit/39226a82ccf65b8910a873e935ff0b15676a7cf6))

## [1.6.7](https://github.com/roseforljh/EveryTalk/compare/v1.6.6...v1.6.7) (2025-11-21)


### Bug Fixes

* html ([b1eeef5](https://github.com/roseforljh/EveryTalk/commit/b1eeef5255c36a8ebec0aa466302d04ae6bff888))
* 测试 ([ae1dc4e](https://github.com/roseforljh/EveryTalk/commit/ae1dc4e933119155c201ef8d8d9716e5f271bb35))

## [0.1.1](https://github.com/roseforljh/EveryTalk/compare/v0.1.0...v0.1.1) (2025-11-21)


### Bug Fixes

* 修复xxx ([d34787f](https://github.com/roseforljh/EveryTalk/commit/d34787ffdc0b27fd64befa6b070f9271f0f9f364))
* 触发提交 ([54aca5f](https://github.com/roseforljh/EveryTalk/commit/54aca5f5f97310f06afd58ad4db0c6b2d7b4d89d))
