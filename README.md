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

## 介绍视频

<video src="https://github.com/dk900912/oplog-spring-boot/raw/main/video/oplog-spring-boot-3.0.0.mp4" controls width="100%"></video>

[▶ 点击播放 / 下载 oplog-spring-boot 3.0.0 介绍视频](video/oplog-spring-boot-3.0.0.mp4)
