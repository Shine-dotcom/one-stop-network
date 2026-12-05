# one_stop_network

综测后端新增学生档案、申报审核、材料水印、Redis 计算和 SQL 成绩快照框架；接口与范围见 [综测后端框架](docs/综测后端框架.md)，管理员/辅导员的操作流程与常见坑见 [综测管理操作手册](docs/综测管理-操作手册.md)。

Spring Boot 4 + Spring AI（DeepSeek）单体服务，依赖 PostgreSQL / Redis / RabbitMQ。

## 技术栈

| 组件 | 说明 |
| --- | --- |
| Java | 21（`JAVA_HOME` 指向 Temurin 21） |
| Spring Boot | 4.0.10，Web MVC + Security |
| 数据库 | PostgreSQL 16（`one_stop_network` 库，`one_stop` 账号） |
| 缓存/会话 | Redis（本机为 Memurai，6379） |
| 消息 | RabbitMQ 4.4（5672，本地 zip 安装，见下文） |
| AI | Spring AI 2.0.3 + DeepSeek（`deepseek-chat`） |

## 本地配置

敏感配置放在项目根目录的 `.env`（已被 `.gitignore` 忽略），
`application.properties` 通过 `spring.config.import=optional:file:.env[.properties]` 读取。
新环境从模板复制一份：

```powershell
Copy-Item .env.example .env
```

`.env` 里可配置的项：

```
DB_URL / DB_USERNAME / DB_PASSWORD
REDIS_HOST / REDIS_PORT / REDIS_PASSWORD
RABBITMQ_HOST / RABBITMQ_PORT / RABBITMQ_USERNAME / RABBITMQ_PASSWORD
DEEPSEEK_API_KEY / DEEPSEEK_BASE_URL / DEEPSEEK_MODEL
SERVER_PORT / JPA_DDL_AUTO
```

## 数据库初始化（本机已完成一次性执行）

```sql
CREATE ROLE one_stop LOGIN PASSWORD 'one_stop_dev_2026';
CREATE DATABASE one_stop_network OWNER one_stop ENCODING 'UTF8';
```

应用启动时由 **Flyway** 执行 `src/main/resources/db/migration/` 下的迁移脚本建表；
本地 `.env` 里 `JPA_DDL_AUTO=update` 方便开发，生产必须 `validate`（部署脚本已设好）。
**新增实体/字段请写 `V2__xxx.sql`，不要只依赖 `update`**，否则下次切到 `validate` 会启动失败。

## 安全基线（改认证/部署相关代码前先读）

| 机制 | 实现位置 | 行为 |
| --- | --- | --- |
| 登录失败锁定 | `auth/service/LoginAttemptService` | 账号 5 次 / IP 30 次，15 分钟窗口，计数在 Redis；Redis 故障时 fail-open 并告警 |
| 等时校验 | `AuthService.login` | 账号不存在也跑一次 BCrypt，抹平响应时间差，防账号枚举 |
| 会话固定防护 | `AuthService.login` | 登录成功后 `changeSessionId()` 轮换会话 |
| CSRF | `RequestOriginValidationFilter` | /api/** 写请求校验 Origin/Referer 同源；无 Origin 的原生客户端放行 |
| Cookie | `application.properties` | `SameSite=Strict`、`HttpOnly`；生产 `Secure` |
| 口令强度 | `auth/security/PasswordPolicy` | 8~32 位、字母+数字、不含账号、弱口令表拦截 |
| 演示账号 | `auth/config/DataSeeder` | 默认开启（本地用），生产必须 `APP_DEMO_SEED_ENABLED=false`；超管首登强制改密 |
| 附件可见性 | `NewsFileService.requireReadable` | 仅已发布新闻的文件可匿名下载；草稿/未绑定文件需上传者或审核角色 |
| 审核轨迹可见性 | `NewsService.requireNewsTrailViewer` | 仅作者、审核类角色、管理员可看审核意见与流转日志 |
| 自审隔离 | `EvaluationSubmissionService.requireNotSelfReview` | 审核人不能审核本人申报；教师代录会在审计里写明操作人 |
| 工作流 | `WorkflowController` | 仅管理员可创建/推进，发起人与操作人取自登录态 |
| 富文本 XSS | `common/text/HtmlSanitizer` + `NewsService` | 新闻正文写入时按白名单清洗（标签/属性/URL 协议），前端 `v-html` 只渲染清洗后的内容 |
| 上传类型 | `NewsFileService.upload` | Content-Type 由扩展名决定，并校验文件头；HTML/SVG 冒充图片直接拒绝 |

> 授权约定：本项目没有用 `@PreAuthorize`，角色校验写在 Service 里（`NewsService`、`EvaluationAccess` 等）。
> 新增管理端接口时必须自己在 Service 里加校验，不能只靠前端隐藏入口。

## 启动

```powershell
cd F:\one_stop_network\one_stop_network
mvn spring-boot:run
```

打包运行：

```powershell
mvn -DskipTests package
java -jar target\one_stop_network-0.0.1-SNAPSHOT.jar
```

默认地址 `http://127.0.0.1:8080`。Spring Security 默认开启，
未配任何接口时访问根路径返回 `401`，这表示应用已正常启动。

## RabbitMQ（本地 zip 安装，无需管理员权限）

安装目录：`%LOCALAPPDATA%\Programs\rabbitmq-stack`（Erlang 27.3.4 + RabbitMQ 4.4.1）。

启动（保持窗口打开）：

```powershell
.\scripts\rabbitmq-start.ps1
```

管理台：`http://127.0.0.1:15672`（guest / guest，仅本机可登录）。
AMQP：`127.0.0.1:5672`。

停止：

```powershell
.\scripts\rabbitmq-stop.ps1
```

> 脚本以 UTF-8 BOM 保存，保证 Windows PowerShell 5.1 下中文不乱码。

## 目录

```
src/main/java/com/example/one_stop_network/   # 启动类
src/main/resources/application.properties     # 基础配置（全部走环境变量覆盖）
.env / .env.example                           # 本地敏感配置及其模板
scripts/                                      # 本地依赖启动脚本
```
