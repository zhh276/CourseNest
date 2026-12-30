# CourseNest

CourseNest 是一个面向校园课程的仓库协作平台。本仓库包含后端服务、数据库结构、静态前端和迁移脚本。

## 已实现功能

- 学生注册、登录、退出和 Session 会话管理。
- BCrypt 密码哈希、CSRF 防护和全局角色权限。
- 首次启动可通过环境变量初始化管理员账号，已有账号不会被覆盖。
- 课程仓库创建、列表、搜索和详情查询。
- 仓库名称、简介及公开/私密可见性更新。
- 课程编号修改及活动编号全局唯一校验。
- 仓库软删除、课程编号释放和删除记录。
- 公开仓库、私密仓库、所有者和管理员的统一权限控制。
- 仓库创建、更新、可见性切换、编号修改和删除的审计记录。
- 管理员公开仓库审计列表和所有者本人仓库审计查询，支持筛选、分页。
- 个人错题与学习记录，支持新增、编辑、删除、筛选、分页、复盘状态和统计。
- 管理员公开课程列表，以及集中的改名、改编号、内容查看/删除和仓库删除接口。
- 管理员可在管理端批量创建最多 50 个公开课程仓库，单条失败时整批回滚。
- 管理端仓库列表、仓库内容治理下级页面和审计查询页面。
- PDF/DOCX/PPTX 文件上传、文本解析、切块与重新解析。
- 批量上传最多 10 个文件，单文件最多 50MB，单仓库文件总量最多 500MB。
- 基于当前仓库资料的 AI 问答、引用出处和个人对话记录；支持可选真实大模型，无 Key 或调用失败时回退抽取式回答。
- 本地联调时由后端托管 `frontend` 静态页面，前端默认调用真实 API。
- H2 自动化测试和可选的本地 MySQL 集成测试。
- 提供 Dockerfile 和 Docker Compose 一键部署，包含后端与 MySQL。

以下模块尚未完成：文本 Embedding、结构化知识点和客观题自测。

## 技术栈

- Java 21
- Spring Boot 3.5.6
- Spring Security
- MyBatis-Plus
- MySQL 8
- H2（测试环境）
- Springdoc OpenAPI
- Maven Wrapper
- Docker Compose

## 项目结构

```text
.
├── backend/                 # Spring Boot 后端
│   ├── src/main/            # Java 源码与配置
│   ├── src/test/            # 自动化测试
│   ├── Dockerfile           # 后端镜像
│   ├── pom.xml
│   ├── mvnw
│   └── mvnw.cmd
├── docker-compose.yml       # 后端与 MySQL 编排
├── .env.example             # 部署环境变量示例
├── 数据库设计/
│   ├── schema.sql           # 完整建库脚本
│   ├── 数据字典.md
│   └── migrations/          # 增量迁移脚本
├── doc/
│   ├── permissions.md       # 权限规则说明
│   ├── 整体进度.md          # 当前功能进度与缺口
│   └── E2E测试结果.md       # T01-T22 状态与阻塞原因
└── frontend/                # 原生 HTML/CSS/JS 前端
    ├── index.html           # 仓库首页
    ├── FRONTEND-README.md   # 前端对接与运行说明
    ├── PAGES.md             # 页面结构清单
    ├── TEST-CHECKLIST.md    # 端到端测试清单与演示脚本
    └── assets/              # 样式与预留接口层（mock / 真实后端可切换）
```

前端说明详见 `frontend/FRONTEND-README.md`。本地联调时启动后端并访问 `http://localhost:8080/index.html`；`assets/js/api.js` 顶部的 `MOCK` 开关可切换演示数据与真实后端接口，当前默认值为 `false`。

## 本地运行

### 1. 准备环境

- 安装 JDK 21。
- 安装 MySQL 8，并创建数据库 `coursenest`。
- 新数据库按顺序执行：

```text
数据库设计/schema.sql
```

已有旧数据库时，按文件名顺序执行 `数据库设计/migrations/` 下的迁移脚本：

```text
001_add_repository_description.sql
002_limit_username_to_15.sql
003_repository_soft_delete_and_release_code.sql
004_create_audit_logs.sql
005_create_learning_records.sql
```

可以使用 MySQL Workbench、数据库管理工具或本机 MySQL 客户端执行上述 SQL 文件。

### 2. 设置数据库环境变量

PowerShell 示例：

```powershell
$env:DB_URL = "jdbc:mysql://localhost:3306/coursenest?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&useSSL=false"
$env:DB_USERNAME = "root"
$env:DB_PASSWORD = "你的本地数据库密码"

# 可选：首次启动时自动创建管理员账号，两项必须同时配置
$env:COURSENEST_ADMIN_USERNAME = "admin"
$env:COURSENEST_ADMIN_PASSWORD = "至少8位的强密码"
```

真实密码只保存在本机环境变量中，不要写入源码或提交到 Git。

### 3. 启动后端

```powershell
cd backend
.\mvnw.cmd spring-boot:run
```

默认地址：

- 健康检查：`http://localhost:8080/api/health`
- Swagger UI：`http://localhost:8080/swagger-ui.html`
- 前端页面：`http://localhost:8080/index.html`

## Docker 部署

1. 复制环境变量模板并填写数据库密码；首次部署可同时设置管理员账号：

```powershell
Copy-Item .env.example .env
```

```env
MYSQL_ROOT_PASSWORD=请替换为强密码
MYSQL_DATABASE=coursenest
MYSQL_USER=coursenest
MYSQL_PASSWORD=请替换为强密码
COURSENEST_ADMIN_USERNAME=admin
COURSENEST_ADMIN_PASSWORD=至少8位的强密码
```

2. 构建并启动：

```powershell
docker compose up -d --build
docker compose ps
```

3. 访问 `http://localhost:8080/`。MySQL 首次启动时会自动执行 `数据库设计/schema.sql`，数据保存在 `mysql_data` 卷中。

更新后端或前端代码后，需要重新构建镜像：

```powershell
docker compose up -d --build backend
```

## 接口概览

### 认证

```text
GET  /api/auth/csrf
POST /api/auth/register
POST /api/auth/login
GET  /api/auth/me
POST /api/auth/logout
```

### 课程仓库

```text
POST   /api/repositories
GET    /api/repositories?keyword=关键词
GET    /api/repositories/{repositoryId}
PUT    /api/repositories/{repositoryId}
PATCH  /api/repositories/{repositoryId}/course-code
DELETE /api/repositories/{repositoryId}
```

权限规则：

- 所有者可以管理本人仓库。
- 普通学生可以读取公开仓库，但不能修改或删除。
- 管理员可以读取公开仓库，并修改公开仓库的课程编号或删除公开仓库。
- 管理员不能读取、修改或删除他人私密仓库。
- 不存在、已删除和无权访问的私密仓库统一返回 404，避免泄露仓库是否存在。

### 管理员课程治理

```text
GET    /api/admin/repositories                       分页查询公开课程仓库
GET    /api/admin/repositories/{repositoryId}        查询公开课程治理详情
PATCH  /api/admin/repositories/{repositoryId}/name   修改公开课程仓库名称
PATCH  /api/admin/repositories/{repositoryId}/course-code  修改公开课程编号
GET    /api/admin/repositories/{repositoryId}/contents     查看公开仓库内容
DELETE /api/admin/repositories/{repositoryId}        删除公开课程仓库
DELETE /api/admin/contents/{contentId}               删除公开仓库内容
POST   /api/admin/repositories/batch                 批量创建公开课程仓库
```

列表返回课程编号、仓库名称、所有者、未删除内容数、更新时间和分页信息，支持按课程编号、仓库名称或所有者用户名搜索。所有接口仅管理员可用，只返回或治理当前公开且未删除的仓库；私密和已删除仓库统一返回 404。

批量创建接口单次最多接受 50 个仓库，全部创建为公开仓库，所有者记为当前管理员。任一条校验失败或课程编号冲突时整批回滚，并为每个成功创建的仓库写入审计记录。

### 审计查询

```text
GET /api/repositories/{repositoryId}/audits  所有者查询本人仓库审计
GET /api/admin/repositories/audits           管理员查询当前公开仓库审计
```

支持 `repositoryId`（仅管理员列表）、`action`、`operatorId`、`startTime`、`endTime`、`page`、`size` 参数。默认每页 20 条，最大 100 条，按时间倒序返回；仓库转为私密或软删除后，管理员立即无法查询其审计。

### 错题与学习记录

```text
GET    /api/learning-records                 查询、筛选、分页和个人统计
POST   /api/learning-records                 新增错题
PUT    /api/learning-records/{recordId}      修改知识点、题目和错因
PATCH  /api/learning-records/{recordId}/reviewed  标记或取消已复盘
DELETE /api/learning-records/{recordId}      删除错题
```

记录仅当前登录用户可见，新增时必须关联当前用户可访问的仓库。列表支持 `repositoryId`、`knowledgePoint`、`reviewed`、`page`、`size` 参数。

## 测试

普通自动化测试使用 H2，不依赖本机 MySQL：

```powershell
cd backend
.\mvnw.cmd test
```

本地 MySQL 集成测试需要显式开启 `MYSQL_IT=true`，并使用已经完成全部迁移的本地测试数据库：

```powershell
$env:MYSQL_IT = "true"
.\mvnw.cmd -Dtest=CourseRepositoryMysqlIT test
```

集成测试使用专用测试前缀，并在结束后清理自己创建的数据。不要将测试连接指向生产数据库。

## 配置与隐私

- 真实大模型使用 OpenAI 兼容协议，默认关闭；通过环境变量 `COURSENEST_AI_API_KEY`、`COURSENEST_AI_BASE_URL`、`COURSENEST_AI_MODEL` 启用和切换服务商。
- 未配置模型密钥或模型服务失败时，系统自动回退到基于当前仓库片段和出处的抽取式回答。
- 不上传 `.env`、本地配置文件、数据库密码、日志或上传文件。
- 不上传 IDE 配置、构建目录、AI 会话目录和本机绝对路径。
- 不提交真实用户数据或数据库导出文件。
- 如使用文档或原型截图，应先移除作者、评论、真实姓名和个人路径等元数据。
