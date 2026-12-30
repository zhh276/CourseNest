# 成员 C 前端交付 · CourseNest

## 概述

成员 C 负责**前端与集成验收**。本目录为可运行的原生 HTML/CSS/JS 静态前端原型，视觉按 Figma CourseNest v0.1（深墨绿 / 浅薄荷绿、顶部细条 + 左侧 3 项侧边栏、左右分栏登录注册），接口已对齐 `dev` 分支真实后端实现与 `doc/permissions.md` v1.1。

工作分支：`feature/member-c-frontend-integration`（从最新 `dev` 创建，PR 目标为 `dev`，不直接推送 `dev` / `main`）。

## 目录结构

```
frontend/
├── login.html              登录页（LF-S01）
├── register.html           注册页（LF-S02）
├── index.html              仓库列表 / 发现公开仓库 / 我的仓库 / 创建仓库（LF-S03/S04）
├── repo-detail.html        仓库详情 / 内容列表 / 可见性切换 / 重新解析（LF-S05/S06）
├── content-detail.html     内容详情 / 原文预览 / 内容信息 / 编辑删除（LF-S07）
├── upload.html             资料上传（LF-S08）
├── ai-chat.html            课程内 AI 问答（LF-S09）
├── conversations.html      个人对话记录（S10）
├── mistakes.html           错题与学习记录（筛选、分页、编辑、删除和复盘）
├── admin.html              管理端内容治理（公开仓库列表、搜索、分页）
├── admin-repo.html         管理端仓库内容治理（类型筛选、内容删除、仓库删除）
├── audits.html             管理员审计查询（筛选、分页、变更详情）
├── error.html              错误状态（05-异常状态 / S13）
├── assets/
│   ├── css/style.css       全站样式规范与通用组件
│   └── js/
│       ├── mock-data.js    MOCK 模式演示数据（camelCase，与后端 DTO 一致）
│       ├── api.js          统一接口层（MOCK / 真实后端切换、CSRF、ApiResponse 解包）
│       └── common.js       顶部细条、侧边栏、标签、状态、弹窗
├── PAGES.md                页面结构清单与导航关系
├── TEST-CHECKLIST.md       端到端测试清单与演示脚本
└── FRONTEND-README.md      本文档
```

## 运行方式

### 真实前后端联调（推荐）

前端页面由 Spring Boot 直接托管，页面和 `/api` 接口同源，不需要另起静态服务器、反向代理或配置 CORS。

1. 启动 MySQL，并按后端 README 设置 `DB_PASSWORD` 等环境变量。
2. 在 `backend` 目录启动 Spring Boot：

```powershell
.\mvnw.cmd spring-boot:run
```

3. 浏览器访问：

```text
http://localhost:8080/
```

4. 联调前将 `assets/js/api.js` 中的 `MOCK` 设置为 `false`。

Spring Boot 会直接读取项目根目录下的 `frontend` 文件夹，修改前端文件后刷新浏览器即可生效。

> 不要使用 `python -m http.server 8765` 进行真实前后端联调。该命令只会启动静态文件服务器，无法提供 Spring Boot 后端接口，页面请求 `/api` 时会返回 404。

纯 Mock 演示可使用 `lin123`、`chen456`、`zhou789`、`admin`，密码均为 `12345678`，但该模式不会连接真实数据库或后端接口。

## 与真实后端对接

`assets/js/api.js` 顶部开关：

```js
var API_BASE = '/api';
var MOCK = false;  // true = 演示数据；false = 调用 dev 真实后端
```

后端启动后改为 `false` 即可联调。所有响应统一解包 `ApiResponse.data`（`code = "OK"`）；所有写操作先请求 `GET /api/auth/csrf`，再以 `headerName: token` 发送（包括 `/api/auth/login`、`/api/auth/register`）。

| 前端函数 | 后端接口 | 后端状态 |
|---|---|---|
| `getCurrentUser()` | `GET /api/auth/me` | 已实现 |
| `login(u, p)` | `POST /api/auth/login` | 已实现 |
| `register(u, p, cp)` | `POST /api/auth/register` | 已实现 |
| `logout()` | `POST /api/auth/logout` | 已实现 |
| `getRepos(keyword)` | `GET /api/repositories?keyword=` | 已实现 |
| `getRepo(id)` | `GET /api/repositories/{id}` | 已实现 |
| `createRepo(data)` | `POST /api/repositories` | 已实现 |
| `updateRepo(id, data)` | `PUT /api/repositories/{id}`（自动合并 `name`/`description`/`visibility` 满足 `@NotBlank`） | 已实现 |
| `switchVisibility(id, vis)` | 兼容别名，内部走 `updateRepo` | 已实现 |
| `updateCourseCode(id, code)` | `PATCH /api/repositories/{id}/course-code` | 已实现 |
| `deleteRepo(id)` | `DELETE /api/repositories/{id}` | 已实现 |
| `getContents(repoId, contentType)` | `GET /api/repositories/{id}/contents` | 已实现 |
| `getContent(id)` | `GET /api/contents/{id}` | 已实现 |
| `createContent(repoId, data)` | `POST /api/repositories/{id}/contents`（`NOTE`/`QUESTION`） | 已实现 |
| `updateContent(id, data)` / `deleteContent(id)` | `PUT`/`DELETE /api/contents/{id}` | 已实现 |
| `uploadFiles(repoId, files)` | `POST /api/repositories/{id}/contents/files/batch`（multipart `files`，最多 10 个） | 已实现 |
| `reparseFile(repoId, contentId)` | `POST /api/repositories/{id}/contents/{contentId}/reparse` | 已实现 |
| `getConversations(repoId)` / `createConversation(repoId, title)` | `GET`/`POST /api/repositories/{id}/ai/conversations` | 已实现 |
| `getMessages(repoId, cid)` | `GET /api/repositories/{id}/ai/conversations/{cid}/messages` | 已实现 |
| `askAI(repoId, cid, q)` | `POST /api/repositories/{id}/ai/conversations/{cid}/ask` | 已实现 |
| `getCitations(repoId, mid)` | `GET /api/repositories/{id}/ai/messages/{mid}/citations` | 已实现 |
| `getAudits(repoId)` | `GET /api/repositories/{id}/audits` | 已实现 |
| `getAdminRepos(params)` / `getAdminRepo(id)` | `GET /api/admin/repositories` / `GET /api/admin/repositories/{id}` | 已实现 |
| `createAdminReposBatch(items)` | `POST /api/admin/repositories/batch`（单次最多 50 个，任一条失败整批回滚） | 已实现 |
| `getAdminContents(repoId, type)` | `GET /api/admin/repositories/{id}/contents` | 已实现 |
| `deleteAdminContent(id)` / `deleteAdminRepo(id)` | `DELETE /api/admin/contents/{id}` / `DELETE /api/admin/repositories/{id}` | 已实现 |
| `getAdminAudits(params)` | `GET /api/admin/repositories/audits` | 已实现 |
| `getMistakes(params)` / `addMistake()` / `updateMistake()` / `markReviewed()` / `deleteMistake()` | `GET`/`POST /api/learning-records`、`PUT`/`DELETE /api/learning-records/{id}`、`PATCH /api/learning-records/{id}/reviewed` | 已实现 |

## 字段与枚举约定（对齐 dev 后端 DTO）

- 仓库：`id`、`ownerId`、`ownerUsername`、`courseCode`、`name`、`description`、`visibility`、`createdAt`、`updatedAt`
- 内容：`id`、`repositoryId`、`authorId`、`authorUsername`、`contentType`、`title`、`bodyText`、`parseStatus`、`originalName`、`fileSize`、`createdAt`、`updatedAt`
- 枚举：`visibility = PUBLIC|PRIVATE`；`contentType = FILE|NOTE|QUESTION`；`parseStatus = PENDING|PARSING|SUCCESS|FAILED`（笔记/问题为 `null`）
- AI 引用：`chunkId`、`fileName`、`uploader`、`position`、`quote`
- 当前用户：`id`、`username`、`role`（`STUDENT` / `ADMIN`）

## 权限与错误码约定

- 业务表一律用内部 `id` 关联，不使用可修改的 `courseCode`。
- 私密仓库仅所有者可访问；平台管理员不可见。
- 按 `doc/permissions.md` v1.1 区分：
  - **404** 不可读取 / 不存在：统一文案「无法访问该仓库，或你无权访问」，不泄露仓库存在性 → `error.html?type=not-found`
  - **403** 可读但不可操作 / CSRF 校验失败：「无权执行该操作或会话校验失败，请刷新后重试」 → `error.html?type=forbidden`
  - **401** 未登录 → 跳转 `login.html`
- 前端隐藏按钮不作为权限防护，鉴权全部在服务端完成。

## 已完成校验

- 静态校验：13 个 HTML 内联脚本、3 个 JS 文件语法校验通过。
- 管理端与审计页已使用 Edge 无头浏览器在 Mock 模式完成渲染检查；对应管理 API 由后端自动化测试覆盖。
- 新增管理端、审计筛选和批量上传的 API 路径、CSRF 头及 FormData 契约通过 Node 模拟请求校验。
- 批量上传边界已由后端测试覆盖：10/11 个文件边界、单文件失败隔离、单仓库 500MB 精确边界。

## 已知边界

- 错题与学习记录已接入后端；知识点自动生成、客观题自测和间隔复习计划尚未实现。
- 管理端页面只对管理员开放；服务端权限由 `/api/admin/**` 强制校验，前端隐藏不作为安全边界。
- 端到端测试 T01–T22 的执行状态见 `doc/E2E测试结果.md`。
