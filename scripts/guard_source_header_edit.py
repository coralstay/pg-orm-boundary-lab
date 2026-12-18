#!/usr/bin/env python3
# ---
# title: scripts/guard_source_header_edit
# description: 'Antigravity PreToolUse 훅: 소스 헤더 삭제·--no-verify·HTTPS 우회 푸시·main 직접 푸시·운영 배포 직접 트리거를 차단'
# authors: [coralstay]
# license: Apache-2.0
# status: draft
# created_date: '2026-12-18'
# updated_date: '2026-12-18'
# ---
# [왜] 에이전트 도구 호출 단계에서 헤더 훼손, 훅 우회(--no-verify), HTTPS/main 푸시, 운영 배포 직접 트리거를 fail-closed로 차단해야 한다.
# [동작] stdin PreToolUse JSON을 검사해 헤더 삭제 또는 금지 명령이 감지되면 {"decision": "deny", "reason": ...}를 출력한다.
# [확인] scripts/test_pipeline_and_guards.py 단위 테스트로 검증한다.
# [한계] 셸 리다이렉션 파일 변조는 .githooks/pre-commit 및 GitHub Actions ci.yml이 이중 차단한다.
"""소스 헤더 및 모델 C 푸시·배포 경계를 보호하는 Antigravity PreToolUse 훅."""

from __future__ import annotations

import json
import re
import shlex
import sys
from pathlib import Path
from typing import Any

REPO_ROOT = Path(__file__).resolve().parents[1]
SECTIONS = ("왜", "동작", "확인", "한계")
COMMENT_PREFIXES = ("//", "#", "--", ";")
FIELD_RE = re.compile(r"^([A-Za-z_][A-Za-z0-9_]*)\s*:")
SECTION_RE = re.compile(r"^\[(" + "|".join(SECTIONS) + r")\]")
SHELL_SPLIT_RE = re.compile(r"&&|\|\||[;|&\n]")
ARG_TAKING_SHORT_FLAGS = set("mFcCtu")
MAIN_PUSH_REFS = frozenset({"main", "refs/heads/main"})


def _strip_prefix(line: str, prefix: str) -> str | None:
    stripped = line.strip()
    if not prefix:
        return stripped
    if stripped.startswith(prefix):
        return stripped[len(prefix):].strip()
    return None


def _detect_prefix(line: str) -> str | None:
    stripped = line.strip()
    if stripped == "---":
        return ""
    for prefix in COMMENT_PREFIXES:
        if stripped.startswith(prefix) and stripped[len(prefix):].strip() == "---":
            return prefix
    return None


def header_facts(text: str | None) -> frozenset[str]:
    if not text:
        return frozenset()
    lines = text.splitlines()
    start = 1 if lines and lines[0].startswith("#!") else 0
    if start >= len(lines):
        return frozenset()
    prefix = _detect_prefix(lines[start])
    if prefix is None:
        return frozenset()
    facts = set()
    end = None
    for idx in range(start + 1, len(lines)):
        body = _strip_prefix(lines[idx], prefix)
        if body is None:
            break
        if body == "---":
            end = idx
            break
        match = FIELD_RE.match(body)
        if match:
            facts.add("field:" + match.group(1))
    if end is None:
        return frozenset()
    facts.add("yaml-header")
    if prefix:
        for idx in range(end + 1, len(lines)):
            body = _strip_prefix(lines[idx], prefix)
            if body is None:
                break
            match = SECTION_RE.match(body)
            if match:
                facts.add("section:" + match.group(1))
    return frozenset(facts)


def _read(path: Path) -> str | None:
    try:
        return path.read_text(encoding="utf-8", errors="replace")
    except FileNotFoundError:
        return None


def _apply_edit(before: str, args: dict) -> str | None:
    edits = args.get("Edits") or [{"Target": args.get("Target"), "Replacement": args.get("Replacement", "")}]
    after = before
    for edit in edits:
        target = edit.get("Target")
        if not target or target not in after:
            return None
        after = after.replace(target, edit.get("Replacement") or "")
    return after


def _inside_repo(path: Path) -> bool:
    try:
        path.resolve().relative_to(REPO_ROOT)
    except ValueError:
        return False
    return True


def check_file_tool(name: str, args: dict) -> str | None:
    raw_path = args.get("Path")
    if not raw_path:
        return None
    path = Path(raw_path)
    if not _inside_repo(path):
        return None
    before = _read(path)
    if before is None:
        return None
    if name == "edit_file":
        after = _apply_edit(before, args)
        if after is None:
            return None
    elif args.get("Append"):
        after = before + (args.get("Content") or "")
    else:
        after = args.get("Content") or ""
    lost = sorted(header_facts(before) - header_facts(after))
    if not lost:
        return None
    return f"{raw_path}: source-header 헤더 요소 삭제 금지 (사라지는 요소: {', '.join(lost)})"


def _skips_hooks(tokens: list) -> bool:
    if "git" not in tokens:
        return False
    after_git = tokens[tokens.index("git") + 1:]
    if "commit" not in after_git:
        return False
    for token in after_git[after_git.index("commit") + 1:]:
        if token == "--no-verify":
            return True
        if token.startswith("-") and not token.startswith("--"):
            for flag in token[1:]:
                if flag == "n":
                    return True
                if flag in ARG_TAKING_SHORT_FLAGS:
                    break
    return False


def _targets_main_branch(push_args: list) -> bool:
    for tok in push_args:
        if tok.startswith("-"):
            continue
        dst = tok.split(":", 1)[1] if ":" in tok else tok
        if dst in MAIN_PUSH_REFS:
            return True
    return False


def _check_git_push_tokens(tokens: list) -> str | None:
    if "git" not in tokens:
        return None
    after_git = tokens[tokens.index("git") + 1:]
    if "push" not in after_git:
        return None
    push_idx = after_git.index("push")
    pre_push_args = after_git[:push_idx]
    push_args = after_git[push_idx + 1:]
    if "--no-verify" in push_args:
        return "git push --no-verify 는 금지입니다."
    if any("credential.helper" in tok for tok in pre_push_args) or any(
        tok.startswith(("https://", "http://")) for tok in push_args
    ):
        return "HTTPS 우회 푸시는 금지입니다. SSH 원격으로만 푸시하세요."
    if _targets_main_branch(push_args):
        return "main 브랜치 직접 푸시는 금지입니다. 단기 브랜치(feat/*)와 풀 리퀘스트를 사용하세요."
    return None


def _check_prod_workflow_tokens(tokens: list) -> str | None:
    if len(tokens) < 3 or tokens[0] != "gh" or tokens[1] != "workflow" or tokens[2] != "run":
        return None
    joined = " ".join(tokens[3:])
    if re.search(r"\bdeploy_env=prod\b", joined):
        return "운영 배포(deploy_env=prod)는 사람 승인 경계입니다."
    if re.search(r"\baction=(?:advance|promote)\b", joined):
        return "운영 카나리 승격(advance/promote)은 사람 승인 경계입니다."
    return None


def check_command(command: str) -> str | None:
    if "hooksPath" in command and not re.search(r"core\.hooksPath\s+\.githooks\b", command):
        return "core.hooksPath 를 .githooks 밖으로 변경하는 명령은 금지입니다."
    for segment in SHELL_SPLIT_RE.split(command):
        try:
            tokens = shlex.split(segment)
        except ValueError:
            tokens = segment.split()
        if _skips_hooks(tokens):
            return "git commit --no-verify / -n 은 금지입니다."
        push_err = _check_git_push_tokens(tokens)
        if push_err:
            return push_err
        wf_err = _check_prod_workflow_tokens(tokens)
        if wf_err:
            return wf_err
    return None


def decide(payload: dict) -> dict:
    call = payload.get("toolCall") or {}
    name = call.get("name")
    args = call.get("args") or {}
    if name in ("edit_file", "write_file"):
        reason = check_file_tool(name, args)
    elif name == "run_command":
        reason = check_command(args.get("CommandLine") or "")
    else:
        reason = None
    return {"decision": "deny", "reason": reason} if reason else {}


def main(stdin: Any = None, stdout: Any = None) -> int:
    stdin = stdin or sys.stdin
    stdout = stdout or sys.stdout
    try:
        result = decide(json.loads(stdin.read() or "{}"))
    except Exception as exc:  # noqa: BLE001
        result = {"decision": "deny", "reason": f"guard_source_header_edit 판정 오류로 거부합니다: {exc!r}"}
    stdout.write(json.dumps(result, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    sys.exit(main())
