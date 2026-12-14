#!/usr/bin/env python3
"""Turn the wiki (docs/wiki/*.md) into web pages on the website (docs/wiki/*.html).

The Markdown files stay the source: edit those, then run this (tools/build_site.py runs it too,
and so does the Website workflow). Each page gets the layout in tools/wiki-template.html, the
sidebar from _Sidebar.md, an "On this page" list of its sections, and previous/next links in
sidebar order. Home.md becomes index.html, so the wiki lives at .../epoch/wiki/.

Links between pages are written as Page.md#heading in the Markdown (so they work on GitHub too)
and become Page.html#heading here. Heading anchors use GitHub's rules, which
tools/check_docs.py also uses, so every #link works in both places.

    pip install markdown        # once
    python3 tools/build_wiki.py
"""
import html
import re
from pathlib import Path

import markdown

ROOT = Path(__file__).resolve().parent.parent
WIKI = ROOT / "docs" / "wiki"
TEMPLATE = ROOT / "tools" / "wiki-template.html"
FAVICON = ROOT / "docs" / "favicon.svg"

PAGE_LINK = re.compile(r"\]\(([A-Za-z0-9_-]+)\.md(#[^)\s]*)?\)")
SIDEBAR_LINK = re.compile(r"\[([^\]]+)\]\(([A-Za-z0-9_-]+)\.md\)")
NESTED_ITEM = re.compile(r"^ {1,3}([-*+]|\d+\.) ")


def slug(text: str, separator: str = "-") -> str:
    """GitHub's heading anchor: lower case, punctuation dropped, spaces to hyphens."""
    text = re.sub(r"<[^>]+>", "", text)  # headings may contain inline code or links
    text = html.unescape(text).strip().lower()
    text = re.sub(r"[^\w\- ]", "", text)
    return text.replace(" ", separator)


def html_name(page: str) -> str:
    return "index.html" if page == "Home" else f"{page}.html"


def prepare(md: str) -> str:
    """Small adjustments so GitHub-flavoured Markdown renders the same with Python-Markdown."""
    out, in_code = [], False
    for line in md.splitlines():
        if line.lstrip().startswith("```"):
            in_code = not in_code
        elif not in_code and NESTED_ITEM.match(line):
            line = "    " + line.lstrip()  # nested list items need four spaces here, two or three on GitHub
        out.append(line)
    md = "\n".join(out) + "\n"
    return PAGE_LINK.sub(lambda m: f"]({html_name(m.group(1))}{m.group(2) or ''})", md)


def read_sidebar():
    """Groups of (title, page) from _Sidebar.md, in order. Bold lines without a list start a group."""
    groups, current = [], None
    for line in (WIKI / "_Sidebar.md").read_text().splitlines():
        line = line.strip()
        if not line:
            continue
        link = SIDEBAR_LINK.search(line)
        if line.startswith("**") and not line.startswith("**["):
            current = (line.strip("*").strip(), [])
            groups.append(current)
        elif link:
            if current is None:
                current = ("", [])
                groups.append(current)
            current[1].append((link.group(1), link.group(2)))
    return groups


def sidebar_html(groups, here: str) -> str:
    parts = []
    for name, pages in groups:
        if name:
            parts.append(f'        <div class="group">{html.escape(name)}</div>')
        for title, page in pages:
            cls = "page here" if page == here else "page"
            current = ' aria-current="page"' if page == here else ""
            parts.append(f'        <a class="{cls}" href="{html_name(page)}"{current}>{html.escape(title)}</a>')
    return "\n".join(parts)


def toc_html(tokens) -> str:
    sections = []

    def walk(items):
        for t in items:
            if t["level"] == 2:
                sections.append(t)
            walk(t["children"])

    walk(tokens)
    if len(sections) < 2:
        return ""
    links = "\n".join(f'    <a href="#{t["id"]}">{t["name"]}</a>' for t in sections)
    return f'    <div class="label">On this page</div>\n{links}'


def pager_html(order, page: str) -> str:
    names = [p for _, p in order]
    if page not in names:
        return ""
    i = names.index(page)
    prev = order[i - 1] if i > 0 else None
    nxt = order[i + 1] if i + 1 < len(order) else None
    parts = []
    if prev:
        parts.append(f'<a class="prev" href="{html_name(prev[1])}"><small>Previous</small><span>{html.escape(prev[0])}</span></a>')
    if nxt:
        parts.append(f'<a class="next" href="{html_name(nxt[1])}"><small>Next</small><span>{html.escape(nxt[0])}</span></a>')
    return f'<nav class="pager">{"".join(parts)}</nav>' if parts else ""


def description(md: str) -> str:
    """The first ordinary paragraph, as plain text, for the page's meta description."""
    for block in md.split("\n\n"):
        block = block.strip()
        if block and not block.startswith(("#", "|", "-", "```", "*", ">", "1.")):
            text = re.sub(r"\[([^\]]+)\]\([^)]+\)", r"\1", block)
            text = re.sub(r"[*`]", "", text).replace("\n", " ")
            return html.escape(text[:240], quote=True)
    return "Epoch wiki"


def logo() -> str:
    body = re.search(r"<svg[^>]*>(.*)</svg>", FAVICON.read_text(), re.S).group(1)
    return '<svg aria-hidden="true" viewBox="0 0 32 32">' + " ".join(body.split()) + "</svg>"


def main():
    template = TEMPLATE.read_text()
    groups = read_sidebar()
    order = [(title, page) for _, pages in groups for title, page in pages]
    titles = dict((page, title) for title, page in order)
    mark = logo()

    # Remove pages from an earlier build, so renamed or deleted pages don't linger.
    for old in WIKI.glob("*.html"):
        old.unlink()

    built = 0
    for src in sorted(WIKI.glob("*.md")):
        page = src.stem
        if page.startswith("_") or page == "README":
            continue
        text = src.read_text()
        md = markdown.Markdown(extensions=["tables", "fenced_code", "sane_lists", "toc"], extension_configs={
            "toc": {"slugify": slug, "permalink": "#", "permalink_class": "headerlink",
                    "permalink_title": "Link to this section"},
        })
        content = md.convert(prepare(text))
        content = content.replace("<table>", '<table class="table">')
        h1 = re.search(r"^# (.+)$", text, re.M)
        title = h1.group(1).strip() if h1 else titles.get(page, page.replace("-", " "))
        crumbs = "" if page == "Home" else '<div class="crumbs"><a href="./">Wiki</a></div>'
        out = (template
               .replace("{{source}}", src.name)
               .replace("{{title}}", html.escape(title))
               .replace("{{description}}", description(text))
               .replace("{{logo}}", mark)
               .replace("{{sidebar}}", sidebar_html(groups, page))
               .replace("{{crumbs}}", crumbs)
               .replace("{{content}}", content)
               .replace("{{pager}}", pager_html(order, page))
               .replace("{{toc}}", toc_html(md.toc_tokens)))
        (WIKI / html_name(page)).write_text(out)
        built += 1

    # Every link between pages must point at a page that was built.
    names = {p.name for p in WIKI.glob("*.html")}
    broken = sorted({f"{p.name} → {target}" for p in WIKI.glob("*.html")
                     for target in re.findall(r'href="([A-Za-z0-9_-]+\.html)', p.read_text())
                     if target not in names})
    if broken:
        raise SystemExit("Wiki links to pages that don't exist:\n  " + "\n  ".join(broken))
    print(f"Built {built} wiki pages into docs/wiki/")


if __name__ == "__main__":
    main()
