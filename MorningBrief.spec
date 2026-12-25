# -*- mode: python ; coding: utf-8 -*-
"""
MorningBrief PyInstaller 打包配置

产物结构（COLLECT 模式，目录形式）：
  release/MorningBrief/
    MorningBrief.exe              ← 启动入口
    _internal/               ← Python 运行时 + 依赖 + app 代码
      MorningBrief.ico       ← 托盘图标（T08595，与 exe 图标同源）
      app/                   ← FastAPI 应用
        workflow/            ← AI 工作流模块
          crawler/sources/   ← 爬虫源配置 YAML
          llm/prompts/       ← LLM 提示词模板
          llm/sensitive_words.txt
          tts/voices.yaml    ← TTS 音色配置
    .env                     ← 配置文件（外置，用户编辑）
    apps/admin-web/dist/      ← 前端构建产物（外置，由 FastAPI StaticFiles 服务）

注意事项：
- V1.2 起爬虫改为 httpx + selectolax，无 scrapy/playwright 动态导入
- .env 外置让用户可编辑 SQLite 路径、COS、LLM 等配置
"""

import os
import sys
from PyInstaller.utils.hooks import collect_submodules, collect_data_files

block_cipher = None

# ============================================================
# 隐式导入收集
# ============================================================

# 关键：collect_submodules/collect_data_files 依赖 Python 标准 import 机制
# 定位包，而 pathex 仅作用于 Analysis 阶段，不影响 spec 执行时的 sys.path。
# 若不把 backend 加入 sys.path，collect_submodules('app') 会静默返回空列表，
# 导致 app 包完全缺失，exe 启动时报 "Could not import module 'app.main'"。
_project_root = os.path.abspath('.')
_backend_dir = os.path.join(_project_root, 'backend')
if _backend_dir not in sys.path:
    sys.path.insert(0, _backend_dir)

# V1.2 起爬虫改为 httpx + selectolax，不再依赖 scrapy/playwright/newspaper
hiddenimports = []

# app 包是项目自身的代码，但 launcher.py 通过字符串 "app.main:app"
# 让 uvicorn 在运行时动态导入，PyInstaller 静态分析看不到这种依赖。
# 必须显式收集整个 app 包的所有子模块，否则 exe 启动时报
# "Error loading ASGI app. Could not import module 'app.main'"
hiddenimports += collect_submodules('app')

hiddenimports += collect_submodules('selectolax')
hiddenimports += collect_submodules('jieba')
hiddenimports += collect_submodules('ahocorasick')
hiddenimports += collect_submodules('apscheduler')
hiddenimports += collect_submodules('uvicorn')
hiddenimports += collect_submodules('uvicorn.protocols')
hiddenimports += collect_submodules('uvicorn.lifespan')
hiddenimports += collect_submodules('uvicorn.loops')

# SQLAlchemy 异步驱动 + 进程内缓存 + RSS 解析
hiddenimports += ['aiosqlite', 'cachetools', 'feedparser']

# Pydantic v2 内部模块
hiddenimports += ['pydantic', 'pydantic_settings', 'pydantic.deprecated']

# edge-tts：edge_tts.Communicate 通过字符串动态导入，PyInstaller 静态分析看不到
hiddenimports += collect_submodules('edge_tts')

# PyMuPDF(fitz)：PDF 文本层提取（T00585 下一步）
# 原生二进制（_fitz / mupdf）由 PyInstaller 的 PyMuPDF hook（hooks-contrib）自动收集
hiddenimports += collect_submodules('fitz')

# COS SDK（cos-python-sdk-v5 无动态导入，无需额外 hiddenimport）

# ============================================================
# 数据文件收集
# ============================================================

# app 包内的 YAML/TXT 配置文件需打包到 exe 中
# collect_data_files 递归收集包目录下的非 .py 文件
# 注：PyInstaller 6.x 的 collect_data_files 不支持 include_patterns 参数
#      这些目录下只有 .txt/.yaml/.yml 配置文件，无需过滤
datas = []
datas += collect_data_files('app.workflow.crawler.sources')
datas += collect_data_files('app.workflow.llm')
datas += collect_data_files('app.workflow.llm.prompts')
datas += collect_data_files('app.workflow.tts')

# certifi CA 证书：edge-tts 使用 certifi.where() 指定 SSL 证书路径，
# 若不收集 cacert.pem，打包后 SSL 握手失败，服务端返回 403
datas += collect_data_files('certifi')

# 显式补充关键配置文件（确保路径正确）
# 格式：(源文件相对路径, 目标目录相对路径)
# 注：_project_root / _backend_dir 已在文件开头定义（需先于 collect_submodules）
explicit_datas = [
    # 爬虫源配置
    (os.path.join(_backend_dir, 'app', 'workflow', 'crawler', 'sources', 'lists.yaml'),
     os.path.join('app', 'workflow', 'crawler', 'sources')),
    (os.path.join(_backend_dir, 'app', 'workflow', 'crawler', 'sources', 'rss.yaml'),
     os.path.join('app', 'workflow', 'crawler', 'sources')),
    (os.path.join(_backend_dir, 'app', 'workflow', 'crawler', 'sources', 'book_rss.yaml'),
     os.path.join('app', 'workflow', 'crawler', 'sources')),
    # 书籍「全文」预制源（T00603：book_fulltext.yaml，audiobook 得到式形态）
    (os.path.join(_backend_dir, 'app', 'workflow', 'crawler', 'sources', 'book_fulltext.yaml'),
     os.path.join('app', 'workflow', 'crawler', 'sources')),
    # LLM 提示词与敏感词
    (os.path.join(_backend_dir, 'app', 'workflow', 'llm', 'prompts', 'rewrite.txt'),
     os.path.join('app', 'workflow', 'llm', 'prompts')),
    (os.path.join(_backend_dir, 'app', 'workflow', 'llm', 'sensitive_words.txt'),
     os.path.join('app', 'workflow', 'llm')),
    # TTS 音色配置
    (os.path.join(_backend_dir, 'app', 'workflow', 'tts', 'voices.yaml'),
     os.path.join('app', 'workflow', 'tts')),
    # 默认背景音乐：补齐 assets/bgm.mp3，避免 stitch 全程降级静音
    (os.path.join(_backend_dir, 'assets', 'bgm.mp3'), 'assets'),
]

for src, dst in explicit_datas:
    if os.path.exists(src):
        datas.append((src, dst))

# 频道预制封面/图标（T00731）：出厂资产随包打入 _internal/data/channel_assets。
# 运行时可写目录是 exe 同级 data/channel_assets（_internal 只读），
# 由 lifespan 的 _seed_default_channel_assets 在首次启动/升级时按需补齐
# （仅补缺失、不覆盖用户替换过的同名文件）。
# 用目录扫描而非硬编码文件名：后续新增频道封面无需改动本 spec。
_channel_assets_dir = os.path.join(_backend_dir, 'data', 'channel_assets')
_channel_asset_exts = ('.jpg', '.jpeg', '.png', '.webp')
if os.path.isdir(_channel_assets_dir):
    _asset_count = 0
    for _name in sorted(os.listdir(_channel_assets_dir)):
        _path = os.path.join(_channel_assets_dir, _name)
        if os.path.isfile(_path) and _name.lower().endswith(_channel_asset_exts):
            datas.append((_path, os.path.join('data', 'channel_assets')))
            _asset_count += 1
    print(f"[spec] 频道预制资产已收集：{_asset_count} 个文件 -> data/channel_assets")
else:
    print(f"[spec] 警告：未找到频道资产目录 {_channel_assets_dir}，出厂封面将缺失")

# 产品图标：exe 图标与托盘图标共用 release/assets/MorningBrief.ico。
# 该文件由 scripts/generate-icons.ps1 生成，build-exe.ps1 在缺失时会自动调用；
# 这里同时打进 _internal/MorningBrief.ico，供 desktop_tray 在打包态加载。
_icon_path = os.path.join(_project_root, 'release', 'assets', 'MorningBrief.ico')
_icon_kwargs = {}
if os.path.exists(_icon_path):
    _icon_kwargs['icon'] = _icon_path
    datas.append((_icon_path, '.'))
else:
    print(f"[spec] 警告：未找到产品图标 {_icon_path}，exe 与托盘将使用默认图标")

# ============================================================
# Analysis
# ============================================================

# ffmpeg 二进制：优先 FFMPEG_HOME（公共目录，多项目共用一份），回退 backend/ffmpeg/bin。
# shared build 的 ffmpeg.exe/ffprobe.exe 依赖同目录 DLL，必须整组打包；
# 按目录收集而非硬编码 DLL 版本号，避免 ffmpeg 升级后文件名变化导致漏打。
_ffmpeg_home = os.environ.get('FFMPEG_HOME', '').strip()
_ffmpeg_bin_dir = (
    os.path.join(_ffmpeg_home, 'bin') if _ffmpeg_home
    else os.path.join(_backend_dir, 'ffmpeg', 'bin')
)
if not os.path.isdir(_ffmpeg_bin_dir):
    raise SystemExit(
        f"[spec] 未找到 ffmpeg 二进制目录：{_ffmpeg_bin_dir}\n"
        f"        请设置环境变量 FFMPEG_HOME 指向公共 ffmpeg 安装目录（其下有 bin/），\n"
        f"        或把二进制放回 backend/ffmpeg/bin/"
    )

_ffmpeg_binaries = []
for _name in sorted(os.listdir(_ffmpeg_bin_dir)):
    _lower = _name.lower()
    if _lower.endswith('.dll'):
        _ffmpeg_binaries.append((os.path.join(_ffmpeg_bin_dir, _name), 'ffmpeg/bin'))
    elif _lower in ('ffmpeg.exe', 'ffprobe.exe'):
        _ffmpeg_binaries.append((os.path.join(_ffmpeg_bin_dir, _name), 'ffmpeg/bin'))
if not any(os.path.basename(p).lower() == 'ffmpeg.exe' for p, _ in _ffmpeg_binaries):
    raise SystemExit(f"[spec] {_ffmpeg_bin_dir} 缺少 ffmpeg.exe，无法打包")
print(f"[spec] ffmpeg 二进制已收集：{len(_ffmpeg_binaries)} 个文件 <- {_ffmpeg_bin_dir}")

a = Analysis(
    [os.path.join(_backend_dir, 'launcher.py')],
    pathex=[_backend_dir],
    binaries=_ffmpeg_binaries,
    datas=datas,
    hiddenimports=hiddenimports,
    hookspath=[],
    hooksconfig={},
    runtime_hooks=[],
    excludes=[
        # 排除测试框架（减小体积）
        'pytest', '_pytest', 'pytest_asyncio',
        'tests',
        # 排除 tkinter（未使用）
        'tkinter',
        # 排除 SQLAlchemy 可选数据库驱动（仅使用 aiosqlite）
        'pysqlite2', 'MySQLdb', 'psycopg2', 'psycopg2-binary',
        # 构建期工具链：运行时不依赖（backend/app 无任何引用），但会被收进
        # collected_packages；Windows 的二进制依赖分析阶段会在隔离子进程里逐个
        # import 这些包，setuptools 84.x 的 _distutils_hack 曾使子进程原生崩溃
        # （SubprocessDiedError / exit 0xC0020043）。排除后该阶段不再导入它们，
        # 产物体积也随之减小。
        'setuptools', 'pkg_resources', '_distutils_hack', 'wheel', 'pip',
    ],
    win_no_prefer_redirects=False,
    win_private_assemblies=False,
    cipher=block_cipher,
    noarchive=False,
)

# ============================================================
# PYZ（Python 字节码压缩包）
# ============================================================

pyz = PYZ(a.pure, a.zipped_data, cipher=block_cipher)

# ============================================================
# EXE（入口可执行文件）
# ============================================================

# exe 图标：优先使用产品定制图标（release/assets/MorningBrief.ico），
# 缺失时降级为 PyInstaller 默认控制台图标，避免 FileNotFoundError
# 让整个打包中断——Analysis/PYZ 步骤通常要跑 2-5 分钟，若最后一步
# 因图标缺失而前功尽弃，容错比视觉一致性更重要。
# _icon_path / _icon_kwargs 已在 Analysis 前定义，并已把 ico 打进 _internal。

exe = EXE(
    pyz,
    a.scripts,
    [],
    exclude_binaries=True,
    name='MorningBrief',
    debug=False,
    bootloader_ignore_signals=False,
    strip=False,
    upx=True,
    console=False,       # T08595：无控制台窗口；启动/托盘日志写 logs/，不弹 CMD
    disable_windowed_traceback=False,
    argv_emulation=False,
    target_arch=None,
    codesign_identity=None,
    entitlements_file=None,
    **_icon_kwargs,
)

# ============================================================
# COLLECT（目录模式，便于外置 .env 和前端产物）
# ============================================================

coll = COLLECT(
    exe,
    a.binaries,
    a.zipfiles,
    a.datas,
    strip=False,
    upx=True,
    upx_exclude=[],
    name='MorningBrief',
    # 实际输出目录由 build-exe.ps1 通过 `pyinstaller ... --distpath release` 指定：
    # PyInstaller 6.x 的 COLLECT 不接受 distpath 参数，onedir 输出完全取决于全局
    # CONF['distpath']，而它只能由 --distpath 命令行参数设置（见 build_main.build()）。
    # 因此此处不写 distpath，否则会被静默忽略。
)
