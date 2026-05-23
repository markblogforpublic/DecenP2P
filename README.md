# DecenP2P-LAN V2.0

去中心化局域网 P2P 文件传输系统 — Android 端

[![License](https://img.shields.io/badge/License-Apache%202.0-blue.svg)](https://www.apache.org/licenses/LICENSE-2.0)
[![Developer](https://img.shields.io/badge/Developer-Mark-orange)](https://markblogforpublic.github.io)
[![Min SDK](https://img.shields.io/badge/Min%20SDK-29%20(Android%2010)-green)]()
[![Version](https://img.shields.io/badge/Version-2.0-blue)]()

---

## 项目动机

在局域网内传输文件，常见方案要么依赖中心服务器，要么配置复杂。DecenP2P-LAN 旨在提供**零配置、去中心化、即开即用**的局域网文件传输体验：

- 无需注册账号、无需连接互联网
- 无需手动输入 IP 地址，自动发现局域网内设备
- 支持多文件/文件夹批量传输
- 断点续传，传输中断后可从断点恢复

## P2P 特点

- **去中心化**：无中心服务器，设备之间直连传输，数据不经过第三方
- **自动发现**：UDP 广播自动扫描局域网在线设备，实时刷新
- **断点续传**：传输中断自动保存位图，下次连接从断点继续
- **持久连接**：多文件传输复用同一条 TCP 连接，握手一次批量发送
- **配对鉴权**：可选配对码机制，挑战-响应模式验证，防陌生设备接入
- **文件过滤**：支持按扩展名黑名单过滤，拒绝接收指定类型文件
- **零配置**：安装即用，无需任何网络配置

## 未来目标

1. **加密传输** — 端到端 ECDH+AES-GCM 文件加密，防止局域网嗅探窃听
2. **跨平台** — iOS / macOS / Linux 端支持
3. **传输优化** — 多线程并行传输、UDP 可靠传输协议
4. **群组传输** — 一键发送到多个设备
5. **文件预览** — 接收前预览文件内容

---

## 目录

- [项目结构](#项目结构)
- [技术栈](#技术栈)
- [功能特性](#功能特性)
- [加密等级](#加密等级)
- [协议说明](#协议说明)
- [配对码流程](#配对码流程)
- [文件类型过滤](#文件类型过滤)
- [主题切换](#主题切换)
- [构建运行](#构建运行)
- [测试工具](#测试工具)
- [项目架构](#项目架构)

---

## 项目结构

```
com.decenp2p/
├── MainActivity.kt              # 入口 Activity, 权限请求
├── DecenP2PApp.kt               # Application, 启动 TransferServer
├── config/
│   └── AppConfig.kt             # DataStore 配置持久化
├── crypto/
│   └── CryptoEngine.kt          # L1-L4 加密引擎 (AES-GCM, ECDH, TLS)
├── network/
│   ├── DiscoveryService.kt      # UDP 广播设备发现
│   ├── TransferClient.kt        # TCP 文件发送 (批量+断点续传)
│   ├── TransferServer.kt        # TCP 文件接收 (前台 Service)
│   └── TransferState.kt         # Server↔UI 状态通道
├── storage/
│   └── StorageManager.kt        # 分片存储/位图/断点续传
├── ui/
│   ├── navigation/
│   │   └── AppNavigation.kt     # 三 Tab 导航 (发送/接收/设置)
│   ├── send/
│   │   ├── SendScreen.kt        # 发送页 UI
│   │   └── SendViewModel.kt     # 发送逻辑
│   ├── recv/
│   │   ├── RecvScreen.kt        # 接收页 UI
│   │   └── RecvViewModel.kt     # 接收逻辑
│   ├── settings/
│   │   ├── SettingsScreen.kt    # 设置页 UI
│   │   └── SettingsViewModel.kt # 设置逻辑
│   └── theme/
│       ├── Color.kt             # MD3 配色
│       ├── Theme.kt             # 暗色主题
│       └── Type.kt              # 字体排版
└── util/
    └── Logger.kt                # 全局日志单例
```

---

## 技术栈

| 层面 | 技术 |
|------|------|
| 语言 | Kotlin |
| UI | Jetpack Compose + Material Design 3 |
| 架构 | MVVM (ViewModel + StateFlow) |
| 网络 | TCP 自定义二进制协议 + UDP 广播发现 |
| 加密 | ECDH (secp256r1) + AES-256-GCM / TLS 1.3 |
| 存储 | DataStore (配置) / Room (可选) / File I/O |
| 并发 | Kotlin Coroutines + Flow |
| 最低 SDK | Android 10 (API 29) |
| 编译 SDK | 36 |

---

## 功能特性

### 发送页
- 文件选择 / 文件夹选择 / 相册选择 / 剪贴板发送
- UDP 自动发现局域网设备
- 多文件批量发送（同一条 TCP 持久连接）
- 配对码输入弹窗
- 传输队列实时进度 + 错误提示

### 接收页
- 自定义保存路径
- 传输状态实时显示
- 已完成文件列表，点击打开
- 文件类型过滤（黑名单）
- 接收确认弹窗
- 错误提示 AlertDialog

### 设置页
- 设备名称 / UDP 端口 / TCP 端口
- 搜索超时
- 加密等级 (L1/L2)
- 网卡黑名单
- 文件类型过滤
- 配对码开关 + 自定义配对码

---

## 加密等级

| 等级 | 名称 | 实现 |
|------|------|------|
| L1 | 不加密 | 纯明文 TCP |
| L2 | 防篡改 | 每分块 SHA-256 校验 |

> 配对码验证使用 ECDH (secp256r1) + AES-256-GCM 加密通道，确保配对码不在网络中明文传输。

---

## 协议说明

### 发现协议 (UDP 47777)
```
DP2P|{device_id}|{device_name}|{tcp_port}|{paired_flag}
```
每 3 秒广播，15 秒超时清除离线设备。

### 传输协议 (TCP 48888)
```
+----------------+----------+-------------------+---------------------------+
|   Magic (4B)   | Type (1B)| Length (4B, BE)   | Payload (JSON UTF-8)      |
+----------------+----------+-------------------+---------------------------+
```
- Magic: `DP2P`
- Type: 1=HANDSHAKE, 2=FILE_META, 3=CHUNK_DATA, 4=CHUNK_ACK, 5=COMPLETE, 6=ERROR, 7=DH_PUBKEY

### 分块与断点续传
- 分块大小自适应：<10MB→1MB, 10-100MB→4MB, 100MB-1GB→8MB, >1GB→16MB
- 位图标记已完成分块，支持断电续传

---

## 配对码流程

```
发送端                         接收端
  ├─ 点击设备
  ├─ 弹出配对码输入框
  ├─ 输入配对码
  ├─ TCP 连接 ──→
  │               ├─ 收到 HANDSHAKE
  │               ├─ 读取 DataStore 配对码
  │               ├─ 生成随机挑战码
  │               ←── verify_pairing + challenge
  ├─ SHA256(passwd + challenge)
  ├─ 发送 hash ──→
  │               ├─ 比对 hash
  │               ├─ 匹配 → ok
  │               ←── 不匹配 → pairing_failed
  └─ 开始传输
```

---

## 文件类型过滤

在设置页勾选禁止传输的文件类型（如 `.exe`、`.apk`），接收端 `TransferServer` 在收到 `FILE_META` 时检查扩展名：
- 命中黑名单 → 回 `MSG_ERROR ("blocked: .xxx is in blacklist")`，断开连接
- 接收页顶部显示 `⚠ 文件类型过滤已开启 已禁止: .exe, .apk`

---

## 构建运行

### 环境要求
- Android Studio Hedgehog (2023.1.1) 或更高
- JDK 17
- Android SDK Platform 36

### 编译
```bash
cd android
./gradlew assembleDebug
```

### 安装
```bash
adb install app/build/outputs/apk/debug/app-debug.apk
```

---

## 测试工具

项目根目录提供两个 Python 测试脚本：

### 测试接收端
```bash
pip install cryptography         # L3 需要
python test_receiver.py          # 启动 Win 接收端
python test_receiver.py --passwd 1234  # 带配对码
```

### 测试发送端
```bash
python test_sender.py scan       # 扫描局域网安卓设备
python test_sender.py send hello.txt   # 发送文件
python test_sender.py send hello.txt --passwd 1234  # 带配对码
```

---

## 项目架构

```
┌─────────────────────────────────────────────────────┐
│                    MainActivity                      │
│  ┌─────────┐  ┌──────────┐  ┌──────────────────┐   │
│  │  Send   │  │   Recv   │  │    Settings      │   │
│  │ Screen  │  │  Screen  │  │     Screen       │   │
│  │  VM     │  │   VM     │  │      VM          │   │
│  └────┬────┘  └────┬─────┘  └────────┬─────────┘   │
│       │            │                 │              │
│  ┌────┴────────────┴─────────────────┴──────────┐  │
│  │              TransferState (单例)              │  │
│  └──────────────┬───────────────────────────────┘  │
│                 │                                    │
│  ┌──────────────┴───────────────────────────────┐  │
│  │            TransferServer (前台 Service)       │  │
│  │            DiscoveryService (UDP)              │  │
│  │            TransferClient (TCP)                │  │
│  │            CryptoEngine / StorageManager       │  │
│  └──────────────────────────────────────────────┘  │
│                 │                                    │
│  ┌──────────────┴───────────────────────────────┐  │
│  │        AppConfig (DataStore) / Logger          │  │
│  └──────────────────────────────────────────────┘  │
└─────────────────────────────────────────────────────┘
```

## 开源协议

Apache 2.0 — 详见 [LICENSE](https://www.apache.org/licenses/LICENSE-2.0)

## 开发者

Mark — [https://markblogforpublic.github.io](https://markblogforpublic.github.io)

## 免责声明

本软件仅作为局域网点对点数据传输工具，不对传输内容的合法性、合规性进行任何主动审查。因用户传输违规、违法、侵权内容引发的一切法律责任，由用户自行承担。
