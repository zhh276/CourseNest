# AI 辅助校园学习工具 · 成员 C 前端交付

## 概述

成员 C 负责**前端与集成验收**，本目录是其交付物：一个可运行的静态前端原型，采用原生 HTML/CSS/JS。数据通过预留接口层（`api.js`）获取，**字段名与枚举值已对齐 CourseNest 数据字典 v0.1**，接口路径已对齐后端 README，便于后续与成员 A/B 的后端对接。

## 目录结构

```
D:\软工大作业\
├── index.html              仓库首页（发现页、公开/私密标识、搜索筛选）
├── repo-detail.html        仓库详情（信息、内容列表、解析状态、可见性切换）
├── upload.html             上传页（拖拽上传、可见性提醒、四种解析状态）
├── ai-chat.html            AI 问答（带出处回答、未涉及提示、个人记录）
├── login.html              登录 / 注册（会话与 CSRF 约定，对齐 auth 接口）
├── mistakes.html           错题复盘（知识点筛选、标记复盘、继续练习）
├── error.html              错误状态（五种状态由 ?type= 参数驱动）
├── assets/
│   ├── css/style.css       全站样式规范与通用组件
│   └── js/
│       ├── mock-data.js    演示数据（字段名对齐数据字典）
│       ├── api.js          预留接口层（可切换 mock / 真实后端）
│       └── common.js       通用组件（导航、标签、状态、弹窗）
├── PAGES.md                页面结构清单与导航关系
└── TEST-CHECKLIST.md       端到端测试清单与演示脚本
```

## 运行方式

直接用浏览器打开 `index.html` 即可（当前为 mock 模式，无需后端）。若需通过 HTTP 访问：

```
python3 -m http.server 8765
```

然后访问 `http://localhost:8765/`。

## 与后端对接

`assets/js/api.js` 顶部有一个开关：

```js
var MOCK = true;   // true = 演示数据；false = 调用真实后端
var API_BASE = '/api';
```

后端启动后把 `MOCK` 改为 `false` 即可联调（页面代码无需改动）。已对齐的接口：

| 前端函数 | 后端接口 | 状态 |
|---|---|---|
| `getCurrentUser()` | `GET /api/auth/me` | 后端已实现 |
| `login(u, p)` | `POST /api/auth/login`（先取 CSRF） | 后端已实现 |
| `register(u, p, name)` | `POST /api/auth/register`（先取 CSRF） | 后端已实现 |
| `logout()` | `POST /api/auth/logout` | 后端已实现 |
| `getMistakes(repoId)` | 错题列表 | 后端 learning_record 待补充 |
| `addMistake(data)` | 新增错题 | 后端 learning_record 待补充 |
| `markReviewed(id, bool)` | 标记复盘 | 后端 learning_record 待补充 |
| `getRepos(keyword)` | `GET /api/repositories?keyword=` | 后端已实现 |
| `getRepo(id)` | `GET /api/repositories/{id}` | 后端已实现 |
| `checkCourseCode(code)` | 课程编号查重 | 后端下一步实现 |
| `switchVisibility(id, vis)` | 可见性切换 | 后端下一步实现 |
| `getContents(repoId)` | 内容列表 | 后端 content 模块未实现 |
| `uploadFiles(files)` | 文件上传 | 后端 file 模块未实现 |
| `askAI(question, repoId)` | AI 问答 | 后端 ai 模块未实现 |

> 标注"未实现"的接口当前走 mock，接口命名与返回结构已按约定预留，后端补齐后只需在 `api.js` 中补上对应 fetch 分支。

## 字段与枚举约定（已对齐数据字典 v0.1）

| 实体 | 字段 | 允许值 |
|---|---|---|
| course_repositories | `visibility` | `PUBLIC` / `PRIVATE` |
| repository_contents | `content_type` | `FILE` / `NOTE` / `QUESTION` |
| repository_contents | `parse_status` | `PENDING` / `PARSING` / `SUCCESS` / `FAILED`（笔记问题为 NULL） |
| document_chunks | `location_label` | 页码、幻灯片号或段落号 |
| learning_record | `reviewed` | `true` / `false`（数据字典标注 P1 补充，字段按 UC-05 推定） |

> 演示账号：`lin123`（林同学）、`chen456`（陈同学）、`admin`（管理员），密码任意填写。登录切换用户后，私密仓库可见性与错题数据会随当前用户变化。

## 权限与错误码约定

- 业务表一律用内部 `id` 关联，不使用可修改的 `course_code`。
- 私密仓库仅所有者可访问；平台管理员不可见。
- **越权访问与他人仓库不存在统一返回 404**，报文一致：`无法访问该仓库，或你无权访问`。前端错误页 `error.html?type=not-found` 以此为准。
- 前端隐藏按钮不作为权限防护，所有鉴权在服务端完成（见 `doc/permissions.md`）。

## 已知边界

- 审计记录页面未实现（图片中属可选范围，导航暂无入口）。
- mock 数据中的写操作（可见性切换、上传、新增错题、标记复盘、注册用户）刷新后恢复初始状态。
- `learning_record` 表在数据字典中标注为 P1 阶段补充，字段结构按需求报告 UC-05 推定，后端建表后需与此对齐。
- 端到端测试 T01–T19 清单已就绪，浏览器自动化工具不可用，需在浏览器中手动走查。
