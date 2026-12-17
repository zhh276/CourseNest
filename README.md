# CourseNest 后端

CourseNest 是一个面向校园课程的仓库协作平台。本仓库当前包含后端服务、数据库结构和迁移脚本。

## 已实现功能

- 学生注册、登录、退出和 Session 会话管理。
- BCrypt 密码哈希、CSRF 防护和全局角色权限。
- 课程仓库创建、列表、搜索和详情查询。
- 仓库名称、简介及公开/私密可见性更新。
- 课程编号修改及活动编号全局唯一校验。
- 仓库软删除、课程编号释放和删除记录。
- 公开仓库、私密仓库、所有者和管理员的统一权限控制。
- 仓库创建、更新、可见性切换、编号修改和删除的审计记录。
- H2 自动化测试和可选的本地 MySQL 集成测试。

以下模块尚未实现：内容贡献、文件上传下载、审计查询接口、管理员治理页面接口和 AI 问答鉴权。

## 技术栈

- Java 21
- Spring Boot 3.5.6
- Spring Security
- MyBatis-Plus
- MySQL 8
- H2（测试环境）
- Springdoc OpenAPI
- Maven Wrapper

## 项目结构

```text
.
├── backend/                 # Spring Boot 后端
│   ├── src/main/            # Java 源码与配置
│   ├── src/test/            # 自动化测试
│   ├── pom.xml
│   ├── mvnw
│   └── mvnw.cmd
├── 数据库设计/
│   ├── schema.sql           # 完整建库脚本
│   ├── 数据字典.md
│   └── migrations/          # 增量迁移脚本
├── doc/
│   └── permissions.md       # 权限规则说明
└── frontend/                # 成员 C 前端静态原型（原生 HTML/CSS/JS）
    ├── index.html           # 仓库首页
    ├── FRONTEND-README.md   # 前端对接与运行说明
    ├── PAGES.md             # 页面结构清单
    ├── TEST-CHECKLIST.md    # 端到端测试清单与演示脚本
    └── assets/              # 样式与预留接口层（mock / 真实后端可切换）
```

前端原型详见 `frontend/FRONTEND-README.md`：直接用浏览器打开 `frontend/index.html` 即可演示；`assets/js/api.js` 顶部的 `MOCK` 开关可切换演示数据与真实后端接口。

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
```

可以使用 MySQL Workbench、数据库管理工具或本机 MySQL 客户端执行上述 SQL 文件。

### 2. 设置数据库环境变量

PowerShell 示例：

```powershell
$env:DB_URL = "jdbc:mysql://localhost:3306/coursenest?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&useSSL=false"
$env:DB_USERNAME = "root"
$env:DB_PASSWORD = "你的本地数据库密码"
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

- 不上传 `.env`、本地配置文件、数据库密码、日志或上传文件。
- 不上传 IDE 配置、构建目录、AI 会话目录和本机绝对路径。
- 不提交真实用户数据或数据库导出文件。
- 如使用文档或原型截图，应先移除作者、评论、真实姓名和个人路径等元数据。
