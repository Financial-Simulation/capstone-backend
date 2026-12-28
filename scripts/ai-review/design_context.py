"""Find relevant baseline design excerpts without a separate model or search service."""

from collections import Counter
from dataclasses import dataclass
import math
from pathlib import PurePosixPath
import re


MAX_SNIPPETS = 4
MAX_SECTION_CHARS = 1800
MAX_DOCUMENT_CHARS = 50000
HEADLINE = re.compile(r"^ {0,3}#{1,6}\s+(.+)$")
FENCE = re.compile(r"^ {0,3}(`{3,}|~{3,})")
DOCUMENT = re.compile(r"docs/(?:README\.md|architecture/[^/]+\.md|tasks/[^/]+/decision\.md|review/[^/]+\.md)$")
STOP_WORDS = set("and case class com const default double else example false final from get git import int java new null private public return static string this true var void while".split())


@dataclass(frozen=True)
class Section:
    path: str
    heading: str
    first_line: int
    last_line: int
    text: str

    @property
    def location(self):
        return f"{self.path}#L{self.first_line}-L{self.last_line}"


def tokens(text):
    for word in re.findall(r"[A-Za-z][A-Za-z0-9_]{2,}|[가-힣]{2,}", text):
        normalized = word.lower()
        if normalized not in STOP_WORDS:
            yield normalized
        # 체크 이름 및 클래스 이름을 보존하면서 부분 일치도 허용한다.
        elements = re.sub(r"([a-z0-9])([A-Z])", r"\1 \2", word).replace("_", " ").lower().split()
        if len(elements) > 1:
            yield from (part for part in elements if len(part) >= 3 and part not in STOP_WORDS)


def split_sections(path, text):
    heading = PurePosixPath(path).stem
    fence = None
    first = used = 0
    lines = []
    for number, line in enumerate(text.splitlines(), 1):
        marker = FENCE.match(line)
        title = HEADLINE.match(line) if fence is None and marker is None else None
        if marker:
            token = marker[1]
            if fence is None:
                fence = token
            elif token[0] == fence[0] and len(token) >= len(fence):
                fence = None
        if lines and (title or used + len(line) + 1 > MAX_SECTION_CHARS):
            yield Section(path, heading, first, number - 1, "\n".join(lines).rstrip())
            lines, used = [], 0
        if title:
            heading = title[1].strip()[:180]
            continue
        if not lines and not line.strip():
            continue
        if not lines:
            first = number
        lines.append(line[:MAX_SECTION_CHARS])
        used += len(lines[-1]) + 1
    if lines:
        yield Section(path, heading, first, number, "\n".join(lines).rstrip())


def diff_keywords(diff, title):
    """문서 전용 PR에는 별도 설계 문서를 붙이지 않는다."""
    query = Counter()
    include = False
    for line in diff.splitlines():
        if line.startswith("diff --git "):
            path = line.rsplit(" b/", 1)[-1].removesuffix('"')
            include = not path.startswith("docs/") and not path.lower().endswith((".md", ".txt"))
            if include:
                query.update(tokens(PurePosixPath(path).stem))
        elif include and line.startswith(("+", "-")) and not line.startswith(("+++", "---")):
            query.update(tokens(line[1:]))
    if query:
        query.update(tokens(title[:500]))
    return query


def collect_design_context(run, base, changed, diff, title, system_path):
    query = diff_keywords(diff, title)
    if not query:
        return []
    paths = run("git", "ls-tree", "-r", "--name-only", base, "--", "docs").splitlines()
    excluded = {*changed, system_path}
    sections = []
    for path in paths:
        if path not in excluded and DOCUMENT.fullmatch(path):
            text = run("git", "show", f"{base}:{path}")[:MAX_DOCUMENT_CHARS]
            sections.extend(split_sections(path, text))
    if not sections:
        return []

    # BM25: 코드에서 자주 등장하는 단어보다 문서에서 드문 클래스·메서드명에 가중치를 준다.
    indexes = [Counter(tokens(f"{section.heading}\n{section.text}")) for section in sections]
    frequencies = Counter(term for index in indexes for term in index)
    lengths = [sum(index.values()) for index in indexes]
    average_length = sum(lengths) / len(lengths) or 1
    ranked = []
    for section, index, length in zip(sections, indexes, lengths):
        matches = index.keys() & query.keys()
        if not matches:
            continue
        norm = 1.2 * (0.25 + 0.75 * length / average_length)
        score = sum(math.log1p((len(indexes) - frequencies[term] + 0.5) / (frequencies[term] + 0.5))
                    * (2.2 * index[term] / (index[term] + norm)) * min(2, query[term])
                    for term in sorted(matches))
        if score >= 4:
            ranked.append((score, section))
    ranked.sort(key=lambda item: (-item[0], item[1].path, item[1].first_line))
    if not ranked:
        return []
    best = ranked[0][0]
    return [section for score, section in ranked[:MAX_SNIPPETS] if score >= 0.4 * best]
