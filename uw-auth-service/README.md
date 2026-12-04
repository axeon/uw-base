# uw-auth-service

## 目录

- [1. 项目概述](#1-项目概述)
    - [1.1 简介](#11-简介)
    - [1.2 核心特性](#12-核心特性)
- [2. 技术栈](#2-技术栈)
- [3. 安装与配置](#3-安装与配置)
    - [3.1 Maven依赖](#31-maven依赖)
    - [3.2 基础配置](#32-基础配置)
- [4. 核心功能详解](#4-核心功能详解)
    - [4.1 权限声明注解](#41-权限声明注解)
    - [4.2 用户类型](#42-用户类型)
    - [4.3 授权类型](#43-授权类型)
    - [4.4 操作日志类型](#44-操作日志类型)
    - [4.5 Token认证流程](#45-token认证流程)
    - [4.6 全局响应处理](#46-全局响应处理)
    - [4.7 全局异常处理](#47-全局异常处理)
- [5. API使用指南](#5-api使用指南)
    - [5.1 声明接口权限](#51-声明接口权限)
    - [5.2 获取当前用户信息](#52-获取当前用户信息)
    - [5.3 生成Guest Token](#53-生成guest-token)
    - [5.4 记录操作日志](#54-记录操作日志)
- [6. 核心类说明](#6-核心类说明)
- [7. 最佳实践](#7-最佳实践)
- [8. 常见问题](#8-常见问题)

---

## 1. 项目概述

### 1.1 简介

`uw-auth-service` 是 UW Base 的认证授权服务模块，为 Web 应用提供统一的认证、授权和日志记录功能。该模块作为服务端的认证组件，通过与
uw-auth-center 认证中心交互，实现 Token 验证、权限检查、操作日志记录等功能。

### 1.2 核心特性

| 特性          | 说明                                           |
|-------------|----------------------------------------------|
| **权限注解**    | 通过 `@MscPermDeclare` 注解声明接口权限                |
| **多用户类型**   | 支持 RPC、ROOT、OPS、ADMIN、SAAS、MCH、GUEST 等多种用户类型 |
| **分级授权**    | 支持 NONE、TEMP、USER、PERM、SUDO 五级授权类型           |
| **Token缓存** | 使用 Caffeine 缓存用户 Token，减少认证中心调用              |
| **全局响应包装**  | 自动将响应包装为 `ResponseData` 格式                   |
| **全局异常处理**  | 统一处理认证异常，返回标准错误码                             |
| **操作日志记录**  | 支持 BASE、REQUEST、RESPONSE、ALL、CRIT 多级日志记录     |
| **IP白名单**   | 支持 RPC/Agent 路径的 IP 白名单保护                    |

---

## 2. 技术栈

| 技术              | 版本  | 用途                  |
|-----------------|-----|---------------------|
| Spring Boot     | 3.x | 基础框架                |
| Spring Security | 6.x | 安全框架                |
| Caffeine        | 3.x | 本地缓存（Token缓存）       |
| LogClient       | -   | 日志记录（Elasticsearch） |

---

## 3. 安装与配置

### 3.1 Maven依赖

```xml
<dependency>
    <groupId>pub.xili</groupId>
    <artifactId>uw-auth-service</artifactId>
    <version>${uw-auth-service.version}</version>
</dependency>
```

### 3.2 基础配置

```yaml
uw:
  auth:
    service:
      # 认证中心服务地址
      auth-center-host: http://uw-auth-center
      
      # 是否启用网关模式
      enable-gateway: true
      
      # 认证保护路径（受Token验证保护）
      auth-protected-paths: /*
      
      # IP保护路径（需要IP白名单）
      ip-protected-paths: /rpc/*,/agent/*
      
      # IP白名单列表（配置了ip-protected-paths时必须配置，否则受保护路径将无任何限制，仅输出warn）
      ip-white-list: 127.0.0.1,10.0.0.0/8,172.16.0.0/12,192.168.0.0/16,::1/128,fe80::/10,FC00::/7
      
      # 应用ID（由auth-center分配）
      app-id: 0
      
      # 应用显示名称
      app-label: 我的应用
      
      # 请求日志body缓存上限（字节，默认8MB），超出部分不缓存，避免大文件上传导致OOM
      log-body-cache-limit: 8388608
      
      # 用户Token缓存大小配置
      token-cache:
        10: 100      # RPC用户缓存100
        100: 100     # ROOT用户缓存100
        110: 100     # OPS用户缓存100
        200: 1000    # ADMIN用户缓存1000
        300: 100000  # SAAS用户缓存100000
        1: 1000000   # GUEST用户缓存1000000
```

---

## 4. 核心功能详解

### 4.1 权限声明注解

`@MscPermDeclare` 用于声明接口的权限要求：

```java
@Target({ElementType.PACKAGE, ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
public @interface MscPermDeclare {
    String name() default "";           // 权限名称
    String description() default "";    // 权限描述
    String uri() default "";            // 权限URI
    UserType user() default UserType.ANY;  // 用户类型要求
    AuthType auth() default AuthType.USER; // 授权类型
    ActionLog log() default ActionLog.BASE; // 日志级别
}
```

### 4.2 用户类型

| 用户类型  | 值   | 说明          |
|-------|-----|-------------|
| ANY   | 0   | 任意用户        |
| GUEST | 1   | C站用户（访客）    |
| RPC   | 10  | RPC用户（内部服务） |
| ROOT  | 100 | 超级管理员       |
| OPS   | 110 | 开发运维用户      |
| ADMIN | 200 | 平台管理员       |
| SAAS  | 300 | SAAS运营商     |
| MCH   | 310 | SAAS商户      |

### 4.3 授权类型

| 授权类型 | 值 | 说明        |
|------|---|-----------|
| NONE | 0 | 不验证鉴权（匿名 token 只能访问这一类接口） |
| TEMP | 1 | 临时授权：仅认证中心签发的临时 Token（登录中间态）可访问 |
| USER | 2 | 仅验证用户类型   |
| PERM | 3 | 验证用户类型和权限 |
| SUDO | 6 | 超级用户权限    |

### 4.4 操作日志类型

| 日志类型     | 值  | 说明                |
|----------|----|-------------------|
| NONE     | -1 | 不记录               |
| BASE     | 0  | 记录基本信息            |
| REQUEST  | 1  | 记录请求参数            |
| RESPONSE | 2  | 记录返回结果            |
| ALL      | 3  | 记录全部信息            |
| CRIT     | 9  | 记录全部数据，同时写入ES和数据库 |

### 4.5 Token认证流程

```
┌─────────────┐     ┌─────────────────┐     ┌─────────────────┐
│   客户端请求  │────▶│  AuthServiceFilter │────▶│  解析Token      │
└─────────────┘     └─────────────────┘     └─────────────────┘
                                                      │
                         ┌────────────────────────────┘
                         ▼
                    ┌─────────────────┐
                    │  Caffeine缓存    │
                    │  检查Token是否存在 │
                    └─────────────────┘
                         │
            ┌────────────┴────────────┐
            ▼                         ▼
      ┌─────────────┐           ┌─────────────┐
      │  缓存命中    │           │  缓存未命中  │
      │  直接返回    │           │  调用认证中心 │
      └─────────────┘           └──────┬──────┘
                                       │
                         ┌─────────────┴─────────────┐
                         ▼                           ▼
                   ┌─────────────┐             ┌─────────────┐
                   │  验证通过    │             │  验证失败    │
                   │  存入缓存    │             │  返回错误    │
                   └─────────────┘             └─────────────┘
```

### 4.6 全局响应处理

`GlobalResponseAdvice` 自动将所有响应包装为 `ResponseData` 格式：

- 自动包装 Controller 返回值
- 支持 `@ResponseAdviceIgnore` 注解跳过包装
- 统一响应格式便于前端处理
- **查无数据返回 404**：响应体是 `ResponseData` 且为 `warn` + `uw.dao.data.not.found.warn`（uw-dao 的 `load` / `queryForObject` 查不到、`update` / `delete` 影响 0 行）时，HTTP 状态码改为 404，响应体不变。这样探测一个不存在的资源与正常请求在状态码上可以区分
  - **服务间 RPC 接口除外**（路径含 `/rpc/`）：保持 200 + warn。RPC 调用方对 4xx 抛异常、拿不到 `ResponseData`，而不少 RPC 接口把查无数据的结果直接返回（如按 ID 取用户）
  - 标了 `@ResponseAdviceIgnore` 的接口不经过这里，状态码不变

### 4.7 全局异常处理

`GlobalExceptionAdvice` 统一处理认证相关异常：

| 异常类型                  | HTTP状态码 | 说明       |
|-----------------------|---------|----------|
| TokenInvalidException | 401     | Token无效  |
| TokenExpiredException | 498     | Token已过期 |
| TokenPermException    | 403     | 权限不足     |
| TokenPayException     | 402     | 需要支付     |
| TokenServiceException | 503     | 服务不可用；鉴权响应码无法识别时也按此拒绝，提示语带回原始码与信息 |
| TokenSudoException    | 426     | 需要SUDO权限 |

其他未捕获的异常返回 500：提示语含客户端 IP、请求路径、请求方法与异常摘要，**不含堆栈**（完整堆栈写服务端日志）；dev/debug 环境下（与 Swagger 开关同口径）同时把完整堆栈放进 `data`，其他环境 `data` 为空。

---

## 5. API使用指南

### 5.1 声明接口权限

```java
@RestController
@RequestMapping("/admin/user")
public class UserAdminController {
    
    // 仅管理员可访问，记录关键日志
    @MscPermDeclare(user = UserType.ADMIN, log = ActionLog.CRIT)
    @PostMapping("/create")
    public ResponseData<User> createUser(@RequestBody User user) {
        return userService.create(user);
    }
    
    // SAAS用户可访问，记录全部日志
    @MscPermDeclare(user = UserType.SAAS, log = ActionLog.ALL)
    @GetMapping("/list")
    public ResponseData<PageList<User>> listUsers(PageQueryParam param) {
        return userService.list(param);
    }
    
    // 需要权限验证（用户类型+权限码）
    @MscPermDeclare(user = UserType.ADMIN, auth = AuthType.PERM)
    @DeleteMapping("/delete/{id}")
    public ResponseData<Void> deleteUser(@PathVariable Long id) {
        return userService.delete(id);
    }
    
    // RPC调用（内部服务）
    @MscPermDeclare(user = UserType.RPC)
    @PostMapping("/rpc/update")
    public ResponseData<User> updateUser(@RequestBody User user) {
        return userService.update(user);
    }
    
    // 不验证权限（公开接口）
    @MscPermDeclare(auth = AuthType.NONE)
    @GetMapping("/public/info")
    public ResponseData<String> getPublicInfo() {
        return ResponseData.success("公开信息");
    }
}
```

> ⚠️ **权限匹配约束**
> - 权限码为「路由模板 + 请求方法」（如 `/user/{id}/list:GET`），注册与鉴权口径一致，
>   带路径变量的接口同样可以使用 `auth = AuthType.PERM/SUDO`。
> - 匿名 token（`AuthServiceHelper.genAnonymousToken` 生成的访客标识）解析后 Token 类型为 `NONE`，
>   只能访问 `auth = AuthType.NONE` 的接口；`TEMP` 接口留给认证中心签发的临时 Token。
> - `user()` 为**单值**，必须精确匹配一种用户类型，不支持数组形式（如 `user = {A, B}` 无法编译）。
> - 不同用户类型的访问需求请通过拆分接口实现。

### 5.2 获取当前用户信息

```java
import uw.auth.service.AuthServiceHelper;

@Service
public class OrderService {
    
    public ResponseData<Order> createOrder(Order order) {
        // 获取当前登录用户信息
        long userId = AuthServiceHelper.getUserId();        // 用户ID
        String userName = AuthServiceHelper.getUserName();  // 用户名
        int userType = AuthServiceHelper.getUserType();     // 用户类型
        long saasId = AuthServiceHelper.getSaasId();        // SAAS ID
        long mchId = AuthServiceHelper.getMchId();          // 商户ID
        long groupId = AuthServiceHelper.getGroupId();      // 用户组ID
        String realName = AuthServiceHelper.getRealName();  // 真实姓名
        String nickName = AuthServiceHelper.getNickName();  // 昵称
        String mobile = AuthServiceHelper.getMobile();      // 手机号
        String email = AuthServiceHelper.getEmail();        // 邮箱
        String loginIp = AuthServiceHelper.getLoginIp();    // 登录IP
        
        // 设置订单信息
        order.setUserId(userId);
        order.setSaasId(saasId);
        order.setMchId(mchId);
        order.setCreateUser(userName);
        
        return orderDao.save(order);
    }
}
```

### 5.3 生成Guest Token

```java
import uw.auth.service.AuthServiceHelper;
import uw.auth.client.vo.TokenResponse;

@Service
public class GuestService {
    
    public TokenResponse generateGuestToken(long saasId, long mchId, String userName) {
        // 生成用户ID
        long userId = AuthServiceHelper.getAuthServiceRpc().genUserId().getData();
        
        // 生成Guest Token
        TokenResponse tokenResponse = AuthServiceHelper.getAuthServiceRpc().genGuestToken(
            "web",                    // loginAgent
            "Mozilla/5.0",           // clientAgent
            1,                       // loginType
            userName,                // loginId
            saasId,                  // saasId
            mchId,                   // mchId
            userId,                  // userId
            userName,                // userName
            userName,                // nickName
            userName,                // realName
            "",                      // mobile
            "",                      // email
            "127.0.0.1",            // userIp
            "",                      // remark
            false                    // checkDoubleLogin
        );
        
        return tokenResponse;
    }
}
```

### 5.4 记录操作日志

```java
import uw.auth.service.AuthServiceHelper;
import uw.auth.service.vo.MscActionLog;

@Service
public class LogService {
    
    public void recordOperation() {
        // 获取当前请求日志对象
        MscActionLog actionLog = AuthServiceHelper.getContextLog();
        
        if (actionLog != null) {
            // 设置业务信息
            actionLog.setBizType("ORDER");
            actionLog.setBizId("123456");
            actionLog.setBizLog("创建订单成功");
        }
    }
}
```

---

## 6. 核心类说明

| 类名                       | 说明                            |
|--------------------------|-------------------------------|
| `AuthServiceHelper`      | 认证服务辅助类，提供获取当前用户信息、生成Token等方法 |
| `AuthServiceFilter`      | 认证过滤器，处理Token验证和权限检查          |
| `MscAuthPermService`     | 权限服务，处理权限验证逻辑                 |
| `AuthServiceRpc`         | 认证中心RPC接口，与uw-auth-center交互   |
| `AuthAppRpc`             | 应用注册和状态报告RPC接口                |
| `AuthTokenData`          | Token数据对象，包含用户认证信息            |
| `MscActionLog`           | 操作日志VO，记录请求响应信息               |
| `GlobalResponseAdvice`   | 全局响应处理器，包装ResponseData        |
| `GlobalExceptionAdvice`  | 全局异常处理器，统一处理认证异常              |
| `AuthCriticalLogStorage` | 关键日志存储接口                      |
| `MscPermDeclare`         | 权限声明注解                        |
| `UserType`               | 用户类型枚举                        |
| `AuthType`               | 授权类型枚举                        |
| `ActionLog`              | 操作日志级别枚举                      |

---

## 7. 最佳实践

1. **权限最小化**：只授予必要的权限，遵循最小权限原则
2. **日志分级**：关键操作使用 `ActionLog.CRIT`，普通操作使用 `ActionLog.BASE`
3. **用户类型选择**：根据业务场景选择合适的用户类型
4. **缓存配置**：根据实际用户量调整 `token-cache` 配置
5. **IP白名单**：RPC/Agent 路径务必配置 IP 白名单
6. **异常处理**：利用全局异常处理器统一处理认证异常

---

## 8. 常见问题

### Q1: 如何跳过权限验证？

使用 `@MscPermDeclare(auth = AuthType.NONE)` 声明接口不验证权限。

### Q2: Token缓存多久过期？

Token 缓存过期时间跟随 Token 本身的过期时间，由认证中心决定。

### Q3: 如何获取应用权限列表？

```java
Map<String, Integer> permMap = AuthServiceHelper.getAppPermMap();
```

### Q4: 如何踢出用户？

```java
AuthServiceHelper.getAuthServiceRpc().kickoutGuest(
    "web", saasId, userId, "踢出原因"
);
```

### Q5: 如何自定义关键日志存储？

实现 `AuthCriticalLogStorage` 接口：

```java
@Component
public class MyCriticalLogStorage implements AuthCriticalLogStorage {
    @Override
    public void save(MscActionLog mscActionLog) {
        // 自定义存储逻辑
    }
}
```

### Q6: 应用启动时如何注册到 auth-center？注册失败会怎样？

应用在 `ApplicationReadyEvent` 时**异步**向 auth-center 注册自身（扫描 `@MscPermDeclare` 组装权限列表、获取 appId），
不阻塞主线程。注册失败会以 5 秒间隔重试（最多 20 次），全部失败后进入**降级模式**：
- **不会**退出 JVM（SDK 不应决定宿主进程生死）；
- 周期状态上报（每分钟）会持续尝试补注册；
- 在权限表初始化完成前，`auth = AuthType.PERM/SUDO` 接口会返回 503，`NONE/USER` 接口不受影响。

每次注册成功（权限表与应用 ID 初始化完成）后会发布 `uw.auth.service.event.AuthAppRegisteredEvent`。**启动期要用到权限表或应用 ID 的后续动作，应监听这个事件**，
不要在 `ApplicationReadyEvent` 里直接读——注册是异步的，那时多半还没完成，读到的是空。事件在注册线程上同步派发，每次注册成功都会发布
（含补注册、配置热更新后的重新注册），监听方要能重复执行；监听方抛出的异常不会影响注册流程。

### Q7: auth-center 短暂不可用时，合法 Token 会被误判失效吗？

不会。仅当 auth-center 明确判定 Token 无效（返回 401/403/498）时才将其加入非法黑名单缓存（默认 20 分钟）；
服务异常（503 等）不会写入黑名单，避免短暂故障误伤合法用户。

---

## 许可证

[Apache License 2.0](../LICENSE)
