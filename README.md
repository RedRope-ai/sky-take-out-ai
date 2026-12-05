# 苍穹外卖 + AI 经营助手（管理端）

在经典「苍穹外卖」教学项目上做的二次开发：保留原有点餐主链路（Spring Boot 2.7 + JDK 8），另加一个**独立进程**的 AI 经营助手（Spring Boot 3.4 + Spring AI + JDK 17），商家用自然语言查经营数据、导 Excel 报表。

助手**只读**：接单、拒单、派送、完成这些写操作，在调模型之前就被规则拦掉，工具清单里也没有对应函数。

---

## 一、这个项目多了什么

| 能力 | 说明 |
|---|---|
| 自然语言查数 | 营业额、有效订单、客单价、完成率、待接单、待派送、订单列表、订单详情、销量 Top10、新增用户 |
| 两阶段导出 | 「导出报表」先追问时间区间，确认后生成 Excel，返回 10 分钟有效的一次性下载链接 |
| 知识库检索（RAG） | 8 篇 24 节管理端口径文档，`topK=3`、阈值 0.45、按 `kb` 过滤；知识只解释口径，数字一律以工具返回为准 |
| 只读与拒答 | 写操作、跑题、套数据统一拒绝，并引导回管理端页面操作 |
| 审计 | `agent_audit_log` 记工具调用（参数/结果/耗时），`agent_intent_log` 记意图与拒答；手机号自动打码 |
| 幂等 | `X-Request-Id` + 5 分钟结果缓存，重复请求只生效一次 |
| 退款两段式 | 事务内只改状态 + 落 `order_refund_task`，定时任务在事务外退款，失败退避重试，单号 `订单号_R` 保证幂等 |
| 定时任务互斥 | 超时订单 / 派送超时两个任务用 Redis 锁，按分钟 key，Lua 比对 token 释放 |

### 界面

工作台右下角常驻悬浮助手，随手问一句就能用；左侧菜单里还有独立的「AI 助手」整页。

![工作台与悬浮助手](docs/screenshots/dashboard-masked.png)

整页对话能连续追问，也能看出它的边界——问天气、要它写代码、让它接单，都会被挡回来并引导到管理端页面：

![AI 助手对话](docs/screenshots/ai-assistant.png)

## 二、架构

```
浏览器 (admin-web)
   │  dev: :8888  ─ proxy /api → 8080, /agent → 8090
   │  prod: nginx :80 静态托管 + 反向代理
   ├──────────────► sky-server :8080   (Boot 2.7 / JDK 8)  原外卖后端
   │                     │
   │                     ├─ MySQL  sky_take_out
   │                     └─ Redis  :6379  (缓存 / 店铺状态 / 任务锁)
   │
   └──────────────► sky-agent  :8090   (Boot 3.4 / JDK 17) AI 助手
                         │
                         ├─ HTTP + JWT → sky-server :8080   （复用管理端登录态）
                         ├─ MySQL  sky_agent              （审计、幂等、意图、退款任务）
                         ├─ DeepSeek  deepseek-chat       （对话与工具调用）
                         └─ 智谱  embedding-3             （向量化，本地 SimpleVectorStore）
```

两个服务必须分成两个进程：Spring AI 1.0.9 要求 Boot 3 / JDK 17，而老系统是 Boot 2.7 / JDK 8，整包升级会牵动 `javax → jakarta`、MyBatis、Knife4j、支付 SDK。

## 三、目录结构

```
sky-take-out/
├── sky-common/                 # 公共工具（JWT、OSS、常量）
├── sky-pojo/                   # 实体、DTO、VO
├── sky-server/                 # 原外卖后端，:8080
│   └── sql/                    # 建表脚本（含 order_refund_task.sql）
├── sky-agent/                  # AI 助手，:8090（独立 Maven 工程）
│   ├── docs/kb/admin/          # 管理端口径知识库（8 篇 24 节）
│   ├── eval/                   # 题库 questions.csv 与评测产物
│   └── .env.example            # 环境变量模板
├── admin-web/                  # 管理端前端（Vue2 + TS）
├── deploy/nginx.conf           # 生产/演示用的 nginx 片段
└── scripts/                    # 启动、验收、评测脚本
```

## 四、环境要求

- JDK 8（`sky-server`）与 JDK 17（`sky-agent`），两个版本共存，用 `JAVA_HOME` 切换
- Maven 3.8+
- MySQL 8（库 `sky_take_out`、`sky_agent`）
- Redis 6+（`sky-server` 依赖，未起会连带登录失败）
- Node 14 / 16 + npm（前端）
- 不需要 Docker

## 五、跑起来（5 步）

### 1. 初始化数据库

`sky-server/sql/` 下两个脚本，按顺序执行：

```sql
source sky-server/sql/sky_take_out.sql        -- 建库建表 + 教学示例数据（自带 CREATE DATABASE）
source sky-server/sql/order_refund_task.sql   -- 退款任务表
```

`order_refund_task` 是管理端取消/拒单后退款任务用的，缺这张表，已支付订单的取消会插入失败并回滚。

`sky_agent` 库不用手动建：助手启动时 `schema.sql` 会自动建表（JDBC 串带 `createDatabaseIfNotExist=true`）。

### 2. 配置并启动原外卖后端

数据库、Redis 的连接信息直接在 `sky-server/src/main/resources/application-dev.yml` 里改（默认 root/123456、本地 3306 与 6379）。

**阿里云 OSS、微信小程序、百度地图的密钥不在仓库里**。要上传菜品图片或算配送距离，先复制一份本机密钥文件：

```powershell
cd sky-server/src/main/resources
copy local-secrets.yml.example local-secrets.yml
```

再把 `local-secrets.yml` 里的 5 个值换成自己的。这个文件已被 `.gitignore` 忽略，不会进仓库；删掉它服务照样能启动，只是图片上传、地图相关功能不可用。

本地演示可保持 `sky.wechat.mock-enabled: true`，不需要真实商户号。

```bash
mvn -pl sky-server -am spring-boot:run
# 或者 IDEA 里直接跑 SkyApplication
```

验证：`http://localhost:8080/doc.html` 能打开。管理端默认账号 `zhangsan / 123456`。

> 注意：`employee` 表里 `admin` 这一行的密码是明文，登录接口按 MD5 比对，用它登不上，请用 `zhangsan`。

### 3. 配置助手

```powershell
cd sky-agent
copy .env.example .env
```

`.env` 里必填 4 项：

| 变量 | 说明 |
|---|---|
| `DEEPSEEK_API_KEY` | 对话模型 |
| `ZHIPU_API_KEY` | 向量化（不填则跳过建库，检索返回空） |
| `SKY_JWT_ADMIN_SECRET` | 必须与 `sky.jwt.admin-secret-key` 一致（默认 `itcast`） |
| `AGENT_DB_PASSWORD` | `sky_agent` 库的 MySQL 密码 |

`.env` 已被 `.gitignore` 忽略，**不要提交**。

### 4. 启动助手

```bash
cd sky-agent
mvn spring-boot:run
```

工作目录必须是 `sky-agent`——`.env`、`eval/questions.csv`、`docs/kb` 都按工作目录解析，在别处启动会读不到。

验证：

```bash
curl http://localhost:8090/agent/health
```

### 5. 启动管理端前端

前端源码在 `admin-web/`（Vue 2 + TypeScript）。`node_modules` 和 `dist` 都不入库，第一次跑：

```bash
cd admin-web
npm install
npm run serve          # http://localhost:8888
```

`vue.config.js` 已配好代理：`/api` → `8080`、`/agent` → `8090`。

> **关于 nginx**：不需要。nginx 只是"把打包好的静态文件托管出去"的一种部署方式，不是运行前提——开发/演示用 `npm run serve` 就够了，只要有 Node。
> 确实想用 nginx 的话：`npm run build` 生成 `dist/`，拷到 nginx 的 `html/sky`，再把 `deploy/nginx.conf` 的 server 块贴进 `nginx.conf`（`/api` → 8080、`/agent` → 8090、`/ws` → WebSocket）。nginx 本体和 `dist` 都不进仓库，谁用谁自己装、自己 build。

## 六、接口

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/agent/health` | 健康检查（含模型与向量库是否就绪） |
| POST | `/agent/admin/chat` | 对话入口，需管理端 JWT（header `token`） |
| POST | `/agent/admin/kb/refresh` | 重建向量库，返回切块数 |
| GET | `/agent/admin/exports/{id}` | 下载导出文件，10 分钟有效 |

## 七、测试与评测

```bash
# 单测：21 个，不依赖模型（另有 1 个检索评测默认跳过）
cd sky-agent && mvn test

# 端到端：24 道管理端题，会真实调用模型，约 70 秒、几毛钱
mvn -Deval=true -Dtest=AdminEvalRunner -DskyUser=zhangsan -DskyPass=123456 test

# 检索层：不经过对话，直接 topK=3 检索，只花 embedding 的钱
mvn -Dretrieval=true -Dtest=RetrievalEvalTest test
mvn -Dretrieval=true -DrefreshKb=1 -Dtest=RetrievalEvalTest test   # 改过 kb 后先重建
```

当前基线（2026-12-04 实跑，样本小、单轮，只能当"这一轮命中多少"，不是准确率）：

| 评测 | 结果 |
|---|---|
| 24 题端到端 | 19 PASS / 5 FAIL；工具选择 17/20；拒答 1/3；导出追问 1/1 |
| 检索（19 题，小节级） | Hit@1 0.421 / Hit@3 0.579 / MRR 0.482 |
| 检索（19 题，文档级） | Hit@1 0.842 / Hit@3 0.895 / MRR 0.868 |

产物落在 `sky-agent/eval/runs/{时间戳}/`，含 `summary.md`、`result.csv`、每题原始回答。

## 八、脚本

双击根目录的 `启动Agent.cmd` / `启动管理端.cmd` 即可，它们只是转调下面的 ps1。

| 脚本 | 用途 |
|---|---|
| `scripts/start-agent.ps1` | 读 `.env`、自动找 JDK 17 与 Maven、起 8090；支持 `-DryRun` / `-Restart` / `-JavaHome` |
| `scripts/start-admin-ui.ps1` | 起前端 dev server，默认 8888；支持 `-Install`（首次装依赖）/ `-Port` / `-Restart` / `-DryRun` |
| `scripts/run-eval.ps1` | 检查 8080/3306/6379 后跑 24 题评测 |
| `scripts/verify-cancel-refund.ps1` | 对一个已支付订单执行取消，并轮询退款任务状态 |

## 九、已知限制（不粉饰）

1. **退款金额是 0.01 元**：原版 mock 约定，接真实微信支付前必须换成订单实付金额，并校验"退款 ≤ 原支付"。
2. **全单机**：幂等缓存与导出票据在 Caffeine，会话记忆在进程内存，向量库是一个本地 JSON，导出文件在本地盘。多实例部署这几处都会失效。
3. **没有流式输出**：同步等模型答完；只做了"少调模型"（导出追问、导出执行走确定性分支）。
4. **意图识别是关键词规则**：同义改写会漏，靠 prompt 兜底。
5. **检索只有纯向量**：没有 BM25 混合检索、没有 rerank，小节级 Hit@3 0.579 偏低，主要原因是同一篇文档内小节过于相似。
6. **没有回答正确率**：数字对不对、口径对不对需要人工判，本仓库不提供该指标。
7. **配送范围校验依赖百度地图**：下单前算店铺到收货地址的驾车距离，超过 `sky.shop.delivery-radius`（默认 5000 米）拦截。店铺坐标直接配在 `sky.shop.latitude/longitude`，不依赖地址解析（百度对"某镇/某单位"这类地址会解析偏）。百度 AK 必须是「服务端」类型、IP 白名单放行当前出口 IP，否则返回 `status=210`，此时校验降级放行、只打 warn，不会阻塞下单。

## 十、说明

本项目基于经典「苍穹外卖」教学项目改造，仅用于学习、演示与技术讨论。OSS / 微信 / 地图密钥不随仓库分发，按「五、2」用 `local-secrets.yml` 填自己的值；生产使用前请自行做安全与合规评估。
