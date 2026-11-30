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

应用启动时 Hibernate 按 `spring.jpa.hibernate.ddl-auto=update` 自动建表；
新增实体后重启即可同步表结构。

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
