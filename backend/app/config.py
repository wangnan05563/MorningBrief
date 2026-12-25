"""应用配置管理（V1.2：SQLite + TTLCache 替代 MySQL + Redis）。

使用 pydantic-settings 从环境变量加载配置，统一入口避免散落的 os.getenv 调用。
按职责分组，便于维护时定位配置项。
"""
import socket
import sys
from functools import lru_cache
from pathlib import Path
from typing import Optional

from pydantic_settings import BaseSettings, SettingsConfigDict


def _resolve_env_file() -> str:
    """运行时解析 .env 路径，兼容开发态与打包态。

    旧逻辑用 Path(__file__).resolve().parent.parent / ".env" 拼绝对路径。
    打包（PyInstaller）后 __file__ 指向 _MEIPASS 临时解压目录，
    该目录不存在 .env，导致打包态下所有配置项（含 WX_APPID/WX_SECRET）
    全部走默认值空字符串，表现为小程序微信登录报 "appid missing"。

    修复：打包态改为读 exe 同级目录的 .env（dist/MorningBrief/.env 或安装目录），
    与 app/paths.py 的 resolve_env_path() 语义一致；开发态仍读 backend/.env。
    """
    if getattr(sys, "frozen", False):
        return str(Path(sys.executable).parent / ".env")
    return str(Path(__file__).resolve().parent.parent / ".env")


def detect_lan_ip() -> str:
    """通过 UDP socket 探测本机局域网 IP（不实际发送数据包）。

    原理：UDP connect 不发起握手，仅更新 socket 的本地路由表，
    从而拿到出口网卡的 IP。比 gethostbyname(gethostname()) 更可靠，
    后者在 Windows 上常返回 127.0.0.1 或虚拟网卡 IP。

    失败时回退到 127.0.0.1，保证开发工具内可用。
    """
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        try:
            # 8.8.8.8 是 Google DNS，仅用于路由查询，不会真正发包
            s.connect(("8.8.8.8", 80))
            ip = s.getsockname()[0]
        finally:
            s.close()
        # 排除回环地址，没有有效局域网 IP 时回退
        if ip and not ip.startswith("127."):
            return ip
    except OSError:
        # 无网络环境（离线开发）会抛 OSError，忽略并回退
        pass
    return "127.0.0.1"


def get_all_lan_ips() -> list[str]:  # NOSONAR
    """获取本机所有 IPv4 地址（排除回环、Tailscale、APIPA）。

    用于真机调试模式：后端通过 /api/health 暴露所有局域网 IP，
    小程序从 Tailscale 引导地址拉取后加入候选，实现自动发现。

    排除规则：
    - 127.x.x.x：回环地址
    - 100.64-127.x.x.x：Tailscale CGNAT 段，真机通常不可达
    - 169.254.x.x：APIPA 自动配置地址（无 DHCP 时分配）
    """
    ips: set[str] = set()
    # 方式 1：getaddrinfo 获取 hostname 绑定的所有 IP
    # Windows 上通常能返回所有网卡的 IP
    try:
        for info in socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET):
            ip = info[4][0]
            if ip and not ip.startswith("127."):
                ips.add(ip)
    except OSError:
        pass
    # 方式 2：UDP connect 获取默认路由出口 IP（补充方式 1 可能遗漏的网卡）
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        try:
            s.connect(("8.8.8.8", 80))
            ip = s.getsockname()[0]
            if ip and not ip.startswith("127."):
                ips.add(ip)
        finally:
            s.close()
    except OSError:
        pass

    def _is_lan_ip(ip: str) -> bool:
        """过滤回环、Tailscale CGNAT、APIPA 地址。"""
        if ip.startswith("127."):
            return False
        if ip.startswith("169.254."):
            return False
        # Tailscale CGNAT 段：100.64.0.0 - 100.127.255.255
        if ip.startswith("100."):
            parts = ip.split(".")
            if len(parts) == 4:
                try:
                    second = int(parts[1])
                    if 64 <= second <= 127:
                        return False
                except ValueError:
                    pass
        return True

    return [ip for ip in ips if _is_lan_ip(ip)]


class Settings(BaseSettings):
    """全局配置，字段与 backend/.env.example 一一对应。"""

    model_config = SettingsConfigDict(
        # .env 路径运行时解析：开发态读 backend/.env，打包态读 exe 同级 .env。
        # 避免依赖 CWD，且修复打包态下 __file__ 指向 _MEIPASS 临时目录导致
        # .env 加载不到、WX_APPID 等配置落空的问题（见 _resolve_env_file）。
        env_file=_resolve_env_file(),
        env_file_encoding="utf-8",
        case_sensitive=False,
        extra="ignore",
    )

    # ---- 应用配置 ----
    APP_ENV: str = "production"
    APP_DEBUG: bool = False
    APP_HOST: str = "127.0.0.1"          # V1.2：单机部署仅监听本地
    APP_PORT: int = 8000
    APP_TIMEZONE: str = "Asia/Shanghai"
    # 初始 admin 口令：仅「库里还没有 admin」时生效（首次启动 / 删库后重启），
    # 留空沿用 admin123；口令不写日志，改它不会影响已存在的账号
    ADMIN_INITIAL_PASSWORD: str = ""
    # 音频/封面等静态资源的对外访问基础 URL
    # 留空时回退到 http://localhost:8000（仅开发工具可用）
    # 真机测试需设为电脑局域网 IP，如 http://10.232.253.113:8000
    AUDIO_BASE_URL: str = ""
    # 项目仓库地址（用于检查更新），留空时不检查更新
    REPO_URL: str = ""

    # ---- SQLite 数据库（V1.2 替代 MySQL） ----
    # 路径策略：开发态用相对路径 ./data/news.db；
    #   打包后由 app/paths.py.resolve_db_path() 解析为 exe 同级 ./data/news.db
    SQLITE_DB_PATH: str = "./data/news.db"
    SQLITE_JOURNAL_MODE: str = "WAL"     # WAL 模式：读不阻塞写
    # 写冲突时自动等待时间（毫秒）。
    # P1 安全网：P0-1 已用全局写锁把应用层提交串行化，正常不会出现并发写竞争；
    # 此处保留合理余量，兜底极端场景（如启动迁移/后台落库与请求写短暂重叠）下的 BUSY 等待，
    # 避免瞬时 BUSY 直接报错。过长会掩盖真实死锁，10s 是安全上限。
    SQLITE_BUSY_TIMEOUT_MS: int = 10000  # 写冲突时自动等待 10 秒（原 5000）
    SQLITE_SYNCHRONOUS: str = "NORMAL"   # NORMAL：性能与持久性平衡（WAL 下安全）

    # ---- SQLite 连接池（T01662：消除每请求 ≈41ms 的 NullPool 建连开销） ----
    # SQLite 文件库默认 NullPool：每请求 checkout 新建连接 + 4 条 PRAGMA、checkin 即关闭，
    # 实测（_validate/t01617_conn_cost.py）该建立成本 ≈40.84ms/请求，是已定位的最大单项固定开销。
    # 改用有界复用池（AsyncAdaptedQueuePool）后，连接（含 PRAGMA 初始化）在池内复用。
    # SQLITE_POOL_ENABLED=False 可一键回退 NullPool（旧行为），用于 A/B 对比与故障回退。
    # 勿用 StaticPool：单连接共享会把并发读串行化，抵消 WAL 多连接并发读的收益。
    SQLITE_POOL_ENABLED: bool = True
    # ⚠ 上限必须 ≥ 「同时持有连接的请求数」峰值：写端点在等待全局写锁期间仍持有
    # 请求 session 的连接（如先 get_user_openid 再进锁），NullPool 时代是无上限连接，
    # 若池过小会在高并发写时打满 → "QueuePool limit reached, connection timed out" 500。
    # 实测教训（quick 门禁 S2_write_50，50 并发写）：5+5 直接打爆（错误率 49%），
    # 20+100（总 120）与 NullPool 行为等价且常驻 20 条热连接吃满复用收益。
    # 结构性收口（把等锁移到首次 DB 访问前、让池可缩回 5+5）归 T01659 处理。
    SQLITE_POOL_SIZE: int = 20       # 常驻热连接（复用收益来源）
    SQLITE_MAX_OVERFLOW: int = 100   # 突发上限（对齐 NullPool 时代的高并发行为）
    # 写路径不变：全局写锁（app/core/write_gate.py 的 asyncio.Lock）仍串行化提交，
    # 池化只改变「连接的复用方式」，不放宽单写者上限，也不引入多连接并发写。

    # ---- 水平扩展（只读场景） ----
    # uvicorn worker 数。默认 1：单进程事件循环 + 进程内写锁 + 进程内 TTLCache，
    # 三者强耦合，workers>1 会破坏"全局写锁串行化"与"缓存一致性"（各 worker 独立缓存/锁），
    # 且 APScheduler / 隧道线程会在每个进程各跑一份（重复调度、重复外发通知）。
    # 因此 workers>1 仅在【纯读 / 几乎无写】或已切换到 MySQL+Redis 共享态（见架构决策）时安全。
    # T01659 起该值真正生效（此前 launcher.py 硬编码 workers=1，此配置是死值）；
    # workers>1 时的重复副作用由下面的 APP_ROLE 收敛（launcher 自动编排 1 sched + N api），
    # 但「进程内写锁/缓存只在本进程生效」这一残留限制无法靠角色拆分消除，只能靠共享态解决。
    UVICORN_WORKERS: int = 1

    # ---- 进程角色（路线 A，T01660）----
    # all（默认）：单进程承担全部职责 —— 与角色拆分前的行为完全一致。
    # sched：只承担「整个应用只需跑一次」的职责：建表/迁移/seed、APScheduler、
    #        启动补跑清理、隧道 auto_start 及其启动通知。
    # api ：只提供 HTTP 服务，不碰 DDL、不起调度器、不开隧道。
    #       前提是靠 sched 进程先完成建表/迁移（launcher 已做就绪等待）；
    #       手工以 api 角色启动单个进程时，必须自行保证 sched 先起，否则表不存在。
    # ⚠ play_write_buffer 与 EventBus 是进程内 asyncio 状态（内存 list / asyncio.Queue），
    # 缓冲的事件与队列都由本进程自己产生，所以所有角色都必须各自保留消费者；
    # 若 api 进程不启动它们，本进程缓冲的进度写与发布的事件将无人消费（丢失或无限延迟）。
    APP_ROLE: str = "all"

    # ---- 运营收件箱保留窗口（T03329） ----
    # 例行清理由 sched/all 进程的每日任务执行；系统清理页的 old_inbox 目标
    # 使用同一张表与同一时间字段，手动清理只是兜底入口。
    ADMIN_INBOX_KEEP_DAYS: int = 90

    # ---- 缓存（V1.2 替代 Redis，进程内 TTLCache 无需外部配置） ----
    CACHE_DEFAULT_TTL_SEC: int = 300     # 默认 TTL 5 分钟
    CACHE_MAXSIZE: int = 10000           # 单桶最大条目数

    # ---- JWT ----
    JWT_SECRET: str = "change-me-in-production"
    JWT_ALGORITHM: str = "HS256"
    JWT_EXPIRE_DAYS: int = 7          # C 端 token 有效期
    JWT_ADMIN_EXPIRE_HOURS: int = 2   # B 端 token 有效期
    # V1.2：C 端黑名单通过 COS 对象共享（SCF 读取），B 端黑名单写本地 SQLite
    JWT_BLACKLIST_COS_PREFIX: str = "jwt_blacklist/"
    JWT_BLACKLIST_CACHE_TTL_SEC: int = 300

    # ---- 微信小程序 ----
    WX_APPID: str = ""
    WX_SECRET: str = ""
    # 微信公众平台 API（jscode2session / cgi-bin/token / msg_sec_check）
    # 仅在微信变更域名时才需修改，默认值对齐官方文档
    WX_API_BASE: str = "https://api.weixin.qq.com"

    # ---- 通义千问 LLM API ----
    LLM_API_KEY: str = ""
    LLM_BASE_URL: str = "https://dashscope.aliyuncs.com/compatible-mode/v1"
    LLM_MODEL: str = "qwen-max"
    LLM_TIMEOUT_SEC: int = 30
    LLM_RETRY_ATTEMPTS: int = 3
    # 知识库问答（POST /ai/chat）专用超时（FR-UX-701 / T02515）。
    # 为什么不复用 LLM_TIMEOUT_SEC：那个值服务改写/合成等批量任务，30s 到点就按失败重试；
    # 问答是「人坐在屏幕前等」的同步请求，ACC-UX-701 要求长回答（>60s）不被中断。
    # 匹配口径（与 apps/admin-web/src/api/aiChat.js 的 AI_CHAT_TIMEOUT_MS=130s 成对）：
    # 后端必须**先到点**（120 < 130），这样前端拿到的是可读的「超时可重试」业务错误，
    # 而不是 axios 的 "timeout of 130000ms exceeded"；反过来前端先到点，服务端还在跑、
    # 用量照样计费，用户看到的却是一个没有重试入口的网络错误。
    # 可经 ai_config 键 llm_chat_timeout_sec 在管理端热调（改这里要同步改单测断言）。
    # 问答路径的重试次数固定为 0（见 ai_config_service.chat_with_model 的注释）：
    # openai SDK 默认 max_retries=2，120s × 3 次会跑到 360s，直接击穿前端 130s 契约。
    LLM_CHAT_TIMEOUT_SEC: int = 120
    # 问答超时的可配区间（INT-UX-05 / T02528）。上限原先只存在于管理端输入框
    # （AIConfig.vue 的 :max="125"），接口层照单全收：直接 PUT 600 会热更进 Settings，
    # 于是「后端先到点、返回可重试提示」这条契约反转为「浏览器 130s 先到点」，
    # 用户又看到没有重试入口的网络错误。区间由后端强制执行，页面只管显示。
    # 上限 125 = 前端 130s 兜底再留 5s 回传余量；网关侧已实测不是约束：Tailscale Funnel
    # 对「origin 300s 不返回任何字节」的 GET 与 200s 的 POST 都原样透传到 200
    # （实测记录见 docs/requirements/admin/需求规格说明书-UX优化-v1.0.md §9 DEC-UX-003）。
    # 下限 30：再小就让 ACC-UX-701「长回答（>60s）不中断」当场不成立。
    LLM_CHAT_TIMEOUT_MIN_SEC: int = 30
    LLM_CHAT_TIMEOUT_MAX_SEC: int = 125
    # 单期节目最大段数上限（T00584 得到式听书）：默认 10 段 ≈ 10-18 分钟；
    # 「一本书一条完整音频」需要 15-20 段（20-30 分钟），可经 ai_config 键
    # llm_max_script_segments 运行时调整（上限同时受素材数与目标时长约束）
    LLM_MAX_SCRIPT_SEGMENTS: int = 10

    # ---- LLM 语义级质量审核（T01712 P1：只告警不回退，tts 照常） ----
    # 关闭后步骤直接跳过（返回 skipped），适合 LLM 预算紧张时省调用
    QUALITY_CHECK_ENABLED: bool = True
    # 单条素材原文注入 prompt 的截断长度：锚点只需支撑事实核对（人名/书名/年份），
    # 全文注入会撑爆上下文且稀释审核注意力
    QUALITY_CHECK_ANCHOR_MAX_CHARS: int = 4000
    # >= 该级别的 issue 触发 workflow.quality_check.issues 实时告警事件；
    # 全量 issue 无论级别都落库 script.quality_report（P1 不做按级别回退）
    QUALITY_CHECK_ALERT_SEVERITY: str = "medium"
    # 阻断阈值：>= 该级别的 issue 使 quality_check 步骤直接失败（阻止带病稿件进入 TTS）
    # 默认关闭：LLM 语义审核对口语化改写/日期星期等偶发误报较多，默认只告警不阻断；
    # 运营确认审核稳定后可打开（或按需选择只阻断 high），内容安全由本地敏感词兜底保障
    QUALITY_CHECK_BLOCK_ENABLED: bool = False
    QUALITY_CHECK_BLOCK_SEVERITY: str = "high"

    # ---- 每日工作流失败聚合告警 ----
    # 每日工作流触发后汇总当日失败工作流（失败数/频道/环节/首行错误），
    # 经 NotifierHub 与 admin 收件箱触达；无失败时静默不打扰
    DAILY_FAILURE_ALERT_ENABLED: bool = True
    DAILY_FAILURE_ALERT_HOUR: int = 6
    DAILY_FAILURE_ALERT_MINUTE: int = 20

    # ---- 阿里云 TTS API ----
    ALIYUN_TTS_API_KEY: str = ""
    ALIYUN_TTS_APPKEY: str = ""
    ALIYUN_TTS_VOICE: str = "xiaoyun"
    ALIYUN_TTS_SAMPLE_RATE: int = 44100
    ALIYUN_TTS_FORMAT: str = "mp3"
    ALIYUN_TTS_TIMEOUT_SEC: int = 60
    # 阿里云 NLS 网关地址（异步长文本 TTS 入口）
    # 仅在阿里云变更域名/区域时才需修改，默认值对齐 NLS 官方文档
    ALIYUN_TTS_ENDPOINT: str = "https://nls-gateway.cn-shanghai.aliyuncs.com/rest/v1/tts/async"
    # 音量/语速/基频调节（NLS tts_request 参数）
    # volume: [0, 100]，默认 50；speech_rate/pitch_rate: [-500, 500]，默认 0
    ALIYUN_TTS_VOLUME: int = 50
    ALIYUN_TTS_SPEECH_RATE: int = 0
    ALIYUN_TTS_PITCH_RATE: int = 0
    TTS_RETRY_ATTEMPTS: int = 3

    # ---- TTS Provider 选择（前端可在 ai_config 表覆盖） ----
    # 可选值：aliyun / edge / tencent / kokoro / piper
    # - edge：微软免费方案，无需 API Key（云端，需联网）
    # - kokoro：Apache 2.0 本地离线神经网络 TTS，免费高质量，需 pip install kokoro misaki[zh]
    # - piper：MIT 本地离线轻量 TTS，免费，需 pip install piper-tts + 下载语音模型
    TTS_PROVIDER: str = "aliyun"

    # ---- Edge-TTS（微软免费方案，无需 API Key） ----
    EDGE_TTS_VOICE: str = "zh-CN-XiaoxiaoNeural"
    EDGE_TTS_RATE: str = ""         # 语速调节，如 "+10%" / "-10%"
    EDGE_TTS_VOLUME: str = ""       # 音量调节，如 "+20%" / "-10%"
    EDGE_TTS_PITCH: str = ""        # 基频调节，如 "+5Hz" / "-3Hz"

    # ---- 腾讯云 TTS（基础语音合成 TextToVoice） ----
    # 凭证 fallback 到 COS_SECRET_ID/SECRET_KEY（项目已用 COS 可复用）
    TENCENT_TTS_SECRET_ID: str = ""
    TENCENT_TTS_SECRET_KEY: str = ""
    TENCENT_TTS_REGION: str = "ap-guangzhou"
    TENCENT_TTS_VOICE_TYPE: int = 101011
    TENCENT_TTS_VOLUME: int = 0     # 音量 [-10, 10]，0 为默认
    TENCENT_TTS_SPEED: int = 0      # 语速 [-2, 6]，0 为默认
    # 腾讯云 TTS 服务 endpoint（云 API 3.0 入口）
    # 仅在腾讯云变更域名时才需修改，默认值对齐官方文档
    TENCENT_TTS_ENDPOINT: str = "https://tts.tencentcloudapi.com/"

    # ---- Kokoro TTS（Apache 2.0 本地离线神经网络 TTS，免费高质量） ----
    # 启用需：pip install kokoro misaki[zh]（中文 G2P），首次使用会从 HuggingFace
    # 下载模型权重（中文 ~165MB），之后完全离线。详见 requirements-tts-extra.txt
    # 语言代码：z=中文普通话 / a=美式 / b=英式 / e=西 / f=法 / h=印地 / i=意 / j=日 / p=葡
    KOKORO_LANG: str = "z"
    # 音色 ID（须与 lang 匹配）：z 系 zf_*(女)/zm_*(男)，如 zf_xiaoxiao(新闻女声)
    KOKORO_VOICE: str = "zf_xiaoxiao"
    # 语速倍率（>1 加快，<1 减慢），0 视为默认 1.0
    KOKORO_SPEED: float = 1.0

    # ---- Piper TTS（MIT 本地离线轻量 TTS，免费） ----
    # 启用需：pip install piper-tts，并下载语音模型（python -m piper.download_voices <voice>）
    # 模型为 .onnx + .onnx.json 文件，置于 PIPER_VOICE_DIR 目录
    # 中文推荐：zh_CN-huayan-medium（女声，22050Hz）
    PIPER_VOICE: str = "zh_CN-huayan-medium"
    # 模型文件目录（含 {PIPER_VOICE}.onnx 与 .onnx.json），相对/绝对路径皆可
    PIPER_VOICE_DIR: str = "./models/piper"
    # 语速（length_scale，>1 变慢，<1 变快），0 视为默认 1.0
    PIPER_LENGTH_SCALE: float = 1.0
    # 音量 [0, 1]，0 视为默认 0.5
    PIPER_VOLUME: float = 0.5
    # 音色随机性（noise_scale），影响自然度，默认 0.667
    PIPER_NOISE_SCALE: float = 0.667

    # ---- TTS 交叉音色（段落间轮流换声，避免同质化） ----
    # JSON 字符串：{"enabled": bool, "strategy": "round_robin"|"random"|"interval",
    # "interval": int, "voices": {provider: [voice_key, ...]}}
    # 仅 edge/aliyun/tencent/kokoro 支持多音色；piper 为单说话人模型，交叉音色不生效（参数被忽略）。
    TTS_CROSS_VOICE: str = "{}"

    # ---- 腾讯云 COS（对象存储 + C 端 API 共享层） ----
    COS_SECRET_ID: str = ""
    COS_SECRET_KEY: str = ""
    COS_REGION: str = "ap-guangzhou"
    COS_BUCKET: str = ""
    COS_CDN_DOMAIN: str = ""
    # 覆盖前快照（.backup/<时间戳>/）每个对象保留最近几份；0 = 不留快照（覆盖即不可回退）
    COS_BACKUP_KEEP_COUNT: int = 5
    # UGC 直传对象是否公开读（默认 True）。C 端头像等 UGC 直传以"公开可读"为前提：
    #   True  → Bucket/对象公开读，build_object_url 返回公开直链（<image src> 直接可用）；
    #   False → Bucket 私有读，build_object_url 回退预签名私有 URL（有时效，
    #           与 cos_storage_service.get_download_url 口径一致），避免公开直链 403。
    COS_OBJECTS_PUBLIC_READ: bool = True
    # C 端 UGC（头像）直传允许的文件扩展名白名单（逗号分隔，含点，大小写不敏感）
    COS_AVATAR_ALLOWED_EXTS: str = ".jpg,.jpeg,.png,.webp,.gif"
    # 预签名 URL 有效期上下限（秒）：防前端传过长/过短导致安全或易用性问题
    COS_PRESIGN_MIN_EXPIRED: int = 60
    COS_PRESIGN_MAX_EXPIRED: int = 1800
    # 头像单文件上限（MB）：预签名场景服务端读不到 body，仅能声明式校验
    # （申请时由客户端带 file_size），纵深防御依赖 Bucket Policy 强制大小/类型
    COS_AVATAR_MAX_SIZE_MB: int = 5

    # ---- 云函数 SCF（V1.2 新增：C 端 5 个接口承载层） ----
    SCF_REGION: str = "ap-guangzhou"
    SCF_NAMESPACE: str = "default"
    SCF_RUNTIME: str = "Python3.9"
    SCF_MEMORY_MB: int = 512
    SCF_TIMEOUT_SEC: int = 30

    # ---- 告警通知 ----
    ALERT_SMS_ACCESS_KEY: str = ""
    ALERT_SMS_SECRET_KEY: str = ""
    ALERT_SMS_SIGN_NAME: str = ""
    ALERT_SMS_TEMPLATE_CODE: str = ""
    ALERT_SMS_PHONE: str = ""
    ALERT_WECOM_WEBHOOK: str = ""
    # 钉钉群机器人 Webhook + 加签密钥
    ALERT_DINGTALK_WEBHOOK: str = ""
    ALERT_DINGTALK_SECRET: str = ""
    # 邮件 SMTP（运维告警存档用）
    ALERT_EMAIL_SMTP_HOST: str = ""
    ALERT_EMAIL_SMTP_PORT: int = 587
    ALERT_EMAIL_SMTP_USER: str = ""
    ALERT_EMAIL_SMTP_PASSWORD: str = ""
    ALERT_EMAIL_TO: str = ""

    # ---- 订阅消息模板（FR-MC-06：按频道类型下发，小程序不写死） ----
    # JSON 字符串，键为 channel_type，值为微信订阅消息模板 ID：
    #   {"news":"tmpl_xxx","course":"tmpl_yyy","audiobook":"tmpl_zzz"}
    # 留空表示未配置：小程序订阅时回退「通知模板未配置」，不阻断频道订阅。
    # course/audiobook 建议分别配置「新课/新章节已上线」类模板；news 用「今日节目已更新」。
    SUBSCRIBE_TEMPLATE_IDS: str = ""

    # ---- 工作流调度 ----
    WORKFLOW_CRON_HOUR: int = 5
    WORKFLOW_BACKUP_CHECK_HOUR: int = 6
    WORKFLOW_BACKUP_CHECK_MINUTE: int = 30
    WORKFLOW_LOCK_TTL_SEC: int = 1800

    # ---- 节目时长控制 ----
    # 目标节目时长（秒），默认 10 分钟。与稿件字数呈反向关联：
    # 时长增大 → 所需字数增多；时长减小 → 所需字数减少
    # rewriter 按此时长 + TTS 实际语速反算所需字数，动态调整段数与每段字数
    TARGET_DURATION_SEC: int = 600

    # ---- 播放统计 ----
    # 播放计数阈值（秒）：用户收听超过此值才计入 play_count，避免误触点击也算播放量
    # 30 秒阈值覆盖用户切歌/试听前几秒退出的场景，是真实收听意图的最低门槛
    PLAY_COUNT_THRESHOLD_SEC: int = 30

    # T00730/T00731：图像生成服务（agnes-image-2.5-flash，OpenAI 兼容 images/generations）
    IMAGE_API_KEY: str = ""
    IMAGE_API_BASE_URL: str = "https://apihub.agnes-ai.com/v1"
    IMAGE_API_MODEL: str = "agnes-image-2.5-flash" 

    # ---- 音频档位（码率 + 采样率套餐，T01871）----
    # 档位取值与依据见 app/core/audio_profile.py（standard=64k@32k 为默认）。
    # 单独把码率调高而采样率留在 44.1k 是无效投入：TTS 源 24kHz，10kHz 以上无内容，
    # 编码器只是把预算花在噪声底上，所以两者必须成组配置，用 AUDIO_PROFILE 一选既定。
    AUDIO_PROFILE: str = "standard"
    # 逃生阀：仅在需要临时试新参数时使用，留空/0 表示跟随档位。
    # 一旦显式设置，管理端会把当前档位标成「自定义」，避免档位名与实际参数错位。
    AUDIO_BITRATE: str = ""
    AUDIO_SAMPLE_RATE: int = 0

    # ---- HLS 分片配置（V1.3 新增） ----
    # 开启后拼接阶段会同步生成 m3u8 + ts 分片，小程序设置 protocol='hls' 可分片流式播放，
    # 首字延迟从 mp3 整文件下载的 300-1000ms 降到 200-500ms（仅需下载首个 ts 分片）
    # 关闭时仅生成 mp3，小程序回退到 audio_url 播放
    HLS_ENABLE: bool = True
    # 单分片时长（秒）：HLS 规范推荐 6-10s，过短分片数过多元数据开销大，过长首字延迟增加
    # 10 分钟节目 + 6s 分片 = 100 个 ts，元数据占比约 2%
    HLS_SEGMENT_SEC: int = 6
    # HLS 播放列表类型：vod（点播，固定时长）/ event（直播事件，分片只增不删）
    # 节目是固定时长的录音，用 vod 让播放器支持任意 seek
    HLS_PLAYLIST_TYPE: str = "vod"

    # ---- 背景音乐（BGM）配置 ----
    # BGM 文件路径：绝对路径或相对项目根目录的路径。文件不存在时降级为无 BGM 模式
    # （仅插入段间静音过渡，不叠加背景音）
    # 推荐使用节奏舒缓、无明显旋律的轻音乐，避免与新闻内容冲突
    BGM_PATH: str = "assets/bgm.mp3"
    # BGM 主音量（0.0-1.0）：TTS 播报期间的垫底音量，建议 0.10-0.20
    # TTS 段间 0.5s 静音过渡处 BGM 自然浮现，形成衔接节奏感
    BGM_VOLUME: float = 0.15
    # TTS 段间过渡时长（秒）：段与段之间插入的静音长度，BGM 在此时段显现
    # 仅在 BGM_GAP_MODE=silence / bridge 时生效；continuous 模式用交叉淡化替代静音
    SEGMENT_GAP_SEC: float = 0.5
    # 段间 BGM 模式（全局默认，频道可覆盖）：
    #   "continuous" = 段间交叉淡化直连（无空档）+ BGM 全程连续（默认，双人播报切换丝滑）
    #   "silence"    = 段间真实静音 + BGM 按段切片（停顿可感知）
    #   "bridge"     = 段间真实静音 + BGM 连续铺满（旧版 BGM 桥接）
    BGM_GAP_MODE: str = "continuous"
    # 段间交叉淡化时长（秒）：仅 continuous 模式生效，用于消除播报人切换时的静音空档。
    # 取值需远小于最短分段时长（拼接时会按最短段 dur/3 自动收敛），
    # 0.10-0.20 听感最自然：太短仍能感到硬切，太长两个音色会互相「叠字」。
    SEGMENT_CROSSFADE_SEC: float = 0.12

    # ---- 爬虫配置 ----
    # 去重表保留天数：3 天后过期，允许爬虫重新爬取同源新闻
    # 原值 7 天对"删除工作流后重跑"场景偏长，3 天覆盖一个工作日周期足够
    CRAWLER_DEDUP_TTL_DAYS: int = 3
    CRAWLER_QPS_DEFAULT: int = 1
    CRAWLER_USER_AGENT: str = "MorningBriefBot/1.0"
    # 文章最大年龄（天）：published_at 超过此值的 entries 视为历史存量并过滤
    # 背景：部分 RSS 源（如人民网 ent/culture）更新缓慢，长期返回 1-3 年前的历史文章，
    # 首次入库后 dedup 锁住 URL，导致后续爬取 0 入库（wf-20260728-0011 故障根因）。
    # 过滤后若 0 条则降级保留全部（避免阻断），并 WARNING 告警提示源质量问题
    CRAWLER_MAX_ARTICLE_AGE_DAYS: int = 14

    # ---- 全网搜索采集（T04116）----
    # 默认关闭：仓库内无搜索服务凭据；开启后 crawl 才会按频道 search_prompt 走检索，
    # 关闭时采集链路与接入前完全一致（不发起任何搜索请求）。
    WEB_SEARCH_ENABLED: bool = False
    # 检索服务契约：bocha（博查）/ tavily；API key 由运营在 .env 配置
    WEB_SEARCH_PROVIDER: str = ""
    WEB_SEARCH_API_KEY: str = ""
    # 自定义端点（留空用 provider 默认地址，便于代理/私有部署）
    WEB_SEARCH_ENDPOINT: str = ""
    WEB_SEARCH_TIMEOUT_SEC: float = 20.0
    # 每轮检索式数量上限（中文/英文各一轮）
    WEB_SEARCH_MAX_QUERIES_PER_ROUND: int = 3
    # 第三轮交叉验证覆盖的头部候选数
    WEB_SEARCH_CROSS_CHECK_TOP: int = 3
    # 密度不足时按子板块补搜的最大次数（0 表示不补搜）
    WEB_SEARCH_MAX_DENSITY_QUERIES: int = 3
    # 全部轮次合计检索次数硬上限（防止提示词异常导致请求失控）
    WEB_SEARCH_MAX_QUERIES_TOTAL: int = 12
    WEB_SEARCH_MAX_RESULTS_PER_QUERY: int = 5
    WEB_SEARCH_MAX_ITEMS: int = 30
    # 检索服务/正文抓取的并发上限
    WEB_SEARCH_TASK_CONCURRENCY: int = 3
    WEB_SEARCH_FETCH_CONCURRENCY: int = 4
    # 与上一期节目同源事件的判定阈值（SimHash 汉明距离，越小越严格）
    WEB_SEARCH_PREV_SIMILARITY: int = 8
    # 目标时长 → 所需字数的换算（中文播报约 4.5 字/秒）
    WEB_SEARCH_CHARS_PER_SEC: float = 4.5

    # ---- 日志 ----
    LOG_LEVEL: str = "INFO"
    LOG_DIR: str = "./logs"             # V1.2：改为 exe 同级相对路径
    # 单个日志文件大小上限（MB）：达到即滚动新文件，防止单日刷爆磁盘
    # 背景：2026-09-10 单日日志达 68MB（admin 轮询 + DEBUG 级），按日滚动不足以兜底
    LOG_FILE_MAX_MB: int = 10
    # 日志保留天数（loguru retention）：按文件 mtime 清理过期滚动分片
    # 背景：原先硬编码 "14 days"，按单日 34MB 上界估算可占 476MB，
    # 在 D 盘余量紧张时是主要压力来源，故改为可配置并默认收紧到 7 天
    LOG_RETENTION_DAYS: int = 7
    # 日志目录总量上限（MB）：超出时按 mtime 由旧到新删除最旧的分片
    # 与 retention 构成双保险——retention 只看单文件年龄，
    # 压测/批量导入等高频场景可在数小时内刷出数十个当日分片（年龄全在窗口内）
    LOG_DIR_MAX_MB: int = 200

    # ---- 停摆告警护栏（T01696） ----
    # 连续 N 天无 success 工作流即判定停摆并告警（2 天：容忍单日失败，第 2 天必报）
    STALL_ALERT_DAYS: int = 2
    # 每日停摆检查时刻（本地时间）；调度器启动时还会立即检查一次（幂等，当日去重兜底）
    STALL_ALERT_CHECK_HOUR: int = 7
    STALL_ALERT_CHECK_MINUTE: int = 30
    # 同一本地日连续发送失败达到该次数后暂停重试，只落一条 failed_capped（0=不限，T02030）
    STALL_ALERT_FAIL_CAP_PER_DAY: int = 3

    # ---- FFmpeg 依赖 ----
    # 公共 FFmpeg 安装目录（可选）：其下 bin/ 存放 ffmpeg.exe/ffprobe.exe + DLL，
    # 供多个项目共用以避免每个仓库各存一份 200MB+ 二进制。
    # 优先级：系统环境变量 FFMPEG_HOME > .env 本项 > 应用自带 ffmpeg/bin > 系统 PATH
    FFMPEG_HOME: str = ""
    # BtbN/FFmpeg-Builds 共享构建下载源（gpl-shared，含 ffmpeg.exe/ffprobe.exe + DLL）
    # 大陆访问 GitHub 较慢时可切换镜像源
    FFMPEG_DOWNLOAD_URL: str = (
        "https://github.com/BtbN/FFmpeg-Builds/releases/download/latest/"
        "ffmpeg-master-latest-win64-gpl-shared.zip"
    )
    # 下载超时（秒）：GitHub release 经 CDN 分发，通常较快但需容错大文件场景
    FFMPEG_DOWNLOAD_TIMEOUT_SEC: int = 300
    # subprocess 检测超时（秒）：未安装时 Windows 报错很快，已安装时 -version 秒回
    FFMPEG_CHECK_TIMEOUT_SEC: int = 10

    # ---- API 限流（对标 17_xianyu anti_detect 滑动窗口） ----
    # 每分钟全局请求上限，防止恶意刷接口触发工作流
    # ⚠ 计数存放在进程内 dict（app/middleware/rate_limit.py），workers=N 时每个 api
    # 进程各记一份，实际放行 ≈ N × 本值（T01660 实测 workers=2：单分钟放行 240=2×120）。
    # 需要严格全局上限时不要靠调小本值补偿，应改用共享态存储（见架构决策）。
    RATE_LIMIT_PER_MINUTE: int = 120
    # internal 路由鉴权 token（空字符串时仅校验 localhost，配置后双因素校验）
    INTERNAL_API_TOKEN: str = ""

    # ---- AI 预算控制（对标 17_xianyu ai_usage.py） ----
    # 每日 LLM token 上限（input+output 合计），超限拒绝调用
    AI_BUDGET_DAILY_TOKEN_LIMIT: int = 3000000
    # 每日费用上限（USD），超限拒绝调用
    AI_BUDGET_DAILY_COST_LIMIT_USD: float = 5.0
    # 每分钟最大调用次数（按 service_type 分桶，LLM/TTS 各自独立限流）
    # 默认 60 对齐通义千问 qwen-max dashscope 默认 RPM 限制
    AI_BUDGET_RATE_LIMIT_PER_MIN: int = 60
    # 预算持久化文件路径（服务重启后回填今日记录）
    AI_BUDGET_FILE: str = "./data/ai_budget.json"

    # ---- 数据库维护模块（V1.2 新增，对标 17_xianyu db_admin） ----
    # 危险操作确认令牌：删除/批量删除/导入须传此值，防止误操作
    # 默认空字符串，空值时拒绝执行危险操作（须配置后才能使用 db_admin 危险操作）
    DB_ADMIN_CONFIRM_TOKEN: str = ""
    # 单次查询/批量删除行数上限，防止全表扫描 OOM
    DB_ADMIN_MAX_PAGE_SIZE: int = 1000
    # 单次导入行数上限，防止大文件解析阻塞事件循环
    DB_ADMIN_MAX_IMPORT_ROWS: int = 5000
    # 审计日志查询上限
    DB_ADMIN_AUDIT_LOG_LIMIT: int = 500

    # ---- 系统清理模块（V1.2 新增，对标 17_xianyu maintenance） ----
    # 旧 JWT 黑名单保留天数（过期后可清理）
    MAINTENANCE_BLACKLIST_RETAIN_DAYS: int = 7
    # 旧爬虫去重记录保留天数
    MAINTENANCE_DEDUP_RETAIN_DAYS: int = 7
    # 旧 AI 用量日志保留天数（统计价值低，按月清理）
    MAINTENANCE_AI_USAGE_RETAIN_DAYS: int = 90
    # 旧播放日志保留天数（统计价值递减，按季清理）
    MAINTENANCE_PLAYLOG_RETAIN_DAYS: int = 90
    # 注：原有的 MAINTENANCE_LARGE_LOG_MB（大日志阈值）已于 2026-10-04 删除——
    # 它定义后零引用，语义被 LOG_FILE_MAX_MB（单文件滚动）+ LOG_DIR_MAX_MB
    # （目录总量兜底）完整覆盖，留着只会让人误以为有两套日志阈值机制。

    # ---- 自动审批模块（V1.4 新增） ----
    # 自动审批统计查询默认时间范围（天），未指定 start_date 时回溯 N 天
    AUTO_REVIEW_STATS_DEFAULT_DAYS: int = 7
    # 自动审批执行超时（秒）：超时则视为失败，触发告警与手动干预流程
    AUTO_REVIEW_EXECUTION_TIMEOUT_SEC: int = 30
    # 自动审批失败时是否自动通知管理员（通过 NotifierHub 推送）
    AUTO_REVIEW_NOTIFY_ON_FAILURE: bool = True

    # ---- 派生属性 ----
    @property
    def sqlite_url(self) -> str:
        """SQLAlchemy 异步 SQLite DSN（aiosqlite 驱动）。

        路径优先级：
        1. 显式配置的 SQLITE_DB_PATH（环境变量 / .env）——这是压测、预发切换
           副本库的唯一开关。相对路径按 app 根目录解析（开发态 backend/、
           打包态 exe 同级），与默认路径语义一致；绝对路径直接使用。
        2. 留空时才回退 paths.resolve_db_path()。

        为什么必须让配置生效：旧实现无条件优先 resolve_db_path()，SQLITE_DB_PATH
        只在导入异常的回退分支被读取，导致环境变量设了副本库仍连主库
       （压测隔离失效、写测试污染生产数据的真实事故）。
        """
        raw = (self.SQLITE_DB_PATH or "").strip()
        if raw:
            # 延迟导入：paths 模块反向依赖 config，模块级导入会形成循环依赖
            from app.paths import get_app_root

            db_path = Path(raw).expanduser()
            if not db_path.is_absolute():
                db_path = get_app_root() / db_path
            return f"sqlite+aiosqlite:///{db_path}"
        from app.paths import resolve_db_path

        return f"sqlite+aiosqlite:///{resolve_db_path()}"

    @property
    def is_dev(self) -> bool:
        return self.APP_ENV == "development"

    @property
    def audio_base_url_resolved(self) -> str:
        """音频/封面静态资源最终生效的对外访问 URL。

        解析优先级：
        1. 显式配置的 AUDIO_BASE_URL（.env 中非空值）—— 生产环境必须配置公网域名
        2. 自动检测的本机局域网 IP + APP_PORT —— 开发环境零配置即可真机调试

        设计原因：硬编码 IP 在切换 WiFi/路由器后会失效（如 192.168.1.65 → 192.168.0.65），
        导致小程序"网络异常"。留空触发自动检测可避免此问题。
        """
        if self.AUDIO_BASE_URL:
            return self.AUDIO_BASE_URL.rstrip("/")
        return f"http://{detect_lan_ip()}:{self.APP_PORT}"


@lru_cache
def get_settings() -> Settings:
    """单例配置，避免重复读取 .env 文件。"""
    return Settings()


APP_ROLES = ("all", "api", "sched")


def app_role() -> str:
    """当前进程角色（``all``|``api``|``sched``）。

    非法值回退 ``all``：角色配错时宁可退回「单进程承担全部职责」的旧行为，
    也不要静默地谁都不跑调度器/迁移。
    """
    role = (get_settings().APP_ROLE or "all").strip().lower()
    return role if role in APP_ROLES else "all"


def runs_singleton_tasks() -> bool:
    """本进程是否承担「整个应用只需跑一次」的副作用。

    范围：建表/迁移/seed、APScheduler、启动补跑清理、隧道 auto_start 与其通知。
    ``api`` 返回 False，``all``（默认）与 ``sched`` 返回 True。
    播放进度写缓冲与 EventBus 不在此列——它们是进程内队列，每个进程都要各自消费。
    """
    return app_role() in ("all", "sched")


