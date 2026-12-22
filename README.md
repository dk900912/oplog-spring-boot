<p align="center">
<a href="https://openjdk.java.net/"><img src="https://img.shields.io/badge/Java-17+-green?logo=java&logoColor=white" alt="Java support"></a>
<a href="https://www.apache.org/licenses/LICENSE-2.0.html"><img src="https://img.shields.io/github/license/dk900912/oplog-spring-boot?color=4D7A97&logo=apache" alt="License"></a>
<a href="https://search.maven.org/search?q=a:oplog-spring-boot-starter"><img src="https://img.shields.io/maven-central/v/io.github.dk900912/oplog-spring-boot-starter?logo=apache-maven" alt="Maven Central"></a>
</p>

---
基于 Spring Boot **3.x & 4.x**、JDK 17+ 的轻量级操作日志组件。**3.0.0** 实现了**全量 12 个核心包严格无环 DAG**，将零 Spring 依赖的 Diff 引擎提升至独立顶层包 `io.github.dk900912.oplog.diff`，并提供全链路可插拔 SPI（自定义脱敏、业务分类码、端点解析、回调处理器、记录增强器）。

```xml
<dependency>
    <groupId>io.github.dk900912</groupId>
    <artifactId>oplog-spring-boot-starter</artifactId>
    <version>3.0.0</version>
</dependency>
```

## 1 兼容性说明

| Spring Boot 版本 | 支持情况 | 说明 |
| --- | --- | --- |
| **Spring Boot 2.x** | 不支持 | 本版本基于 JDK `17` 编译，仅注册 `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports` 并使用 `@AutoConfiguration`（Boot 2.0–2.6 仅识别 `spring.factories` 且无该注解）。 |
| **Spring Boot 3.x** | **已实测支持** | 默认构建基线为 **Spring Boot `3.5.16`**（Spring Framework `6.2.19`），全量 96/96 用例通过；无 `javax.*` / `jakarta.*` 硬耦合，使用 `DefaultParameterNameDiscoverer` 兼容 Boot 3.2+（请保留 `-parameters`）。 |
| **Spring Boot 4.x** | **已实测支持** | 通过 Maven Profile **`-Pboot4`** 在 **Spring Boot `4.0.11`**（Spring Framework `7.0.12`）下全量 96/96 用例通过；已全面迁移至 **JSpecify** (`org.jspecify:jspecify:1.0.0`)，消除 Spring 7 `@Nullable` 废弃警告。 |

> WebFlux **同步**端点在 Boot 3 与 Boot 4 下均已通过集成测试；**3.0.0 暂不支持响应式 `Mono` / `Flux` 返回值**。

本地双版本验证命令：

```bash
mvn -B test            # 默认：Spring Boot 3.5.16
mvn -B -Pboot4 test    # Spring Boot 4.0.11
```

CI 矩阵见 `.github/workflows/ci.yml`。

## 2 快速上手：接入 SPI

只需按需实现以下三个接口并注册为 Spring Bean（未注册时自动回退到默认实现）：

### 2.1 操作人解析 `OperatorService`

```java
@Component
public class DemoOperatorService implements OperatorService {

    @Override
    public Operator getOperator() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            HttpServletRequest request = attrs.getRequest();
            String userId = request.getHeader("X-User-Id");
            String userName = request.getHeader("X-User-Name");
            if (StringUtils.hasText(userId)) {
                return new Operator(userId, StringUtils.hasText(userName) ? userName : userId);
            }
        }
        return new Operator("anonymous", "匿名用户");
    }
}
```

### 2.2 业务结果判定 `OperationResultAnalyzerService`

支持在无异常时根据业务响应码判定成败（如 `code != 200` 记为失败）：

```java
@Component
public class DemoResultAnalyzerService implements OperationResultAnalyzerService {

    @Override
    public boolean isSuccess(Throwable throwable, Object result) {
        if (throwable != null) {
            return false;
        }
        if (result instanceof ApiResponse<?> response) {
            return response.code() == 200;
        }
        return true;
    }
}
```

### 2.3 日志持久化 `LogRecordPersistenceService`（内存 + Logback 文件双写）

```java
@Component
public class DemoLogRecordPersistenceService implements LogRecordPersistenceService {

    private static final Logger AUDIT_LOGGER = LoggerFactory.getLogger("OPLOG_AUDIT");
    private final List<LogRecord> records = new CopyOnWriteArrayList<>();

    @Override
    public void persist(LogRecord logRecord) {
        if (logRecord.getOperationLogId() == null) {
            logRecord.setOperationLogId(UUID.randomUUID().toString());
        }
        records.add(logRecord);
        AUDIT_LOGGER.info(
                "[AUDIT] id={} tenant={} operator={}({}) op={} target={} bizNo={} mapping={} result={} cost={}ms diff={}",
                logRecord.getOperationLogId(),
                logRecord.getTenant(),
                logRecord.getOperatorName(),
                logRecord.getOperatorId(),
                logRecord.getOperationCategory(),
                logRecord.getOperationTarget(),
                logRecord.getBizNo(),
                logRecord.getRequestMapping(),
                logRecord.isOperationResult(),
                logRecord.getTargetExecutionTime(),
                logRecord.getContentDiffText()
        );
    }
}
```

配套 `logback-spring.xml`（UTF-8 编码，独立审计日志 + 拦截器 `DEBUG` 链路日志）：

```xml
<?xml version="1.0" encoding="UTF-8"?>
<configuration scan="false">

    <property name="LOG_DIR" value="logs"/>
    <property name="CONSOLE_PATTERN"
              value="%d{yyyy-MM-dd HH:mm:ss.SSS} [%thread] %-5level %logger{36} - %msg%n"/>
    <property name="AUDIT_PATTERN"
              value="%d{yyyy-MM-dd HH:mm:ss.SSS} [%thread] %msg%n"/>

    <appender name="CONSOLE" class="ch.qos.logback.core.ConsoleAppender">
        <encoder>
            <pattern>${CONSOLE_PATTERN}</pattern>
            <charset>UTF-8</charset>
        </encoder>
    </appender>

    <appender name="APP_FILE" class="ch.qos.logback.core.rolling.RollingFileAppender">
        <file>${LOG_DIR}/oplog-app.log</file>
        <rollingPolicy class="ch.qos.logback.core.rolling.SizeAndTimeBasedRollingPolicy">
            <fileNamePattern>${LOG_DIR}/oplog-app.%d{yyyy-MM-dd}.%i.log</fileNamePattern>
            <maxFileSize>20MB</maxFileSize>
            <maxHistory>14</maxHistory>
        </rollingPolicy>
        <encoder>
            <pattern>${CONSOLE_PATTERN}</pattern>
            <charset>UTF-8</charset>
        </encoder>
    </appender>

    <appender name="AUDIT_FILE" class="ch.qos.logback.core.rolling.RollingFileAppender">
        <file>${LOG_DIR}/oplog-audit.log</file>
        <rollingPolicy class="ch.qos.logback.core.rolling.SizeAndTimeBasedRollingPolicy">
            <fileNamePattern>${LOG_DIR}/oplog-audit.%d{yyyy-MM-dd}.%i.log</fileNamePattern>
            <maxFileSize>20MB</maxFileSize>
            <maxHistory>30</maxHistory>
        </rollingPolicy>
        <encoder>
            <pattern>${AUDIT_PATTERN}</pattern>
            <charset>UTF-8</charset>
        </encoder>
    </appender>

    <logger name="OPLOG_AUDIT" level="INFO" additivity="false">
        <appender-ref ref="AUDIT_FILE"/>
        <appender-ref ref="CONSOLE"/>
    </logger>

    <logger name="io.github.dk900912.oplog.advisor.advice.OperationLogInterceptor" level="DEBUG" additivity="false">
        <appender-ref ref="APP_FILE"/>
        <appender-ref ref="CONSOLE"/>
    </logger>

    <root level="INFO">
        <appender-ref ref="CONSOLE"/>
        <appender-ref ref="APP_FILE"/>
    </root>

</configuration>
```

## 3 完整业务示例（VPC / Subnet / RouteTable）

### 3.1 领域模型与 Diff 注解

支持 POJO（含继承字段）、JDK 17 `record`、`Map`、`Collection` 与数组；支持字段中文别名、排序、脱敏、日期格式化、忽略与集合主键匹配：

```java
public record Vpc(
        Long id,
        @DiffField(name = "VPC名称", order = 1) String name,
        @DiffField(name = "带宽(Mbps)", order = 2) BigDecimal bandwidth,
        @DiffField(name = "负责人手机", order = 3, mask = MaskType.PHONE) String ownerPhone,
        @DiffField(name = "访问密钥", mask = MaskType.PASSWORD) String accessKey,
        @DiffField(name = "到期日", dateFormat = "yyyy-MM-dd") LocalDate expireDate,
        @DiffIgnore String internalToken,
        RegionAddress address,
        @DiffField(name = "标签") List<String> tags,
        @DiffField(name = "子网") List<Subnet> subnets,
        String updatedAt,
        int version
) {}

public record Subnet(
        @DiffKey Long id,
        @DiffField(name = "子网名称") String name,
        @DiffField(name = "网段") String cidr
) {}
```

### 3.2 Controller 层（三种快照模式 + 异常场景）

```java
@RestController
@RequestMapping("/api/v1/vpcs")
public class VpcController {

    private final VpcRepository vpcRepository;
    private final SubnetService subnetService;

    // 1. CREATE：支持 #result.data.id 延迟解析 bizNo
    @PostMapping
    @OperationLog(
            bizCategory = BizCategory.CREATE,
            bizTarget = "VPC",
            bizNo = "#result.data.id",
            after = "#result.data"
    )
    public ApiResponse<Vpc> create(@RequestBody VpcRequest req) {
        return ApiResponse.ok(vpcRepository.save(toEntity(null, req)));
    }

    // 2. UPDATE（声明式 SpEL）：执行前调用 Bean 查询旧值，执行后直接取返回值 #result
    @PutMapping("/{id}")
    @OperationLog(
            bizCategory = BizCategory.UPDATE,
            bizTarget = "VPC",
            bizNo = "#id",
            before = "@vpcRepository.findById(#id)",
            after = "#result.data"
    )
    public ApiResponse<Vpc> updateBySpel(@PathVariable("id") Long id, @RequestBody VpcRequest req) {
        return ApiResponse.ok(vpcRepository.save(toEntity(id, req)));
    }

    // 3. UPDATE（上下文主动写入，零额外查库，最推荐）
    @PutMapping("/{id}/context")
    @OperationLog(bizCategory = BizCategory.UPDATE, bizTarget = "VPC", bizNo = "#id")
    public ApiResponse<Vpc> updateByContext(@PathVariable("id") Long id, @RequestBody VpcRequest req) {
        Vpc oldVpc = vpcRepository.findById(id);
        OperationLogDiffContext.putBefore(oldVpc);

        Vpc saved = vpcRepository.save(toEntity(id, req));
        OperationLogDiffContext.putAfter(saved);
        return ApiResponse.ok(saved);
    }

    // 4. 三层嵌套调用：VpcController.bindSubnets -> SubnetService.replaceSubnets -> RouteTableService.refreshRoutes
    @PostMapping("/{id}/subnets")
    @OperationLog(
            bizCategory = BizCategory.BIND,
            bizTarget = "VPC",
            bizNo = "#id",
            before = "@vpcRepository.findById(#id)",
            after = "#result.data"
    )
    public ApiResponse<Vpc> bindSubnets(@PathVariable("id") Long id, @RequestBody List<Subnet> subnets) {
        return ApiResponse.ok(subnetService.replaceSubnets(id, subnets));
    }

    // 5. DELETE：仅记录删除前快照
    @DeleteMapping("/{id}")
    @OperationLog(
            bizCategory = BizCategory.DELETE,
            bizTarget = "VPC",
            bizNo = "#id",
            before = "@vpcRepository.findById(#id)"
    )
    public ApiResponse<Void> delete(@PathVariable("id") Long id) {
        vpcRepository.deleteById(id);
        return ApiResponse.ok(null);
    }

    // 6. 异常场景：默认 diffOnFailure=false，不生成 Diff，result=false
    @PostMapping("/{id}/fail")
    @OperationLog(
            bizCategory = BizCategory.UPDATE,
            bizTarget = "VPC",
            bizNo = "#id",
            before = "@vpcRepository.findById(#id)",
            after = "#result.data"
    )
    public ApiResponse<Vpc> fail(@PathVariable("id") Long id) {
        throw new IllegalStateException("Simulated downstream network failure for VPC " + id);
    }
}
```

### 3.3 二层 / 三层嵌套 Service 示例

每层上下文严格隔离（`ThreadLocal` 链式栈，内层结束后立即出栈并恢复外层上下文）：

```java
@Service
public class SubnetService {

    private final VpcRepository vpcRepository;
    private final RouteTableService routeTableService;

    @OperationLog(bizCategory = BizCategory.UPDATE, bizTarget = "SUBNET", bizNo = "#vpcId")
    public Vpc replaceSubnets(Long vpcId, List<Subnet> newSubnets) {
        Vpc oldVpc = vpcRepository.findById(vpcId);
        OperationLogDiffContext.putBefore(oldVpc.subnets());
        Vpc saved = vpcRepository.save(/* updated vpc */);
        routeTableService.refreshRoutes(vpcId, newSubnets);
        OperationLogDiffContext.putAfter(saved.subnets());
        return saved;
    }
}

@Service
public class RouteTableService {

    @OperationLog(bizCategory = BizCategory.UPDATE, bizTarget = "ROUTE_TABLE", bizNo = "'rtb-' + #vpcId")
    public List<String> refreshRoutes(Long vpcId, List<Subnet> subnets) {
        List<String> previous = routesByVpc.getOrDefault(vpcId, List.of());
        List<String> updated = subnets.stream().map(s -> s.cidr() + " -> local").toList();
        OperationLogDiffContext.putDiff(new RouteSnapshot(previous), new RouteSnapshot(updated));
        routesByVpc.put(vpcId, updated);
        return updated;
    }

    public record RouteSnapshot(List<String> routes) {}
}
```

### 3.4 编程式风格

```java
SimpleOperationLogCallback<Vpc, RuntimeException> callback =
        SimpleOperationLogCallback.<Vpc, RuntimeException>builder()
                .bizCategory(BizCategory.UPDATE)
                .bizTarget("VPC")
                .bizNo(123L)
                .before(() -> vpcService.findById(123L))
                .after(result -> result)
                .action(() -> vpcService.update(req))
                .build();
operationLogTemplate.execute(callback);
```

## 4 真实运行日志样例

### 4.1 审计日志（`OPLOG_AUDIT`）

以下为真实 Tomcat 集成测试跑出的审计记录（含创建、SpEL 更新、上下文更新、**三层嵌套**、业务码判定失败、异常抛出、删除）：

```text
2026-12-21 14:55:12.665 [http-nio-auto-1-exec-1] [AUDIT] id=0788809d-7877-4342-bbf5-853861eeac07 tenant=cloud-vpc-demo operator=Alice(u-1001) op=FIND target=VPC bizNo=1 mapping=GET /api/v1/vpcs/{id} result=true cost=10ms diff=
2026-12-21 14:55:12.828 [http-nio-auto-1-exec-2] [AUDIT] id=aabac8a0-ca38-4358-91cd-7c3c65318990 tenant=cloud-vpc-demo operator=Alice(u-1001) op=CREATE target=VPC bizNo=2 mapping=POST /api/v1/vpcs result=true cost=4ms diff=VPC名称新增「vpc-staging-01」；带宽(Mbps)新增「200」；负责人手机新增「139****2222」；id新增「2」；访问密钥新增「***」；到期日新增「2028-06-30」；地域新增「cn-shanghai」；可用区新增「cn-shanghai-b」；标签新增「[staging]」；子网新增「[Subnet[id=201, name=sub-app, cidr=10.1.0.0/24]]」
2026-12-21 14:55:12.904 [http-nio-auto-1-exec-3] [AUDIT] id=dcfb15d2-f67a-487e-b85f-1bc966a0a32c tenant=cloud-vpc-demo operator=Bob(u-2002) op=UPDATE target=VPC bizNo=1 mapping=PUT /api/v1/vpcs/{id} result=true cost=31ms diff=VPC名称由「vpc-prod-01」修改为「vpc-prod-renamed」；负责人手机由「138****8000」修改为「137****8888」；访问密钥由「***」修改为「***」；到期日由「2027-01-01」修改为「2027-12-31」；可用区由「cn-beijing-a」修改为「cn-beijing-b」；标签新增「[vip]」；标签移除「[prod]」；网段由「10.0.1.0/24」修改为「10.0.10.0/24」；id移除「102」；子网名称移除「subnet-db」；网段移除「10.0.2.0/24」；id新增「103」；子网名称新增「subnet-cache」；网段新增「10.0.3.0/24」
2026-12-21 14:55:12.943 [http-nio-auto-1-exec-4] [AUDIT] id=4761969e-9e9d-4c4f-90ab-c7d5d45874e4 tenant=cloud-vpc-demo operator=Alice(u-1001) op=UPDATE target=VPC bizNo=1 mapping=PUT /api/v1/vpcs/{id}/context result=true cost=21ms diff=VPC名称由「vpc-prod-renamed」修改为「vpc-prod-ctx」；带宽(Mbps)由「100.00」修改为「150」
2026-12-21 14:55:13.022 [http-nio-auto-1-exec-5] [AUDIT] id=3d2eccb0-03ac-4142-9f75-8a5dacdbae87 tenant=cloud-vpc-demo operator=Alice(u-1001) op=UPDATE target=ROUTE_TABLE bizNo=rtb-1 mapping=null result=true cost=15ms diff=routes新增「[10.0.99.0/24 -> local]」；routes移除「[10.0.1.0/24 -> local, 10.0.2.0/24 -> local]」
2026-12-21 14:55:13.024 [http-nio-auto-1-exec-5] [AUDIT] id=9ade0183-78b5-4667-aba6-962843de9ca9 tenant=cloud-vpc-demo operator=Alice(u-1001) op=UPDATE target=SUBNET bizNo=1 mapping=null result=true cost=49ms diff=网段由「10.0.10.0/24」修改为「10.0.99.0/24」；id移除「103」；子网名称移除「subnet-cache」；网段移除「10.0.3.0/24」
2026-12-21 14:55:13.025 [http-nio-auto-1-exec-5] [AUDIT] id=d29d12d1-43d5-4b3f-bee1-e11a3e4a40c7 tenant=cloud-vpc-demo operator=Alice(u-1001) op=BIND target=VPC bizNo=1 mapping=POST /api/v1/vpcs/{id}/subnets result=true cost=51ms diff=网段由「10.0.10.0/24」修改为「10.0.99.0/24」；id移除「103」；子网名称移除「subnet-cache」；网段移除「10.0.3.0/24」
2026-12-21 14:55:13.050 [http-nio-auto-1-exec-7] [AUDIT] id=494eef8c-c754-4b31-ba9f-965050ce48da tenant=cloud-vpc-demo operator=Alice(u-1001) op=FIND target=VPC bizNo=999 mapping=GET /api/v1/vpcs/{id} result=false cost=10ms diff=
2026-12-21 14:55:13.082 [http-nio-auto-1-exec-6] [AUDIT] id=ec12ce6f-7ff0-49c8-b69e-f82f005e7f75 tenant=cloud-vpc-demo operator=Alice(u-1001) op=UPDATE target=VPC bizNo=1 mapping=POST /api/v1/vpcs/{id}/fail result=false cost=0ms diff=
2026-12-21 14:55:13.113 [http-nio-auto-1-exec-8] [AUDIT] id=ee3228a8-0f20-4dc7-b675-c79b53c834af tenant=cloud-vpc-demo operator=Alice(u-1001) op=DELETE target=VPC bizNo=2 mapping=DELETE /api/v1/vpcs/{id} result=true cost=15ms diff=VPC名称移除「vpc-staging-01」；带宽(Mbps)移除「200」；负责人手机移除「139****2222」；id移除「2」；访问密钥移除「***」；到期日移除「2028-06-30」；地域移除「cn-shanghai」；可用区移除「cn-shanghai-b」；标签移除「[staging]」；子网移除「[Subnet[id=201, name=sub-app, cidr=10.1.0.0/24]]」
```

### 4.2 拦截器 `DEBUG` 上下文父子链日志

开启 `OperationLogInterceptor` 的 `DEBUG` 日志后，可直观看到同一线程三层嵌套上下文的 `id` 与 `parent` 引用链（`2.0.0` 使用 `System.identityHashCode`，属性写入后 ID 保持恒定；请求完成后下一请求自动归零 `parent='0'`）：

```text
DEBUG OperationLogInterceptor - 0={======> OperationLogContextSupport[id='<id-vpc>', parent='0', context.operation_log_info='{bizCategory=BIND, bizTarget=VPC, bizNo=1, diffSpec=...}'] <======}=0
DEBUG OperationLogInterceptor - 0={======> OperationLogContextSupport[id='<id-subnet>', parent='<id-vpc>', context.operation_log_info='{bizCategory=UPDATE, bizTarget=SUBNET, bizNo=1, diffSpec=...}'] <======}=0
DEBUG OperationLogInterceptor - 0={======> OperationLogContextSupport[id='<id-rtb>', parent='<id-subnet>', context.operation_log_info='{bizCategory=UPDATE, bizTarget=ROUTE_TABLE, bizNo=rtb-1, diffSpec=...}'] <======}=0
```

> 耗时字段 `targetExecutionTime` 基于 Spring `StopWatch.getTotalTimeMillis()` 向下取整为整数毫秒；纯内存极速操作（`< 1ms`，如直接抛出异常）会显示为 `0ms`。

## 5 Diff 能力与配置项

默认内置零依赖 `DefaultDiffEngine`，支持：
- `NESTED_PATH`（默认，输出如 `address.city`）与 `TOP_LEVEL` 两种模式；
- 集合元素 `@DiffKey` 主键匹配（如 `subnets[id=101].cidr`）及基础类型集合差集；
- `BigDecimal` 数值相等（`10.0` == `10.00`）、`null` 与空串/空集合等价；
- 循环引用环检测、`before == after` 同引用告警、长字符串与大集合截断；
- 字段级注解：`@DiffField(name, order, ignore, mask, dateFormat)`、`@DiffIgnore`、`@DiffKey`；
- 可扩展 SPI：`DiffEngine` 与 `DiffFormatter`（默认 `DefaultTextDiffFormatter` 生成可读文本 `contentDiffText`）。

```yaml
spring:
  oplog:
    enabled: true
    tenant: cloud-vpc-demo
    advisor:
      order: 2147483647
    diff:
      enabled: true
      mode: NESTED_PATH           # NESTED_PATH | TOP_LEVEL
      treat-null-as-empty: true
      diff-on-failure: false
      ignore-fields:
        - updateTime
        - gmtModified
      max-depth: 5
      max-string-length: 512
      max-collection-size: 50
```

## 6 版本演进要点

### 3.0.0（严格 DAG 架构 & 全链路 SPI）

- **破坏性包路径迁移（实现零循环依赖严格 DAG）**：
  - `io.github.dk900912.oplog.support.diff.*` → `io.github.dk900912.oplog.diff.*`
  - `io.github.dk900912.oplog.annotation.{DiffField, DiffIgnore, DiffKey}` → `io.github.dk900912.oplog.diff.{DiffField, DiffIgnore, DiffKey}`
  - `oplog.diff` 包现已**零 Spring 依赖、零内部反向依赖**，DFS 全量检测 `oplog-core` 全部 12 个核心包 **0 个环**；
- **可扩展脱敏 `ValueMasker` / `MaskerRegistry`**：
  - `MaskType` 实现 `ValueMasker` 函数式接口；
  - 新增线程安全 `MaskerRegistry`（支持 `@Bean` 自动装配与按名覆盖）；
  - `@DiffField` 新增 `maskName()`（非空优先于 `mask()`，未知名称打 WARN 回退）；
  - 自定义 `ValueMasker` 抛异常时 **fail-closed** 兜底为 `"***"`，既不泄露明文也不丢失同对象其他字段 Diff；
- **可扩展操作分类 `bizCategoryCode`**：
  - `BizCategory` 新增 `CUSTOM`；`@OperationLog.bizCategory()` 默认 `CUSTOM` 并新增 `bizCategoryCode`（如 `"APPROVE"`、`"DEPLOY"`）；
  - `LogRecord` 新增 `operationCategoryCode` 与 `effectiveCategoryCode()`（自动 `trim()`）；编程式 `SimpleOperationLogCallback.Builder` 同步支持 `bizCategoryCode(...)`；
- **隔离 Web 耦合 `EndpointResolver` SPI**：
  - 新增 `EndpointResolver`（`RequestMappingParser` 实现之）并支持 `@ConditionalOnMissingBean` 自动装配；`OperationLogTemplate.setRequestMappingParser(...)` 已标记 `@Deprecated(since = "3.0.0")`；
- **国际化 Diff 文本格式化**：`DefaultTextDiffFormatter` 新增 `english()`、`Locale` 与自定义分隔符构造；
- 全量测试增至 **96/96**（Spring Boot `3.5.16` 与 `4.0.11` 双矩阵均通过）。

### 2.1.0（扩展性增强 & 包解环）

- **新增 `LogRecordCustomizer` SPI**（支持 `@Order` 自动装配与异常隔离）：可在 `persist(...)` 前统一注入 `traceId`、`operatorIp` 或自定义 `extensions` 字段；
- **完善 `LogRecord` 与 `Operator` 模型**：
  - `LogRecord` 新增 `errorMessage`（异常时自动填充异常消息，空消息回退异常类简名）与 `extensions`（`Map<String, Object>`，含 `putExtension` / null-safe `setExtensions` / Builder 方法），修正类 JavaDoc 为可变 Fluent DTO 说明；
  - `Operator` 新增可选 `ip` 字段（三参构造器与 `withIp`），自动同步填充 `LogRecord.operatorIp`；
- **新增 `OperationLogCallbackHandler` SPI**：消除 `OperationLogTemplate` 内部 `instanceof` 硬编码分派，支持自定义 `OperationLogCallback` 并按 `@Order` 自动装配（自定义 handler 优先于内置默认实现）；
- **开放核心 Bean 覆盖与解析器/策略装配**：
  - `OperationLogConfiguration` 为 `OperationLogTemplate` 与 `OperationLogPointcutAdvisor` 补充 `@ConditionalOnMissingBean`；
  - `OperationLogTemplate` 新增 `setContextStrategy`（可通过 Spring Bean 注入自定义 `OperationLogContextStrategy`）及 `setSpelParser` / `setRequestMappingParser` / `setMetadataParser`；
- **包解环**：消除 `context <-> support` 与 `model <-> support` 两条双向包循环依赖（移除 `MethodInvocationResult(OperationLogCallback, ...)` 构造器与无关 import）；
- 全量测试增至 **80/80**（Spring Boot `3.5.16` 与 `4.0.11` 双矩阵均通过）。

### 2.0.0 升级要点

- 移除 `@DiffSelector`、`DiffSelectorMethod`、`DiffSelectorRegistry`、`DiffSelectorSupport` 及 `de.danielbechler:java-object-diff` 依赖；
- `LogRecord.contentDiff` 升级为强类型 `List<FieldDiff>`，并新增 `contentDiffText`；
- 移除 `@ConditionalOnWebApplication(SERVLET)` 限制，支持非 Web / MQ / 定时任务及 WebFlux **同步**端点；
- 语义化命名精简：
  - `OperationLogAnnotationAttributeMapParser` → `OperationLogMetadataParser`
  - `BizAttributeBasedSpExprParser` → `OperationLogSpelParser`
  - `ParsableBizInfo` → `SpelEvaluationTarget`
  - `Default*ServiceImpl` → `Default*Service`
  - `OperationLogContextImplStrategy` / `ThreadLocalOperationLogContextImplStrategy` → `OperationLogContextStrategy` / `ThreadLocalOperationLogContextStrategy`
  - `LogRecordPersistenceService.doLogRecordPersistence` → `persist`
  - `OperationResultAnalyzerService.analyzeOperationResult` → `isSuccess`
- `OperationLogContextSupport.toString()` 改用 `System.identityHashCode` 输出恒定的父子链 ID；
- 支持通过 `-Dspring.oplog.context.strategy=...` 自定义 `OperationLogContextStrategy`（默认 `ThreadLocal`，顶层清理时调用 `remove()`）。
