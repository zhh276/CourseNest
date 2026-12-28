# CourseNest 后端

## 当前骨架

- Java 21、Spring Boot 3.5、Maven
- Spring Security 会话鉴权与 BCrypt
- MyBatis-Plus、MySQL 8
- Springdoc OpenAPI
- 统一 JSON 响应和全局异常处理
- 健康检查：`GET /api/health`
- 注册、登录、退出、当前用户和角色鉴权
- 课程仓库创建、列表、搜索、详情与私密仓库隔离

## 本地启动

1. 安装 JDK 21、Maven 3.9 和 MySQL 8。
2. 执行仓库根目录的 `数据库设计/schema.sql`。
3. 按需设置环境变量：

```powershell
$env:DB_USERNAME = "root"
$env:DB_PASSWORD = "你的密码"
```

4. 在 `backend` 目录启动（项目已附带 Maven Wrapper）：

```powershell
.\mvnw.cmd spring-boot:run
```

5. 验证：

- 健康检查：http://localhost:8080/api/health
- 接口文档：http://localhost:8080/swagger-ui.html

如果数据库密码不是 `root`，必须设置 `DB_PASSWORD`，不要把真实密码提交到仓库。

运行测试：

```powershell
.\mvnw.cmd test
```

## 代码结构

```text
com.coursenest
├── auth          # 注册、登录、会话和角色
├── common        # 统一响应、异常、安全处理器
├── config        # Spring Security 等配置
├── health        # 启动验证接口
├── repository    # 课程仓库、所有者与可见性
└── user          # 用户实体和 Mapper
```

后续按业务模块增加 `content`、`file`、`ai`、`audit`。每个模块内部采用 Controller → Service → Mapper 分层，鉴权放在统一服务中，不能分散在 Controller。

## 认证接口

```text
GET  /api/auth/csrf       获取 CSRF Token
POST /api/auth/register   注册学生账号
POST /api/auth/login      登录并建立 Session
GET  /api/auth/me         获取当前用户
POST /api/auth/logout     退出并销毁 Session
```

注册账号固定获得 `STUDENT` 角色。`ADMIN` 账号只能由数据库预置。

浏览器先调用 `/api/auth/csrf`，然后在后续 POST 请求中携带：

```http
X-CSRF-TOKEN: 返回的 token
```

## 课程仓库接口

```text
POST /api/repositories             创建仓库，仅学生可用
GET  /api/repositories             查询公开仓库及本人私密仓库
GET  /api/repositories/{id}        查询有权访问的仓库详情
```

搜索参数：`GET /api/repositories?keyword=课程编号或名称`。

访问他人私密仓库和访问不存在的仓库统一返回 404。

## 文件上传接口

```text
POST /api/repositories/{repositoryId}/contents/files        上传单个文件
POST /api/repositories/{repositoryId}/contents/files/batch  批量上传，multipart 字段名为 files
```

限制：

- 单文件不超过 50MB。
- 批量上传单次最多 10 个文件，超过时整批返回 `TOO_MANY_FILES`。
- 单仓库未删除文件总量不超过 500MB，超过时返回 `REPOSITORY_STORAGE_LIMIT_EXCEEDED`。
- 批量接口逐文件处理并返回 `index`、`ok`、`data`、`message`；单个文件失败不阻塞其他文件。

## 管理员课程治理接口

```text
GET    /api/admin/repositories                        分页查询公开课程仓库
GET    /api/admin/repositories/{repositoryId}         查询公开课程治理详情
PATCH  /api/admin/repositories/{repositoryId}/name    修改公开课程仓库名称
PATCH  /api/admin/repositories/{repositoryId}/course-code  修改公开课程编号
GET    /api/admin/repositories/{repositoryId}/contents      查看公开仓库内容
DELETE /api/admin/repositories/{repositoryId}         删除公开课程仓库
DELETE /api/admin/contents/{contentId}                删除公开仓库内容
```

列表支持 `keyword`、`page`、`size`，默认每页 20 条、最大 100 条，按更新时间倒序返回。响应包含课程编号、仓库名称、所有者、未删除内容数和更新时间。`keyword` 可匹配仓库名称、课程编号或所有者用户名。

所有 `/api/admin/**` 接口仅允许管理员访问。列表和详情只返回当前 `PUBLIC` 且未删除的仓库；私密和已删除仓库统一返回 404。改名、改编号和删除仓库继续复用原行业务权限与审计逻辑，内容治理只能删除公开仓库内容。

## 审计查询接口

```text
GET /api/repositories/{repositoryId}/audits  所有者查询本人仓库审计
GET /api/admin/repositories/audits           管理员查询当前公开仓库审计
```

查询参数：

- `repositoryId`：管理员列表可选，按仓库筛选。
- `action`：审计动作，如 `CREATE_REPOSITORY`、`UPDATE_CONTENT`。
- `operatorId`：操作人用户 ID。
- `startTime`、`endTime`：ISO 时间，如 `2026-12-22T10:00:00`。
- `page`、`size`：页码从 1 开始，默认 20 条，最大 100 条。

管理员列表在查询条件中关联仓库当前状态，只返回 `PUBLIC` 且未删除仓库的审计；公开仓库转私密或软删除后立即不可见。所有者列表仅本人可访问：其他用户访问公开仓库返回 403，访问私密或不存在仓库返回 404。分页结果按 `createdAt`、`id` 倒序排列。
