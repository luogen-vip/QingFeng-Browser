#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
下载并整理广告拦截 / 钓鱼站点规则到 app/src/main/assets/rules/ 。仅使用标准库。

输出：
  ads.txt              过滤后的网络请求规则（Adblock 语法，供 AdBlocker 使用）
  phishing_hosts.txt   钓鱼站点域名（每行一个）
  meta.json            各来源的规则数量与更新日期

来源：
  EasyList            https://easylist-downloads.adblockplus.org/easylist.txt  (GPLv3 / CC BY-SA 3.0)
  EasyList China      https://easylist-downloads.adblockplus.org/easylistchina.txt  (GPLv3 / CC BY-SA 3.0)
  Phishing Database   https://raw.githubusercontent.com/mitchellkrogza/Phishing-Database/master/hosts.txt
"""
import datetime
import json
import os
import re
import ssl
import urllib.parse
import sys
import time
import urllib.request

ROOT = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.abspath(os.path.join(ROOT, "..", "app", "src", "main", "assets", "rules"))

EASYLIST_URL = "https://easylist-downloads.adblockplus.org/easylist.txt"
EASYLIST_CHINA_URL = "https://easylist-downloads.adblockplus.org/easylistchina.txt"
PHISHING_URL = "https://raw.githubusercontent.com/mitchellkrogza/Phishing-Database/master/hosts.txt"
UA = "QingFeng-Browser-rule-builder/1.0 (+https://github.com/luogen-vip/QingFeng-Browser)"

# 引擎不支持的选项：带这些选项的规则会被丢弃
UNSUPPORTED = {
    "elemhide", "generichide", "genericblock", "csp", "redirect", "replace", "removebefore",
    "removeparam", "badfilter", "cookie", "header", "inline-script", "inline-font",
    "urlblock", "content", "collapsed", "webworker", "ghide", "ehide",
}
# 支持的选项（无值）
SUPPORTED = {
    "third-party", "~third-party", "3p", "~3p", "first-party", "~first-party", "1p", "~1p",
    "script", "~script", "image", "~image", "stylesheet", "~stylesheet", "object", "~object",
    "object-subrequest", "~object-subrequest", "subdocument", "~subdocument", "document",
    "~document", "media", "~media", "font", "~font", "xmlhttprequest", "~xmlhttprequest",
    "websocket", "~websocket", "popup", "~popup", "other", "~other", "ping", "~ping",
    "webrtc", "~webrtc", "important", "match-case", "~match-case", "network", "~network",
}
OPTIONS_RE = re.compile(r"^[A-Za-z0-9~_,.=|\-]+$")
COSMETIC = ("##", "#@#", "#?#", "#$#", "#%#", "#@%#")
DOMAIN_RE = re.compile(r"^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+$")


PHISHING_SOURCES = [
    # 上游仓库已移除 hosts.txt（404）；保留为首选，失败时使用下列备用名单
    (PHISHING_URL, "hosts"),
    ("https://phishing.army/download/phishing_army_blocklist_extended.txt", "plain"),
    ("https://openphish.com/feed.txt", "urls"),
]


def fetch(url, tries=2, timeout=60):
    """下载文本；失败两次后返回 None。"""
    last = None
    for _ in range(tries):
        try:
            req = urllib.request.Request(url, headers={"User-Agent": UA})
            with urllib.request.urlopen(req, timeout=timeout, context=ssl.create_default_context()) as r:
                return r.read().decode("utf-8", "replace")
        except Exception as e:  # noqa
            last = e
            time.sleep(2)
    print("download failed: %s (%s)" % (url, last), file=sys.stderr)
    return None


def split_rule(line):
    """拆成 (规则体, 选项列表)。选项是最后一个能被识别的 $xxx 段。"""
    body = line
    idx = body.rfind("$")
    while idx > 0:
        rest = body[idx + 1:]
        if rest and OPTIONS_RE.match(rest) and not rest.isdigit() and any(c.isalpha() for c in rest):
            return body[:idx], [o.strip() for o in rest.split(",") if o.strip()]
        idx = body.rfind("$", 0, idx)
    return body, []


def keep(line):
    if not line or line[0] in "![":
        return False
    if any(m in line for m in COSMETIC):
        return False
    body, options = split_rule(line)
    if not body:
        return False
    for o in options:
        key = o.split("=", 1)[0]
        if key in UNSUPPORTED:
            return False
        if "=" in o:
            if key not in ("domain",):
                return False
        elif key not in SUPPORTED:
            return False
    return True


def filter_rules(text):
    return [l for l in (r.strip() for r in text.splitlines()) if keep(l)]


def parse_hosts(text):
    """hosts 文件：`0.0.0.0 domain` 行。"""
    domains = set()
    for raw in text.splitlines():
        line = raw.split("#", 1)[0].strip()
        parts = line.split()
        if len(parts) < 2 or parts[0] not in ("0.0.0.0", "127.0.0.1", "::1", "::"):
            continue
        for d in parts[1:]:
            add_domain(domains, d)
    return domains


def parse_plain(text):
    """每行一个域名（# 注释）。"""
    domains = set()
    for raw in text.splitlines():
        add_domain(domains, raw.split("#", 1)[0].strip())
    return domains


def parse_urls(text):
    """每行一个 URL。"""
    domains = set()
    for raw in text.splitlines():
        u = raw.split("#", 1)[0].strip()
        if not u:
            continue
        if "://" not in u:
            u = "http://" + u
        try:
            h = urllib.parse.urlsplit(u).hostname or ""
        except Exception:  # noqa
            h = ""
        add_domain(domains, h)
    return domains


def add_domain(domains, d):
    d = d.strip().lower().strip(".")
    if d.startswith("www.") or d == "localhost.localdomain":
        return
    if DOMAIN_RE.match(d):
        domains.add(d)


def fetch_phishing():
    """依次尝试名单来源，合并去重；返回 (域名集合, 使用的来源列表)。"""
    domains = set()
    used = []
    parsers = {"hosts": parse_hosts, "plain": parse_plain, "urls": parse_urls}
    for url, kind in PHISHING_SOURCES:
        text = fetch(url)
        if text is None:
            continue
        got = parsers[kind](text)
        if not got:
            print("empty list: %s" % url, file=sys.stderr)
            continue
        used.append(url)
        domains |= got
        print("phishing source ok: %s (%d domains)" % (url, len(got)))
        if len(domains) > 50000:
            break
    return domains, used


def write(path, text):
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write(text)


def main():
    os.makedirs(OUT, exist_ok=True)
    today = datetime.date.today().isoformat()
    meta = {}

    el = fetch(EASYLIST_URL)
    el_rules = filter_rules(el) if el else []
    meta["easylist"] = {"count": len(el_rules), "updated": today if el else None,
                        "source": EASYLIST_URL, "license": "GPLv3 / CC BY-SA 3.0"}

    cn = fetch(EASYLIST_CHINA_URL)
    cn_rules = filter_rules(cn) if cn else []
    meta["easylistchina"] = {"count": len(cn_rules), "updated": today if cn else None,
                             "source": EASYLIST_CHINA_URL, "license": "GPLv3 / CC BY-SA 3.0"}

    ph_domains, ph_used = fetch_phishing()
    meta["phishing"] = {"count": len(ph_domains), "updated": today if ph_used else None,
                        "source": PHISHING_URL, "sources": ph_used, "license": "MIT / CC BY-SA 4.0 / OpenPhish"}

    seen = set()
    header = [
        "! QingFeng Browser 广告拦截规则（自动生成，请勿手工编辑：运行 tools/build_rules.py）",
        "! Generated %s" % today,
        "! 来源 Sources:",
        "!   EasyList %s  (%d rules, GPLv3 / CC BY-SA 3.0)" % (EASYLIST_URL, len(el_rules)),
        "!   EasyList China %s  (%d rules, GPLv3 / CC BY-SA 3.0)" % (EASYLIST_CHINA_URL, len(cn_rules)),
        "! 仅包含网络请求过滤规则；元素隐藏等规则已移除。",
        "",
    ]
    lines = []
    for r in el_rules + cn_rules:
        if r in seen:
            continue
        seen.add(r)
        lines.append(r)
    write(os.path.join(OUT, "ads.txt"), "\n".join(header + lines) + "\n")

    pheader = [
        "# QingFeng Browser 钓鱼/恶意站点域名（自动生成：tools/build_rules.py）",
        "# Generated %s" % today,
        "# 来源 Sources:",
    ] + ["#   %s" % u for u in ph_used] + [
        "# 许可：Phishing Database (MIT)，Phishing Army (CC BY-SA 4.0)，OpenPhish feed",
        "",
    ]
    write(os.path.join(OUT, "phishing_hosts.txt"), "\n".join(pheader + sorted(ph_domains)) + "\n")
    write(os.path.join(OUT, "meta.json"), json.dumps(meta, ensure_ascii=False, indent=2) + "\n")

    print("ads.txt: %d rules (easylist %d, china %d)" % (len(lines), len(el_rules), len(cn_rules)))
    print("phishing_hosts.txt: %d domains" % len(ph_domains))
    for name in ("ads.txt", "phishing_hosts.txt", "meta.json"):
        print("  %s %d bytes" % (name, os.path.getsize(os.path.join(OUT, name))))
    if len(ph_domains) <= 10000:
        print("WARNING: phishing list smaller than expected", file=sys.stderr)
    return 0


if __name__ == "__main__":
    sys.exit(main())
