#!/usr/bin/env python3
"""Publish the v1.1.7 README section and announcement."""

from __future__ import annotations

import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
README = ROOT / "README.md"
ANNOUNCEMENTS = ROOT / "announcements.json"

OLD_STATUS_START = "本仓库已发布独立的功能维护版本，版本号规则不再跟随原仓库，独立编号（当前发行 tag："
OLD_PREVIOUS = "此前版本（v1.1.1 ~ v1.1.5）累计添加了："

ANNOUNCEMENT = {
    "title": "Han1meViewer 重制版 v1.1.7 更新详情",
    "content": (
        "v1.1.7 更新内容：\n"
        "1. 评论和回复按当前页面结构解析：网站把每条评论放进独立评论块后，评论列表会显示全部评论，回复条数和点开后的内容对应原来那条评论。回复区里嵌了子回复时，点进去不再是空列表；\n"
        "2. 评论列表更稳：重新加载评论时，旧请求不会盖住新结果。点赞按评论本身匹配。重复评论不会因为列表标识冲突而崩溃。评论时间文字不完整时，排序不再出错；\n"
        "3. 使用情况统计说明改为明确可选：设置里和首次启动的说明写明此项并非必选，即使拒绝，应用功能仍可正常使用；\n"
        "4. User-Agent 含有请求头不接受的字符时，不再在发出请求前崩溃；\n"
        "5. 修掉若干会闪退的情况：列表出现重复项、下载长度异常、视频页底部间距为负、删除列表项时位置已经失效，以及系统索取前台服务信息时下载和更新任务崩溃。从更高版本装回较低版本时，本地数据库不再因为降级直接打不开；\n"
        "6. 快速离开再进入播放时，会等上一次播放器释放完成后再创建新的播放器；\n"
        "7. 检查更新只查询当前仓库。\n"
        "本重制版使用独立签名与独立包名，仅作维护与兼容性增强之用，与原作者及其服务无隶属关系。\n"
        "仓库：https://github.com/Han1meViewer-Remastered-Org/Han1meViewer-Remastered"
    ),
    "positiveText": "前往仓库",
    "negativeText": "知道了",
    "timestamp": 1798416000,
    "priority": 0,
    "imageUrl": None,
    "isActive": True,
    "actionUrl": "https://github.com/Han1meViewer-Remastered-Org/Han1meViewer-Remastered",
}


def status_block(tag: str) -> str:
    return (
        f"本仓库已发布独立的功能维护版本，版本号规则不再跟随原仓库，独立编号（当前发行 tag：`{tag}`）。"
        "以下是 v1.1.7 相较 v1.1.6 的主要改动：\n"
        "\n"
        "- **评论和回复按当前页面显示**：网站把每条评论放进独立评论块后，评论列表会显示全部评论，回复条数和点开后的内容对应原来那条评论。回复区里嵌了子回复时，点进去不再是空列表。\n"
        "- **评论列表更稳**：重新加载评论时，旧请求不会盖住新结果。点赞按评论本身匹配。重复评论不会因为列表标识冲突而崩溃。评论时间文字不完整时，排序不再出错。\n"
        "- **使用情况统计改为明确可选**：设置里和首次启动的说明写明此项并非必选，即使拒绝，应用功能仍可正常使用。\n"
        "- **请求不再因 User-Agent 非法字符崩溃**：机型名或手动填写的浏览器标识里若有请求头不接受的字符，会先去掉再发请求。\n"
        "- **修掉若干闪退**：列表出现重复项、下载长度异常、视频页底部间距为负、删除列表项时位置已经失效，以及系统索取前台服务信息时下载和更新任务崩溃。从更高版本装回较低版本时，本地数据库不再因为降级直接打不开。\n"
        "- **快速重新进入播放会等上一次播放器释放完成**。检查更新只查询当前仓库。\n"
        "\n"
        "此前版本（v1.1.1 ~ v1.1.6）累计添加了：应用内\"关于\"页面、检查更新修复、公告系统、开发路线投票、视频卡片发行日期、观看历史/收藏搜索、网络层与 Cloudflare 加固、诊断信息页、首页加载失败时的日本 IP / 大陆无代理提示，以及收藏、观看历史和 H 帧搜索、登录失效提示、换域名立即生效、失败时显示错误代码、播放器迁入工程与进度优化。完整变更请查看各版本的 [Release 页面](../../releases)。"
    )


def update_readme(tag: str) -> None:
    text = README.read_text(encoding="utf-8")
    start = text.find(OLD_STATUS_START)
    previous = text.find(OLD_PREVIOUS)
    if start < 0 or previous < 0:
        if f"当前发行 tag：`{tag}`" in text and "以下是 v1.1.7 相较 v1.1.6 的主要改动：" in text:
            return
        raise SystemExit("README 当前同步状态段落与预期不符，已停止更新。")
    end = text.find("\n\n后续的维护和优化工作会持续围绕本 Remastered 版本的代码推进", previous)
    if end < 0:
        raise SystemExit("README 找不到同步状态段落后的后续说明，已停止更新。")
    README.write_text(text[:start] + status_block(tag) + text[end:], encoding="utf-8")


def update_announcements() -> None:
    items = json.loads(ANNOUNCEMENTS.read_text(encoding="utf-8"))
    if any(item.get("title") == ANNOUNCEMENT["title"] for item in items):
        return
    for item in items:
        item["priority"] = int(item.get("priority", 0)) + 1
    items.insert(0, ANNOUNCEMENT)
    ANNOUNCEMENTS.write_text(
        json.dumps(items, ensure_ascii=False, indent=2) + "\n",
        encoding="utf-8",
    )


def main() -> None:
    if len(sys.argv) != 2 or not sys.argv[1].startswith("v1.1.7-remastered+"):
        raise SystemExit("usage: apply-v1.1.7-docs.py v1.1.7-remastered+<versionCode>")
    update_readme(sys.argv[1])
    update_announcements()


if __name__ == "__main__":
    main()
